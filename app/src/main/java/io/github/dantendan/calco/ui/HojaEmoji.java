package io.github.dantendan.calco.ui;

import io.github.dantendan.calco.Editor;
import io.github.dantendan.calco.R;

/** Añade un emoji del catálogo como capa. */
public final class HojaEmoji extends Hoja {

    public HojaEmoji(Anfitrion anfitrion) {
        super(anfitrion, "Emoji", R.drawable.ic_emoji);
        int columnas = c.getResources().getConfiguration().screenWidthDp >= 480 ? 9 : 7;
        contenido.addView(new SelectorEmoji(c, columnas, this::anadir));
    }

    private void anadir(Emojis.Entrada emoji) {
        Editor ed = ed();
        if (ed.lleno()) {
            a.aviso("Máximo " + Editor.MAX_CAPAS + " capas. Colapsa o borra alguna.", null, null);
            return;
        }
        if (ed.anadirEmoji(emoji.dibujo, emoji.nombre)) {
            a.cerrarHoja();
            a.pista("emoji", "Pellizca el emoji para hacerlo más grande o girarlo");
        }
    }

    @Override
    public void sincronizar() {
    }
}
