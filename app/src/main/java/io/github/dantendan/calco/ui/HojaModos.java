package io.github.dantendan.calco.ui;

import android.view.ViewGroup;
import android.widget.LinearLayout;

import io.github.dantendan.calco.R;

/** Pasar de un modo a otro sin perder nada: es el mismo lienzo. */
public final class HojaModos extends Hoja {

    public HojaModos(Anfitrion anfitrion) {
        super(anfitrion, "Modo", R.drawable.ic_modos);
        for (int fila = 0; fila < 2; fila++) {
            LinearLayout f = new LinearLayout(c);
            f.setOrientation(LinearLayout.HORIZONTAL);
            f.setBaselineAligned(false);
            for (int col = 0; col < 2; col++) {
                int i = fila * 2 + col;
                boolean marcada = a.modo() == Inicio.MODO_DE[i];
                LinearLayout t = Inicio.tarjeta(c, Inicio.ICONOS[i], Inicio.MODOS[i][0], Inicio.MODOS[i][1],
                        marcada, () -> a.elegirModo(Inicio.MODO_DE[i]));
                t.setSelected(marcada);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(118), 1f);
                if (col == 0) lp.rightMargin = dp(10);
                f.addView(t, lp);
            }
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            flp.topMargin = dp(fila == 0 ? 2 : 10);
            contenido.addView(f, flp);
        }
        ayuda("Cambiar de modo no borra nada: solo cambia la acción principal y abre sus herramientas.");
        LinearLayout.LayoutParams pie = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pie.gravity = android.view.Gravity.CENTER_HORIZONTAL;
        contenido.addView(HojaLicencias.enlace(a), pie);
    }

    @Override
    public void sincronizar() {
    }
}
