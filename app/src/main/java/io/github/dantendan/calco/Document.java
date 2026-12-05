package io.github.dantendan.calco;

import java.util.ArrayList;
import java.util.List;

/** Lienzo de trabajo con una pila de capas y un color de fondo. */
public final class Document {

    public int width;
    public int height;
    public int bgColor = 0xFFFFFFFF;

    /** De abajo (índice 0) a arriba. */
    public final List<Layer> layers = new ArrayList<>();

    /** Índice de la capa activa. */
    public int active = -1;

    public Layer activeLayer() {
        if (active < 0 || active >= layers.size()) return null;
        return layers.get(active);
    }

    public boolean hasContent() {
        for (Layer l : layers) {
            if (l.visible && l.display != null) return true;
        }
        return false;
    }
}
