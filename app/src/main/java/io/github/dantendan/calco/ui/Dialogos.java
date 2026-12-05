package io.github.dantendan.calco.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ScrollView;

import java.util.function.Consumer;

/** Diálogos sencillos con el tema oscuro del sistema (sin dependencias). */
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
