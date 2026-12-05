package io.github.dantendan.calco.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import io.github.dantendan.calco.Editor;
import io.github.dantendan.calco.R;

/**
 * Panel inferior con título y ✕. No tapa más de ~45 % de la pantalla para que
 * el lienzo se siga viendo (los cambios se ven en vivo).
 */
public abstract class Hoja {

    protected final Anfitrion a;
    protected final Context c;
    public final LinearLayout vista;
    protected final LinearLayout contenido;
    private final Limitado scroll;
    private final TextView titulo;

    protected Hoja(Anfitrion anfitrion, String textoTitulo, int icono) {
        a = anfitrion;
        c = anfitrion.actividad();
        vista = new LinearLayout(c);
        vista.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Tema.PANEL);
        float r = dp(24);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        vista.setBackground(bg);
        vista.setElevation(dp(12));
        vista.setClickable(true); // que los toques no atraviesen al lienzo

        View asa = new View(c);
        asa.setBackground(Tema.redondo(0x55A9B3CC, dp(2)));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(36), dp(4));
        alp.gravity = Gravity.CENTER_HORIZONTAL;
        alp.topMargin = dp(8);
        vista.addView(asa, alp);

        LinearLayout cab = new LinearLayout(c);
        cab.setOrientation(LinearLayout.HORIZONTAL);
        cab.setGravity(Gravity.CENTER_VERTICAL);
        cab.setPadding(dp(18), 0, dp(6), 0);
        if (icono != 0) {
            ImageView iv = Tema.icono(c, icono, Tema.TURQUESA, 22);
            ((LinearLayout.LayoutParams) iv.getLayoutParams()).rightMargin = dp(10);
            cab.addView(iv);
        }
        titulo = Tema.texto(c, textoTitulo, 20f, Tema.CREMA);
        titulo.setTypeface(Tema.fuenteTitulo(c));
        cab.addView(titulo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        cab.addView(Tema.botonIcono(c, R.drawable.ic_cerrar, "Cerrar", a::cerrarHoja));
        vista.addView(cab, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        scroll = new Limitado(c);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        contenido = new LinearLayout(c);
        contenido.setOrientation(LinearLayout.VERTICAL);
        contenido.setPadding(dp(18), 0, dp(18), dp(14));
        scroll.addView(contenido, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        vista.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** Vuelve a leer los valores del documento (tras deshacer, cambiar de capa…). */
    public abstract void sincronizar();

    /** Las hojas de capa se cierran solas si no hay capa seleccionada. */
    public boolean requiereCapa() {
        return false;
    }

    /** Hojas del collage: se cierran si el collage deja de estar seleccionado. */
    public boolean requiereCollage() {
        return false;
    }

    public void alCerrar() {
    }

    public void setTitulo(String t) {
        titulo.setText(t);
    }

    /** Altura máxima total de la hoja y relleno inferior (barra de navegación). */
    public void limitar(int alturaMaxPx, int rellenoInferior) {
        scroll.max = Math.max(dp(120), alturaMaxPx - dp(64) - rellenoInferior);
        vista.setPadding(0, 0, 0, rellenoInferior);
        scroll.requestLayout();
    }

    protected Editor ed() {
        return a.editor();
    }

    protected int dp(float v) {
        return Tema.dp(c, v);
    }

    protected TextView ayuda(String s) {
        TextView t = Tema.texto(c, s, 13f, Tema.SUAVE);
        t.setLineSpacing(dp(2), 1f);
        t.setPadding(0, dp(6), 0, dp(4));
        contenido.addView(t);
        return t;
    }

    protected LinearLayout fila() {
        LinearLayout f = new LinearLayout(c);
        f.setOrientation(LinearLayout.HORIZONTAL);
        f.setGravity(Gravity.CENTER_VERTICAL);
        f.setPadding(0, dp(8), 0, 0);
        contenido.addView(f, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return f;
    }

    protected static LinearLayout.LayoutParams peso(float w, int margenDerPx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w);
        lp.rightMargin = margenDerPx;
        return lp;
    }

    /** ScrollView con altura máxima. */
    static final class Limitado extends ScrollView {
        int max = Integer.MAX_VALUE;

        Limitado(Context c) {
            super(c);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int mode = MeasureSpec.getMode(heightMeasureSpec);
            int size = MeasureSpec.getSize(heightMeasureSpec);
            int lim = mode == MeasureSpec.UNSPECIFIED ? max : Math.min(size, max);
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(lim, MeasureSpec.AT_MOST));
        }
    }
}
