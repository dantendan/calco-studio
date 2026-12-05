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
import java.util.List;
import java.util.function.Supplier;
import java.util.IdentityHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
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
        final byte[] manual;
        final boolean removeBg;
        final boolean lineArt;
        final float tolerance;
        final int feather;
        final int threshold;
        final int contorno;
        final int contornoColor;
        final int sombra;
        final int sombraDist;
        final float escala;

        Clave(ImageData data, byte[] manual, boolean removeBg, boolean lineArt,
              float tolerance, int feather, int threshold,
              int contorno, int contornoColor, int sombra, int sombraDist, float escala) {
            this.data = data;
            this.manual = manual;
            this.removeBg = removeBg;
            this.lineArt = lineArt;
            this.tolerance = tolerance;
            this.feather = feather;
            this.threshold = threshold;
            this.contorno = contorno;
            this.contornoColor = contornoColor;
            this.sombra = sombra;
            this.sombraDist = sombraDist;
            this.escala = escala;
        }

        Clave aEscala(float nuevaEscala) {
            return new Clave(data, manual, removeBg, lineArt, tolerance, feather, threshold,
                    contorno, contornoColor, sombra, sombraDist, nuevaEscala);
        }

        boolean conEfectos() {
            return contorno > 0 || sombra > 0;
        }

        /** Margen en px que añaden el contorno y la sombra alrededor del dibujo. */
        public int margen() {
            return margen(escala);
        }

        int margen(float escalaDibujo) {
            if (!conEfectos()) return 0;
            float r = contorno * escalaDibujo;
            float s = sombra > 0 ? (sombraDist * escalaDibujo + desenfoque(this, escalaDibujo) * 2f) : 0f;
            return (int) Math.ceil(r + s) + 2;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Clave)) return false;
            Clave k = (Clave) o;
            return data == k.data && manual == k.manual && removeBg == k.removeBg
                    && lineArt == k.lineArt && feather == k.feather
                    && Float.compare(tolerance, k.tolerance) == 0
                    && (!lineArt || threshold == k.threshold)
                    && contorno == k.contorno && sombra == k.sombra
                    && (contorno == 0 || contornoColor == k.contornoColor)
                    && (sombra == 0 || sombraDist == k.sombraDist)
                    && Float.compare(escala, k.escala) == 0;
        }

        @Override
        public int hashCode() {
            int h = System.identityHashCode(data);
            h = 31 * h + System.identityHashCode(manual);
            h = 31 * h + (removeBg ? 1 : 0) + (lineArt ? 2 : 0);
            h = 31 * h + Float.floatToIntBits(tolerance);
            h = 31 * h + feather;
            h = 31 * h + contorno * 7 + sombra;
            return h;
        }
    }

    public static Clave clave(Layer l) {
        return clave(l, l.escala);
    }

    static Clave clave(Layer l, float escala) {
        return new Clave(l.data, l.manual, l.removeBg, l.lineArt, l.tolerance, l.feather, l.threshold,
                l.contorno, l.contornoColor, l.sombra, l.sombraDist, l.escala);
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

    boolean cerrado() {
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
                    if (!cerrado() && !stale.getAsBoolean() && !fuente.isRecycled()) out = compose(k, stale);
                } catch (OutOfMemoryError e) {
                    sinMemoria = true;
                    out = null;
                } catch (RuntimeException e) {
                    out = null;
                }
                publicar(k, stale, layer, out, sinMemoria, fuente);
            });
        } catch (RejectedExecutionException e) {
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

    /** Devuelve true al encolar. Cada composición aceptada entrega un resultado o null. */
    <T> boolean componer(List<Bitmap> fuentes, Supplier<T> trabajo, Hecho<T> hecho) {
        if (cerrado()) return false;
        for (Bitmap fuente : fuentes) apuntar(fuente);
        try {
            exec.execute(() -> {
                T resultado = null;
                boolean sinMemoria = false;
                try {
                    if (!cerrado()) resultado = trabajo.get();
                } catch (OutOfMemoryError e) {
                    sinMemoria = true;
                } catch (RuntimeException e) {
                    android.util.Log.e("Calco", "No se pudo componer el dibujo", e);
                }
                final T entrega = resultado;
                final boolean memoria = sinMemoria;
                main.post(() -> {
                    soltarFuentes(fuentes);
                    Listener l = listener;
                    if (memoria && l != null) l.onSinMemoria();
                    hecho.listo(entrega);
                });
            });
            return true;
        } catch (RejectedExecutionException e) {
            soltarFuentes(fuentes);
            return false;
        }
    }

    private void soltarFuentes(List<Bitmap> fuentes) {
        Listener l = listener;
        for (Bitmap fuente : fuentes) {
            desapuntar(fuente);
            if (l != null && !enUso(fuente)) l.onFuenteLibre(fuente);
        }
    }

    /**
     * Varita: calcula en segundo plano una máscara de retoques nueva con la
     * zona de color parecido al punto tocado. Devuelve null si no cambia nada.
     */
    public void varita(Layer layer, float imageX, float imageY, Hecho<byte[]> hecho) {
        if (layer == null || layer.data == null || cerrado()) return;
        final ImageData img = layer.data;
        final byte[] base = layer.manual;
        final float tol = layer.tolerance;
        final int mx = Math.max(0, Math.min(img.mw - 1, Math.round(imageX / 2f)));
        final int my = Math.max(0, Math.min(img.mh - 1, Math.round(imageY / 2f)));
        empezar();
        try {
            exec.execute(() -> {
                byte[] next = null;
                boolean memoria = false;
                try {
                    int idx = my * img.mw + mx;
                    if (!cerrado() && (base == null || base[idx] != Layer.BORRADO)) {
                        next = base == null ? new byte[img.mw * img.mh] : base.clone();
                        floodManual(img, next, mx, my, tol);
                    }
                } catch (OutOfMemoryError e) {
                    memoria = true;
                    next = null;
                } catch (RuntimeException e) {
                    next = null;
                }
                final byte[] result = next;
                final boolean sinMemoria = memoria;
                main.post(() -> {
                    terminar();
                    Listener l = listener;
                    if (sinMemoria && l != null) l.onSinMemoria();
                    hecho.listo(result);
                });
            });
        } catch (RejectedExecutionException e) {
            terminar();
        }
    }

    /** Gira 90° en sentido horario una máscara de mw×mh (queda de mh×mw). */
    public static byte[] girarMascara(byte[] m, int mw, int mh) {
        if (m == null) return null;
        byte[] out = new byte[m.length];
        for (int y = 0; y < mh; y++) {
            for (int x = 0; x < mw; x++) {
                out[x * mh + (mh - 1 - y)] = m[y * mw + x];
            }
        }
        return out;
    }

    /** Espeja en horizontal una máscara de mw×mh. */
    public static byte[] espejarMascara(byte[] m, int mw, int mh) {
        if (m == null) return null;
        byte[] out = new byte[m.length];
        for (int y = 0; y < mh; y++) {
            int row = y * mw;
            for (int x = 0; x < mw; x++) {
                out[row + (mw - 1 - x)] = m[row + x];
            }
        }
        return out;
    }

    public void shutdown() {
        listener = null;
        // Las peticiones en cola deben soltar sus fuentes y entregar el resultado.
        exec.shutdown();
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
        final byte[] manual = k.manual;

        // Sin nada que procesar, el resultado es la propia imagen.
        if (!rm && !la && manual == null && !k.conEfectos()) return img.source;
        if (!rm && !la && manual == null) {
            return efectos(img.source, k, stale);
        }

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
        if (k.conEfectos()) {
            Bitmap conEfectos = efectos(out, k, stale);
            out.recycle();
            return conEfectos;
        }
        return out;
    }

    private static Bitmap buildMask(ImageData img, boolean[] auto, byte[] manual, int feather) {
        byte[] alpha = new byte[img.mw * img.mh];
        for (int i = 0; i < alpha.length; i++) {
            byte m = manual == null ? 0 : manual[i];
            boolean removed = m == Layer.BORRADO || (m != Layer.CONSERVADO && auto != null && auto[i]);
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
     *
     * Para no comerse zonas claras interiores (el cristal o la cara de Punto):
     * la diferencia de tono pesa más que la de luz (una sombra en el papel
     * cambia la luz, no el color) y la tinta, ensanchada 1 px, hace de muro
     * para que el relleno no se cuele por huecos diminutos del contorno. Al
     * final se recupera el borde de ese muro que sí era fondo.
     */
    private static boolean[] computeAutoMask(ImageData img, float tol, BooleanSupplier stale) {
        final int w = img.mw;
        final int h = img.mh;
        final int n = w * h;
        final int[] px = img.small;
        final int ref = estimateBackground(px, w, h);
        final float drift = tol * 2.2f;
        final float step = tol * 0.55f;

        // Distancia al fondo de cada píxel y muro de tinta.
        final float[] dref = new float[n];
        final boolean[] tinta = new boolean[n];
        for (int i = 0; i < n; i++) {
            int p = px[i];
            dref[i] = isTransparent(p) ? 0f : distFondo(p, ref);
            tinta[i] = dref[i] > drift;
        }
        if (stale.getAsBoolean()) return null;
        final boolean[] muro = new boolean[n];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (!tinta[y * w + x]) continue;
                for (int dy = -1; dy <= 1; dy++) {
                    int yy = y + dy;
                    if (yy < 0 || yy >= h) continue;
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = x + dx;
                        if (xx >= 0 && xx < w) muro[yy * w + xx] = true;
                    }
                }
            }
        }

        final boolean[] removed = new boolean[n];
        final int[] queue = new int[n];
        int head = 0;
        int tail = 0;
        for (int x = 0; x < w; x++) {
            tail = semilla(x, removed, muro, dref, tol, queue, tail);
            tail = semilla((h - 1) * w + x, removed, muro, dref, tol, queue, tail);
        }
        for (int y = 0; y < h; y++) {
            tail = semilla(y * w, removed, muro, dref, tol, queue, tail);
            tail = semilla(y * w + w - 1, removed, muro, dref, tol, queue, tail);
        }

        int ops = 0;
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
                if (removed[ni] || muro[ni]) continue;
                float dr = dref[ni];
                boolean ok = dr <= tol || (dr <= drift && dist(px[ni], cur) <= step);
                if (ok) {
                    removed[ni] = true;
                    queue[tail++] = ni;
                }
            }
        }
        if (stale.getAsBoolean()) return null;

        // Recupera el anillo del muro que es fondo (dos pasadas: 1 px de muro + 1 de holgura).
        for (int pasada = 0; pasada < 2; pasada++) {
            int nuevos = 0;
            for (int i = 0; i < n; i++) queue[i] = 0;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int i = y * w + x;
                    if (removed[i] || !muro[i] || tinta[i] || dref[i] > drift) continue;
                    boolean junto = (x > 0 && removed[i - 1]) || (x < w - 1 && removed[i + 1])
                            || (y > 0 && removed[i - w]) || (y < h - 1 && removed[i + w]);
                    if (junto) {
                        queue[i] = 1;
                        nuevos++;
                    }
                }
            }
            if (nuevos == 0) break;
            for (int i = 0; i < n; i++) if (queue[i] == 1) removed[i] = true;
        }
        return removed;
    }

    private static int semilla(int i, boolean[] removed, boolean[] muro, float[] dref, float tol,
                               int[] queue, int tail) {
        if (removed[i] || muro[i] || dref[i] > tol) return tail;
        removed[i] = true;
        queue[tail] = i;
        return tail + 1;
    }

    /**
     * Distancia al color del fondo separando luz y tono: el tono pesa 1,6
     * veces más, porque las sombras del papel cambian la luz y no el color.
     */
    private static float distFondo(int p, int ref) {
        float dr = ((p >> 16) & 255) - ((ref >> 16) & 255);
        float dg = ((p >> 8) & 255) - ((ref >> 8) & 255);
        float db = (p & 255) - (ref & 255);
        float l = dr * 0.299f + dg * 0.587f + db * 0.114f;
        float cr = dr - l;
        float cg = dg - l;
        float cb = db - l;
        float c2 = (cr * cr + cg * cg + cb * cb) / 3f;
        return (float) Math.sqrt(l * l + 2.56f * c2);
    }

    private static void floodManual(ImageData img, byte[] out, int sx, int sy, float tol) {
        final int w = img.mw;
        final int h = img.mh;
        final int[] px = img.small;
        final int start = sy * w + sx;
        final int seed = px[start];
        final int[] queue = new int[w * h];
        final boolean[] removed = new boolean[w * h];
        for (int i = 0; i < out.length; i++) removed[i] = out[i] == Layer.BORRADO;
        int head = 0;
        int tail = 0;
        removed[start] = true;
        out[start] = Layer.BORRADO;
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
                    out[ni] = Layer.BORRADO;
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
    // Retoques a mano: lazo y pincel
    // ------------------------------------------------------------------

    public static final int LAZO_CONSERVAR = 0;
    public static final int LAZO_BORRAR = 1;
    public static final int PINCEL_BORRAR = 2;
    public static final int PINCEL_RESTAURAR = 3;

    /**
     * Aplica un trazo (puntos en píxeles de la fuente) a la máscara de retoques
     * en segundo plano. Devuelve una máscara nueva o null si no cambia nada.
     */
    public void trazo(Layer layer, float[] puntos, float radio, int modo, Hecho<byte[]> hecho) {
        if (layer == null || layer.data == null || cerrado() || puntos.length < 2) return;
        final ImageData img = layer.data;
        final byte[] base = layer.manual;
        final float[] pts = puntos.clone();
        empezar();
        try {
            exec.execute(() -> {
                byte[] next = null;
                boolean memoria = false;
                try {
                    if (!cerrado()) next = aplicarTrazo(img, base, pts, radio, modo);
                } catch (OutOfMemoryError e) {
                    memoria = true;
                } catch (RuntimeException e) {
                    next = null;
                }
                final byte[] result = next;
                final boolean sinMemoria = memoria;
                main.post(() -> {
                    terminar();
                    Listener l = listener;
                    if (sinMemoria && l != null) l.onSinMemoria();
                    hecho.listo(result);
                });
            });
        } catch (RejectedExecutionException e) {
            terminar();
        }
    }

    private static byte[] aplicarTrazo(ImageData img, byte[] base, float[] pts, float radio, int modo) {
        int mw = img.mw;
        int mh = img.mh;
        Bitmap b = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.scale(mw / (float) img.width, mh / (float) img.height);
        android.graphics.Path path = new android.graphics.Path();
        path.moveTo(pts[0], pts[1]);
        for (int i = 2; i + 1 < pts.length; i += 2) path.lineTo(pts[i], pts[i + 1]);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.BLACK);
        boolean lazo = modo == LAZO_CONSERVAR || modo == LAZO_BORRAR;
        if (lazo) {
            path.close();
            p.setStyle(Paint.Style.FILL);
        } else {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, radio * 2f));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            if (pts.length == 2) path.lineTo(pts[0] + 0.01f, pts[1]);
        }
        c.drawPath(path, p);
        int[] a = new int[mw * mh];
        b.getPixels(a, 0, mw, 0, 0, mw, mh);
        b.recycle();

        byte[] out = base == null ? new byte[mw * mh] : base.clone();
        boolean cambia = false;
        for (int i = 0; i < a.length; i++) {
            int al = a[i] >>> 24;
            byte v;
            switch (modo) {
                case LAZO_CONSERVAR:
                    if (al >= 128) continue;
                    v = Layer.BORRADO;
                    break;
                case LAZO_BORRAR:
                    if (al < 128) continue;
                    v = Layer.BORRADO;
                    break;
                case PINCEL_RESTAURAR:
                    if (al < 100) continue;
                    v = Layer.CONSERVADO;
                    break;
                default:
                    if (al < 100) continue;
                    v = Layer.BORRADO;
                    break;
            }
            if (out[i] != v) {
                out[i] = v;
                cambia = true;
            }
        }
        return cambia ? out : null;
    }

    // ------------------------------------------------------------------
    // Contorno y sombra
    // ------------------------------------------------------------------

    static float desenfoque(Clave k) {
        return desenfoque(k, k.escala);
    }

    static float desenfoque(Clave k, float escala) {
        return Math.max(2f, (k.sombraDist * 0.35f + 2f) * escala);
    }

    private static Bitmap efectos(Bitmap src, Clave k, BooleanSupplier stale) {
        return efectos(src, k.contorno * k.escala, k.contornoColor, k.sombra,
                k.sombraDist * k.escala, desenfoque(k), k.margen(), stale);
    }

    /**
     * Devuelve un bitmap nuevo, {@code pad} px mayor por cada lado, con el
     * dibujo encima de su contorno (dilatación del alfa con la transformada de
     * distancia) y de su sombra (silueta desplazada y desenfocada).
     */
    public static Bitmap efectos(Bitmap src, float radio, int color, int sombraOpac, float sombraDist,
                                 float blur, int pad, BooleanSupplier stale) {
        int w = src.getWidth();
        int h = src.getHeight();
        int W = w + 2 * pad;
        int H = h + 2 * pad;
        int n = W * H;
        int[] spx = new int[w * h];
        src.getPixels(spx, 0, w, 0, 0, w, h);
        byte[] sil = new byte[n];
        for (int y = 0; y < h; y++) {
            int row = (y + pad) * W + pad;
            for (int x = 0; x < w; x++) sil[row + x] = (byte) (spx[y * w + x] >>> 24);
        }
        spx = null;

        byte[] borde = null;
        if (radio > 0.5f) {
            float[] f = new float[n];
            for (int i = 0; i < n; i++) f[i] = (sil[i] & 255) >= 128 ? 0f : INF;
            edt(f, W, H);
            if (stale != null && stale.getAsBoolean()) return null;
            borde = new byte[n];
            for (int i = 0; i < n; i++) {
                float d = (float) Math.sqrt(f[i]);
                float a = Math.max(0f, Math.min(1f, radio + 0.5f - d));
                int v = Math.max(Math.round(a * 255f), sil[i] & 255);
                borde[i] = (byte) v;
            }
            sil = borde;
        }

        byte[] sombra = null;
        if (sombraOpac > 0) {
            int dx = Math.round(sombraDist * 0.5f);
            int dy = Math.round(sombraDist);
            sombra = new byte[n];
            for (int y = 0; y < H; y++) {
                int sy = y - dy;
                if (sy < 0 || sy >= H) continue;
                for (int x = 0; x < W; x++) {
                    int sx = x - dx;
                    if (sx >= 0 && sx < W) sombra[y * W + x] = sil[sy * W + sx];
                }
            }
            int r = Math.max(1, Math.round(blur / 2f));
            boxBlur(sombra, W, H, r);
            boxBlur(sombra, W, H, r);
        }
        if (stale != null && stale.getAsBoolean()) return null;

        int cr = (color >> 16) & 255;
        int cg = (color >> 8) & 255;
        int cb = color & 255;
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            float oa = borde == null ? 0f : (borde[i] & 255) / 255f;
            float sa = sombra == null ? 0f : (sombra[i] & 255) / 255f * sombraOpac / 100f;
            float a = oa + sa * (1f - oa);
            if (a <= 0.002f) continue;
            float t = oa / a; // el resto es negro (sombra)
            out[i] = (Math.round(a * 255f) << 24) | (Math.round(cr * t) << 16)
                    | (Math.round(cg * t) << 8) | Math.round(cb * t);
        }
        Bitmap res = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        res.setPixels(out, 0, W, 0, 0, W, H);
        new Canvas(res).drawBitmap(src, pad, pad, null);
        return res;
    }

    private static final float INF = 1e9f;

    /** Transformada de distancia euclídea al cuadrado (Felzenszwalb), en el sitio. */
    private static void edt(float[] f, int w, int h) {
        int m = Math.max(w, h);
        float[] col = new float[m];
        float[] d = new float[m];
        int[] v = new int[m];
        float[] z = new float[m + 1];
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) col[y] = f[y * w + x];
            edt1(col, h, d, v, z);
            for (int y = 0; y < h; y++) f[y * w + x] = d[y];
        }
        for (int y = 0; y < h; y++) {
            int row = y * w;
            System.arraycopy(f, row, col, 0, w);
            edt1(col, w, d, v, z);
            System.arraycopy(d, 0, f, row, w);
        }
    }

    private static void edt1(float[] f, int n, float[] d, int[] v, float[] z) {
        int k = 0;
        v[0] = 0;
        z[0] = -INF;
        z[1] = INF;
        for (int q = 1; q < n; q++) {
            float s = ((f[q] + q * (float) q) - (f[v[k]] + v[k] * (float) v[k])) / (2f * q - 2f * v[k]);
            while (s <= z[k] && k > 0) {
                k--;
                s = ((f[q] + q * (float) q) - (f[v[k]] + v[k] * (float) v[k])) / (2f * q - 2f * v[k]);
            }
            if (s <= z[k]) {
                v[0] = q;
                z[0] = -INF;
                z[1] = INF;
                k = 0;
                continue;
            }
            k++;
            v[k] = q;
            z[k] = s;
            z[k + 1] = INF;
        }
        k = 0;
        for (int q = 0; q < n; q++) {
            while (z[k + 1] < q) k++;
            float dq = q - v[k];
            d[q] = dq * dq + f[v[k]];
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
