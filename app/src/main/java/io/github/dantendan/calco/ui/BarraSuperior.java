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
    private final LinearLayout exportar;
    private final Anfitrion a;
    private int modo = -1;
    private final ProgressBar ocupado;

    public BarraSuperior(Anfitrion a) {
        this.a = a;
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
        candado = Tema.botonIcono(c, R.drawable.ic_candado, "Bloquear (mesa de luz)", this::secundaria);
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
        LinearLayout exp = Tema.botonPrincipal(c, R.drawable.ic_exportar, "Exportar", this::principal);
        if (anchoDp < 400) exp.getChildAt(0).setVisibility(View.GONE);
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

    /** Acción principal según el modo: Calcar bloquea; Sticker abre la exportación como sticker. */
    private void principal() {
        int m = a.modo();
        if (m == Anfitrion.MODO_CALCAR) a.bloquear();
        else if (m == Anfitrion.MODO_STICKER) a.mostrarExportar(io.github.dantendan.calco.Exportador.STICKER);
        else a.mostrarExportar();
    }

    /** El hueco del candado: en Calcar pasa a ser Exportar. */
    private void secundaria() {
        if (a.modo() == Anfitrion.MODO_CALCAR) a.mostrarExportar();
        else a.bloquear();
    }

    /** Cambia el texto e icono del botón principal según el modo. */
    public void ponerModo(int m) {
        if (m == modo) return;
        modo = m;
        int icono;
        String texto;
        if (m == Anfitrion.MODO_CALCAR) {
            icono = R.drawable.ic_candado;
            texto = "Calcar";
        } else if (m == Anfitrion.MODO_STICKER) {
            icono = R.drawable.ic_sticker;
            texto = "Sticker";
        } else {
            icono = R.drawable.ic_exportar;
            texto = "Exportar";
        }
        ((ImageView) exportar.getChildAt(0)).setImageResource(icono);
        ((android.widget.TextView) exportar.getChildAt(1)).setText(texto);
        exportar.setContentDescription(m == Anfitrion.MODO_CALCAR ? "Calcar: bloquear la mesa de luz"
                : m == Anfitrion.MODO_STICKER ? "Crear sticker para WhatsApp" : "Exportar");
        boolean calcar = m == Anfitrion.MODO_CALCAR;
        candado.setImageResource(calcar ? R.drawable.ic_exportar : R.drawable.ic_candado);
        candado.setContentDescription(calcar ? "Exportar" : "Bloquear (mesa de luz)");
        candado.setTooltipText(candado.getContentDescription());
    }

    public void ocupado(boolean si) {
        ocupado.setVisibility(si ? View.VISIBLE : View.INVISIBLE);
    }
}
