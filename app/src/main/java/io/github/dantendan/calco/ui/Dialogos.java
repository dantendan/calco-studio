package io.github.dantendan.calco.ui;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.function.Consumer;

/** Diálogos de Calco Studio sin dependencias externas. */
public final class Dialogos {

    private Dialogos() {
    }

    private static AlertDialog.Builder builder(Context c) {
        return new AlertDialog.Builder(c, android.R.style.Theme_Material_Dialog_Alert);
    }

    /** Pide un texto corto (nombre de paquete). */
    public static void pedirTexto(Context c, String titulo, String inicial, String aceptar, Consumer<String> hecho) {
        EditText e = new EditText(c);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setSingleLine(true);
        e.setText(inicial);
        e.setSelectAllOnFocus(true);
        e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(60)});
        FrameLayout f = new FrameLayout(c);
        int p = Tema.dp(c, 20);
        f.setPadding(p, Tema.dp(c, 8), p, 0);
        f.addView(e);
        AlertDialog d = builder(c).setTitle(titulo).setView(f)
                .setPositiveButton(aceptar, (di, w) -> hecho.accept(e.getText().toString()))
                .setNegativeButton("Cancelar", null).create();
        d.setOnShowListener(x -> {
            e.requestFocus();
            if (d.getWindow() != null) {
                d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
            }
        });
        d.show();
    }

    public static void confirmar(Context c, String titulo, String mensaje, String accion, Runnable si) {
        builder(c).setTitle(titulo).setMessage(mensaje)
                .setPositiveButton(accion, (di, w) -> si.run())
                .setNegativeButton("Cancelar", null).show();
    }

    public static void confirmarSalida(Context c, Runnable salir) {
        confirmarDescarte(c, "¿Salir de Calco Studio?", "Salir", salir);
    }

    /** Cerrar el dibujo y volver al inicio. */
    public static void confirmarCerrarDibujo(Context c, Runnable cerrar) {
        confirmarDescarte(c, "¿Cerrar el dibujo?", "Cerrar dibujo", cerrar);
    }

    /** Pregunta antes de perder lo que no se haya exportado. */
    private static void confirmarDescarte(Context c, String pregunta, String textoAccion, Runnable salir) {
        Dialog dialogo = new Dialog(c, android.R.style.Theme_Material_Dialog_Alert);
        dialogo.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialogo.setCanceledOnTouchOutside(true);
        dialogo.setTitle(pregunta);

        LinearLayout panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        int margen = Tema.dp(c, 24);
        panel.setPadding(margen, margen, margen, Tema.dp(c, 20));
        TextView titulo = Tema.texto(c, pregunta, 24f, Tema.CREMA);
        titulo.setTypeface(Tema.fuenteTitulo(c));
        panel.addView(titulo);
        TextView mensaje = Tema.texto(c, "Lo que no hayas exportado se perderá.", 16f, Tema.SUAVE);
        mensaje.setPadding(0, Tema.dp(c, 10), 0, Tema.dp(c, 20));
        panel.addView(mensaje);

        LinearLayout botones = new LinearLayout(c);
        botones.setGravity(Gravity.CENTER_VERTICAL);
        Button seguir = botonSalida(c, "Seguir editando", Tema.TURQUESA, Tema.SOBRE_COLOR);
        seguir.setOnClickListener(v -> dialogo.dismiss());
        seguir.setFocusableInTouchMode(true);
        botones.addView(seguir, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Button confirmar = botonSalida(c, textoAccion, 0, Tema.NARANJA);
        confirmar.setOnClickListener(v -> {
            dialogo.dismiss();
            salir.run();
        });
        LinearLayout.LayoutParams accion = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        accion.leftMargin = Tema.dp(c, 8);
        botones.addView(confirmar, accion);
        panel.addView(botones);

        ScrollView scroll = new ScrollView(c);
        scroll.setBackground(Tema.redondo(Tema.PANEL, Tema.dp(c, 24)));
        scroll.setClipToOutline(true);
        scroll.addView(panel);
        dialogo.setContentView(scroll);
        dialogo.setOnShowListener(d -> seguir.requestFocus());
        dialogo.show();
        Window ventana = dialogo.getWindow();
        ventana.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        int disponible = c.getResources().getConfiguration().screenWidthDp;
        ventana.setLayout(Tema.dp(c, Math.min(420, disponible - 32)), LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private static Button botonSalida(Context c, String texto, int fondo, int tinta) {
        Button b = new Button(c);
        b.setText(texto);
        b.setAllCaps(false);
        b.setTextColor(tinta);
        b.setTextSize(15f);
        b.setTypeface(Tema.medio());
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(Tema.dp(c, 48));
        b.setPadding(Tema.dp(c, 14), Tema.dp(c, 8), Tema.dp(c, 14), Tema.dp(c, 8));
        b.setBackground(Tema.onda(c, fondo, Tema.dp(c, 24)));
        b.setStateListAnimator(null);
        return b;
    }

    public static void elegir(Context c, String titulo, String[] opciones, Consumer<Integer> hecho) {
        builder(c).setTitle(titulo).setItems(opciones, (di, w) -> hecho.accept(w))
                .setNegativeButton("Cancelar", null).show();
    }

    /** Rejilla con todos los emojis. */
    public static void elegirEmoji(Context c, Consumer<String> hecho) {
        AlertDialog[] dialogo = new AlertDialog[1];
        SelectorEmoji selector = new SelectorEmoji(c, 6, entrada -> {
            hecho.accept(entrada.codigo);
            dialogo[0].dismiss();
        });
        int margen = Tema.dp(c, 12);
        selector.setPadding(margen, margen, margen, margen);
        ScrollView scroll = new ScrollView(c);
        scroll.addView(selector);
        dialogo[0] = builder(c).setTitle("Elige un emoji").setView(scroll).setNegativeButton("Cerrar", null).show();
    }
}
