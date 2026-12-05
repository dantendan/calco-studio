package io.github.dantendan.calco;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;

import java.util.ArrayList;
import java.util.List;

/**
 * Animaciones de sticker: a partir del sticker ya compuesto (512×512, con
 * margen para moverse) se dibujan los fotogramas de un bucle corto.
 */
public final class Animacion {

    public static final int NINGUNA = 0;
    public static final int LATIDO = 1;
    public static final int SALTO = 2;
    public static final int BALANCEO = 3;
    public static final int TEMBLOR = 4;
    public static final int BRILLO = 5;

    public static final String[] NOMBRES = {"Sin animación", "Latido", "Salto", "Balanceo", "Temblor", "Brillo"};

    /** Tamaño del dibujo dentro del sticker animado: deja sitio para crecer, saltar o girar. */
    public static final float AREA = 400f;

    private Animacion() {
    }

    /** Duración de cada fotograma (ms) de la animación. */
    public static int[] duraciones(int tipo) {
        int n = fotogramas(tipo);
        int[] d = new int[n];
        int ms = tipo == TEMBLOR ? 50 : tipo == SALTO ? 60 : 70;
        for (int i = 0; i < n; i++) d[i] = ms;
        if (tipo == BRILLO) d[n - 1] = 700; // pausa entre destellos
        return d;
    }

    public static int fotogramas(int tipo) {
        switch (tipo) {
            case TEMBLOR:
                return 8;
            case SALTO:
                return 14;
            case BALANCEO:
            case BRILLO:
                return 14;
            default:
                return 12;
        }
    }

    /** Fotogramas del bucle. El llamador recicla los bitmaps devueltos; {@code base} no se toca. */
    public static List<Bitmap> dibujar(Bitmap base, int tipo) {
        int n = fotogramas(tipo);
        List<Bitmap> out = new ArrayList<>(n);
        try {
            for (int i = 0; i < n; i++) out.add(fotograma(base, tipo, i / (float) n));
        } catch (OutOfMemoryError e) {
            for (Bitmap b : out) b.recycle();
            throw e;
        }
        return out;
    }

    /** Un fotograma en el instante t ∈ [0, 1). */
    public static Bitmap fotograma(Bitmap base, int tipo, float t) {
        int w = base.getWidth();
        int h = base.getHeight();
        Bitmap f = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(f);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        Matrix m = new Matrix();
        float cx = w / 2f;
        float cy = h / 2f;
        double dos = 2 * Math.PI * t;
        switch (tipo) {
            case LATIDO: {
                // Dos latidos seguidos y una pausa.
                float s = 1f + 0.09f * (pulso(t, 0.12f) + 0.7f * pulso(t, 0.36f));
                m.setScale(s, s, cx, cy);
                break;
            }
            case SALTO: {
                float alto = (float) Math.sin(Math.PI * t);
                float suelo = 1f - alto;
                // Se aplasta al tocar el suelo y se estira en el aire.
                float sx = 1f + 0.07f * suelo * suelo - 0.03f * alto;
                float sy = 1f - 0.07f * suelo * suelo + 0.04f * alto;
                m.setScale(sx, sy, cx, h * 0.9f);
                m.postTranslate(0f, -h * 0.11f * alto + h * 0.04f);
                break;
            }
            case BALANCEO:
                m.setRotate((float) (9 * Math.sin(dos)), cx, h * 0.88f);
                break;
            case TEMBLOR: {
                float[][] pasos = {{-6, 2, -2}, {5, -3, 2}, {-4, -4, -1}, {6, 3, 2},
                        {-5, 4, -2}, {4, -2, 1}, {-3, 3, -1}, {5, -4, 2}};
                float[] s = pasos[Math.min(pasos.length - 1, (int) (t * pasos.length))];
                m.setRotate(s[2], cx, cy);
                m.postTranslate(s[0] * w / 512f, s[1] * h / 512f);
                break;
            }
            default:
                break;
        }
        cv.drawBitmap(base, m, p);
        if (tipo == BRILLO) brillo(cv, w, h, t);
        return f;
    }

    /** Pulso suave centrado en c (0 lejos de él, 1 en c). */
    private static float pulso(float t, float c) {
        float d = Math.abs(t - c) / 0.11f;
        return d >= 1f ? 0f : (float) (0.5 + 0.5 * Math.cos(Math.PI * d));
    }

    /** Destello diagonal que solo se pinta sobre el dibujo (SRC_ATOP). */
    private static void brillo(Canvas cv, int w, int h, float t) {
        // La franja (x + y = pos) cruza el dibujo en los primeros fotogramas y sale
        // antes del último, que es la pausa larga entre destellos.
        float pos = -0.05f + 1.15f * t;
        float x = pos * (w + h);
        float banda = 0.16f * (w + h);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(x - banda, 0, x, banda, new int[]{0x00FFFFFF, 0x99FFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
        cv.drawRect(0, 0, w, h, p);
    }
}
