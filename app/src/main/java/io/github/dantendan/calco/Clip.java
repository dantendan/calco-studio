package io.github.dantendan.calco;

import android.graphics.ColorMatrix;
import android.net.Uri;

/**
 * Un vídeo dentro del documento (una capa): de dónde sale, qué tramo, a qué
 * velocidad, en qué orden y con qué filtro. Los fotogramas no se guardan aquí:
 * se leen del vídeo al previsualizar o al exportar.
 */
public final class Clip {

    public static final int NORMAL = 0;
    public static final int AL_REVES = 1;
    public static final int BUMERAN = 2;
    public static final String[] MODOS = {"Normal", "Al revés", "Bumerán"};

    public static final float[] VELOCIDADES = {0.5f, 1f, 2f};
    public static final String[] NOMBRES_VELOCIDAD = {"Lenta", "Normal", "Rápida"};

    public static final String[] FILTROS = {"Ninguno", "B/N", "Sepia", "Vivo", "Frío", "Cálido"};

    /** Lo que WhatsApp convierte en GIF y lo que admite en un sticker animado. */
    public static final long MAX_GIF_MS = 6000;
    public static final long MAX_STICKER_MS = 10000;

    public final Uri uri;
    public final long duracionVideoMs;
    public long inicioMs;
    public long finMs;
    public int velocidad = 1;
    public int modo = NORMAL;
    public int filtro;

    public Clip(Uri uri, long duracionVideoMs) {
        this.uri = uri;
        this.duracionVideoMs = duracionVideoMs;
        inicioMs = 0;
        finMs = Math.min(duracionVideoMs, MAX_GIF_MS);
    }

    public Clip copia() {
        Clip c = new Clip(uri, duracionVideoMs);
        c.inicioMs = inicioMs;
        c.finMs = finMs;
        c.velocidad = velocidad;
        c.modo = modo;
        c.filtro = filtro;
        return c;
    }

    public long tramoMs() {
        return Math.max(1, finMs - inicioMs);
    }

    /** Duración de la animación resultante (con velocidad y bumerán). */
    public long duracionSalidaMs() {
        long d = (long) (tramoMs() / VELOCIDADES[velocidad]);
        return modo == BUMERAN ? d * 2 : d;
    }

    /**
     * Tramo del vídeo que hay que leer para que la animación no pase de
     * {@code maxSalidaMs}: si no cabe, se recorta el final.
     */
    public long finPara(long maxSalidaMs) {
        float porSalida = VELOCIDADES[velocidad] / (modo == BUMERAN ? 2f : 1f);
        long tramo = Math.min(tramoMs(), (long) (maxSalidaMs * porSalida));
        return Math.min(Math.max(inicioMs + 1, duracionVideoMs), inicioMs + Math.max(100, tramo));
    }

    /**
     * Cuánto se ve cada fotograma de salida (ms), a partir de los instantes
     * reales de los leídos: un vídeo con pocos fotogramas por segundo no sale
     * acelerado. Ya tiene en cuenta la velocidad y no pasa de {@code maxMs}.
     */
    public int[] duraciones(long[] tiempos, long fin, int[] orden, float pasoMs, int minMs, long maxMs) {
        int n = tiempos.length;
        float vel = VELOCIDADES[velocidad];
        float[] d = new float[n];
        for (int k = 0; k < n; k++) {
            long hasta = k + 1 < n ? tiempos[k + 1] : Math.max(fin, tiempos[k] + (long) pasoMs);
            d[k] = Math.max(pasoMs / 2f, Math.min(hasta - tiempos[k], 2000f)) / vel;
        }
        int[] out = new int[orden.length];
        long total = 0;
        for (int i = 0; i < orden.length; i++) {
            out[i] = Math.max(minMs, Math.round(d[orden[i]]));
            total += out[i];
        }
        if (total > maxMs) {
            float k = maxMs / (float) total;
            for (int i = 0; i < out.length; i++) out[i] = Math.max(minMs, (int) Math.floor(out[i] * k));
        }
        return out;
    }

    /** Orden de los fotogramas leídos (0…n−1) según el modo. */
    public int[] orden(int n) {
        if (n <= 0) return new int[0];
        if (modo == AL_REVES) {
            int[] o = new int[n];
            for (int i = 0; i < n; i++) o[i] = n - 1 - i;
            return o;
        }
        if (modo == BUMERAN && n > 2) {
            int[] o = new int[2 * n - 2];
            for (int i = 0; i < n; i++) o[i] = i;
            for (int i = 1; i < n - 1; i++) o[n - 1 + i] = n - 1 - i;
            return o;
        }
        int[] o = new int[n];
        for (int i = 0; i < n; i++) o[i] = i;
        return o;
    }

    /** Matriz de color del filtro, o null si no hay. */
    public ColorMatrix matrizFiltro() {
        ColorMatrix m = new ColorMatrix();
        switch (filtro) {
            case 1:
                m.setSaturation(0f);
                return m;
            case 2:
                m.setSaturation(0f);
                ColorMatrix sepia = new ColorMatrix(new float[]{
                        1.07f, 0, 0, 0, 22,
                        0, 0.95f, 0, 0, 8,
                        0, 0, 0.78f, 0, -10,
                        0, 0, 0, 1, 0});
                m.postConcat(sepia);
                return m;
            case 3:
                m.setSaturation(1.55f);
                ColorMatrix contraste = new ColorMatrix(new float[]{
                        1.12f, 0, 0, 0, -15,
                        0, 1.12f, 0, 0, -15,
                        0, 0, 1.12f, 0, -15,
                        0, 0, 0, 1, 0});
                m.postConcat(contraste);
                return m;
            case 4:
                return new ColorMatrix(new float[]{
                        0.92f, 0, 0, 0, -6,
                        0, 1f, 0, 0, 4,
                        0, 0, 1.08f, 0, 22,
                        0, 0, 0, 1, 0});
            case 5:
                return new ColorMatrix(new float[]{
                        1.08f, 0, 0, 0, 22,
                        0, 1f, 0, 0, 6,
                        0, 0, 0.88f, 0, -14,
                        0, 0, 0, 1, 0});
            default:
                return null;
        }
    }
}
