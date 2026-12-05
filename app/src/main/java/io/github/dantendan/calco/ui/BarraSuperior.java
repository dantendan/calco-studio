package io.github.dantendan.calco.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;

import io.github.dantendan.calco.Editor;
import io.github.dantendan.calco.R;

/**
 * Barra superior fija y corta: Abrir · Deshacer · Rehacer · Capas · Bloquear
 * y Exportar (botón principal). Cabe en 360 dp de ancho.
 */
public final class BarraSuperior {

    public final LinearLayout vista;
    private final ImageView deshacer;
    private final ImageView rehacer;
    private final ImageView capas;
    private final ImageView candado;
    private final View exportar;
    private final ProgressBar ocupado;

    public BarraSuperior(Anfitrion a) {
        Context c = a.actividad();
        vista = new LinearLayout(c);
        vista.setOrientation(LinearLayout.HORIZONTAL);
        vista.setGravity(Gravity.CENTER_VERTICAL);
        vista.setBackgroundColor(Tema.BARRA);
        vista.setElevation(Tema.dp(c, 6));

        vista.addView(Tema.botonIcono(c, R.drawable.ic_anadir_imagen, "Abrir o añadir imagen", a::abrirImagen));
        deshacer = Tema.botonIcono(c, R.drawable.ic_deshacer, "Deshacer", a::deshacer);
        rehacer = Tema.botonIcono(c, R.drawable.ic_rehacer, "Rehacer", a::rehacer);
        capas = Tema.botonIcono(c, R.drawable.ic_capas, "Capas", a::mostrarCapas);
        candado = Tema.botonIcono(c, R.drawable.ic_candado, "Bloquear (mesa de luz)", a::bloquear);
        vista.addView(deshacer);
        vista.addView(rehacer);
        vista.addView(capas);
        vista.addView(candado);

        // Indicador de procesado, discreto, en el hueco central.
        LinearLayout hueco = new LinearLayout(c);
        hueco.setGravity(Gravity.CENTER);
        ocupado = new ProgressBar(c);
        ocupado.setIndeterminate(true);
        ocupado.setIndeterminateTintList(ColorStateList.valueOf(Tema.TURQUESA));
        ocupado.setVisibility(View.INVISIBLE);
        hueco.addView(ocupado, new LinearLayout.LayoutParams(Tema.dp(c, 20), Tema.dp(c, 20)));
        vista.addView(hueco, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        float anchoDp = c.getResources().getConfiguration().screenWidthDp;
        LinearLayout exp = Tema.botonPrincipal(c, anchoDp >= 400 ? R.drawable.ic_exportar : 0,
                "Exportar", a::mostrarExportar);
        exp.setPadding(Tema.dp(c, anchoDp >= 400 ? 14 : 16), 0, Tema.dp(c, 16), 0);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Tema.dp(c, 44));
        elp.leftMargin = Tema.dp(c, 2);
        exportar = exp;
        vista.addView(exp, elp);
    }

    public void actualizar(Editor ed) {
        // Con el lienzo vacío y nada que rehacer, los dos se ven igual de apagados.
        Tema.habilitar(deshacer, ed.puedeDeshacer());
        Tema.habilitar(rehacer, ed.puedeRehacer());
        deshacer.setFocusable(ed.puedeDeshacer());
        rehacer.setFocusable(ed.puedeRehacer());
        boolean hay = !ed.vacio();
        Tema.habilitar(capas, hay);
        Tema.habilitar(candado, hay);
        Tema.habilitar(exportar, hay);
    }

    public void ocupado(boolean si) {
        ocupado.setVisibility(si ? View.VISIBLE : View.INVISIBLE);
    }
}
