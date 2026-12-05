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

    /** Medida de la primera imagen: la proporción «Original». */
    public int baseW;
    public int baseH;
    /** Índice en {@link #PROPORCIONES} (0 = original). */
    public int proporcion;
    /** Franjas añadidas arriba y abajo (px), del color del fondo. */
    public int margenSup;
    public int margenInf;

    public static final String[] NOMBRES_PROPORCION = {"Original", "1:1", "4:5", "9:16", "16:9"};
    /** Ancho / alto de cada proporción (0 = la original). */
    public static final float[] PROPORCIONES = {0f, 1f, 4f / 5f, 9f / 16f, 16f / 9f};

    /** Ancho de la zona de contenido (sin franjas). */
    public int anchoContenido() {
        return width;
    }

    public int altoContenido() {
        return height - margenSup - margenInf;
    }

    /** Calcula la zona de contenido para una proporción, ampliando (nunca recortando) la original. */
    public int[] contenidoPara(int prop) {
        if (baseW <= 0 || baseH <= 0) return new int[]{width, height - margenSup - margenInf};
        float r = PROPORCIONES[Math.max(0, Math.min(PROPORCIONES.length - 1, prop))];
        if (r <= 0f) return new int[]{baseW, baseH};
        float actual = (float) baseW / baseH;
        if (actual < r) return new int[]{Math.round(baseH * r), baseH};
        return new int[]{baseW, Math.round(baseW / r)};
    }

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
            if (l.visible && (l.collage != null || l.esEmoji() || (l.display != null && !l.display.isRecycled()))) return true;
        }
        return false;
    }
}
