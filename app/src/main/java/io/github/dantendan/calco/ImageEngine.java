package io.github.dantendan.calco;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

/**
 * Procesado de imagen de Calco.
 *
 * Todo el trabajo pesado (detección de fondo, líneas, composición, varita) se
 * hace en un único hilo de fondo. Cada petición lleva la generación de su capa
 * para que los resultados viejos se tiren en lugar de pisar al usuario.
 *
 * Nada de lo que comparte con el historial se modifica en el sitio: la varita
 * devuelve una máscara nueva y el resultado es siempre un bitmap nuevo (o la
 * propia fuente si no hay nada que procesar).
 */
public final class ImageEngine {

    public interface Listener {
        void onProcessed(Layer layer, Clave clave, Bitmap bitmap);
        void onBusyChanged(boolean busy);

        /** Un procesado falló por falta de memoria. */
        default void onSinMemoria() {
        }

        /** Ya no hay procesados pendientes sobre esta fuente. */
        default void onFuenteLibre(Bitmap fuente) {
        }
    }

    public interface Hecho<T> {
        void listo(T resultado);
    }

    /** Todo lo que determina el resultado de una capa. */
    public static final class Clave {
        final ImageData data;
        final boolean[] manual;
        final boolean removeBg;
        final boolean lineArt;
        final float tolerance;
        final int feather;
        final int threshold;

        Clave(ImageData data, boolean[] manual, boolean removeBg, boolean lineArt,
              float tolerance, int feather, int threshold) {
            this.data = data;
            this.manual = manual;
            this.removeBg = removeBg;
            this.lineArt = lineArt;
            this.tolerance = tolerance;
            this.feather = feather;
            this.threshold = threshold;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Clave)) return false;
            Clave k = (Clave) o;
            return data == k.data && manual == k.manual && removeBg == k.removeBg
                    && lineArt == k.lineArt && feather == k.feather
                    && Float.compare(tolerance, k.tolerance) == 0
                    && (!lineArt || threshold == k.threshold);
        }

        @Override
        public int hashCode() {
            int h = System.identityHashCode(data);
            h = 31 * h + System.identityHashCode(manual);
            h = 31 * h + (removeBg ? 1 : 0) + (lineArt ? 2 : 0);
            h = 31 * h + Float.floatToIntBits(tolerance);
            h = 31 * h + feather;
            return h;
        }
    }

    public static Clave clave(Layer l) {
        return new Clave(l.data, l.manual, l.removeBg, l.lineArt, l.tolerance, l.feather, l.threshold);
    }

    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private int pending;
    private volatile Listener listener;

    /**
     * Fuentes con un procesado encargado y aún sin publicar (solo hilo UI).
     * Se apuntan antes de encolar y se quitan al publicar el resultado, así
     * que nunca se reciclan mientras el hilo de fondo pueda leerlas.
     */
    private final IdentityHashMap<Bitmap, Integer> pendientes = new IdentityHashMap<>();

    private static final int[] DX = {1, -1, 0, 0};
    private static final int[] DY = {0, 0, 1, -1};

    public void setListener(Listener l) {
        listener = l;
    }

    /** Crea el estado de procesado de una capa (píxeles reducidos y caché de máscara). */
    public static ImageData createData(Bitmap bitmap) {
        return new ImageData(bitmap);
    }

    /** True si el bitmap es la fuente de un procesado pendiente (no se puede reciclar). Hilo UI. */
    public boolean enUso(Bitmap b) {
        return b != null && pendientes.containsKey(b);
    }

    private void apuntar(Bitmap b) {
        Integer n = pendientes.get(b);
        pendientes.put(b, n == null ? 1 : n + 1);
    }

    private void desapuntar(Bitmap b) {
        Integer n = pendientes.get(b);
        if (n == null) return;
        if (n <= 1) pendientes.remove(b);
        else pendientes.put(b, n - 1);
    }

    private boolean cerrado() {
        return exec.isShutdown();
    }

    public boolean ocupado() {
        return pending > 0;
    }

    /** Descarta cualquier resultado pendiente de la capa. */
    public void cancelar(Layer layer) {
        if (layer != null) layer.gen++;
    }

    /** Recompone el bitmap visible de la capa con sus ajustes actuales. */
    public void procesar(Layer layer) {
        if (layer == null || layer.data == null || cerrado()) return;
        final int gen = ++layer.gen;
        final Clave k = clave(layer);
        final BooleanSupplier stale = () -> layer.gen != gen;
        final Bitmap fuente = k.data.source;
        apuntar(fuente);
        empezar();
        try {
            exec.execute(() -> {
                Bitmap out = null;
                boolean sinMemoria = false;
                try {
                    if (!stale.getAsBoolean() && !fuente.isRecycled()) out = compose(k, stale);
                } catch (OutOfMemoryError e) {
                    sinMemoria = true;
                    out = null;
                } catch (RuntimeException e) {
                    out = null;
                }
                publicar(k, stale, layer, out, sinMemoria, fuente);
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            desapuntar(fuente);
            terminar();
        }
    }

    private void publicar(Clave k, BooleanSupplier stale, Layer layer, Bitmap out,
                          boolean sinMemoria, Bitmap fuente) {
        final Bitmap result = out;
        main.post(() -> {
            desapuntar(fuente);
            terminar();
            Listener l = listener;
            if (sinMemoria && l != null) l.onSinMemoria();
            if (result != null) {
                if (!stale.getAsBoolean() && l != null) {
                    l.onProcessed(layer, k, result);
                } else if (result != fuente) {
                    result.recycle(); // recién creado: nadie más lo conoce
                }
            }
            // Si la fuente quedó huérfana mientras se procesaba, ya se puede liberar.
            if (l != null && !enUso(fuente)) l.onFuenteLibre(fuente);
        });
    }

    /**
     * Varita: calcula en segundo plano una máscara de retoques nueva con la
     * zona de color parecido al punto tocado. Devuelve null si no cambia nada.
     */
    public void varita(Layer layer, float imageX, float imageY, Hecho<boolean[]> hecho) {
        if (layer == null || layer.data == null || cerrado()) return;
        final ImageData img = layer.data;
        final boolean[] base = layer.manual;
        final float tol = layer.tolerance;
        final int mx = Math.max(0, Math.min(img.mw - 1, Math.round(imageX / 2f)));
        final int my = Math.max(0, Math.min(img.mh - 1, Math.round(imageY / 2f)));
        empezar();
        try {
            exec.execute(() -> {
                boolean[] next = null;
                boolean memoria = false;
                try {
                    int idx = my * img.mw + mx;
                    if (base == null || !base[idx]) {
                        next = base == null ? new boolean[img.mw * img.mh] : base.clone();
                        floodManual(img, next, mx, my, tol);
                    }
                } catch (OutOfMemoryError e) {
                    memoria = true;
                    next = null;
                } catch (RuntimeException e) {
                    next = null;
                }
                final boolean[] result = next;
                final boolean sinMemoria = memoria;
                main.post(() -> {
                    terminar();
                    Listener l = listener;
                    if (sinMemoria && l != null) l.onSinMemoria();
                    hecho.listo(result);
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            terminar();
        }
    }

    /** Gira 90° en sentido horario una máscara de mw×mh (queda de mh×mw). */
    public static boolean[] girarMascara(boolean[] m, int mw, int mh) {
        if (m == null) return null;
        boolean[] out = new boolean[m.length];
        for (int y = 0; y < mh; y++) {
            for (int x = 0; x < mw; x++) {
                if (m[y * mw + x]) out[x * mh + (mh - 1 - y)] = true;
            }
        }
        return out;
    }

    /** Espeja en horizontal una máscara de mw×mh. */
    public static boolean[] espejarMascara(boolean[] m, int mw, int mh) {
        if (m == null) return null;
        boolean[] out = new boolean[m.length];
        for (int y = 0; y < mh; y++) {
            int row = y * mw;
            for (int x = 0; x < mw; x++) {
                if (m[row + x]) out[row + (mw - 1 - x)] = true;
            }
        }
        return out;
    }

    public void shutdown() {
        listener = null;
        exec.shutdownNow();
    }

    private void empezar() {
        pending++;
        if (pending == 1) {
            Listener l = listener;
            if (l != null) l.onBusyChanged(true);
        }
    }

    private void terminar() {
        pending = Math.max(0, pending - 1);
        if (pending == 0) {
            Listener l = listener;
            if (l != null) l.onBusyChanged(false);
        }
    }

    // ------------------------------------------------------------------

    private Bitmap compose(Clave k, BooleanSupplier stale) {
        final ImageData img = k.data;
        final boolean rm = k.removeBg;
        final boolean la = k.lineArt;
        final boolean[] manual = k.manual;

        // Sin nada que procesar, el resultado es la propia imagen.
        if (!rm && !la && manual == null) return img.source;

        boolean[] auto = null;
        if (rm) {
            if (img.auto == null || img.autoTolerance != k.tolerance) {
                boolean[] computed = computeAutoMask(img, k.tolerance, stale);
                if (computed == null) return null; // petición abandonada
                img.auto = computed;
                img.autoTolerance = k.tolerance;
            }
            auto = img.auto;
        }
        if (stale.getAsBoolean()) return null;

        Bitmap out = Bitmap.createBitmap(img.width, img.height, Bitmap.Config.ARGB_8888);

        if (la) {
            // Siempre negro: el color final (blanco sobre fondo oscuro) se aplica al dibujar.
            final int lineColor = Color.BLACK;
            final int th = k.threshold;
            int[] arr = new int[img.width * img.height];
            img.source.getPixels(arr, 0, img.width, 0, 0, img.width, img.height);
            for (int i = 0; i < arr.length; i++) {
                if ((i & 0x3FFFF) == 0 && stale.getAsBoolean()) {
                    out.recycle();
                    return null;
                }
                int p = arr[i];
                int a = p >>> 24;
                if (a < 24) {
                    arr[i] = 0;
                    continue;
                }
                int lum = (((p >> 16) & 255) * 299 + ((p >> 8) & 255) * 587 + (p & 255) * 114) / 1000;
                arr[i] = lum <= th ? lineColor : 0;
            }
            out.setPixels(arr, 0, img.width, 0, 0, img.width, img.height);
        } else {
            Canvas c = new Canvas(out);
            c.drawBitmap(img.source, 0, 0, null);
        }

        if (stale.getAsBoolean()) {
            out.recycle();
            return null;
        }

        if (auto != null || manual != null) {
            Bitmap mask = buildMask(img, auto, manual, k.feather);
            Canvas c = new Canvas(out);
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
            p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            c.drawBitmap(mask, null, new Rect(0, 0, img.width, img.height), p);
            mask.recycle();
        }
        return out;
    }

    private static Bitmap buildMask(ImageData img, boolean[] auto, boolean[] manual, int feather) {
        byte[] alpha = new byte[img.mw * img.mh];
        for (int i = 0; i < alpha.length; i++) {
            boolean removed = (auto != null && auto[i]) || (manual != null && manual[i]);
            alpha[i] = (byte) (removed ? 0 : 255);
        }
        if (feather > 0) boxBlur(alpha, img.mw, img.mh, feather);

        int[] colors = new int[alpha.length];
        for (int i = 0; i < colors.length; i++) {
            colors[i] = ((alpha[i] & 0xFF) << 24) | 0x00FFFFFF;
        }
        Bitmap mask = Bitmap.createBitmap(img.mw, img.mh, Bitmap.Config.ARGB_8888);
        mask.setPixels(colors, 0, img.mw, 0, 0, img.mw, img.mh);
        return mask;
    }

    /**
     * Fondo automático: relleno desde todos los bordes comparando con el color
     * mediano del marco. Se permite una deriva suave para papeles con sombras
     * o viñeteado, pero nunca un salto grande (que sería el dibujo).
     */
    private static boolean[] computeAutoMask(ImageData img, float tol, BooleanSupplier stale) {
        final int w = img.mw;
        final int h = img.mh;
        final int[] px = img.small;
        final int ref = estimateBackground(px, w, h);
        final boolean[] removed = new boolean[w * h];
        final int[] queue = new int[w * h];
        int head = 0;
        int tail = 0;

        for (int x = 0; x < w; x++) {
            int i1 = x;
            int i2 = (h - 1) * w + x;
            if (isBackgroundColor(px[i1], ref, tol) && !removed[i1]) {
                removed[i1] = true;
                queue[tail++] = i1;
            }
            if (isBackgroundColor(px[i2], ref, tol) && !removed[i2]) {
                removed[i2] = true;
                queue[tail++] = i2;
            }
        }
        for (int y = 0; y < h; y++) {
            int i1 = y * w;
            int i2 = y * w + w - 1;
            if (isBackgroundColor(px[i1], ref, tol) && !removed[i1]) {
                removed[i1] = true;
                queue[tail++] = i1;
            }
            if (isBackgroundColor(px[i2], ref, tol) && !removed[i2]) {
                removed[i2] = true;
                queue[tail++] = i2;
            }
        }

        int ops = 0;
        final float drift = tol * 2.2f;
        final float step = tol * 0.55f;
        while (head < tail) {
            int idx = queue[head++];
            if ((++ops & 0xFFFF) == 0 && stale.getAsBoolean()) return null;
            int x = idx % w;
            int y = idx / w;
            int cur = px[idx];
            for (int d = 0; d < 4; d++) {
                int nx = x + DX[d];
                int ny = y + DY[d];
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                int ni = ny * w + nx;
                if (removed[ni]) continue;
                int p = px[ni];
                int dr = dist(p, ref);
                boolean ok = isTransparent(p) || dr <= tol
                        || (dr <= drift && dist(p, cur) <= step);
                if (ok) {
                    removed[ni] = true;
                    queue[tail++] = ni;
                }
            }
        }
        return removed;
    }

    private static void floodManual(ImageData img, boolean[] removed, int sx, int sy, float tol) {
        final int w = img.mw;
        final int h = img.mh;
        final int[] px = img.small;
        final int start = sy * w + sx;
        final int seed = px[start];
        final int[] queue = new int[w * h];
        int head = 0;
        int tail = 0;
        removed[start] = true;
        queue[tail++] = start;

        final float drift = tol * 1.8f;
        final float step = tol * 0.5f;
        while (head < tail) {
            int idx = queue[head++];
            int x = idx % w;
            int y = idx / w;
            int cur = px[idx];
            for (int d = 0; d < 4; d++) {
                int nx = x + DX[d];
                int ny = y + DY[d];
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                int ni = ny * w + nx;
                if (removed[ni]) continue;
                int p = px[ni];
                int ds = dist(p, seed);
                boolean ok = isTransparent(p) || ds <= tol
                        || (ds <= drift && dist(p, cur) <= step);
                if (ok) {
                    removed[ni] = true;
                    queue[tail++] = ni;
                }
            }
        }
    }

    /** Color mediano del borde, ignorando píxeles transparentes. */
    private static int estimateBackground(int[] px, int w, int h) {
        int per = 2 * w + 2 * h;
        int[] ar = new int[per];
        int[] ag = new int[per];
        int[] ab = new int[per];
        int n = 0;

        for (int x = 0; x < w; x++) {
            n = addBorder(px[x], ar, ag, ab, n, per);
            n = addBorder(px[(h - 1) * w + x], ar, ag, ab, n, per);
        }
        for (int y = 0; y < h; y++) {
            n = addBorder(px[y * w], ar, ag, ab, n, per);
            n = addBorder(px[y * w + w - 1], ar, ag, ab, n, per);
        }
        if (n == 0) return Color.WHITE;
        Arrays.sort(ar, 0, n);
        Arrays.sort(ag, 0, n);
        Arrays.sort(ab, 0, n);
        return 0xFF000000 | (ar[n / 2] << 16) | (ag[n / 2] << 8) | ab[n / 2];
    }

    private static int addBorder(int p, int[] ar, int[] ag, int[] ab, int n, int cap) {
        if ((p >>> 24) < 128 || n >= cap) return n;
        ar[n] = (p >> 16) & 255;
        ag[n] = (p >> 8) & 255;
        ab[n] = p & 255;
        return n + 1;
    }

    private static boolean isBackgroundColor(int p, int ref, float tol) {
        return isTransparent(p) || dist(p, ref) <= tol;
    }

    private static boolean isTransparent(int p) {
        return (p >>> 24) < 128;
    }

    /** Distancia media RGB (0..255) entre dos colores. */
    private static int dist(int a, int b) {
        int dr = ((a >> 16) & 255) - ((b >> 16) & 255);
        int dg = ((a >> 8) & 255) - ((b >> 8) & 255);
        int db = (a & 255) - (b & 255);
        return (int) Math.sqrt((dr * dr + dg * dg + db * db) / 3.0);
    }

    private static void boxBlur(byte[] a, int w, int h, int r) {
        byte[] tmp = new byte[a.length];
        for (int y = 0; y < h; y++) {
            int row = y * w;
            int sum = 0;
            int count = 0;
            for (int x = -r; x <= r; x++) {
                if (x >= 0 && x < w) {
                    sum += a[row + x] & 255;
                    count++;
                }
            }
            for (int x = 0; x < w; x++) {
                tmp[row + x] = (byte) (sum / count);
                int add = x + r + 1;
                if (add < w) {
                    sum += a[row + add] & 255;
                    count++;
                }
                int sub = x - r;
                if (sub >= 0) {
                    sum -= a[row + sub] & 255;
                    count--;
                }
            }
        }
        for (int x = 0; x < w; x++) {
            int sum = 0;
            int count = 0;
            for (int y = -r; y <= r; y++) {
                if (y >= 0 && y < h) {
                    sum += tmp[y * w + x] & 255;
                    count++;
                }
            }
            for (int y = 0; y < h; y++) {
                a[y * w + x] = (byte) (sum / count);
                int add = y + r + 1;
                if (add < h) {
                    sum += tmp[add * w + x] & 255;
                    count++;
                }
                int sub = y - r;
                if (sub >= 0) {
                    sum -= tmp[sub * w + x] & 255;
                    count--;
                }
            }
        }
    }

    // ------------------------------------------------------------------

    /** Datos de una imagen fuente: solo lectura salvo la caché de máscara automática. */
    public static final class ImageData {
        final Bitmap source;
        final int width;
        final int height;
        final int mw;
        final int mh;
        final int[] small;

        /** Máscara automática (borde) y caché de la tolerancia usada (escrita en el hilo de fondo). */
        volatile boolean[] auto;
        volatile float autoTolerance = -1f;

        ImageData(Bitmap bitmap) {
            source = bitmap;
            width = bitmap.getWidth();
            height = bitmap.getHeight();
            int[] pixels = new int[width * height];
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height);

            mw = (width + 1) / 2;
            mh = (height + 1) / 2;
            small = new int[mw * mh];
            for (int y = 0; y < mh; y++) {
                int sy0 = y * 2;
                int sy1 = Math.min(sy0 + 1, height - 1);
                int row0 = sy0 * width;
                int row1 = sy1 * width;
                for (int x = 0; x < mw; x++) {
                    int sx0 = x * 2;
                    int sx1 = Math.min(sx0 + 1, width - 1);
                    int p00 = pixels[row0 + sx0];
                    int p01 = pixels[row0 + sx1];
                    int p10 = pixels[row1 + sx0];
                    int p11 = pixels[row1 + sx1];
                    int a = (((p00 >>> 24) + (p01 >>> 24) + (p10 >>> 24) + (p11 >>> 24)) / 4) & 255;
                    int r = (((p00 >> 16) & 255) + ((p01 >> 16) & 255) + ((p10 >> 16) & 255) + ((p11 >> 16) & 255)) / 4;
                    int g = (((p00 >> 8) & 255) + ((p01 >> 8) & 255) + ((p10 >> 8) & 255) + ((p11 >> 8) & 255)) / 4;
                    int b = ((p00 & 255) + (p01 & 255) + (p10 & 255) + (p11 & 255)) / 4;
                    small[y * mw + x] = (a << 24) | (r << 16) | (g << 8) | b;
                }
            }
        }

        public Bitmap source() {
            return source;
        }

        /** Memoria aproximada que ocupa (sin contar el bitmap fuente). */
        long bytes() {
            long b = (long) small.length * 4;
            boolean[] a = auto;
            if (a != null) b += a.length;
            return b;
        }
    }
}
