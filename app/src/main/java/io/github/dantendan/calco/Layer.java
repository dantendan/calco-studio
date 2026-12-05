package io.github.dantendan.calco;

import android.graphics.Bitmap;
import android.graphics.Matrix;

/** Una capa: imagen procesada + su transformación dentro del lienzo. */
public final class Layer {

    public String name;

    /** Imagen original de la capa (fuente para reprocesar). */
    public Bitmap source;

    /** Estado de procesado (máscaras, deshacer) compartido con ImageEngine. */
    public ImageEngine.ImageData data;

    /** Resultado procesado que se dibuja (ARGB con transparencia). */
    public Bitmap display;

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

    /** Capa aplanada con «Colapsar»: ya no tiene sentido reprocesarla. */
    public boolean flat = false;
}
