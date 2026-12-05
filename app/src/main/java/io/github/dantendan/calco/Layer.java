package io.github.dantendan.calco;

import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.RectF;

/**
 * Una capa: imagen procesada + su transformación dentro del lienzo.
 *
 * Los bitmaps y las máscaras se comparten por referencia con el historial de
 * deshacer: nunca se modifican en el sitio, siempre se sustituyen.
 */
public final class Layer {

    private static int siguienteId = 1;

    /** Identidad estable (para el historial y las miniaturas). */
    public final int id = siguienteId++;

    public String name;

    /** Imagen original de la capa (fuente para reprocesar). */
    public Bitmap source;

    /** Píxeles y caché de máscara automática; solo lectura una vez creado. */
    public ImageEngine.ImageData data;

    /**
     * Retoques de la varita a media resolución (true = borrado). Null si no
     * hay retoques. Nunca se modifica en el sitio: cada toque crea otro array.
     */
    public boolean[] manual;

    /** Resultado procesado que se dibuja (ARGB con transparencia). */
    public Bitmap display;

    /** Ajustes con los que se calculó {@link #display}. */
    public ImageEngine.Clave displayKey;

    /** Colocación de la capa dentro del documento. */
    public final Matrix matrix = new Matrix();

    public boolean visible = true;
    public int opacity = 255;

    // Ajustes propios de la capa.
    public float tolerance = 26f;
    public int feather = 1;
    public boolean removeBg = true;
    public boolean lineArt = false;
    public int threshold = 120;

    /** Capa aplanada con «Colapsar»: nace sin quitar fondo ni líneas. */
    public boolean flat = false;

    /** Generación de procesado (la usa ImageEngine para tirar resultados viejos). */
    volatile int gen;

    /** Copia que comparte imagen, máscara y resultado (nada se modifica en el sitio). */
    public Layer duplicar(String nombre) {
        Layer c = new Layer();
        c.name = nombre;
        c.source = source;
        c.data = data;
        c.manual = manual;
        c.display = display;
        c.displayKey = displayKey;
        c.matrix.set(matrix);
        c.visible = true;
        c.opacity = opacity;
        c.tolerance = tolerance;
        c.feather = feather;
        c.removeBg = removeBg;
        c.lineArt = lineArt;
        c.threshold = threshold;
        c.flat = flat;
        return c;
    }

    /** Bitmap que se dibuja: el resultado o, si falta o se liberó, la fuente. */
    public Bitmap dibujable() {
        Bitmap d = display;
        if (d != null && !d.isRecycled()) return d;
        Bitmap s = source;
        return s != null && !s.isRecycled() ? s : null;
    }

    public int width() {
        Bitmap b = dibujable();
        return b == null ? 0 : b.getWidth();
    }

    public int height() {
        Bitmap b = dibujable();
        return b == null ? 0 : b.getHeight();
    }

    private Bitmap cajaDe;
    private final RectF caja = new RectF();

    /**
     * Rectángulo con contenido visible (alfa) en coordenadas de la capa. Se
     * calcula una vez por bitmap dibujado; si no hay nada opaco, la imagen entera.
     */
    public RectF contenido() {
        Bitmap b = dibujable();
        if (b == null) {
            caja.setEmpty();
            cajaDe = null;
            return caja;
        }
        if (b == cajaDe) return caja;
        cajaDe = b;
        int w = b.getWidth();
        int h = b.getHeight();
        caja.set(0, 0, w, h);
        if (!b.hasAlpha()) return caja;
        int[] fila = new int[w];
        int top = -1;
        int bottom = -1;
        for (int y = 0; y < h; y++) {
            if (filaOpaca(b, fila, y, w)) {
                top = y;
                break;
            }
        }
        if (top < 0) return caja;
        for (int y = h - 1; y >= top; y--) {
            if (filaOpaca(b, fila, y, w)) {
                bottom = y;
                break;
            }
        }
        int left = w;
        int right = -1;
        for (int y = top; y <= bottom; y++) {
            b.getPixels(fila, 0, w, 0, y, w, 1);
            for (int x = 0; x < left; x++) {
                if ((fila[x] >>> 24) > 24) {
                    left = x;
                    break;
                }
            }
            for (int x = w - 1; x > right; x--) {
                if ((fila[x] >>> 24) > 24) {
                    right = x;
                    break;
                }
            }
            if (left == 0 && right == w - 1) break;
        }
        if (right >= left) caja.set(left, top, right + 1, bottom + 1);
        return caja;
    }

    private static boolean filaOpaca(Bitmap b, int[] fila, int y, int w) {
        b.getPixels(fila, 0, w, 0, y, w, 1);
        for (int x = 0; x < w; x++) {
            if ((fila[x] >>> 24) > 24) return true;
        }
        return false;
    }
}
