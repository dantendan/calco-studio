package io.github.dantendan.calco.ui;

import android.view.Gravity;
import android.widget.GridLayout;
import android.widget.TextView;

import io.github.dantendan.calco.Document;
import io.github.dantendan.calco.Editor;
import io.github.dantendan.calco.Layer;
import io.github.dantendan.calco.R;
import io.github.dantendan.calco.Texto;

/** Emojis como capas: se dibujan con la fuente del sistema y escalan como el texto. */
public final class HojaEmoji extends Hoja {

    public HojaEmoji(Anfitrion anfitrion) {
        super(anfitrion, "Emoji", R.drawable.ic_emoji);
        GridLayout g = new GridLayout(c);
        int cols = c.getResources().getConfiguration().screenWidthDp >= 480 ? 10 : 8;
        g.setColumnCount(cols);
        for (String e : Emojis.TODOS) {
            TextView t = Tema.texto(c, e, 26f, Tema.TEXTO);
            t.setGravity(Gravity.CENTER);
            t.setBackground(Tema.onda(c, 0, dp(12)));
            t.setContentDescription("Emoji " + e);
            t.setOnClickListener(v -> anadir(e));
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.height = dp(52);
            g.addView(t, lp);
        }
        contenido.addView(g);
    }

    private void anadir(String emoji) {
        Editor ed = ed();
        if (ed.lleno()) {
            a.aviso("Máximo " + Editor.MAX_CAPAS + " capas. Colapsa o borra alguna.", null, null);
            return;
        }
        Document d = ed.documento();
        float tam = Math.max(32f, Math.min(d.width, d.height) * 0.22f);
        Texto.Estilo e = new Texto.Estilo(emoji, Texto.SANS, tam, 0, 0, 0xFFFFFFFF, 0xFF000000, 0f, false,
                Texto.CENTRO, false, false, 0xFFFFFFFF, 0.5f, 0.5f);
        Layer l = ed.anadirTexto(e, d.width / 2f, d.margenSup + d.altoContenido() / 2f, "Emoji " + emoji);
        if (l != null) {
            ed.confirmar("Añadir emoji");
            a.cerrarHoja();
            a.pista("emoji", "Pellizca el emoji para hacerlo más grande o girarlo");
        }
    }

    @Override
    public void sincronizar() {
    }
}
