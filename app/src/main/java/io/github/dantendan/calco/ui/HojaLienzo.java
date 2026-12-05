package io.github.dantendan.calco.ui;

import android.widget.TextView;

import io.github.dantendan.calco.Document;
import io.github.dantendan.calco.R;

/** Lienzo: proporción y franjas arriba/abajo (del color del fondo). */
public final class HojaLienzo extends Hoja {

    private final TextView[] proporciones;
    private final Tema.Deslizador arriba;
    private final Tema.Deslizador abajo;
    private final TextView medida;

    public HojaLienzo(Anfitrion anfitrion) {
        super(anfitrion, "Lienzo", R.drawable.ic_lienzo);
        contenido.addView(Tema.seccion(c, "Proporción"));
        proporciones = Tema.filaFichas(c, contenido, Document.NOMBRES_PROPORCION, i -> {
            Document d = ed().documento();
            ed().setLienzo(i, d.margenSup, d.margenInf);
            ed().confirmar("Proporción " + Document.NOMBRES_PROPORCION[i]);
        });
        for (TextView t : proporciones) t.setTextSize(12.5f);
        contenido.addView(Tema.seccion(c, "Añadir margen (franjas del color del fondo)"));
        arriba = new Tema.Deslizador(c, "Arriba", 0, 60, " %", v -> {
            Document d = ed().documento();
            ed().setLienzo(d.proporcion, margen(v), d.margenInf);
        }, () -> ed().confirmar("Margen de arriba"));
        contenido.addView(arriba.vista);
        abajo = new Tema.Deslizador(c, "Abajo", 0, 60, " %", v -> {
            Document d = ed().documento();
            ed().setLienzo(d.proporcion, d.margenSup, margen(v));
        }, () -> ed().confirmar("Margen de abajo"));
        contenido.addView(abajo.vista);
        medida = ayuda("");
    }

    private int margen(int pct) {
        return Math.round(ed().documento().altoContenido() * pct / 100f);
    }

    private int pct(int px) {
        int ch = ed().documento().altoContenido();
        return ch <= 0 ? 0 : Math.round(px * 100f / ch);
    }

    @Override
    public void sincronizar() {
        Document d = ed().documento();
        for (int i = 0; i < proporciones.length; i++) Tema.marcarFicha(c, proporciones[i], d.proporcion == i);
        arriba.poner(pct(d.margenSup));
        abajo.poner(pct(d.margenInf));
        medida.setText("Lienzo de " + d.width + "×" + d.height + " px. Las capas no se recortan: "
                + "el lienzo crece y todo se queda en su sitio.");
    }
}
