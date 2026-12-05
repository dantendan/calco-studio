package io.github.dantendan.calco;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/**
 * Vista previa del vídeo en el lienzo: lee el tramo a baja resolución en un
 * hilo y lo reproduce poniendo cada fotograma en {@link Layer#vistaClip}.
 * Todo lo que toca la capa ocurre en el hilo principal.
 */
public final class ReproductorClip {

    private static final int LADO = 360;
    private static final float FPS = 10f;

    public interface Oyente {
        /** Hay que redibujar (fotograma nuevo o fin). */
        void refrescar();

        /** Cambió el estado (cargando, reproduciendo, parado). */
        void estado(boolean cargando, boolean reproduciendo);
    }

    private final Context c;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Oyente oyente;
    private Layer capa;
    private List<Bitmap> fotos = new ArrayList<>();
    private int[] orden = new int[0];
    private int paso;
    private int[] durs = new int[0];
    private int generacion;
    private boolean cargando;
    private boolean reproduciendo;
    /** Fotograma suelto que se enseña parado (p. ej. tras mover el inicio). */
    private Bitmap fijo;

    public ReproductorClip(Context c, Oyente oyente) {
        this.c = c.getApplicationContext();
        this.oyente = oyente;
    }

    public boolean reproduciendo() {
        return reproduciendo || cargando;
    }

    /** Lee el tramo actual del clip de la capa y lo reproduce en bucle. */
    public void reproducir(Layer l) {
        parar();
        if (l == null || l.clip == null) return;
        capa = l;
        final Clip clip = l.clip;
        final int gen = ++generacion;
        cargando = true;
        oyente.estado(true, false);
        new Thread(() -> {
            List<Bitmap> leidas = new ArrayList<>();
            List<Long> tiempos = new ArrayList<>();
            final long fin = clip.finPara(Clip.MAX_STICKER_MS);
            final float fps = FPS * Clip.VELOCIDADES[clip.velocidad];
            try {
                Video.extraer(c, clip.uri, clip.inicioMs, fin, fps, LADO, (b, t) -> {
                    Bitmap ligero = b.copy(Bitmap.Config.RGB_565, false);
                    b.recycle();
                    if (ligero != null) {
                        leidas.add(ligero);
                        tiempos.add(t);
                    }
                    return gen == generacion && leidas.size() < 100;
                });
            } catch (Exception | OutOfMemoryError ignored) {
            }
            ui.post(() -> {
                if (gen != generacion || leidas.isEmpty()) {
                    for (Bitmap b : leidas) b.recycle();
                    if (gen == generacion) {
                        cargando = false;
                        oyente.estado(false, false);
                    }
                    return;
                }
                cargando = false;
                fotos = leidas;
                orden = clip.orden(leidas.size());
                durs = clip.duraciones(ExportadorVideo.aArray(tiempos), fin, orden, 1000f / fps, 20,
                        Clip.MAX_STICKER_MS);
                paso = 0;
                reproduciendo = true;
                oyente.estado(false, true);
                avanzar(gen);
            });
        }, "calco-vista-video").start();
    }

    private void avanzar(int gen) {
        if (gen != generacion || !reproduciendo || capa == null || orden.length == 0) return;
        int i = paso % orden.length;
        capa.vistaClip = fotos.get(orden[i]);
        paso++;
        oyente.refrescar();
        ui.postDelayed(() -> avanzar(gen), durs[i]);
    }

    /** Para y vuelve a la portada (o al fotograma fijo). Libera la memoria. */
    public void parar() {
        generacion++;
        boolean habia = reproduciendo || cargando;
        reproduciendo = false;
        cargando = false;
        ui.removeCallbacksAndMessages(null);
        if (capa != null) capa.vistaClip = fijo;
        for (Bitmap b : fotos) b.recycle();
        fotos = new ArrayList<>();
        orden = new int[0];
        if (habia) oyente.estado(false, false);
        oyente.refrescar();
    }

    /** Enseña (parado) el primer fotograma del tramo, para ver dónde empieza. */
    public void mostrarInicio(Layer l) {
        if (l == null || l.clip == null) return;
        parar();
        capa = l;
        final Clip clip = l.clip;
        final int gen = generacion;
        new Thread(() -> {
            Bitmap b = null;
            try {
                b = Video.fotograma(c, clip.uri, clip.inicioMs, LADO);
            } catch (Exception | OutOfMemoryError ignored) {
            }
            final Bitmap listo = b;
            ui.post(() -> {
                if (gen != generacion || listo == null) {
                    if (listo != null) listo.recycle();
                    return;
                }
                Bitmap viejo = fijo;
                fijo = listo;
                if (capa != null) capa.vistaClip = fijo;
                if (viejo != null) viejo.recycle();
                oyente.refrescar();
            });
        }, "calco-inicio-video").start();
    }

    /** Si la capa que se reproducía ya no es el vídeo del documento (deshacer, vaciar…), lo suelta todo. */
    public void comprobar(Layer videoActual) {
        if (capa != null && capa != videoActual) liberar();
    }

    /** Suelta todo (al cerrar el documento o la app). */
    public void liberar() {
        parar();
        if (capa != null) capa.vistaClip = null;
        if (fijo != null) {
            fijo.recycle();
            fijo = null;
        }
        capa = null;
    }
}
