package io.github.dantendan.calco.ui;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import io.github.dantendan.calco.MesaLuz;
import io.github.dantendan.calco.R;

/** Rejilla para calcar: cuadrada o por filas y columnas, color, grosor y diagonales. */
public final class HojaRejilla extends Hoja {

    private static final String[] TIPOS = {"Cuadrada", "Filas y columnas"};
    private static final String[] COLORES = {"Clara", "Oscura", "Turquesa"};

    private final Switch mostrar;
    private final TextView[] tipos;
    private final Tema.Deslizador divisiones;
    private final LinearLayout filasCols;
    private final Tema.Deslizador filas;
    private final Tema.Deslizador columnas;
    private final TextView[] colores;
    private final Tema.Deslizador grosor;
    private final Switch diagonales;
    private boolean sincronizando;

    public HojaRejilla(Anfitrion anfitrion) {
        super(anfitrion, "Rejilla", R.drawable.ic_rejilla);
        MesaLuz m = a.mesa();
        mostrar = Tema.interruptor(c, "Mostrar rejilla");
        mostrar.setOnCheckedChangeListener((b, si) -> {
            if (sincronizando) return;
            m.rejilla = si;
            cambio();
        });
        contenido.addView(mostrar);
        tipos = Tema.filaFichas(c, contenido, TIPOS, i -> {
            m.cuadrada = i == 0;
            m.rejilla = true;
            cambio();
        });
        divisiones = new Tema.Deslizador(c, "Cuadros en el lado corto", 2, 16, null, v -> {
            m.divisiones = v;
            m.rejilla = true;
            cambio();
        }, null);
        contenido.addView(divisiones.vista);
        filasCols = new LinearLayout(c);
        filasCols.setOrientation(LinearLayout.VERTICAL);
        filas = new Tema.Deslizador(c, "Filas", 2, 16, null, v -> {
            m.filas = v;
            m.rejilla = true;
            cambio();
        }, null);
        columnas = new Tema.Deslizador(c, "Columnas", 2, 16, null, v -> {
            m.columnas = v;
            m.rejilla = true;
            cambio();
        }, null);
        filasCols.addView(filas.vista);
        filasCols.addView(columnas.vista);
        contenido.addView(filasCols);
        contenido.addView(Tema.seccion(c, "Color"));
        colores = Tema.filaFichas(c, contenido, COLORES, i -> {
            m.color = i;
            m.rejilla = true;
            cambio();
        });
        grosor = new Tema.Deslizador(c, "Grosor de las líneas", 1, 6, " dp", v -> {
            m.grosor = v;
            m.rejilla = true;
            cambio();
        }, null);
        contenido.addView(grosor.vista);
        diagonales = Tema.interruptor(c, "Diagonales en cada cuadro");
        diagonales.setOnCheckedChangeListener((b, si) -> {
            if (sincronizando) return;
            m.diagonales = si;
            m.rejilla = true;
            cambio();
        });
        contenido.addView(diagonales);
        ayuda("La rejilla ayuda a copiar a mano o con otra escala. Se ve también con la pantalla bloqueada "
                + "y no sale al exportar.");
    }

    private void cambio() {
        a.mesa().guardar();
        a.aplicarMesa();
        sincronizar();
    }

    @Override
    public void sincronizar() {
        MesaLuz m = a.mesa();
        sincronizando = true;
        mostrar.setChecked(m.rejilla);
        diagonales.setChecked(m.diagonales);
        sincronizando = false;
        Tema.marcarFicha(c, tipos[0], m.cuadrada);
        Tema.marcarFicha(c, tipos[1], !m.cuadrada);
        divisiones.vista.setVisibility(m.cuadrada ? View.VISIBLE : View.GONE);
        filasCols.setVisibility(m.cuadrada ? View.GONE : View.VISIBLE);
        divisiones.poner(m.divisiones);
        filas.poner(m.filas);
        columnas.poner(m.columnas);
        for (int i = 0; i < colores.length; i++) Tema.marcarFicha(c, colores[i], m.color == i);
        grosor.poner(Math.round(m.grosor));
    }
}
