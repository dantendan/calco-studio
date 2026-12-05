package io.github.dantendan.calco.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ScrollView;
import android.widget.TextView;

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
        GridLayout g = new GridLayout(c);
        g.setColumnCount(6);
        int p = Tema.dp(c, 12);
        g.setPadding(p, p, p, p);
        AlertDialog[] d = new AlertDialog[1];
        for (String em : Emojis.TODOS) {
            TextView t = Tema.texto(c, em, 26f, Tema.TEXTO);
            t.setGravity(Gravity.CENTER);
            t.setBackground(Tema.onda(c, 0, Tema.dp(c, 12)));
            t.setContentDescription("Emoji " + em);
            t.setOnClickListener(v -> {
                hecho.accept(em);
                if (d[0] != null) d[0].dismiss();
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.height = Tema.dp(c, 52);
            g.addView(t, lp);
        }
        ScrollView sv = new ScrollView(c);
        sv.addView(g);
        d[0] = builder(c).setTitle("Elige un emoji").setView(sv).setNegativeButton("Cerrar", null).show();
    }
}
