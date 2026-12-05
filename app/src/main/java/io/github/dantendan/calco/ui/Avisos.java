package io.github.dantendan.calco.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Avisos breves en la parte de abajo (con acción opcional, p. ej. DESHACER) y
 * pistas que solo salen la primera vez y desaparecen solas.
 */
public final class Avisos {

    private final Context c;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final LinearLayout aviso;
    private final TextView avisoTexto;
    private final TextView avisoAccion;
    private final TextView pista;
    private final SharedPreferences prefs;
    private Runnable accion;
    private final Runnable ocultarAviso;
    private final Runnable ocultarPista;

    public Avisos(Context context, FrameLayout raiz) {
        c = context;
        prefs = c.getSharedPreferences("pistas", 0);

        aviso = new LinearLayout(c);
        aviso.setOrientation(LinearLayout.HORIZONTAL);
        aviso.setGravity(Gravity.CENTER_VERTICAL);
        aviso.setBackground(Tema.redondo(0xFF0E1322, Tema.dp(c, 16), 0x552EC4B6, Tema.dp(c, 1)));
        aviso.setElevation(Tema.dp(c, 10));
        aviso.setPadding(Tema.dp(c, 18), 0, Tema.dp(c, 6), 0);
        aviso.setMinimumHeight(Tema.dp(c, 52));
        avisoTexto = Tema.texto(c, "", 14.5f, Tema.TEXTO);
        avisoTexto.setPadding(0, Tema.dp(c, 12), Tema.dp(c, 8), Tema.dp(c, 12));
        aviso.addView(avisoTexto, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        avisoAccion = Tema.texto(c, "", 14.5f, Tema.TURQUESA);
        avisoAccion.setTypeface(Tema.medio());
        avisoAccion.setLetterSpacing(0.06f);
        avisoAccion.setGravity(Gravity.CENTER);
        avisoAccion.setMinWidth(Tema.dp(c, 48));
        avisoAccion.setPadding(Tema.dp(c, 12), 0, Tema.dp(c, 12), 0);
        avisoAccion.setBackground(Tema.onda(c, 0, Tema.dp(c, 12)));
        avisoAccion.setOnClickListener(v -> {
            Runnable r = accion;
            ocultar();
            if (r != null) r.run();
        });
        aviso.addView(avisoAccion, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Tema.dp(c, 48)));
        aviso.setVisibility(View.GONE);
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        alp.leftMargin = alp.rightMargin = Tema.dp(c, 12);
        raiz.addView(aviso, alp);

        pista = Tema.texto(c, "", 14f, Tema.SOBRE_COLOR);
        pista.setBackground(Tema.redondo(Tema.CREMA, Tema.dp(c, 16)));
        pista.setElevation(Tema.dp(c, 10));
        pista.setGravity(Gravity.CENTER);
        pista.setLineSpacing(Tema.dp(c, 2), 1f);
        pista.setPadding(Tema.dp(c, 18), Tema.dp(c, 12), Tema.dp(c, 18), Tema.dp(c, 12));
        pista.setVisibility(View.GONE);
        pista.setOnClickListener(v -> pista.setVisibility(View.GONE));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        plp.leftMargin = plp.rightMargin = Tema.dp(c, 20);
        raiz.addView(pista, plp);

        ocultarAviso = this::ocultar;
        ocultarPista = () -> pista.animate().alpha(0f).setDuration(250)
                .withEndAction(() -> pista.setVisibility(View.GONE)).start();
    }

    /** Separación desde abajo (barra inferior) y desde arriba (barra superior). */
    public void margenes(int abajo, int arriba) {
        FrameLayout.LayoutParams alp = (FrameLayout.LayoutParams) aviso.getLayoutParams();
        FrameLayout.LayoutParams plp = (FrameLayout.LayoutParams) pista.getLayoutParams();
        if (alp.bottomMargin == abajo + Tema.dp(c, 12) && plp.topMargin == arriba + Tema.dp(c, 12)) return;
        alp.bottomMargin = abajo + Tema.dp(c, 12);
        plp.topMargin = arriba + Tema.dp(c, 12);
        aviso.setLayoutParams(alp);
        pista.setLayoutParams(plp);
    }

    public void aviso(String texto, String textoAccion, Runnable alPulsar) {
        h.removeCallbacks(ocultarAviso);
        accion = alPulsar;
        avisoTexto.setText(texto);
        boolean conAccion = textoAccion != null && alPulsar != null;
        avisoAccion.setText(conAccion ? textoAccion : "");
        avisoAccion.setVisibility(conAccion ? View.VISIBLE : View.GONE);
        aviso.setPadding(Tema.dp(c, 18), 0, Tema.dp(c, conAccion ? 6 : 18), 0);
        aviso.animate().cancel();
        aviso.setAlpha(0f);
        aviso.setTranslationY(Tema.dp(c, 12));
        aviso.setVisibility(View.VISIBLE);
        aviso.animate().alpha(1f).translationY(0).setDuration(160).start();
        h.postDelayed(ocultarAviso, conAccion ? 5000 : 2600);
    }

    public void ocultar() {
        h.removeCallbacks(ocultarAviso);
        accion = null;
        if (aviso.getVisibility() != View.VISIBLE) return;
        aviso.animate().cancel();
        aviso.animate().alpha(0f).setDuration(160).withEndAction(() -> aviso.setVisibility(View.GONE)).start();
    }

    /** Enseña la pista solo la primera vez que se pide con esa clave. */
    public void pista(String clave, String texto) {
        if (prefs.getBoolean(clave, false)) return;
        prefs.edit().putBoolean(clave, true).apply();
        h.removeCallbacks(ocultarPista);
        pista.animate().cancel();
        pista.setText(texto);
        pista.setAlpha(0f);
        pista.setVisibility(View.VISIBLE);
        pista.animate().alpha(1f).setDuration(220).start();
        h.postDelayed(ocultarPista, 5200);
    }

    public void ocultarTodo() {
        ocultar();
        h.removeCallbacks(ocultarPista);
        pista.setVisibility(View.GONE);
    }
}
