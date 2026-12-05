package io.github.dantendan.calco.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import io.github.dantendan.calco.Editor;
import io.github.dantendan.calco.R;

/**
 * Panel inferior con título y botón de cierre. No tapa más de ~45 % de la pantalla y el
 * lienzo se encaja en el hueco de encima (los cambios se ven en vivo).
 *
 * El asa y la cabecera se arrastran: hacia abajo cierran la hoja. Las hojas
 * desplegables ({@link #desplegable}) tienen dos alturas: compacta (lo
 * esencial) y desplegada (todas las opciones); hacia arriba se despliegan y
 * hacia abajo se compactan. El último estado se recuerda.
 */
public abstract class Hoja {

    protected final Anfitrion a;
    protected final Context c;
    public final LinearLayout vista;
    protected final LinearLayout contenido;
    private final Limitado scroll;
    private final TextView titulo;
    private final LinearLayout cab;
    private final View zonaAsa;
    private int desplazamiento;

    // Dos alturas (compacta y desplegada); clave == null si la hoja no se pliega.
    private String clave;
    private LinearLayout extras;
    private TextView botonMas;
    private boolean enFila;
    private boolean desplegada;

    // Arrastre del asa.
    private float yInicio;
    private boolean arrastrando;
    private boolean hecho;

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

        // Franja táctil del asa: más alta que la rayita para poder arrastrarla.
        android.widget.FrameLayout franja = new android.widget.FrameLayout(c);
        View asa = new View(c);
        asa.setBackground(Tema.redondo(0x55A9B3CC, dp(2)));
        android.widget.FrameLayout.LayoutParams alp = new android.widget.FrameLayout.LayoutParams(dp(36), dp(4),
                Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        alp.topMargin = dp(8);
        franja.addView(asa, alp);
        zonaAsa = franja;
        vista.addView(franja, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(16)));

        cab = new LinearLayout(c);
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
        View.OnTouchListener arrastre = this::arrastrar;
        zonaAsa.setOnTouchListener(arrastre);
        cab.setOnTouchListener(arrastre);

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

    /** Comprueba que la hoja todavía puede operar sobre el documento. */
    public boolean disponible() {
        return (!requiereCapa() || ed().seleccionada() != null)
                && (!requiereCollage() || ed().collageSeleccionado() != null);
    }

    /** Cancela una vista previa o un modo de la hoja antes de navegar. */
    public boolean cancelarTemporal() {
        return false;
    }

    public final void mostrar() {
        scroll.desplazamientoPendiente = desplazamiento;
        alMostrar();
    }

    public final void ocultar() {
        desplazamiento = scroll.getScrollY();
        cancelarTemporal();
        alOcultar();
    }

    protected void alMostrar() {
    }

    protected void alOcultar() {
    }

    public void alCerrar() {
    }

    public void setTitulo(String t) {
        titulo.setText(t);
    }

    /** Altura máxima total de la hoja y relleno inferior (barra de navegación). */
    public void limitar(int alturaMaxPx, int rellenoInferior) {
        scroll.max = Math.max(dp(120), alturaMaxPx - dp(68) - rellenoInferior);
        vista.setPadding(0, 0, 0, rellenoInferior);
        scroll.requestLayout();
    }

    /** Botón extra en la cabecera, junto al botón de cierre. */
    protected void botonCabecera(View v) {
        cab.addView(v, cab.getChildCount() - 1);
    }

    /**
     * Hace la hoja desplegable: lo que se añadió a {@link #contenido} desde la
     * posición {@code desde} solo se ve desplegada. El botón «Más» va al final
     * de {@code filaBoton} o, si es null, en una fila propia antes de las opciones.
     */
    protected void desplegable(String claveEstado, int desde, LinearLayout filaBoton) {
        clave = claveEstado;
        extras = new LinearLayout(c);
        extras.setOrientation(LinearLayout.VERTICAL);
        while (contenido.getChildCount() > desde) {
            View v = contenido.getChildAt(desde);
            contenido.removeViewAt(desde);
            extras.addView(v);
        }
        enFila = filaBoton != null;
        botonMas = Tema.texto(c, "", 14f, Tema.TURQUESA);
        botonMas.setTypeface(Tema.medio());
        botonMas.setSingleLine(true);
        botonMas.setGravity(Gravity.CENTER_VERTICAL);
        botonMas.setMinHeight(dp(40));
        botonMas.setBackground(Tema.onda(c, 0, dp(10)));
        botonMas.setOnClickListener(v -> desplegar(!desplegada));
        if (enFila) {
            botonMas.setPadding(dp(10), 0, dp(6), 0);
            View hueco = new View(c);
            filaBoton.addView(hueco, new LinearLayout.LayoutParams(0, 1, 1f));
            filaBoton.addView(botonMas, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        } else {
            botonMas.setPadding(0, 0, dp(10), 0);
            contenido.addView(botonMas, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        contenido.addView(extras, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        zonaAsa.setContentDescription("Más o menos opciones");
        ponerDesplegada(c.getSharedPreferences("calco", 0).getBoolean("hoja_" + clave, false));
    }

    public boolean desplegada() {
        return desplegada;
    }

    /** Despliega o compacta la hoja (y lo recuerda). */
    public void desplegar(boolean si) {
        if (clave == null || si == desplegada) return;
        ponerDesplegada(si);
        c.getSharedPreferences("calco", 0).edit().putBoolean("hoja_" + clave, si).apply();
        if (si) scroll.post(this::verOpciones);
    }

    /**
     * Tras desplegar, si las opciones nuevas no caben, se desplaza lo justo para
     * verlas sin perder de vista la fila del botón «Menos».
     */
    private void verOpciones() {
        if (!desplegada) return;
        View filaBoton = enFila ? (View) botonMas.getParent() : botonMas;
        int tope = Math.max(0, extras.getTop() - filaBoton.getHeight());
        int fin = extras.getBottom() + contenido.getPaddingBottom() - scroll.getHeight();
        int destino = Math.min(tope, fin);
        if (destino > scroll.getScrollY()) scroll.smoothScrollTo(0, destino);
    }

    private void ponerDesplegada(boolean si) {
        desplegada = si;
        extras.setVisibility(si ? View.VISIBLE : View.GONE);
        botonMas.setText(enFila ? (si ? "Menos" : "Más") : (si ? "Menos opciones" : "Más opciones"));
        botonMas.setContentDescription(si ? "Menos opciones" : "Más opciones");
        alDesplegar(si);
    }

    /** Para las hojas que cambian algo al desplegarse o compactarse. */
    protected void alDesplegar(boolean si) {
    }

    /**
     * Asa y cabecera: arrastrar hacia arriba despliega; hacia abajo compacta
     * (si estaba desplegada) o cierra. Tocar el asa alterna las dos alturas.
     */
    private boolean arrastrar(View v, MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                yInicio = e.getRawY();
                arrastrando = false;
                hecho = false;
                vista.animate().cancel();
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dy = e.getRawY() - yInicio;
                if (!arrastrando && Math.abs(dy) > dp(6)) arrastrando = true;
                if (arrastrando && !hecho) {
                    if (dy < -dp(24) && clave != null && !desplegada) {
                        hecho = true;
                        vista.setTranslationY(0f);
                        desplegar(true);
                    } else {
                        vista.setTranslationY(Math.max(0f, dy));
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                float dy = e.getRawY() - yInicio;
                if (!arrastrando) {
                    if (v == zonaAsa && clave != null) desplegar(!desplegada);
                    else v.performClick();
                } else if (!hecho && dy > dp(28)) {
                    if (clave != null && desplegada) {
                        desplegar(false);
                    } else {
                        a.cerrarHoja();
                        return true;
                    }
                }
                volver();
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                volver();
                return true;
            default:
                return true;
        }
    }

    private void volver() {
        if (vista.getTranslationY() != 0f) {
            vista.animate().translationY(0f).setDuration(160)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }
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
        int desplazamientoPendiente = -1;

        Limitado(Context c) {
            super(c);
        }

        @Override
        protected void onLayout(boolean cambio, int izq, int arriba, int der, int abajo) {
            super.onLayout(cambio, izq, arriba, der, abajo);
            if (desplazamientoPendiente >= 0) {
                scrollTo(0, desplazamientoPendiente);
                desplazamientoPendiente = -1;
            }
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
