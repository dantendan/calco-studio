package io.github.dantendan.calco.ui;

import io.github.dantendan.calco.Editor;
import io.github.dantendan.calco.Layer;
import io.github.dantendan.calco.R;

/** Color de una franja de meme (un paso de deshacer por color). */
public final class HojaColorFranja extends Hoja {

    private final Tema.Muestras muestras;

    public HojaColorFranja(Anfitrion anfitrion) {
        super(anfitrion, "Color de la franja", R.drawable.ic_color);
        muestras = new Tema.Muestras(c, Tema.PALETA, Tema.NOMBRES_PALETA, col -> {
            if (!ed().setColorFranja(col)) a.aviso("No se pudo cambiar el color", null, null);
        });
        contenido.addView(muestras.vista);
        ayuda("Si el texto deja de leerse, tócalo dos veces y cámbiale el color.");
    }

    @Override
    public boolean disponible() {
        return super.disponible() && Editor.esFranja(ed().seleccionada());
    }

    @Override
    public boolean requiereCapa() {
        return true;
    }

    @Override
    public void sincronizar() {
        Layer l = ed().seleccionada();
        if (l == null || !Editor.esFranja(l) || l.source == null || l.source.isRecycled()) return;
        muestras.marcar(l.source.getPixel(0, 0));
    }
}
