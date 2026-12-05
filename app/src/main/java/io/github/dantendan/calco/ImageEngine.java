package io.github.dantendan.calco;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Procesado de imagen de Calco.
 *
 * Todo el trabajo pesado (detección de fondo, líneas, composición) se hace en
 * un único hilo de fondo. Cada petición lleva un número de generación para que
 * los resultados viejos se tiren en lugar de pisar al usuario.
 */
public final class ImageEngine {

    public interface Listener {
        void onProcessed(Bitmap bitmap);
        void onBusyChanged(boolean busy);
    }

    private static final int UNDO_MAX = 5;

    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicInteger pending = new AtomicInteger();

    /** Imagen actual; se cambia entera para que no haya mezclas a medias. */
    private volatile ImageData image;
    private volatile int generation;
    private volatile Listener listener;

    // Ajustes que obligan a recomponer el bitmap.
    private volatile float tolerance = 26f;
    private volatile int feather = 1;
    private volatile boolean removeBg = true;
    private volatile boolean lineArt = false;
    private volatile int threshold = 120;

    private static final int[] DX = {1, -1, 0, 0};
    private static final int[] DY = {0, 0, 1, -1};

    public void setListener(Listener l) {
        listener = l;
    }

    public void setTolerance(float v) { tolerance = v; }
    public void setFeather(int v) { feather = v; }
    public void setRemoveBg(boolean v) { removeBg = v; }
    public void setLineArt(boolean v) { lineArt = v; }
    public void setThreshold(int v) { threshold = v; }

    public void setImage(Bitmap bitmap) {
        ImageData next = new ImageData(bitmap);
        image = next;
        rebuild();
    }

    /** Crea el estado de procesado de una capa (píxeles, máscaras, deshacer). */
    public static ImageData createData(Bitmap bitmap) {
        return new ImageData(bitmap);
    }

    /** Engancha una capa ya procesada sin recalcular píxeles ni máscaras. */
    public void attach(ImageData data) {
        image = data;
    }

    public ImageData currentData() {
        return image;
    }

    public boolean hasImage() {
        return image != null;
    }

    public int getImageWidth() {
        ImageData img = image;
        return img == null ? 0 : img.width;
    }

    public int getImageHeight() {
        ImageData img = image;
        return img == null ? 0 : img.height;
    }

    /** Recompone el bitmap visible con los ajustes actuales. */
    public void rebuild() {
        final int gen = ++generation;
        final ImageData img = image;
        if (img == null) return;

        pending.incrementAndGet();
        main.post(() -> {
            Listener l = listener;
            if (l != null) l.onBusyChanged(true);
        });

        exec.execute(() -> {
            Bitmap out = null;
            try {
                if (gen == generation && img == image) {
                    out = compose(img, gen);
                }
            } catch (Throwable ignored) {
                out = null;
            }
            final Bitmap result = out;
            main.post(() -> {
                int left = pending.decrementAndGet();
                Listener l = listener;
                if (l != null && left == 0) l.onBusyChanged(false);
                if (result == null) return;
                if (gen == generation && img == image && l != null) {
                    l.onProcessed(result);
                } else {
                    result.recycle();
                }
            });
        });
    }

    /** Gira la imagen 90° y reinicia el fondo (los retoques no se pueden girar). */
    public void rotate() {
        generation++; // invalida lo que estuviera en curso
        exec.execute(() -> {
            ImageData img = image;
            if (img == null) return;
            Matrix m = new Matrix();
            m.postRotate(90);
            Bitmap rotated = Bitmap.createBitmap(img.source, 0, 0, img.width, img.height, m, true);
            image = new ImageData(rotated);
            rebuild();
        });
    }

    /** Espeja horizontalmente y reinicia el fondo. */
    public void flip() {
        generation++;
        exec.execute(() -> {
            ImageData img = image;
            if (img == null) return;
            Matrix m = new Matrix();
            m.preScale(-1, 1);
            Bitmap flipped = Bitmap.createBitmap(img.source, 0, 0, img.width, img.height, m, false);
            image = new ImageData(flipped);
            rebuild();
        });
    }

    /** Borra la zona de color parecido al punto tocado (varita mágica). */
    public void wandTap(float imageX, float imageY) {
        final ImageData img = image;
        if (img == null) return;
        final int mx = Math.max(0, Math.min(img.mw - 1, Math.round(imageX / 2f)));
        final int my = Math.max(0, Math.min(img.mh - 1, Math.round(imageY / 2f)));
        final float tol = tolerance;

        exec.execute(() -> {
            if (img != image) return;
            if (my < 0 || mx < 0 || my >= img.mh || mx >= img.mw) return;
            if (img.manual[my * img.mw + mx]) return; // ya estaba fuera

            img.undo.push(img.manual.clone());
            if (img.undo.size() > UNDO_MAX) img.undo.removeLast();
            floodManual(img, mx, my, tol);
            rebuild();
        });
    }

    public void undo() {
        exec.execute(() -> {
            ImageData img = image;
            if (img == null || img.undo.isEmpty()) return;
            img.manual = img.undo.pop();
            rebuild();
        });
    }

    /** Borra todos los retoques hechos con la varita. */
    public void resetManual() {
        exec.execute(() -> {
            ImageData img = image;
            if (img == null) return;
            img.manual = new boolean[img.mw * img.mh];
            img.undo.clear();
            rebuild();
        });
    }

    public void shutdown() {
        exec.shutdownNow();
    }

    // ------------------------------------------------------------------

    private Bitmap compose(ImageData img, int gen) {
        final float tol = tolerance;
        final boolean rm = removeBg;
        final boolean la = lineArt;
        final int th = threshold;
        final int f = feather;

        if (rm && (img.auto == null || img.autoTolerance != tol)) {
            img.auto = computeAutoMask(img, tol, gen);
            if (img.auto == null) return null; // petición abandonada
            img.autoTolerance = tol;
        }
        if (gen != generation) return null;

        Bitmap out = Bitmap.createBitmap(img.width, img.height, Bitmap.Config.ARGB_8888);

        if (la) {
            // Siempre negro: el color final (blanco sobre fondo oscuro) se aplica al dibujar.
            final int lineColor = Color.BLACK;
            int[] arr = new int[img.width * img.height];
            for (int i = 0; i < arr.length; i++) {
                if ((i & 0x3FFFF) == 0 && gen != generation) {
                    out.recycle();
                    return null;
                }
                int p = img.pixels[i];
                int a = p >>> 24;
                if (a < 24) continue;
                int lum = (((p >> 16) & 255) * 299 + ((p >> 8) & 255) * 587 + (p & 255) * 114) / 1000;
                if (lum <= th) arr[i] = lineColor;
            }
            out.setPixels(arr, 0, img.width, 0, 0, img.width, img.height);
        } else {
            Canvas c = new Canvas(out);
            c.drawBitmap(img.source, 0, 0, null);
        }

        if (gen != generation) {
            out.recycle();
            return null;
        }

        if (rm) {
            Bitmap mask = buildMask(img, f);
            Canvas c = new Canvas(out);
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
            p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            c.drawBitmap(mask, null, new Rect(0, 0, img.width, img.height), p);
            mask.recycle();
        }
        return out;
    }

    private static Bitmap buildMask(ImageData img, int feather) {
        byte[] alpha = new byte[img.mw * img.mh];
        boolean[] auto = img.auto;
        boolean[] manual = img.manual;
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
    private boolean[] computeAutoMask(ImageData img, float tol, int gen) {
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
            if ((++ops & 0xFFFF) == 0 && gen != generation) return null;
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

    private static void floodManual(ImageData img, int sx, int sy, float tol) {
        final int w = img.mw;
        final int h = img.mh;
        final int[] px = img.small;
        final boolean[] removed = img.manual;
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

    static final class ImageData {
        final Bitmap source;
        final int[] pixels;
        final int width;
        final int height;
        final int mw;
        final int mh;
        final int[] small;

        /** Máscara automática (borde) y caché de la tolerancia usada. */
        boolean[] auto;
        float autoTolerance = -1f;
        /** Retoques de la varita. */
        boolean[] manual;
        final ArrayDeque<boolean[]> undo = new ArrayDeque<>();

        ImageData(Bitmap bitmap) {
            source = bitmap;
            width = bitmap.getWidth();
            height = bitmap.getHeight();
            pixels = new int[width * height];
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
            manual = new boolean[mw * mh];
        }
    }
}
