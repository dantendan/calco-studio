package io.github.dantendan.calco.ui;

import android.view.ViewGroup;
import android.widget.LinearLayout;

import io.github.dantendan.calco.Document;
import io.github.dantendan.calco.Editor;
import io.github.dantendan.calco.Layer;
import io.github.dantendan.calco.R;
import io.github.dantendan.calco.Texto;

/** Añadir: imagen, texto, meme o emoji. */
public final class HojaAnadir extends Hoja {

    public HojaAnadir(Anfitrion anfitrion) {
        super(anfitrion, "Añadir", R.drawable.ic_mas);
        LinearLayout f = new LinearLayout(c);
        f.setOrientation(LinearLayout.HORIZONTAL);
        f.addView(Tema.botonHerramienta(c, R.drawable.ic_anadir_imagen, "Imagen", a::abrirImagen), peso(1f, 0));
        f.addView(Tema.botonHerramienta(c, R.drawable.ic_texto, "Texto", () -> nuevoTexto(a)), peso(1f, 0));
        f.addView(Tema.botonHerramienta(c, R.drawable.ic_meme, "Meme", () -> a.abrirHoja(new HojaMeme(a))),
                peso(1f, 0));
        f.addView(Tema.botonHerramienta(c, R.drawable.ic_emoji, "Emoji", () -> a.abrirHoja(new HojaEmoji(a))),
                peso(1f, 0));
        f.addView(Tema.botonHerramienta(c, R.drawable.ic_collage, "Collage", a::abrirCollage), peso(1f, 0));
        contenido.addView(f, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ayuda("Cada cosa que añadas es una capa: se mueve, se escala y se gira con los dedos. "
                + "Un collage cuenta como una sola capa aunque lleve hasta 9 fotos.");
    }

    @Override
    public void sincronizar() {
    }

    /** Crea una capa de texto en el centro del lienzo y abre su hoja. */
    public static void nuevoTexto(Anfitrion a) {
        Editor ed = a.editor();
        if (ed.lleno()) {
            a.aviso("Máximo " + Editor.MAX_CAPAS + " capas. Colapsa o borra alguna.", null, null);
            return;
        }
        Document d = ed.documento();
        float tam = Math.max(24f, Math.min(d.width, d.height) * 0.12f);
        Layer l = ed.anadirTexto(Texto.Estilo.libre("Texto", tam), d.width / 2f,
                d.margenSup + d.altoContenido() / 2f, "Texto");
        if (l != null) a.editarTexto(true);
    }
}
