package io.github.dantendan.calco.ui;

import io.github.dantendan.calco.Layer;
import io.github.dantendan.calco.R;

/** Opacidad de la capa seleccionada (un paso de deshacer al soltar). */
public final class HojaOpacidad extends Hoja {

    private final Tema.Deslizador opacidad;

    public HojaOpacidad(Anfitrion anfitrion) {
        super(anfitrion, "Opacidad", R.drawable.ic_opacidad);
        opacidad = new Tema.Deslizador(c, "Opacidad de la capa", 0, 100, " %",
                v -> ed().setOpacidad(Math.round(v * 255f / 100f)), () -> ed().confirmar("Opacidad"));
        contenido.addView(opacidad.vista);
        ayuda("Baja la opacidad para ver las capas de debajo.");
    }

    @Override
    public boolean requiereCapa() {
        return true;
    }

    @Override
    public void sincronizar() {
        Layer l = ed().seleccionada();
        if (l != null) opacidad.poner(Math.round(l.opacity * 100f / 255f));
    }
}
