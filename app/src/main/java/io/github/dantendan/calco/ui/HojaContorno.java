package io.github.dantendan.calco.ui;

import io.github.dantendan.calco.Layer;
import io.github.dantendan.calco.R;

/** Contorno y sombra de la capa (estilo pegatina). */
public final class HojaContorno extends Hoja {

    private final Tema.Deslizador grosor;
    private final Tema.Muestras color;
    private final Tema.Deslizador sombra;
    private final Tema.Deslizador distancia;

    public HojaContorno(Anfitrion anfitrion) {
        super(anfitrion, "Contorno y sombra", R.drawable.ic_contorno);
        grosor = new Tema.Deslizador(c, "Contorno", 0, 24, " px", v -> {
            Layer l = ed().seleccionada();
            if (l != null) ed().setContorno(v, l.contornoColor);
        }, () -> ed().confirmar("Contorno"));
        contenido.addView(grosor.vista);
        color = new Tema.Muestras(c, Tema.PALETA, Tema.NOMBRES_PALETA, col -> {
            Layer l = ed().seleccionada();
            if (l == null) return;
            ed().setContorno(l.contorno > 0 ? l.contorno : 8, col);
            ed().confirmar("Color del contorno");
            sincronizar();
        });
        contenido.addView(color.vista);
        sombra = new Tema.Deslizador(c, "Sombra", 0, 100, " %", v -> {
            Layer l = ed().seleccionada();
            if (l != null) ed().setSombra(v, l.sombraDist);
        }, () -> ed().confirmar("Sombra"));
        contenido.addView(sombra.vista);
        distancia = new Tema.Deslizador(c, "Distancia de la sombra", 0, 60, " px", v -> {
            Layer l = ed().seleccionada();
            if (l != null) ed().setSombra(l.sombra > 0 ? l.sombra : 50, v);
        }, () -> ed().confirmar("Distancia de la sombra"));
        contenido.addView(distancia.vista);
        ayuda("Ideal para stickers: quita el fondo y ponle un borde blanco.");
    }

    @Override
    public boolean requiereCapa() {
        return true;
    }

    @Override
    public void sincronizar() {
        Layer l = ed().seleccionada();
        if (l == null) return;
        grosor.poner(l.contorno);
        color.marcar(l.contornoColor);
        sombra.poner(l.sombra);
        distancia.poner(l.sombraDist);
    }
}
