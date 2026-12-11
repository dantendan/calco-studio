package io.github.dantendan.calco.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;

import io.github.dantendan.calco.Editor;
import io.github.dantendan.calco.R;

/**
 * Barra inferior contextual: herramientas del lienzo sin selección y de la
 * capa con selección. Se desplaza en horizontal si no cabe.
 */
public final class BarraInferior {

    public final FrameLayout vista;
    private final HorizontalScrollView scroll;
    private final LinearLayout fila;
    private final Anfitrion a;
    private final Context c;
    private int modo = -1;
    private int modoApp = -1;
    private LinearLayout rejilla;

    public BarraInferior(Anfitrion anfitrion) {
        a = anfitrion;
        c = a.actividad();
        vista = new FrameLayout(c);
        vista.setBackgroundColor(Tema.BARRA);
        vista.setElevation(Tema.dp(c, 6));
        vista.setClickable(true);
        scroll = new HorizontalScrollView(c);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        // Si hay más herramientas a un lado, se funden con un degradado en vez de cortarse.
        scroll.setHorizontalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(Tema.dp(c, 48));
        fila = new LinearLayout(c);
        fila.setOrientation(LinearLayout.HORIZONTAL);
        fila.setGravity(Gravity.CENTER);
        fila.setPadding(Tema.dp(c, 4), Tema.dp(c, 4), Tema.dp(c, 4), Tema.dp(c, 4));
        scroll.addView(fila, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        vista.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    public void actualizar(Editor ed) {
        io.github.dantendan.calco.Layer sel = ed.seleccionada();
        int nuevo = ed.vacio() ? 0 : sel == null ? (ed.tieneVideo() ? 8 : 1) : sel.esTexto() ? 3
                : sel.esCollage() ? 4 : Editor.esFranja(sel) ? 5 : sel.esEmoji() ? 6 : sel.esVideo() ? 7 : 2;
        if (nuevo != modo || a.modo() != modoApp) {
            modo = nuevo;
            modoApp = a.modo();
            construir();
            scroll.scrollTo(0, 0);
        }
        if (rejilla != null) {
            int color = a.rejilla() ? Tema.TURQUESA : Tema.TEXTO;
            ((ImageView) rejilla.getChildAt(0)).setImageTintList(ColorStateList.valueOf(color));
        }
    }

    private void construir() {
        fila.removeAllViews();
        rejilla = null;
        Editor ed = a.editor();
        if (modo >= 2 && modo != 8) {
            add(R.drawable.ic_listo, "Listo", () -> ed.seleccionar(-1));
            if (modo == 3) {
                add(R.drawable.ic_editar, "Editar", () -> a.editarTexto(false));
            } else if (modo == 4) {
                add(R.drawable.ic_auto, "Plantillas", () -> a.abrirHoja(new HojaAuto(a)));
                add(R.drawable.ic_dado, "Sorpréndeme", a::sorprender);
                add(R.drawable.ic_ajustes, "Ajustes", () -> a.abrirHoja(new HojaCollage(a)));
            } else if (modo == 5) {
                add(R.drawable.ic_color, "Color", () -> a.abrirHoja(new HojaColorFranja(a)));
            } else if (modo == 6) {
                add(R.drawable.ic_contorno, "Contorno", () -> a.abrirHoja(new HojaContorno(a)));
            } else if (modo == 7) {
                add(R.drawable.ic_video, "Vídeo", () -> a.abrirHoja(new HojaVideo(a)));
            } else {
                add(R.drawable.ic_recortar, "Quitar fondo", () -> a.abrirHoja(new HojaRecorte(a)));
                add(R.drawable.ic_contorno, "Contorno", () -> a.abrirHoja(new HojaContorno(a)));
                add(R.drawable.ic_lineas, "Líneas", () -> a.abrirHoja(new HojaLineas(a)));
            }
            add(R.drawable.ic_opacidad, "Opacidad", () -> a.abrirHoja(new HojaOpacidad(a)));
            if (modo != 5) add(R.drawable.ic_girar, "Girar", ed::girarSeleccionada);
            if (modo == 2 || modo == 7) add(R.drawable.ic_espejar, "Espejar", ed::espejarSeleccionada);
            if (modo != 7) {
                add(R.drawable.ic_duplicar, "Duplicar", () -> {
                    if (!ed.duplicarSeleccionada()) a.aviso("Máximo " + Editor.MAX_CAPAS + " capas", null, null);
                });
            }
            add(R.drawable.ic_centrar, "Centrar", ed::centrarSeleccionada);
            add(R.drawable.ic_borrar, "Borrar", () -> {
                ed.borrarSeleccionada();
                a.aviso("Capa borrada", "DESHACER", a::deshacer);
            });
        } else {
            if (modo == 0) {
                add(R.drawable.ic_anadir_imagen, "Abrir", a::abrirImagen);
                add(R.drawable.ic_video, "Vídeo", a::abrirVideo);
                return;
            }
            boolean calcar = a.modo() == Anfitrion.MODO_CALCAR;
            add(R.drawable.ic_cerrar, "Cerrar", a::cerrarDibujo);
            if (modo == 8) {
                // Lienzo con vídeo: lo suyo primero; el collage automático no aplica.
                add(R.drawable.ic_video, "Vídeo", () -> {
                    ed.seleccionar(ed.documento().layers.indexOf(ed.capaVideo()));
                    a.abrirHoja(new HojaVideo(a));
                });
                add(R.drawable.ic_gif, "GIF", a::mostrarExportar);
            }
            add(R.drawable.ic_modos, "Modo", a::mostrarModos);
            if (calcar) {
                rejilla = add(R.drawable.ic_rejilla, "Rejilla", () -> a.abrirHoja(new HojaRejilla(a)));
                add(R.drawable.ic_mesa_luz, "Mesa de luz", () -> a.abrirHoja(new HojaMesaLuz(a)));
            }
            add(R.drawable.ic_mas, "Añadir", a::mostrarAnadir);
            if (modo != 8) add(R.drawable.ic_chispa, "Auto", a::autoCollage);
            add(R.drawable.ic_texto, "Texto", () -> HojaAnadir.nuevoTexto(a));
            add(R.drawable.ic_meme, "Meme", () -> a.abrirHoja(new HojaMeme(a)));
            add(R.drawable.ic_lienzo, "Lienzo", () -> a.abrirHoja(new HojaLienzo(a)));
            add(R.drawable.ic_fondo, "Fondo", () -> a.abrirHoja(new HojaFondo(a)));
            add(R.drawable.ic_color, "Color", () -> a.abrirHoja(new HojaColor(a)));
            if (!calcar) {
                rejilla = add(R.drawable.ic_rejilla, "Rejilla", () -> a.abrirHoja(new HojaRejilla(a)));
                add(R.drawable.ic_mesa_luz, "Mesa de luz", () -> a.abrirHoja(new HojaMesaLuz(a)));
            }
            add(R.drawable.ic_encajar, "Encajar", () -> a.lienzo().fit());
        }
    }

    private LinearLayout add(int icono, String texto, Runnable r) {
        LinearLayout b = Tema.botonHerramienta(c, icono, texto, r);
        fila.addView(b);
        return b;
    }
}
