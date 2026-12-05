package io.github.dantendan.calco;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Exporta un documento con vídeo: lee los fotogramas del tramo, dibuja encima
 * las demás capas (textos, emojis, stickers…) y los codifica como GIF (para
 * compartir) o como sticker animado de WhatsApp (WebP ≤500 KB, ≤10 s).
 */
public final class ExportadorVideo {

    /** Lado mayor del GIF: buena calidad sin que el archivo se dispare. */
    public static final int LADO_GIF = 480;
    private static final float FPS_GIF = 10f;
    /** Objetivo con holgura bajo los 500 KB de WhatsApp. */
    private static final int OBJETIVO_STICKER = 470 * 1024;
    private static final int MAX_FOTOGRAMAS = 120;

    private ExportadorVideo() {
    }

    /** Resultado de un GIF: el archivo, listo para compartir, o el error legible. */
    public static final class Resultado<T> {
        public final T valor;
        public final String error;

        Resultado(T valor, String error) {
            this.valor = valor;
            this.error = error;
        }
    }

    /**
     * Genera el GIF (hasta 6 s) en la carpeta de compartir. El progreso (0-100)
     * llega desde el hilo de trabajo. Devuelve false si no se pudo poner en cola.
     */
    public static boolean gif(Context c, Editor ed, IntConsumer progreso, Consumer<Resultado<File>> listo) {
        Layer v = ed.capaVideo();
        if (v == null) return false;
        Clip clip = v.clip;
        Composicion comp = ed.capturarParaVideo(true);
        return ed.enFondo(comp, () -> {
            List<Bitmap> fotos = new ArrayList<>();
            List<Long> tiempos = new ArrayList<>();
            File archivo = null;
            try {
                // Se lee más denso a cámara lenta (y menos en rápida) para salir a 10 fps.
                float fpsLectura = FPS_GIF * Clip.VELOCIDADES[clip.velocidad];
                long fin = clip.finPara(Clip.MAX_GIF_MS);
                leer(c, clip, fin, fpsLectura, LADO_GIF, fotos, tiempos, progreso, 0, 35);
                if (fotos.isEmpty()) return new Resultado<>(null, "No se pudo leer el vídeo");
                int[] orden = clip.orden(fotos.size());
                int[] durs = clip.duraciones(aArray(tiempos), fin, orden, 1000f / fpsLectura, 20,
                        Clip.MAX_GIF_MS);
                int[] tam = comp.tamano(LADO_GIF);
                int w = tam[0];
                int h = tam[1];
                List<int[]> muestras = new ArrayList<>();
                for (int k = 0; k < 6; k++) {
                    int[] px = pixeles(comp, fotos.get(orden[k * (orden.length - 1) / 5]), w, h);
                    if (px != null) muestras.add(px);
                }
                if (muestras.isEmpty()) return new Resultado<>(null, "No se pudo dibujar el GIF");
                int[] paleta = GifEncoder.paleta(muestras);
                muestras.clear();
                File dir = CompartirProvider.carpeta(c);
                Exportador.limpiarCompartidos(dir);
                String t = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
                archivo = Exportador.reservarCompartido(dir, "calco_" + t + ".gif");
                try (OutputStream os = new BufferedOutputStream(new FileOutputStream(archivo), 1 << 16)) {
                    GifEncoder g = new GifEncoder(os, w, h, paleta);
                    for (int i = 0; i < orden.length; i++) {
                        int[] px = pixeles(comp, fotos.get(orden[i]), w, h);
                        if (px == null) throw new IOException("fotograma");
                        g.fotograma(px, Math.max(2, Math.round(durs[i] / 10f)));
                        progreso.accept(35 + 65 * (i + 1) / orden.length);
                    }
                    g.terminar();
                }
                return new Resultado<>(archivo, null);
            } catch (IOException | RuntimeException e) {
                if (archivo != null) //noinspection ResultOfMethodCallIgnored
                    archivo.delete();
                return new Resultado<>(null, "No se pudo crear el GIF");
            } finally {
                for (Bitmap b : fotos) b.recycle();
            }
        }, listo);
    }

    /**
     * Genera el sticker animado (WebP 512×512 ≤500 KB, ≤10 s): elige los
     * fotogramas por segundo y la calidad para que quepa.
     */
    public static boolean sticker(Context c, Editor ed, IntConsumer progreso, Consumer<Resultado<byte[]>> listo) {
        Layer v = ed.capaVideo();
        if (v == null) return false;
        Clip clip = v.clip;
        Composicion comp = ed.capturarParaVideo(false);
        return ed.enFondo(comp, () -> {
            List<Bitmap> fotos = new ArrayList<>();
            List<Long> tiempos = new ArrayList<>();
            try {
                long fin = clip.finPara(Clip.MAX_STICKER_MS);
                float vel = Clip.VELOCIDADES[clip.velocidad];
                float salidaS = (fin - clip.inicioMs) / 1000f / vel;
                int factor = clip.modo == Clip.BUMERAN ? 2 : 1;
                // Cuántos fotogramas caben: se mide la portada a calidad baja,
                // porque en un sticker se nota más la fluidez que la nitidez.
                int porFotograma = tamanoMuestra(comp, null, 22);
                int caben = Math.max(6, OBJETIVO_STICKER / Math.max(1, porFotograma));
                float fps = Math.max(4f, Math.min(10f, caben / (salidaS * factor)));
                float fpsLectura = fps * vel;
                leer(c, clip, fin, fpsLectura, 512, fotos, tiempos, progreso, 0, 40);
                if (fotos.isEmpty()) return new Resultado<>(null, "No se pudo leer el vídeo");
                int[] orden = clip.orden(fotos.size());
                // WhatsApp: cada fotograma ≥8 ms y el total ≤10 s.
                int[] durs = clip.duraciones(aArray(tiempos), fin, orden, 1000f / fpsLectura, 20,
                        Clip.MAX_STICKER_MS);
                // Calidad: la mayor cuya estimación quepa (con 4 fotogramas de muestra).
                int[] calidades = {70, 58, 46, 36, 28, 20, 14};
                int inicio = calidades.length - 1;
                for (int k = 0; k < calidades.length; k++) {
                    long suma = 0;
                    for (int m = 0; m < 4; m++) {
                        suma += tamanoMuestra(comp, fotos.get(orden[m * (orden.length - 1) / 3]), calidades[k]);
                    }
                    if (suma / 4 * (long) orden.length + 2048 <= OBJETIVO_STICKER) {
                        inicio = k;
                        break;
                    }
                }
                progreso.accept(50);
                for (int k = inicio; k < calidades.length; k++) {
                    final int[] o = orden;
                    byte[] webp = WebpAnimado.codificar(o.length, i -> cuadro(comp, fotos.get(o[i])), true,
                            durs, calidades[k]);
                    progreso.accept(Math.min(99, 50 + 50 * (k - inicio + 1) / (calidades.length - inicio)));
                    if (webp != null && webp.length <= StickerManager.MAX_ANIMADO_BYTES) {
                        return new Resultado<>(webp, null);
                    }
                }
                return new Resultado<>(null, "El vídeo no cabe en un sticker: acórtalo un poco");
            } catch (IOException | RuntimeException e) {
                return new Resultado<>(null, "No se pudo crear el sticker");
            } finally {
                for (Bitmap b : fotos) b.recycle();
            }
        }, listo);
    }

    /** Lee el tramo como bitmaps RGB_565 (la mitad de memoria; el vídeo es opaco). */
    private static void leer(Context c, Clip clip, long fin, float fps, int maxLado, List<Bitmap> fotos,
                             List<Long> tiempos, IntConsumer progreso, int desde, int hasta) throws IOException {
        long tramo = Math.max(1, fin - clip.inicioMs);
        Video.extraer(c, clip.uri, clip.inicioMs, fin, fps, maxLado, (b, t) -> {
            Bitmap ligero = b.copy(Bitmap.Config.RGB_565, false);
            b.recycle();
            if (ligero != null) {
                fotos.add(ligero);
                tiempos.add(t);
            }
            progreso.accept(desde + (int) ((hasta - desde) * Math.min(1f, (t - clip.inicioMs) / (float) tramo)));
            return fotos.size() < MAX_FOTOGRAMAS;
        });
    }

    static long[] aArray(List<Long> l) {
        long[] a = new long[l.size()];
        for (int i = 0; i < a.length; i++) a[i] = l.get(i);
        return a;
    }

    private static int[] pixeles(Composicion comp, Bitmap fotograma, int w, int h) {
        Bitmap r = comp.renderizarCon(fotograma, LADO_GIF);
        if (r == null) return null;
        try {
            if (r.getWidth() != w || r.getHeight() != h) return null;
            int[] px = new int[w * h];
            r.getPixels(px, 0, w, 0, 0, w, h);
            return px;
        } finally {
            r.recycle();
        }
    }

    /** El documento con ese fotograma, encajado en 512×512 con fondo transparente. */
    private static Bitmap cuadro(Composicion comp, Bitmap fotograma) {
        Bitmap r = comp.renderizarCon(fotograma, 512);
        if (r == null) return null;
        try {
            Bitmap out = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888);
            float k = Math.min(512f / r.getWidth(), 512f / r.getHeight());
            Canvas cv = new Canvas(out);
            cv.translate((512 - r.getWidth() * k) / 2f, (512 - r.getHeight() * k) / 2f);
            cv.scale(k, k);
            cv.drawBitmap(r, 0, 0, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
            return out;
        } finally {
            r.recycle();
        }
    }

    @SuppressWarnings("deprecation")
    private static int tamanoMuestra(Composicion comp, Bitmap fotograma, int calidad) {
        Bitmap b = cuadro(comp, fotograma);
        if (b == null) return 30 * 1024;
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            b.compress(Build.VERSION.SDK_INT >= 30 ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.WEBP,
                    calidad, out);
            return out.size();
        } finally {
            b.recycle();
        }
    }
}
