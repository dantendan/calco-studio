package io.github.dantendan.calco.ui;

import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.dantendan.calco.Document;
import io.github.dantendan.calco.R;

/** Color del fondo del lienzo. */
public final class HojaFondo extends Hoja {

    private static final int[] COLORES = {Document.WHITE, Document.BLACK, Document.GRAY};
    private static final String[] NOMBRES = {"Blanco", "Negro", "Gris"};
    private final LinearLayout[] fichas = new LinearLayout[3];
    private final TextView consejo;

    public HojaFondo(Anfitrion anfitrion) {
        super(anfitrion, "Fondo", R.drawable.ic_fondo);
        LinearLayout f = fila();
        for (int i = 0; i < 3; i++) {
            final int color = COLORES[i];
            LinearLayout b = new LinearLayout(c);
            b.setOrientation(LinearLayout.VERTICAL);
            b.setGravity(Gravity.CENTER);
            b.setPadding(0, dp(10), 0, dp(10));
            b.setContentDescription("Fondo " + NOMBRES[i]);
            View muestra = new View(c);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(color);
            g.setStroke(dp(1.5f), 0x66FFFFFF);
            muestra.setBackground(g);
            b.addView(muestra, new LinearLayout.LayoutParams(dp(32), dp(32)));
            TextView t = Tema.texto(c, NOMBRES[i], 13.5f, Tema.TEXTO);
            t.setPadding(0, dp(6), 0, 0);
            b.addView(t);
            b.setOnClickListener(v -> {
                ed().setFondo(color);
                sincronizar();
            });
            fichas[i] = b;
            f.addView(b, peso(1f, i < 2 ? dp(10) : 0));
        }
        consejo = ayuda("Sobre fondo negro, activa «Líneas» en la capa para ver el dibujo en blanco.");
    }

    @Override
    public void sincronizar() {
        int actual = ed().documento().bgColor;
        for (int i = 0; i < 3; i++) Tema.marcarFicha(c, fichas[i], COLORES[i] == actual);
        consejo.setVisibility(actual == Document.BLACK ? View.VISIBLE : View.GONE);
    }
}
