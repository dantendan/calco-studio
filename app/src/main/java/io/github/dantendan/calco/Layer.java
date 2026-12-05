package io.github.dantendan.calco;

import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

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
     * Retoques a mano a media resolución: 0 nada, {@link #BORRADO} (varita,
     * lazo, pincel) o {@link #CONSERVADO} (pincel «Restaurar», gana al fondo
     * automático). Null si no hay retoques. Nunca se modifica en el sitio:
     * cada retoque crea otro array.
     */
    public byte[] manual;

    public static final byte BORRADO = 1;
    public static final byte CONSERVADO = 2;

    /**
     * Píxeles de {@link #source} por unidad de capa. Las imágenes van a 1; las
     * capas de texto se dibujan más grandes al ampliar para verse nítidas.
     */
    public float escala = 1f;

    /** Estilo si es una capa de texto (null si es una imagen). */
    public Texto.Estilo texto;

    /**
     * Vídeo si la capa es un vídeo: {@link #source} es su portada y los
     * fotogramas se leen al reproducir o exportar. Se sustituye entero al
     * cambiarlo (el historial lo guarda por identidad).
     */
    public Clip clip;

    /** Fotograma que se ve ahora al reproducir (solo vista, fuera del historial). */
    public volatile Bitmap vistaClip;

    public boolean esVideo() {
        return clip != null;
    }

    /** Modelo si es un collage (se dibuja en vivo; no tiene bitmap propio). */
    public Collage collage;

    /** Modelo fijo y caché de vista efímera. El historial conserva el modelo por identidad. */
    public final EmojiCapa emoji;
    Drawable emojiVista;
    private EmojiCapa.Dibujo emojiEfectos;
    volatile ImageEngine.Clave emojiPeticion;

    public Layer() {
        this(null);
    }

    Layer(EmojiCapa emoji) {
        this.emoji = emoji;
    }

    void soltarVistaEmoji() {
        emojiPeticion = null;
        ponerEfectoEmoji(null);
        emojiVista = null;
    }

    EmojiCapa.Dibujo efectoEmoji() {
        return emojiEfectos;
    }

    /** Exclusivo del hilo de la vista. Los efectos de vista no entran en el historial. */
    void ponerEfectoEmoji(EmojiCapa.Dibujo dibujo) {
        EmojiCapa.Dibujo anterior = emojiEfectos;
        if (anterior == dibujo) return;
        emojiEfectos = dibujo;
        if (anterior != null) anterior.retirarDeVista();
    }

    public boolean esEmoji() {
        return emoji != null;
    }

    /**
     * Textos creados por una plantilla de collage: id de su collage y el texto
     * con que nacieron (si no se han cambiado, la plantilla siguiente los sustituye).
     */
    public int deCollage;
    public String textoInicial;

    // Contorno y sombra de la capa (pegatina). Radio y distancia en unidades de capa.
    public int contorno;
    public int contornoColor = 0xFFFFFFFF;
    public int sombra;
    public int sombraDist = 12;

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
    /** Quitar el fondo automáticamente (desde 1.4, las imágenes se abren sin quitarlo). */
    public boolean removeBg = false;
    public boolean lineArt = false;
    public int threshold = 120;

    /** Capa aplanada con «Colapsar»: nace sin quitar fondo ni líneas. */
    public boolean flat = false;

    /** Generación de procesado (la usa ImageEngine para tirar resultados viejos). */
    volatile int gen;

    /** Copia que comparte imagen, máscara y resultado (nada se modifica en el sitio). */
    public Layer duplicar(String nombre) {
        Layer c = new Layer(emoji);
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
        c.escala = escala;
        c.texto = texto;
        c.collage = collage;
        c.contorno = contorno;
        c.contornoColor = contornoColor;
        c.sombra = sombra;
        c.sombraDist = sombraDist;
        return c;
    }

    /** Bitmap que se dibuja: el resultado o, si falta o se liberó, la fuente. */
    public Bitmap dibujable() {
        Bitmap d = display;
        if (d != null && !d.isRecycled()) return d;
        Bitmap s = source;
        return s != null && !s.isRecycled() ? s : null;
    }

    public boolean esTexto() {
        return texto != null;
    }

    public boolean esCollage() {
        return collage != null;
    }

    /** Bitmap base (sin contorno ni sombra) para medir la capa. */
    private Bitmap base() {
        Bitmap s = source;
        if (s != null && !s.isRecycled()) return s;
        return dibujable();
    }

    /** Ancho en unidades de capa. */
    public int width() {
        if (emoji != null) return emoji.lado;
        Collage k = collage;
        if (k != null) return k.ancho;
        Bitmap b = base();
        return b == null ? 0 : Math.round(b.getWidth() / escala);
    }

    public int height() {
        if (emoji != null) return emoji.lado;
        Collage k = collage;
        if (k != null) return k.alto;
        Bitmap b = base();
        return b == null ? 0 : Math.round(b.getHeight() / escala);
    }

    /** Margen (px del dibujo) que el contorno y la sombra añaden alrededor. */
    public int margen() {
        Bitmap d = display;
        if (d == null || d == source || displayKey == null) return 0;
        return displayKey.margen();
    }

    /** Matriz con la que se dibuja {@link #display} en el documento. */
    public void matrizDibujo(Matrix out) {
        out.set(matrix);
        if (escala != 1f) out.preScale(1f / escala, 1f / escala);
        int m = margen();
        if (m != 0) out.preTranslate(-m, -m);
    }

    private Bitmap cajaDe;
    private int cajaMargen;
    private float cajaEscala;
    private final RectF caja = new RectF();

    /**
     * Rectángulo con contenido visible (alfa) en unidades de capa (incluye el
     * contorno y la sombra). Se calcula una vez por bitmap dibujado; si no hay
     * nada opaco, la imagen entera.
     */
    public RectF contenido() {
        if (emoji != null) {
            int m = ImageEngine.clave(this).margen();
            caja.set(-m, -m, emoji.lado + m, emoji.lado + m);
            return caja;
        }
        Collage k = collage;
        if (k != null) {
            caja.set(0, 0, k.ancho, k.alto);
            cajaDe = null;
            return caja;
        }
        Bitmap b = dibujable();
        if (b == null) {
            caja.setEmpty();
            cajaDe = null;
            return caja;
        }
        int mg = b == display ? margen() : 0;
        if (b == cajaDe && mg == cajaMargen && escala == cajaEscala) return caja;
        cajaDe = b;
        cajaMargen = mg;
        cajaEscala = escala;
        calcularCaja(b);
        caja.offset(-mg, -mg);
        if (escala != 1f) {
            caja.set(caja.left / escala, caja.top / escala, caja.right / escala, caja.bottom / escala);
        }
        return caja;
    }

    private void calcularCaja(Bitmap b) {
        int w = b.getWidth();
        int h = b.getHeight();
        caja.set(0, 0, w, h);
        if (!b.hasAlpha()) return;
        int[] fila = new int[w];
        int top = -1;
        int bottom = -1;
        for (int y = 0; y < h; y++) {
            if (filaOpaca(b, fila, y, w)) {
                top = y;
                break;
            }
        }
        if (top < 0) return;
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
    }

    private static boolean filaOpaca(Bitmap b, int[] fila, int y, int w) {
        b.getPixels(fila, 0, w, 0, y, w, 1);
        for (int x = 0; x < w; x++) {
            if ((fila[x] >>> 24) > 24) return true;
        }
        return false;
    }
}
