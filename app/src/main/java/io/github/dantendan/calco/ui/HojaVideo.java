package io.github.dantendan.calco.ui;

import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

import io.github.dantendan.calco.Clip;
import io.github.dantendan.calco.Layer;
import io.github.dantendan.calco.R;

/** El vídeo de la capa: qué tramo, a qué velocidad, en qué orden y con qué filtro. */
public final class HojaVideo extends Hoja {

    private final Tema.Deslizador inicio;
    private final Tema.Deslizador duracion;
    private final TextView resumen;
    private final TextView[] velocidades;
    private final TextView[] modos;
    private final TextView[] filtros = new TextView[Clip.FILTROS.length];
    private final LinearLayout boton;
    private final LinearLayout botonParar;
    /** Valores mientras se arrastra (décimas de segundo). */
    private int inicioDs;
    private int duracionDs;

    public HojaVideo(Anfitrion anfitrion) {
        super(anfitrion, "Vídeo", R.drawable.ic_video);
        LinearLayout fila = new LinearLayout(c);
        fila.setOrientation(LinearLayout.HORIZONTAL);
        boton = Tema.botonPrincipal(c, R.drawable.ic_play, "Reproducir", this::reproducir);
        botonParar = Tema.botonSecundario(c, R.drawable.ic_pausa, "Parar", () -> a.reproductor().parar());
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, dp(48), 1f);
        lp1.rightMargin = dp(10);
        fila.addView(boton, lp1);
        fila.addView(botonParar, new LinearLayout.LayoutParams(0, dp(48), 1f));
        contenido.addView(fila);

        Clip clip = clip();
        int totalDs = clip == null ? 100 : (int) Math.max(1, clip.duracionVideoMs / 100);
        inicio = new Tema.Deslizador(c, "Empieza en", 0, Math.max(1, totalDs - 3), "", v -> {
            inicioDs = v;
            pintarResumen();
        }, this::aplicarTramo);
        inicio.ponerFormato(HojaVideo::tiempo);
        contenido.addView(inicio.vista);
        duracion = new Tema.Deslizador(c, "Duración", 3, (int) (Clip.MAX_STICKER_MS / 100), "", v -> {
            duracionDs = v;
            pintarResumen();
        }, this::aplicarTramo);
        duracion.ponerFormato(v -> String.format(Locale.getDefault(), "%.1f s", v / 10f));
        contenido.addView(duracion.vista);
        resumen = Tema.texto(c, "", 13f, Tema.SUAVE);
        resumen.setPadding(0, dp(2), 0, 0);
        contenido.addView(resumen);

        contenido.addView(Tema.seccion(c, "Velocidad"));
        velocidades = Tema.filaFichas(c, contenido, Clip.NOMBRES_VELOCIDAD, k -> cambiar(n -> n.velocidad = k,
                "Velocidad del vídeo"));
        contenido.addView(Tema.seccion(c, "Orden"));
        modos = Tema.filaFichas(c, contenido, Clip.MODOS, k -> cambiar(n -> n.modo = k, "Orden del vídeo"));
        contenido.addView(Tema.seccion(c, "Filtro"));
        TextView[] f1 = Tema.filaFichas(c, contenido, new String[]{Clip.FILTROS[0], Clip.FILTROS[1], Clip.FILTROS[2]},
                k -> cambiar(n -> n.filtro = k, "Filtro del vídeo"));
        TextView[] f2 = Tema.filaFichas(c, contenido, new String[]{Clip.FILTROS[3], Clip.FILTROS[4], Clip.FILTROS[5]},
                k -> cambiar(n -> n.filtro = k + 3, "Filtro del vídeo"));
        for (int i = 0; i < 3; i++) {
            filtros[i] = f1[i];
            filtros[i + 3] = f2[i];
        }
        ayuda("Encima del vídeo puedes poner textos, emojis o stickers con «Añadir». "
                + "Después, «GIF» arriba lo guarda como GIF o como sticker animado.");
    }

    private Clip clip() {
        Layer l = ed().capaVideo();
        return l == null ? null : l.clip;
    }

    private static String tiempo(int ds) {
        int s = ds / 10;
        return String.format(Locale.getDefault(), "%d:%02d,%d", s / 60, s % 60, ds % 10);
    }

    private void pintarResumen() {
        Clip clip = clip();
        if (clip == null) return;
        long dur = Math.min(duracionDs * 100L, clip.duracionVideoMs - inicioDs * 100L);
        Clip prueba = clip.copia();
        prueba.inicioMs = inicioDs * 100L;
        prueba.finMs = prueba.inicioMs + Math.max(300, dur);
        float salida = prueba.duracionSalidaMs() / 1000f;
        String s = String.format(Locale.getDefault(), "El GIF dura %.1f s", Math.min(salida, Clip.MAX_GIF_MS / 1000f));
        if (salida > Clip.MAX_GIF_MS / 1000f) {
            s += String.format(Locale.getDefault(), " (WhatsApp convierte en GIF hasta 6 s; el sticker llega a %.1f s)",
                    Math.min(salida, Clip.MAX_STICKER_MS / 1000f));
        }
        resumen.setText(s);
    }

    private void aplicarTramo() {
        Layer l = ed().capaVideo();
        if (l == null) return;
        Clip n = l.clip.copia();
        n.inicioMs = Math.max(0, Math.min(inicioDs * 100L, l.clip.duracionVideoMs - 300));
        n.finMs = Math.min(l.clip.duracionVideoMs, n.inicioMs + Math.max(300, duracionDs * 100L));
        if (n.inicioMs == l.clip.inicioMs && n.finMs == l.clip.finMs) return;
        boolean movioInicio = n.inicioMs != l.clip.inicioMs;
        ed().cambiarClip(l, n, "Tramo del vídeo");
        if (a.reproductor().reproduciendo()) a.reproductor().reproducir(l);
        else if (movioInicio) a.reproductor().mostrarInicio(l);
        sincronizar();
    }

    private void cambiar(java.util.function.Consumer<Clip> cambio, String etiqueta) {
        Layer l = ed().capaVideo();
        if (l == null) return;
        Clip n = l.clip.copia();
        cambio.accept(n);
        ed().cambiarClip(l, n, etiqueta);
        a.lienzo().refresh();
        if (a.reproductor().reproduciendo()) a.reproductor().reproducir(l);
        sincronizar();
    }

    private void reproducir() {
        a.reproductor().reproducir(ed().capaVideo());
    }

    /** Lo llama el anfitrión cuando cambia el estado del reproductor. */
    public void estadoReproductor(boolean cargando, boolean reproduciendo) {
        boton.setEnabled(!cargando);
        boton.setAlpha(cargando ? 0.5f : 1f);
        botonParar.setAlpha(reproduciendo || cargando ? 1f : 0.5f);
        botonParar.setEnabled(reproduciendo || cargando);
        String t = cargando ? "Cargando…" : "Reproducir";
        boton.setContentDescription(t);
        for (int i = 0; i < boton.getChildCount(); i++) {
            if (boton.getChildAt(i) instanceof TextView) ((TextView) boton.getChildAt(i)).setText(t);
        }
    }

    @Override
    public void sincronizar() {
        Clip clip = clip();
        if (clip == null) return;
        inicioDs = (int) (clip.inicioMs / 100);
        duracionDs = (int) Math.max(3, Math.min(Clip.MAX_STICKER_MS, clip.tramoMs()) / 100);
        inicio.poner(inicioDs);
        duracion.poner(duracionDs);
        for (int i = 0; i < velocidades.length; i++) Tema.marcarFicha(c, velocidades[i], clip.velocidad == i);
        for (int i = 0; i < modos.length; i++) Tema.marcarFicha(c, modos[i], clip.modo == i);
        for (int i = 0; i < filtros.length; i++) Tema.marcarFicha(c, filtros[i], clip.filtro == i);
        boolean r = a.reproductor().reproduciendo();
        estadoReproductor(false, r);
        pintarResumen();
    }

    @Override
    public void alCerrar() {
        a.reproductor().parar();
    }
}
