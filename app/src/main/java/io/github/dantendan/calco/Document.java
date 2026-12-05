package io.github.dantendan.calco;

import java.util.ArrayList;
import java.util.List;

/** Lienzo de trabajo con una pila de capas, un color de fondo y el color global. */
public final class Document {

    public static final int WHITE = 0xFFFFFFFF;
    public static final int BLACK = 0xFF000000;
    public static final int GRAY = 0xFF7A7A80;

    public int width;
    public int height;
    public int bgColor = WHITE;

    // Color global (todo el lienzo).
    public int saturation = 100;
    public int contrast = 100;
    public int brightness = 0;
    public boolean invert;

    /** De abajo (índice 0) a arriba. */
    public final List<Layer> layers = new ArrayList<>();

    /** Índice de la capa seleccionada, o -1 si no hay ninguna. */
    public int active = -1;

    public Layer activeLayer() {
        if (active < 0 || active >= layers.size()) return null;
        return layers.get(active);
    }

    public boolean isEmpty() {
        return layers.isEmpty();
    }

    public boolean hasContent() {
        for (Layer l : layers) {
            if (l.visible && l.display != null && !l.display.isRecycled()) return true;
        }
        return false;
    }
}
