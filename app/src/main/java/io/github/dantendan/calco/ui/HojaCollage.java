package io.github.dantendan.calco.ui;

import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import io.github.dantendan.calco.Collage;
import io.github.dantendan.calco.Layer;
import io.github.dantendan.calco.R;

/** Ajustes del collage: borde y separación, esquinas, color del borde/fondo y proporción. */
public final class HojaCollage extends Hoja {

    private final Tema.Deslizador grosor;
    private final Tema.Deslizador radio;
    private final TextView auto;
    private final Tema.Muestras muestras;
    private final TextView[] proporciones;

    public HojaCollage(Anfitrion anfitrion) {
        super(anfitrion, "Collage", R.drawable.ic_collage);
        grosor = new Tema.Deslizador(c, "Borde y separación", 0, 80, null, v -> {
            Layer l = ed().collageSeleccionado();
            if (l != null) ed().setCollageVivo(l, l.collage.conGrosor(v / 1000f));
        }, () -> ed().confirmar("Borde del collage"));
        contenido.addView(grosor.vista);
        radio = new Tema.Deslizador(c, "Esquinas redondeadas", 0, 100, " %", v -> {
            Layer l = ed().collageSeleccionado();
            if (l != null) ed().setCollageVivo(l, l.collage.conRadio(v / 100f));
        }, () -> ed().confirmar("Esquinas del collage"));
        contenido.addView(radio.vista);

        contenido.addView(Tema.seccion(c, "Color del borde y del fondo"));
        LinearLayout f = fila();
        f.setPadding(0, 0, 0, 0);
        auto = Tema.ficha(c, "Auto", () -> {
            Layer l = ed().collageSeleccionado();
            if (l == null) return;
            ed().setCollage(l, l.collage.conColor(l.collage.color, true), "Color automático");
        });
        auto.setContentDescription("Color automático: el dominante de tus fotos");
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        alp.rightMargin = dp(8);
        f.addView(auto, alp);
        List<Integer> cols = new ArrayList<>();
        List<String> noms = new ArrayList<>();
        Layer l0 = ed().collageSeleccionado();
        if (l0 != null) {
            int i = 1;
            for (int col : l0.collage.paleta()) {
                if (cols.size() >= 4) break;
                cols.add(col);
                noms.add("Color de tus fotos " + i++);
            }
        }
        int[] fijos = {0xFFFFFFFF, 0xFF000000, Collage.CREMA, Tema.NOCHE, Tema.TURQUESA, Tema.NARANJA,
                0xFFFF5FA2, 0xFFFFCC00, 0xFF2D7FF9, Collage.TRANSPARENTE};
        String[] nf = {"Blanco", "Negro", "Crema", "Noche", "Turquesa", "Naranja", "Rosa", "Amarillo", "Azul",
                "Transparente"};
        for (int i = 0; i < fijos.length; i++) {
            cols.add(fijos[i]);
            noms.add(nf[i]);
        }
        int[] arr = new int[cols.size()];
        for (int i = 0; i < arr.length; i++) arr[i] = cols.get(i);
        muestras = new Tema.Muestras(c, arr, noms.toArray(new String[0]), col -> {
            Layer l = ed().collageSeleccionado();
            if (l == null) return;
            ed().setCollage(l, l.collage.conColor(col, false), "Color del collage");
        });
        f.addView(muestras.vista, new LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        contenido.addView(Tema.seccion(c, "Proporción"));
        proporciones = Tema.filaFichas(c, contenido, Collage.NOMBRES_PROPORCION, i -> {
            Layer l = ed().collageSeleccionado();
            if (l == null) return;
            ed().setCollage(l, l.collage.conProporcion(i), "Proporción " + Collage.NOMBRES_PROPORCION[i]);
        });
        for (TextView t : proporciones) t.setTextSize(12.5f);

        LinearLayout b = fila();
        b.addView(Tema.botonSecundario(c, R.drawable.ic_auto, "Plantillas", () -> a.abrirHoja(new HojaAuto(a))),
                peso(1f, dp(8)));
        b.addView(Tema.botonSecundario(c, R.drawable.ic_dado, "Sorpréndeme", a::sorprender), peso(1f, 0));
        ayuda("Con «Auto» el color sale de tus fotos. Lo que cambies aquí se mantiene al probar otras plantillas.");
    }

    @Override
    public boolean requiereCapa() {
        return true;
    }

    @Override
    public boolean requiereCollage() {
        return true;
    }

    @Override
    public void sincronizar() {
        Layer l = ed().collageSeleccionado();
        if (l == null) return;
        Collage k = l.collage;
        grosor.poner(Math.round(k.grosor * 1000f));
        radio.poner(Math.round(k.radio * 100f));
        Tema.marcarFicha(c, auto, k.colorAuto);
        muestras.marcar(k.colorAuto ? 0x00000001 : k.color);
        for (int i = 0; i < proporciones.length; i++) Tema.marcarFicha(c, proporciones[i], k.proporcion == i);
        boolean cosido = k.plantilla.cosido();
        for (TextView t : proporciones) Tema.habilitar(t, !cosido);
    }
}
