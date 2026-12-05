package io.github.dantendan.calco;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.PointF;
import android.media.ExifInterface;
import android.media.FaceDetector;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lectura de imágenes (orientación EXIF y tamaño máximo) y análisis local de
 * las fotos de un collage: proporción, colores dominantes y caras.
 */
public final class Fotos {

    private static final ExecutorService hilo = Executors.newSingleThreadExecutor();
    private static final Handler ui = new Handler(Looper.getMainLooper());
    /** Fotos que se están recargando a más resolución (solo hilo UI). */
    private static final Set<Collage.Foto> recargando =
            Collections.newSetFromMap(new IdentityHashMap<>());

    private Fotos() {
    }

    /** Lado al que se carga cada foto de un collage de n fotos (la resolución de su hueco). */
    public static int ladoPara(int n) {
        if (n <= 1) return 1800;
        if (n == 2) return 1500;
        if (n <= 4) return 1200;
        if (n <= 6) return 1000;
        return 850;
    }

    /**
     * Decodifica con la orientación corregida y un lado máximo. Si
     * {@code medida} no es null, recibe el ancho y alto originales orientados.
     */
    public static Bitmap decodificar(ContentResolver cr, Uri uri, int maxLado, int[] medida) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = cr.openInputStream(uri)) {
            if (in == null) throw new IOException("sin flujo");
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new IOException("imagen no válida");
        // Límite defensivo: imágenes de más de 60 Mpx no se abren (evita agotar la memoria).
        if ((long) bounds.outWidth * bounds.outHeight > 60_000_000L) {
            throw new IOException("imagen demasiado grande");
        }
        int sample = 1;
        int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
        while (maxDim / sample > maxLado * 4 / 3) sample *= 2;

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bitmap;
        try (InputStream in = cr.openInputStream(uri)) {
            if (in == null) throw new IOException("sin flujo");
            bitmap = BitmapFactory.decodeStream(in, null, opts);
        }
        if (bitmap == null) throw new IOException("no se pudo decodificar");

        int orientation = ExifInterface.ORIENTATION_NORMAL;
        try (InputStream in = cr.openInputStream(uri)) {
            if (in != null) {
                orientation = new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL);
            }
        } catch (Exception ignored) {
        }
        Matrix m = new Matrix();
        boolean girada = false;
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                m.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                m.postRotate(180);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                m.postScale(1, -1);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                m.postRotate(90);
                m.postScale(-1, 1);
                girada = true;
                break;
            case ExifInterface.ORIENTATION_ROTATE_90:
                m.postRotate(90);
                girada = true;
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                m.postRotate(270);
                m.postScale(-1, 1);
                girada = true;
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                m.postRotate(270);
                girada = true;
                break;
            default:
                break;
        }
        if (medida != null) {
            medida[0] = girada ? bounds.outHeight : bounds.outWidth;
            medida[1] = girada ? bounds.outWidth : bounds.outHeight;
        }
        if (!m.isIdentity()) {
            Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), m, true);
            if (rotated != bitmap) bitmap.recycle();
            bitmap = rotated;
        }
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        int dim = Math.max(w, h);
        if (dim > maxLado) {
            float s = (float) maxLado / dim;
            Bitmap scaled = Bitmap.createScaledBitmap(bitmap,
                    Math.max(1, Math.round(w * s)), Math.max(1, Math.round(h * s)), true);
            if (scaled != bitmap) bitmap.recycle();
            bitmap = scaled;
        }
        return bitmap;
    }

    /** Carga y analiza una foto para un collage (hilo de fondo). */
    public static Collage.Foto cargar(ContentResolver cr, Uri uri, int lado) throws IOException {
        int[] medida = new int[2];
        Bitmap b = decodificar(cr, uri, lado, medida);
        b.prepareToDraw();
        return analizar(uri, b, medida[0], medida[1]);
    }

    /** Foto a partir de un bitmap propio (ya copiado: nadie más lo recicla). Hilo de fondo. */
    public static Collage.Foto analizar(Uri uri, Bitmap b, int anchoOrig, int altoOrig) {
        int[] paleta = new int[0];
        float[] pesos = new float[0];
        try {
            Object[] r = paleta(b);
            paleta = (int[]) r[0];
            pesos = (float[]) r[1];
        } catch (Throwable ignored) {
        }
        float[] cara = {Float.NaN, Float.NaN};
        try {
            cara = caras(b);
        } catch (Throwable ignored) {
            // El detector es opcional: sin caras se centra el recorte.
        }
        return new Collage.Foto(uri, anchoOrig, altoOrig, b, paleta, pesos, cara[0], cara[1]);
    }

    /** Colores dominantes: imagen a 32×32 y k-medias con 3 grupos. */
    static Object[] paleta(Bitmap b) {
        Bitmap s = Bitmap.createScaledBitmap(b, 32, 32, true);
        int[] px = new int[32 * 32];
        s.getPixels(px, 0, 32, 0, 0, 32, 32);
        if (s != b) s.recycle();
        int k = 3;
        float[][] c = new float[k][3];
        // Semillas deterministas: el más oscuro, el más claro y el más saturado.
        int osc = 0;
        int cla = 0;
        int sat = 0;
        float mo = 999;
        float mc = -1;
        float ms = -1;
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            int r = (p >> 16) & 255;
            int g = (p >> 8) & 255;
            int bl = p & 255;
            float l = (r * 299 + g * 587 + bl * 114) / 1000f;
            int mx = Math.max(r, Math.max(g, bl));
            int mn = Math.min(r, Math.min(g, bl));
            float st = mx - mn;
            if (l < mo) {
                mo = l;
                osc = i;
            }
            if (l > mc) {
                mc = l;
                cla = i;
            }
            if (st > ms) {
                ms = st;
                sat = i;
            }
        }
        int[] semillas = {osc, cla, sat};
        for (int j = 0; j < k; j++) {
            int p = px[semillas[j]];
            c[j][0] = (p >> 16) & 255;
            c[j][1] = (p >> 8) & 255;
            c[j][2] = p & 255;
        }
        int[] grupo = new int[px.length];
        int[] cuenta = new int[k];
        for (int it = 0; it < 10; it++) {
            float[][] suma = new float[k][3];
            java.util.Arrays.fill(cuenta, 0);
            for (int i = 0; i < px.length; i++) {
                int p = px[i];
                float r = (p >> 16) & 255;
                float g = (p >> 8) & 255;
                float bl = p & 255;
                int mejor = 0;
                float md = Float.MAX_VALUE;
                for (int j = 0; j < k; j++) {
                    float d = (r - c[j][0]) * (r - c[j][0]) + (g - c[j][1]) * (g - c[j][1])
                            + (bl - c[j][2]) * (bl - c[j][2]);
                    if (d < md) {
                        md = d;
                        mejor = j;
                    }
                }
                grupo[i] = mejor;
                cuenta[mejor]++;
                suma[mejor][0] += r;
                suma[mejor][1] += g;
                suma[mejor][2] += bl;
            }
            for (int j = 0; j < k; j++) {
                if (cuenta[j] == 0) continue;
                c[j][0] = suma[j][0] / cuenta[j];
                c[j][1] = suma[j][1] / cuenta[j];
                c[j][2] = suma[j][2] / cuenta[j];
            }
        }
        Integer[] orden = {0, 1, 2};
        java.util.Arrays.sort(orden, (x, y) -> cuenta[y] - cuenta[x]);
        int n = 0;
        for (int j = 0; j < k; j++) if (cuenta[j] > 0) n++;
        int[] colores = new int[n];
        float[] pesos = new float[n];
        int i = 0;
        for (int j : orden) {
            if (cuenta[j] == 0) continue;
            colores[i] = 0xFF000000 | (Math.round(c[j][0]) << 16) | (Math.round(c[j][1]) << 8) | Math.round(c[j][2]);
            pesos[i] = cuenta[j] / (float) px.length;
            i++;
        }
        return new Object[]{colores, pesos};
    }

    /** Centro de las caras (normalizado) con el detector del sistema; NaN si no hay. */
    static float[] caras(Bitmap b) {
        int w = Math.min(320, b.getWidth()) & ~1;
        if (w < 32) return new float[]{Float.NaN, Float.NaN};
        int h = Math.max(2, Math.round(w * (float) b.getHeight() / b.getWidth()));
        Bitmap s = Bitmap.createScaledBitmap(b, w, h, true);
        Bitmap rgb;
        try {
            rgb = s.copy(Bitmap.Config.RGB_565, false);
        } finally {
            if (s != b) s.recycle();
        }
        if (rgb == null) return new float[]{Float.NaN, Float.NaN};
        try {
            FaceDetector.Face[] caras = new FaceDetector.Face[4];
            int n = new FaceDetector(w, h, caras.length).findFaces(rgb, caras);
            float sx = 0;
            float sy = 0;
            float peso = 0;
            PointF m = new PointF();
            for (int i = 0; i < n; i++) {
                FaceDetector.Face f = caras[i];
                if (f == null || f.confidence() < 0.3f) continue;
                f.getMidPoint(m);
                float d = f.eyesDistance();
                // Entre los ojos y la boca.
                sx += m.x * d;
                sy += (m.y + d * 0.5f) * d;
                peso += d;
            }
            if (peso <= 0) return new float[]{Float.NaN, Float.NaN};
            return new float[]{sx / peso / w, sy / peso / h};
        } finally {
            rgb.recycle();
        }
    }

    /**
     * Si algún hueco del collage muestra su foto más grande de lo que se cargó,
     * la vuelve a leer a la resolución que hace falta. {@code listo} se llama en
     * el hilo UI tras sustituirla (para redibujar).
     */
    public static void asegurarResolucion(ContentResolver cr, Collage c, Runnable listo) {
        asegurarResolucion(cr, c, null, listo);
    }

    /** Lado máximo al que se recarga una foto según cuántas lleva el collage (memoria acotada). */
    static float topeLado(int fotos) {
        if (fotos <= 2) return 2400f;
        if (fotos <= 5) return 2000f;
        return 1600f;
    }

    /**
     * Como {@link #asegurarResolucion(ContentResolver, Collage, Runnable)}; si
     * {@code viva} dice que una foto ya no está en ningún collage del lienzo
     * cuando llega la versión grande, se descarta (y {@code listo} no se llama).
     */
    public static void asegurarResolucion(ContentResolver cr, Collage c,
                                          java.util.function.Predicate<Collage.Foto> viva, Runnable listo) {
        if (c == null) return;
        float tope = topeLado(c.fotos.length);
        for (int i = 0; i < c.numHuecos(); i++) {
            Collage.Foto f = c.fotoEn(i);
            if (f == null || f.uri == null || recargando.contains(f)) continue;
            Bitmap b = f.bitmap();
            if (b == null) continue;
            float tiene = Math.max(b.getWidth(), b.getHeight());
            int orig = Math.max(f.anchoOrig, f.altoOrig);
            float necesita = Math.min(tope, c.ladoNecesario(i));
            if (tiene >= necesita * 0.8f || tiene >= orig * 0.95f) continue;
            final int lado = Math.round(Math.min(orig, Math.min(tope, necesita * 1.1f)));
            recargando.add(f);
            hilo.execute(() -> {
                Bitmap nuevo = null;
                try {
                    nuevo = decodificar(cr, f.uri, lado, null);
                    nuevo.prepareToDraw();
                } catch (Throwable ignored) {
                    // Sin memoria o sin acceso: se queda la versión que había.
                }
                final Bitmap r = nuevo;
                ui.post(() -> {
                    recargando.remove(f);
                    if (r == null) return;
                    // Resultado tardío de una foto que ya no se usa: se tira.
                    if (viva != null && !viva.test(f)) {
                        r.recycle();
                        return;
                    }
                    Bitmap actual = f.bitmap();
                    if (actual == null || r.getWidth() > actual.getWidth()) {
                        // La versión pequeña deja de estar referenciada por la foto: la recoge el GC
                        // (no se recicla a mano porque una miniatura o un dibujo en curso aún podría usarla).
                        f.mejorar(r);
                        if (listo != null) listo.run();
                    } else {
                        r.recycle();
                    }
                });
            });
        }
    }

    /** Ejecuta un trabajo en el hilo de fotos y entrega el resultado en el hilo UI. */
    public static <T> void enFondo(java.util.concurrent.Callable<T> trabajo, java.util.function.Consumer<T> hecho,
                                   java.util.function.Consumer<Throwable> error) {
        hilo.execute(() -> {
            T r = null;
            Throwable t = null;
            try {
                r = trabajo.call();
            } catch (Throwable e) {
                t = e;
            }
            final T res = r;
            final Throwable err = t;
            ui.post(() -> {
                if (err != null) {
                    if (error != null) error.accept(err);
                } else if (hecho != null) {
                    hecho.accept(res);
                }
            });
        });
    }
}
