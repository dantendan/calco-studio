package io.github.dantendan.calco;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.PathInterpolator;

import io.github.dantendan.calco.ui.Tema;

/**
 * Lienzo de calco por capas.
 *
 * Manipulación directa: tocar elige la capa visible más alta con píxeles bajo
 * el dedo; arrastrar la capa seleccionada la mueve; dos dedos sobre ella la
 * escalan y giran; las asas de las esquinas también escalan y giran. Fuera de
 * la capa (o sin selección) un dedo arrastra la vista y dos hacen zoom. Tocar
 * un hueco deselecciona y el doble toque en un hueco encaja la vista.
 *
 * Bloqueado, el tacto se ignora salvo dos dedos quietos durante 3 segundos.
 */
public class TracingView extends View {

    public interface Oyente {
        void alSeleccionar(int indice);

        /** Terminó un gesto que movió, escaló o giró la capa seleccionada. */
        void alTerminarGesto();

        void alTocarVarita(float docX, float docY);

        void alDesbloquear();

        /** Doble toque sobre una capa de texto (para editarla). */
        void alDobleToqueTexto(int indice);

        /** Terminó un zoom o arrastre de la vista. */
        void alTerminarVista();

        /** Trazo terminado de lazo o pincel (puntos y radio en px del documento). */
        void alTrazo(float[] puntos, float radio);

        /** Terminó un gesto que cambió el collage seleccionado (huecos, intercambio, encuadre). */
        default void alTerminarCollage(String etiqueta) {
        }

        /** Doble toque sobre un hueco de un collage. */
        default void alDobleToqueHueco(int capa, int hueco) {
        }

        /** Toque en un hueco vacío de un collage. */
        default void alTocarHuecoVacio(int capa, int hueco) {
        }

        /** Toque fuera del hueco que se estaba encuadrando. */
        default void alSalirHueco() {
        }
    }

    public static final int SIN_HERRAMIENTA = 0;
    public static final int VARITA = 1;
    public static final int LAZO = 2;
    public static final int PINCEL = 3;

    private static final int NADA = 0;
    private static final int VISTA = 1;
    private static final int CAPA = 2;
    private static final int ESQUINA = 3;
    private static final int VISTA2 = 4;
    private static final int CAPA2 = 5;
    private static final int TRAZO = 6;
    private static final int DIVISOR = 7;
    private static final int ARRASTRE_FOTO = 8;
    private static final int HUECO = 9;
    private static final int HUECO2 = 10;

    private static final long DESBLOQUEO_MS = 3000;

    private final Matrix viewMatrix = new Matrix();
    private final Matrix tmp = new Matrix();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint marco = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint marcoSombra = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint asa = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint asaBorde = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint anillo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint anilloFondo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borde = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path ruta = new Path();
    private final float densidad;
    private final int slop;

    private Document document;
    private float fitScale = 1f;
    private boolean autoFit = true;
    private boolean locked;
    private boolean grid;
    private boolean varita;
    private int herramienta;
    private int pincelDp = 28;
    private int colorTrazo = 0xFFFF8A3D;
    private final Paint trazoPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path trazoRuta = new Path();
    private final java.util.ArrayList<Float> trazoPuntos = new java.util.ArrayList<>();
    private boolean trazando;
    private float cursorX = -1;
    private float cursorY = -1;
    private int padTop;
    private int padBottom;

    // Vista con una hoja inferior abierta (1.5.1): solo vista, no toca el documento.
    private boolean hojaAbierta;
    private final Matrix vistaAntes = new Matrix();
    private boolean autoFitAntes;
    private float fitScaleAntes;
    private boolean realAntes;
    private int docAnchoAntes;
    private int docAltoAntes;
    private int vistaAnchoAntes;
    private int vistaAltoAntes;
    /** El usuario hizo zoom o movió la vista con la hoja abierta: se respeta. */
    private boolean vistaTocada;
    private ValueAnimator animVista;
    private final Matrix animDesde = new Matrix();
    private final Matrix animHasta = new Matrix();
    /** Mantener pulsado «Original»: la capa seleccionada se ve sin quitar el fondo. */
    private boolean verOriginal;
    private Oyente oyente;

    // Collage: hueco que se encuadra, línea que se arrastra y foto que se lleva a otro hueco.
    private Layer capaHueco;
    private int huecoEditado = -1;
    private Collage collageInicio;
    private Collage.Divisor divisor;
    private float[] inicioCollage;
    private int huecoOrigen = -1;
    private int huecoDestino = -1;
    private boolean arrastrando;
    private float dedoX;
    private float dedoY;
    private String cambioCollage;

    // Fondo de vista previa al recortar (-1 = el del lienzo).
    private int fondoVista = -1;
    private Paint damero;

    // Rejilla configurable.
    private int gridFilas = 8;
    private int gridColumnas = 8;
    private boolean gridCuadrada;
    private int gridDivisiones = 8;
    private int gridColor = -1;
    private float gridGrosorDp = 1.2f;
    private boolean gridDiagonales;

    // Mesa de luz: tamaño real, partes, tinte y regla de calibración.
    private boolean tamanoReal;
    private float cmAncho = 20f;
    private float pxPorCm = 160f;
    private boolean partes;
    private float papelAncho = 21f;
    private float papelAlto = 29.7f;
    private boolean papelPantalla;
    private int parte;
    private int tinte;
    private boolean regla;
    private final Paint reglaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint partePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private boolean globalInvert;
    private ColorMatrixColorFilter baseFilter;
    private ColorMatrix baseMatrix;
    private ColorMatrixColorFilter filtroVideo;
    private int filtroVideoDe = -1;

    /** Filtro del vídeo combinado con los ajustes globales de color (en caché). */
    private ColorMatrixColorFilter filtroVideo(Clip clip, boolean ajustes) {
        int clave = clip.filtro * 2 + (ajustes ? 1 : 0);
        if (filtroVideo == null || filtroVideoDe != clave) {
            ColorMatrix m = clip.matrizFiltro();
            if (ajustes && baseMatrix != null) m.postConcat(baseMatrix);
            filtroVideo = new ColorMatrixColorFilter(m);
            filtroVideoDe = clave;
        }
        return filtroVideo;
    }
    private ColorMatrixColorFilter lineFilter;
    private ColorMatrixColorFilter invertOnly;

    // Estado del gesto.
    private int modo = NADA;
    private boolean movido;
    private boolean capaCambiada;
    private float downX;
    private float downY;
    private float lastX;
    private float lastY;
    private int id0 = -1;
    private int id1 = -1;
    private float prevMidX;
    private float prevMidY;
    private float prevDist;
    private float prevAng;
    private float centroX;
    private float centroY;
    private long ultimoToque;
    // Imán de giro: ángulo que llevaría la capa sin imán y si ahora está pegada.
    private float anguloLibre;
    private boolean imanPegado;
    private float ultimoX;
    private float ultimoY;

    // Desbloqueo con dos dedos (solo si se activa en la mesa de luz).
    private boolean desbloqueoTactil;
    private boolean desbloqueando;
    private long desbloqueoDesde;
    private final float[] desbloqueoInicio = new float[4];
    private int desId0 = -1;
    private int desId1 = -1;
    private float anilloX;
    private float anilloY;
    private final Runnable tic = new Runnable() {
        @Override
        public void run() {
            if (!desbloqueando) return;
            if (SystemClock.uptimeMillis() - desbloqueoDesde >= DESBLOQUEO_MS) {
                desbloqueando = false;
                invalidate();
                if (oyente != null) oyente.alDesbloquear();
                return;
            }
            invalidate();
            postOnAnimation(this);
        }
    };

    public TracingView(Context context) {
        super(context);
        setFocusable(true);
        densidad = context.getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();

        marco.setStyle(Paint.Style.STROKE);
        marco.setColor(Tema.TURQUESA);
        marco.setStrokeWidth(2f * densidad);
        marco.setPathEffect(new DashPathEffect(new float[]{9f * densidad, 6f * densidad}, 0));
        marcoSombra.setStyle(Paint.Style.STROKE);
        marcoSombra.setColor(0x66000000);
        marcoSombra.setStrokeWidth(4f * densidad);
        asa.setColor(Color.WHITE);
        asaBorde.setStyle(Paint.Style.STROKE);
        asaBorde.setColor(Tema.TURQUESA);
        asaBorde.setStrokeWidth(2.5f * densidad);
        anillo.setStyle(Paint.Style.STROKE);
        anillo.setColor(Tema.TURQUESA);
        anillo.setStrokeWidth(7f * densidad);
        anillo.setStrokeCap(Paint.Cap.ROUND);
        anilloFondo.setColor(0xCC141A2E);
        borde.setStyle(Paint.Style.STROKE);
        borde.setColor(0x33FFFFFF);
        borde.setStrokeWidth(densidad);
    }

    // ------------------------------------------------------------------
    // Configuración
    // ------------------------------------------------------------------

    public void setDocument(Document doc) {
        pararAnimacion(false);
        document = doc;
        autoFit = true;
        // Documento nuevo con un panel abierto: la vista guardada ya no vale.
        if (hojaAbierta) vistaTocada = true;
        if (getWidth() > 0) fit();
        invalidate();
    }

    public void setOyente(Oyente o) {
        oyente = o;
    }

    public void refresh() {
        invalidate();
    }

    public boolean hasContent() {
        return document != null && document.hasContent();
    }

    /** Matriz global de color; el blanco de las líneas se decide al dibujar. */
    public void setAdjustments(ColorMatrix matrix, boolean invertGlobal) {
        globalInvert = invertGlobal;
        baseMatrix = matrix == null ? null : new ColorMatrix(matrix);
        filtroVideoDe = -1;
        baseFilter = matrix == null ? null : new ColorMatrixColorFilter(matrix);
        ColorMatrix line = matrix == null ? new ColorMatrix() : new ColorMatrix(matrix);
        line.postConcat(invertMatrix());
        lineFilter = new ColorMatrixColorFilter(line);
        invertOnly = new ColorMatrixColorFilter(invertMatrix());
        invalidate();
    }

    public void setLocked(boolean value) {
        pararAnimacion(true);
        if (value) verOriginal = false;
        locked = value;
        cancelarDesbloqueo();
        modo = NADA;
        invalidate();
    }

    public void setGridEnabled(boolean value) {
        grid = value;
        invalidate();
    }

    public boolean isGridEnabled() {
        return grid;
    }

    /**
     * Rejilla: cuadrada ({@code divisiones} celdas en el lado corto) o por
     * filas y columnas; color 0 claro, 1 oscuro, 2 turquesa (-1 automático).
     */
    public void setRejilla(boolean cuadrada, int divisiones, int filas, int columnas, int color, float grosorDp,
                           boolean diagonales) {
        gridCuadrada = cuadrada;
        gridDivisiones = Math.max(2, Math.min(16, divisiones));
        gridFilas = Math.max(2, Math.min(16, filas));
        gridColumnas = Math.max(2, Math.min(16, columnas));
        gridColor = color;
        gridGrosorDp = Math.max(0.5f, grosorDp);
        gridDiagonales = diagonales;
        invalidate();
    }

    /** Fondo de vista previa mientras se recorta (-1 = el del lienzo; 0 = cuadros; otro = color). */
    public void setFondoVista(int indice) {
        if (fondoVista == indice) return;
        fondoVista = indice;
        invalidate();
    }

    public int fondoVista() {
        return fondoVista;
    }

    /** Hueco del collage que se está encuadrando (o -1). */
    public void setHuecoEditado(Layer capa, int hueco) {
        capaHueco = hueco >= 0 ? capa : null;
        huecoEditado = capa == null ? -1 : hueco;
        plantillaHueco = capaHueco != null && capaHueco.collage != null ? capaHueco.collage.plantilla : null;
        invalidate();
    }

    /** Plantilla del collage cuando se empezó a editar el hueco (si cambia, se sale). */
    private Collage.Plantilla plantillaHueco;

    /** ¿Sigue siendo válido el hueco en edición para esta capa? */
    public boolean huecoValido() {
        Layer l = capaHueco;
        return l != null && l.collage != null && huecoEditado >= 0 && huecoEditado < l.collage.numHuecos()
                && l.collage.plantilla == plantillaHueco;
    }

    public int huecoEditado() {
        return huecoEditado;
    }

    public Layer capaHueco() {
        return capaHueco;
    }

    // ------------------------------------------------------------------
    // Mesa de luz
    // ------------------------------------------------------------------

    /** Píxeles de pantalla por centímetro (xdpi ajustado con la calibración). */
    public void setPxPorCm(float v) {
        pxPorCm = Math.max(10f, v);
        if (tamanoReal) aplicarTamanoReal();
        invalidate();
    }

    public float pxPorCm() {
        return pxPorCm;
    }

    /** Muestra el dibujo a su tamaño real en la pantalla ({@code cm} de ancho). */
    public void setTamanoReal(boolean on, float cm) {
        // Cambiar la medida con una hoja abierta es cambiar la vista a propósito:
        // al cerrarla ya no se vuelve a la de antes.
        if (hojaAbierta && (tamanoReal != (on && cm > 0) || (on && cm != cmAncho))) vistaTocada = true;
        tamanoReal = on && cm > 0;
        cmAncho = Math.max(1f, cm);
        parte = Math.max(0, Math.min(parte, numPartes() - 1));
        if (tamanoReal) aplicarTamanoReal();
        else fit();
    }

    public boolean tamanoReal() {
        return tamanoReal;
    }

    public float cmAncho() {
        return cmAncho;
    }

    /** Calcar por partes en hojas de {@code ancho}×{@code alto} cm (o del tamaño de la pantalla). */
    public void setPartes(boolean on, float ancho, float alto, boolean pantalla) {
        if (hojaAbierta && partes != on) vistaTocada = true;
        partes = on;
        papelAncho = ancho;
        papelAlto = alto;
        papelPantalla = pantalla;
        parte = Math.max(0, Math.min(parte, numPartes() - 1));
        if (tamanoReal) aplicarTamanoReal();
        invalidate();
    }

    public boolean partes() {
        return partes && tamanoReal;
    }

    /** Columnas y filas de hojas (con 1 cm de solape). */
    public int[] rejillaPartes() {
        Document d = document;
        if (d == null || d.width <= 0 || !tamanoReal) return new int[]{1, 1};
        float w = cmAncho;
        float h = cmAncho * d.height / d.width;
        float[] papel = papel();
        int[] vertical = cuenta(w, h, papel[0], papel[1]);
        if (papelPantalla) return vertical;
        int[] apaisado = cuenta(w, h, papel[1], papel[0]);
        return apaisado[0] * apaisado[1] < vertical[0] * vertical[1] ? apaisado : vertical;
    }

    private boolean apaisado() {
        if (papelPantalla) return false;
        Document d = document;
        if (d == null || d.width <= 0) return false;
        float w = cmAncho;
        float h = cmAncho * d.height / d.width;
        float[] papel = papel();
        int[] v = cuenta(w, h, papel[0], papel[1]);
        int[] a = cuenta(w, h, papel[1], papel[0]);
        return a[0] * a[1] < v[0] * v[1];
    }

    private float[] papel() {
        if (papelPantalla && getWidth() > 0) return new float[]{getWidth() / pxPorCm, getHeight() / pxPorCm};
        return new float[]{papelAncho, papelAlto};
    }

    private static final float SOLAPE_CM = 1f;

    private static int[] cuenta(float w, float h, float pw, float ph) {
        int cols = Math.max(1, (int) Math.ceil((w - SOLAPE_CM) / Math.max(0.5f, pw - SOLAPE_CM) - 0.001f));
        int filas = Math.max(1, (int) Math.ceil((h - SOLAPE_CM) / Math.max(0.5f, ph - SOLAPE_CM) - 0.001f));
        return new int[]{cols, filas};
    }

    public int numPartes() {
        int[] r = rejillaPartes();
        return r[0] * r[1];
    }

    public int parte() {
        return parte;
    }

    /** Va a la parte {@code i} (se limita al rango). */
    public void irParte(int i) {
        parte = Math.max(0, Math.min(numPartes() - 1, i));
        if (tamanoReal) aplicarTamanoReal();
        invalidate();
    }

    /** Zona de la parte actual en px del documento. */
    private RectF zonaParte() {
        Document d = document;
        int[] r = rejillaPartes();
        float[] pap = papel();
        boolean ap = apaisado();
        float pw = ap ? pap[1] : pap[0];
        float ph = ap ? pap[0] : pap[1];
        float k = d.width / cmAncho; // px del documento por cm
        int col = parte % r[0];
        int fila = parte / r[0];
        float x0 = col * (pw - SOLAPE_CM) * k;
        float y0 = fila * (ph - SOLAPE_CM) * k;
        return new RectF(x0, y0, x0 + pw * k, y0 + ph * k);
    }

    private void aplicarTamanoReal() {
        Document d = document;
        if (d == null || d.width <= 0 || getWidth() == 0) return;
        pararAnimacion(false);
        float s = cmAncho * pxPorCm / d.width;
        viewMatrix.reset();
        viewMatrix.postScale(s, s);
        if (partes) {
            RectF z = zonaParte();
            viewMatrix.postTranslate(getWidth() / 2f - z.centerX() * s, getHeight() / 2f - z.centerY() * s);
        } else {
            viewMatrix.postTranslate((getWidth() - d.width * s) / 2f, (getHeight() - d.height * s) / 2f);
        }
        autoFit = true;
        invalidate();
    }

    /** Tinte de la mesa de luz, durante la vista previa y el bloqueo (0 = neutro). */
    public void setTinte(int color) {
        tinte = color;
        invalidate();
    }

    /** Regla de 5 cm para calibrar. */
    public void setRegla(boolean on) {
        regla = on;
        invalidate();
    }

    private boolean marcoVisible = true;

    /** Muestra u oculta el marco de selección (p. ej. con la hoja de Exportar). */
    public void setMarcoVisible(boolean v) {
        if (marcoVisible == v) return;
        marcoVisible = v;
        invalidate();
    }

    /** Herramienta de toque: varita, lazo o pincel (o ninguna). */
    public void setHerramienta(int h) {
        if (herramienta != SIN_HERRAMIENTA && modo != NADA) {
            // Si ATRÁS corta el gesto, el dedo que sigue en la pantalla no debe aplicar el trazo.
            movido = true;
            terminarGesto();
        }
        herramienta = h;
        varita = h != SIN_HERRAMIENTA;
        trazando = false;
        trazoPuntos.clear();
        trazoRuta.reset();
        cursorX = cursorY = -1;
        invalidate();
    }

    /** Tamaño del pincel en dp (diámetro) y color del trazo que se ve al pintar. */
    public void setPincel(int diametroDp, int color) {
        pincelDp = diametroDp;
        colorTrazo = color;
        invalidate();
    }

    public int pincelDp() {
        return pincelDp;
    }

    /** Píxeles de pantalla por píxel del documento. */
    public float escalaVista() {
        return getViewScale();
    }

    /** Zona tapada por las barras: el encaje usa solo el hueco visible. */
    public void setRelleno(int top, int bottom) {
        setRelleno(top, bottom, hojaAbierta);
    }

    /**
     * Zona tapada por las barras y la hoja inferior. Al abrirse una hoja
     * ({@code hoja} pasa a true) se guarda la vista y el documento se encaja,
     * con animación, en el hueco libre; si la hoja cambia de altura se vuelve a
     * encajar. Al cerrarla se vuelve a la vista de antes, salvo que el usuario
     * haya hecho zoom o movido la vista mientras tanto. Con tamaño real activo
     * no se reencaja: manda la medida en centímetros. Solo vista: no toca el
     * documento ni el historial.
     */
    public void setRelleno(int top, int bottom, boolean hoja) {
        boolean cambio = top != padTop || bottom != padBottom;
        padTop = top;
        padBottom = bottom;
        if (hoja && !hojaAbierta) {
            hojaAbierta = true;
            vistaAntes.set(animVista != null ? animHasta : viewMatrix);
            autoFitAntes = autoFit;
            fitScaleAntes = fitScale;
            realAntes = tamanoReal;
            docAnchoAntes = document == null ? 0 : document.width;
            docAltoAntes = document == null ? 0 : document.height;
            vistaAnchoAntes = getWidth();
            vistaAltoAntes = getHeight();
            vistaTocada = false;
            if (!tamanoReal) encajarAnimado();
            return;
        }
        if (!hoja && hojaAbierta) {
            hojaAbierta = false;
            if (tamanoReal) return;
            Document d = document;
            boolean vale = !vistaTocada && !realAntes && d != null
                    && d.width == docAnchoAntes && d.height == docAltoAntes
                    && getWidth() == vistaAnchoAntes && getHeight() == vistaAltoAntes;
            if (vale && !autoFitAntes) {
                fitScale = fitScaleAntes;
                autoFit = false;
                animarVista(vistaAntes);
            } else if (vale || autoFit || realAntes) {
                encajarAnimado();
            }
            return;
        }
        if (!cambio || tamanoReal) return;
        if (hojaAbierta ? (!vistaTocada || autoFit) : autoFit) encajarAnimado();
    }

    /** La hoja inferior está abierta (el lienzo está encajado en el hueco de encima). */
    public boolean hojaAbierta() {
        return hojaAbierta;
    }

    public void fit() {
        pararAnimacion(false);
        if (tamanoReal && document != null && document.width > 0 && getWidth() > 0) {
            aplicarTamanoReal();
            return;
        }
        if (!calcularEncaje(viewMatrix)) {
            autoFit = true;
            return;
        }
        autoFit = true;
        invalidate();
    }

    /** Matriz que encaja el documento entero en el hueco visible (false si aún no se puede). */
    private boolean calcularEncaje(Matrix out) {
        Document d = document;
        if (d == null || d.width <= 0 || d.height <= 0 || getWidth() == 0 || getHeight() == 0) return false;
        float m = 10f * densidad;
        float aw = getWidth() - 2 * m;
        float ah = getHeight() - padTop - padBottom - 2 * m;
        // Solo si no queda casi nada libre se usa la pantalla entera.
        boolean entera = ah < 64f * densidad;
        if (entera) ah = getHeight() - 2 * m;
        fitScale = Math.min(aw / d.width, ah / d.height);
        if (fitScale <= 0f) fitScale = 1f;
        float top = entera ? m : padTop + m;
        out.reset();
        out.postScale(fitScale, fitScale);
        out.postTranslate((getWidth() - d.width * fitScale) / 2f,
                top + (ah - d.height * fitScale) / 2f);
        return true;
    }

    private void encajarAnimado() {
        Matrix destino = new Matrix();
        if (!calcularEncaje(destino)) return;
        autoFit = true;
        animarVista(destino);
    }

    /** Lleva la vista a {@code destino} en unos 200 ms con una curva suave. */
    private void animarVista(Matrix destino) {
        pararAnimacion(false);
        float[] a = new float[9];
        float[] b = new float[9];
        viewMatrix.getValues(a);
        destino.getValues(b);
        float dif = 0f;
        for (int i = 0; i < 9; i++) dif = Math.max(dif, Math.abs(a[i] - b[i]) * (i == 2 || i == 5 ? 1f : 400f));
        if (dif < 1f || getWidth() == 0 || !isAttachedToWindow()) {
            viewMatrix.set(destino);
            invalidate();
            return;
        }
        animDesde.set(viewMatrix);
        animHasta.set(destino);
        float[] v = new float[9];
        ValueAnimator an = ValueAnimator.ofFloat(0f, 1f);
        an.setDuration(200);
        an.setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f));
        an.addUpdateListener(x -> {
            if (animVista != x) return;
            float t = (float) x.getAnimatedValue();
            for (int i = 0; i < 9; i++) v[i] = a[i] + (b[i] - a[i]) * t;
            viewMatrix.setValues(v);
            invalidate();
            if (t >= 1f) {
                animVista = null;
                viewMatrix.set(animHasta);
                if (oyente != null) oyente.alTerminarVista();
            }
        });
        animVista = an;
        an.start();
    }

    /** Detiene la animación de la vista; {@code alFinal}: salta a su destino. */
    private void pararAnimacion(boolean alFinal) {
        ValueAnimator an = animVista;
        if (an == null) return;
        animVista = null;
        an.cancel();
        if (alFinal) {
            viewMatrix.set(animHasta);
            invalidate();
        }
    }

    /** Mientras se mantiene pulsado «Original»: la capa seleccionada sin quitar el fondo. */
    public void setVerOriginal(boolean si) {
        if (verOriginal == si) return;
        verOriginal = si;
        invalidate();
    }

    Composicion capturar(boolean fondo, boolean ajustes, boolean lineasParaFondo) {
        Composicion composicion = new Composicion(document, fondo);
        for (Layer l : document.layers) {
            if (!l.visible || (!l.esEmoji() && !l.esCollage()
                    && (l.display == null || l.display.isRecycled()))) continue;
            composicion.anadir(l, l.esCollage() ? (ajustes ? baseFilter : null)
                    : filterFor(l, ajustes, lineasParaFondo));
        }
        return composicion;
    }

    // ------------------------------------------------------------------
    // Dibujo
    // ------------------------------------------------------------------

    /** Dibuja un collage en vivo con su matriz, opacidad y filtro de color. */
    private void dibujarCollage(Canvas canvas, Layer layer, ColorMatrixColorFilter filtro, boolean edicion) {
        Collage c = layer.collage;
        int save = canvas.save();
        canvas.concat(layer.matrix);
        if (layer.opacity < 255 || filtro != null) {
            Paint capa = new Paint();
            capa.setAlpha(layer.opacity);
            capa.setColorFilter(filtro);
            canvas.saveLayer(0, 0, c.ancho, c.alto, capa);
        }
        c.dibujar(canvas, edicion);
        canvas.restoreToCount(save);
    }

    private void dibujarEmoji(Canvas canvas, Layer layer) {
        int save = canvas.save();
        canvas.concat(layer.matrix);
        paint.setAlpha(layer.opacity);
        paint.setColorFilter(baseFilter);
        EmojiCapa.Dibujo efectos = layer.efectoEmoji();
        try {
            if (efectos != null && !efectos.bitmap.isRecycled() && ImageEngine.clave(layer).aEscala(efectos.clave.escala).equals(efectos.clave)) {
                efectos.dibujar(canvas, paint);
            } else {
                if (layer.emojiVista == null) layer.emojiVista = layer.emoji.nuevoDibujo();
                float escala = getViewScale() * EmojiCapa.escala(layer.matrix);
                EmojiCapa.dibujar(layer.emojiVista, canvas, layer.emoji.lado, escala, paint);
            }
        } catch (OutOfMemoryError e) {
            // Si el reintento tampoco cabe, la capa se conserva para el siguiente redibujado.
            layer.emojiVista = null;
        } finally {
            canvas.restoreToCount(save);
        }
    }

    private ColorMatrixColorFilter filterFor(Layer layer, boolean applyAdjustments, boolean lineColorForBg) {
        if (layer.clip != null && layer.clip.filtro != 0) return filtroVideo(layer.clip, applyAdjustments);
        boolean lineOnDark = layer.lineArt && lineColorForBg && document != null
                && isDark(document.bgColor) && !globalInvert;
        if (applyAdjustments) return lineOnDark ? lineFilter : baseFilter;
        return lineOnDark ? invertOnly : null;
    }

    private static ColorMatrix invertMatrix() {
        return new ColorMatrix(new float[]{
                -1, 0, 0, 0, 255,
                0, -1, 0, 0, 255,
                0, 0, -1, 0, 255,
                0, 0, 0, 1, 0
        });
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        Document d = document;
        boolean vacio = d == null || d.layers.isEmpty();
        if (locked && !vacio) {
            canvas.drawColor(d.bgColor);
        } else {
            canvas.drawColor(Tema.NOCHE);
        }
        boolean vistaPrevia = !locked && fondoVista >= 0 && !vacio;
        if (vistaPrevia) {
            // Fondo de vista previa en pantalla (los cuadros no cambian con el zoom).
            RectF r = new RectF(0, 0, d.width, d.height);
            viewMatrix.mapRect(r);
            if (fondoVista == 0) {
                if (damero == null) damero = Tema.pinturaDamero(getContext());
                canvas.drawRect(r, damero);
            } else {
                paint.setColor(io.github.dantendan.calco.ui.HojaRecorte.FONDOS_VISTA[
                        Math.min(fondoVista, io.github.dantendan.calco.ui.HojaRecorte.FONDOS_VISTA.length - 1)]);
                canvas.drawRect(r, paint);
            }
        }
        if (!vacio) {
            canvas.save();
            canvas.concat(viewMatrix);
            // Lo que sale del lienzo no se exporta: tampoco se dibuja.
            canvas.clipRect(0, 0, d.width, d.height);
            if (!locked && !vistaPrevia) {
                paint.setColor(d.bgColor);
                canvas.drawRect(0, 0, d.width, d.height, paint);
            }
            for (Layer layer : d.layers) {
                if (layer.visible && layer.esCollage()) {
                    dibujarCollage(canvas, layer, baseFilter, !locked);
                    continue;
                }
                if (layer.visible && layer.esEmoji()) {
                    dibujarEmoji(canvas, layer);
                    continue;
                }
                Bitmap original = verOriginal && !locked && layer == d.activeLayer() && layer.visible
                        && !layer.esTexto() ? layer.source : null;
                if (original != null && original.isRecycled()) original = null;
                if (original == null
                        && (!layer.visible || layer.display == null || layer.display.isRecycled())) continue;
                paint.setColorFilter(original != null ? baseFilter : filterFor(layer, true, true));
                paint.setAlpha(layer.opacity);
                int save = canvas.save();
                Bitmap vista = layer.vistaClip;
                if (original == null && layer.clip != null && vista != null && !vista.isRecycled()) {
                    // Vídeo reproduciéndose: el fotograma, escalado al tamaño de la portada.
                    layer.matrizDibujo(tmp);
                    tmp.preScale(layer.display.getWidth() / (float) vista.getWidth(),
                            layer.display.getHeight() / (float) vista.getHeight());
                    canvas.concat(tmp);
                    canvas.drawBitmap(vista, 0f, 0f, paint);
                    canvas.restoreToCount(save);
                    continue;
                }
                if (original != null) {
                    // La original, sin máscara de fondo ni contorno (solo vista).
                    tmp.set(layer.matrix);
                    if (layer.escala != 1f) tmp.preScale(1f / layer.escala, 1f / layer.escala);
                } else {
                    layer.matrizDibujo(tmp);
                }
                canvas.concat(tmp);
                canvas.drawBitmap(original != null ? original : layer.display, 0f, 0f, paint);
                canvas.restoreToCount(save);
            }
            paint.setAlpha(255);
            paint.setColorFilter(null);

            if (grid) dibujarRejilla(canvas, d);
            if (!locked) dibujarEdicionCollage(canvas, d);
            canvas.restore();
            if (partes()) dibujarParte(canvas, d);

            if (!locked) {
                RectF r = new RectF(0, 0, d.width, d.height);
                viewMatrix.mapRect(r);
                canvas.drawRect(r, borde);
                Layer sel = d.activeLayer();
                if (marcoVisible && sel != null && sel.width() > 0) dibujarSeleccion(canvas, sel);
                dibujarTrazo(canvas);
            }
        }
        if (tinte != 0) canvas.drawColor(tinte);
        if (regla && !locked) dibujarRegla(canvas);
        if (locked && desbloqueando) dibujarAnillo(canvas);
    }

    private void dibujarRejilla(Canvas canvas, Document d) {
        float scale = Math.max(0.0001f, getViewScale());
        int color;
        switch (gridColor) {
            case 0:
                color = 0x99FFFFFF;
                break;
            case 1:
                color = 0x88000000;
                break;
            case 2:
                color = 0xDD2EC4B6;
                break;
            default:
                color = isDark(d.bgColor) ? 0x55FFFFFF : 0x40000000;
                break;
        }
        gridPaint.setColor(color);
        gridPaint.setStrokeWidth(gridGrosorDp * densidad / scale);
        float cw;
        float ch;
        int cols;
        int filas;
        if (gridCuadrada) {
            cw = ch = Math.min(d.width, d.height) / (float) gridDivisiones;
            cols = (int) Math.ceil(d.width / cw - 0.01f);
            filas = (int) Math.ceil(d.height / ch - 0.01f);
        } else {
            cols = gridColumnas;
            filas = gridFilas;
            cw = d.width / (float) cols;
            ch = d.height / (float) filas;
        }
        for (int i = 1; i < cols; i++) canvas.drawLine(cw * i, 0, cw * i, d.height, gridPaint);
        for (int i = 1; i < filas; i++) canvas.drawLine(0, ch * i, d.width, ch * i, gridPaint);
        if (gridDiagonales) {
            for (int f = 0; f < filas; f++) {
                for (int c = 0; c < cols; c++) {
                    float x0 = c * cw;
                    float y0 = f * ch;
                    float x1 = Math.min(d.width, x0 + cw);
                    float y1 = Math.min(d.height, y0 + ch);
                    canvas.drawLine(x0, y0, x1, y1, gridPaint);
                    canvas.drawLine(x1, y0, x0, y1, gridPaint);
                }
            }
        }
    }

    /** Hojas de calcar por partes: oscurece lo que no es de esta hoja y marca el solape. */
    private void dibujarParte(Canvas canvas, Document d) {
        RectF z = zonaParte();
        RectF dibujo = new RectF(0, 0, d.width, d.height);
        z.intersect(dibujo);
        viewMatrix.mapRect(z);
        partePaint.setStyle(Paint.Style.FILL);
        partePaint.setColor(0xE6141A2E);
        float w = getWidth();
        float h = getHeight();
        canvas.drawRect(0, 0, w, z.top, partePaint);
        canvas.drawRect(0, z.bottom, w, h, partePaint);
        canvas.drawRect(0, z.top, z.left, z.bottom, partePaint);
        canvas.drawRect(z.right, z.top, w, z.bottom, partePaint);
        // Bandas de solape (1 cm) con las hojas vecinas, punteadas.
        float sol = SOLAPE_CM * pxPorCm;
        partePaint.setStyle(Paint.Style.STROKE);
        partePaint.setStrokeWidth(1.5f * densidad);
        partePaint.setColor(0x992EC4B6);
        partePaint.setPathEffect(new DashPathEffect(new float[]{6f * densidad, 6f * densidad}, 0));
        int[] r = rejillaPartes();
        int col = parte % r[0];
        int fila = parte / r[0];
        if (col > 0) canvas.drawLine(z.left + sol, z.top, z.left + sol, z.bottom, partePaint);
        if (col < r[0] - 1) canvas.drawLine(z.right - sol, z.top, z.right - sol, z.bottom, partePaint);
        if (fila > 0) canvas.drawLine(z.left, z.top + sol, z.right, z.top + sol, partePaint);
        if (fila < r[1] - 1) canvas.drawLine(z.left, z.bottom - sol, z.right, z.bottom - sol, partePaint);
        partePaint.setPathEffect(null);
        partePaint.setColor(0xCC2EC4B6);
        canvas.drawRect(z, partePaint);
    }

    /** Regla de 5 cm con marcas cada medio centímetro, para calibrar con una regla de verdad. */
    private void dibujarRegla(Canvas canvas) {
        float largo = 5f * pxPorCm;
        float x0 = (getWidth() - largo) / 2f;
        float y = getHeight() * 0.3f;
        reglaPaint.setStyle(Paint.Style.FILL);
        reglaPaint.setColor(0xF2F4ECDC);
        canvas.drawRoundRect(x0 - 14 * densidad, y - 30 * densidad, x0 + largo + 14 * densidad, y + 34 * densidad,
                10 * densidad, 10 * densidad, reglaPaint);
        reglaPaint.setColor(0xFF141A2E);
        reglaPaint.setStrokeWidth(2f * densidad);
        canvas.drawLine(x0, y, x0 + largo, y, reglaPaint);
        for (int i = 0; i <= 10; i++) {
            float x = x0 + largo * i / 10f;
            float alto = i % 2 == 0 ? 18 * densidad : 9 * densidad;
            reglaPaint.setStrokeWidth((i % 2 == 0 ? 2f : 1.2f) * densidad);
            canvas.drawLine(x, y, x, y - alto, reglaPaint);
        }
        reglaPaint.setTextSize(13 * densidad);
        reglaPaint.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i <= 5; i++) canvas.drawText(String.valueOf(i), x0 + largo * i / 5f, y + 20 * densidad, reglaPaint);
        reglaPaint.setColor(0xFFFF8A3D);
        reglaPaint.setStrokeWidth(3f * densidad);
        canvas.drawLine(x0, y - 26 * densidad, x0, y + 8 * densidad, reglaPaint);
        canvas.drawLine(x0 + largo, y - 26 * densidad, x0 + largo, y + 8 * densidad, reglaPaint);
    }

    /** Ayudas del collage seleccionado: asas de las líneas, hueco en edición y foto arrastrada. */
    private void dibujarEdicionCollage(Canvas canvas, Document d) {
        Layer sel = d.activeLayer();
        if (sel == null || !sel.esCollage()) return;
        Collage c = sel.collage;
        float escala = Math.max(0.0001f, escalaMatriz(sel) * getViewScale());
        int save = canvas.save();
        canvas.concat(sel.matrix);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (huecoEditado >= 0 && capaHueco == sel && huecoEditado < c.numHuecos()) {
            Collage.Hueco h = c.huecos()[huecoEditado];
            int g = canvas.save();
            if (h.angulo != 0) canvas.rotate(h.angulo, h.r.centerX(), h.r.centerY());
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(4f * densidad / escala);
            p.setColor(0xCC000000);
            canvas.drawRect(h.r, p);
            p.setStrokeWidth(2.5f * densidad / escala);
            p.setColor(Tema.TURQUESA);
            canvas.drawRect(h.r, p);
            canvas.restoreToCount(g);
        } else if (modo != ARRASTRE_FOTO) {
            // Asas en las líneas que se pueden arrastrar.
            p.setStyle(Paint.Style.FILL);
            for (Collage.Divisor dv : c.divisores()) {
                float cx = dv.zona.centerX();
                float cy = dv.zona.centerY();
                float l = 14f * densidad / escala;
                float a = 4f * densidad / escala;
                RectF r = dv.vertical ? new RectF(cx - a, cy - l, cx + a, cy + l) : new RectF(cx - l, cy - a, cx + l, cy + a);
                p.setColor(0xAA000000);
                RectF s = new RectF(r);
                s.inset(-1.5f * densidad / escala, -1.5f * densidad / escala);
                canvas.drawRoundRect(s, a * 1.5f, a * 1.5f, p);
                p.setColor(modo == DIVISOR && divisor != null && java.util.Arrays.equals(dv.ruta, divisor.ruta)
                        && dv.indice == divisor.indice ? Tema.NARANJA : 0xFFFFFFFF);
                canvas.drawRoundRect(r, a, a, p);
            }
        }
        if (modo == ARRASTRE_FOTO && arrastrando) {
            if (huecoDestino >= 0 && huecoDestino != huecoOrigen && huecoDestino < c.numHuecos()) {
                Collage.Hueco h = c.huecos()[huecoDestino];
                int g = canvas.save();
                if (h.angulo != 0) canvas.rotate(h.angulo, h.r.centerX(), h.r.centerY());
                p.setStyle(Paint.Style.FILL);
                p.setColor(0x552EC4B6);
                canvas.drawRect(h.r, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(3f * densidad / escala);
                p.setColor(Tema.TURQUESA);
                canvas.drawRect(h.r, p);
                canvas.restoreToCount(g);
            }
            float[] a = enCapa(sel, downX, downY);
            float[] b = enCapa(sel, dedoX, dedoY);
            if (a != null && b != null && huecoOrigen >= 0 && huecoOrigen < c.numHuecos()) {
                Collage.Hueco h = c.huecos()[huecoOrigen];
                float k = 0.55f;
                int g = canvas.saveLayerAlpha(null, 210);
                canvas.translate(b[0], b[1]);
                canvas.scale(k, k);
                canvas.translate(-h.r.centerX(), -h.r.centerY());
                c.dibujarHueco(canvas, huecoOrigen);
                canvas.restoreToCount(g);
            }
        }
        canvas.restoreToCount(save);
    }

    private static float escalaMatriz(Layer l) {
        float[] v = new float[9];
        l.matrix.getValues(v);
        return (float) Math.hypot(v[Matrix.MSCALE_X], v[Matrix.MSKEW_Y]);
    }

    private void dibujarSeleccion(Canvas canvas, Layer sel) {
        float[] p = esquinas(sel);
        ruta.reset();
        ruta.moveTo(p[0], p[1]);
        ruta.lineTo(p[2], p[3]);
        ruta.lineTo(p[4], p[5]);
        ruta.lineTo(p[6], p[7]);
        ruta.close();
        canvas.drawPath(ruta, marcoSombra);
        canvas.drawPath(ruta, marco);
        if (varita) return;
        float r = 7f * densidad;
        for (int i = 0; i < 8; i += 2) {
            canvas.drawCircle(p[i], p[i + 1], r, asa);
            canvas.drawCircle(p[i], p[i + 1], r, asaBorde);
        }
    }

    private void dibujarTrazo(Canvas canvas) {
        if (herramienta == PINCEL && cursorX >= 0) {
            trazoPaint.setStyle(Paint.Style.STROKE);
            trazoPaint.setStrokeWidth(2f * densidad);
            trazoPaint.setColor(0xCCFFFFFF);
            canvas.drawCircle(cursorX, cursorY, pincelDp * densidad / 2f, trazoPaint);
            trazoPaint.setColor(0x99000000);
            canvas.drawCircle(cursorX, cursorY, pincelDp * densidad / 2f + 2f * densidad, trazoPaint);
        }
        if (!trazando || trazoRuta.isEmpty()) return;
        trazoPaint.setStrokeCap(Paint.Cap.ROUND);
        trazoPaint.setStrokeJoin(Paint.Join.ROUND);
        if (herramienta == PINCEL) {
            trazoPaint.setStyle(Paint.Style.STROKE);
            trazoPaint.setStrokeWidth(pincelDp * densidad);
            trazoPaint.setColor((colorTrazo & 0x00FFFFFF) | 0x80000000);
            canvas.drawPath(trazoRuta, trazoPaint);
        } else {
            trazoPaint.setStyle(Paint.Style.FILL);
            trazoPaint.setColor((colorTrazo & 0x00FFFFFF) | 0x40000000);
            canvas.drawPath(trazoRuta, trazoPaint);
            trazoPaint.setStyle(Paint.Style.STROKE);
            trazoPaint.setStrokeWidth(3f * densidad);
            trazoPaint.setColor(0x99000000);
            canvas.drawPath(trazoRuta, trazoPaint);
            trazoPaint.setStrokeWidth(2f * densidad);
            trazoPaint.setColor(colorTrazo);
            canvas.drawPath(trazoRuta, trazoPaint);
        }
    }

    private void dibujarAnillo(Canvas canvas) {
        float prog = Math.min(1f, (SystemClock.uptimeMillis() - desbloqueoDesde) / (float) DESBLOQUEO_MS);
        float r = 46f * densidad;
        canvas.drawCircle(anilloX, anilloY, r + 14f * densidad, anilloFondo);
        RectF oval = new RectF(anilloX - r, anilloY - r, anilloX + r, anilloY + r);
        anillo.setAlpha(70);
        canvas.drawArc(oval, 0, 360, false, anillo);
        anillo.setAlpha(255);
        canvas.drawArc(oval, -90, 360f * prog, false, anillo);
    }

    // ------------------------------------------------------------------
    // Geometría
    // ------------------------------------------------------------------

    private float getViewScale() {
        float[] v = new float[9];
        viewMatrix.getValues(v);
        return Math.abs(v[Matrix.MSCALE_X]);
    }

    /** Esquinas de la capa en coordenadas de pantalla (x0,y0 … x3,y3). */
    private float[] esquinas(Layer l) {
        RectF c = l.contenido();
        float[] p = {c.left, c.top, c.right, c.top, c.right, c.bottom, c.left, c.bottom};
        l.matrix.mapPoints(p);
        viewMatrix.mapPoints(p);
        return p;
    }

    /** Punto de pantalla en coordenadas del bitmap de la capa. */
    private float[] enCapa(Layer l, float x, float y) {
        tmp.set(l.matrix);
        tmp.postConcat(viewMatrix);
        float[] p = {x, y};
        Matrix inv = new Matrix();
        if (!tmp.invert(inv)) return null;
        inv.mapPoints(p);
        return p;
    }

    private float[] screenToDoc(float x, float y) {
        float[] p = {x, y};
        Matrix inv = new Matrix();
        if (viewMatrix.invert(inv)) inv.mapPoints(p);
        return p;
    }

    private boolean dentroDeCapa(Layer l, float x, float y) {
        if (l == null) return false;
        float[] p = enCapa(l, x, y);
        if (p == null) return false;
        float[] c = esquinas(l);
        float lado = (float) Math.hypot(c[2] - c[0], c[3] - c[1]);
        // Margen de unos 8 dp, medido en píxeles de la capa.
        RectF caja = l.contenido();
        float margen = lado > 0 ? 8f * densidad * caja.width() / lado : 0;
        return p[0] >= caja.left - margen && p[1] >= caja.top - margen
                && p[0] <= caja.right + margen && p[1] <= caja.bottom + margen;
    }

    private int esquinaCercana(Layer l, float x, float y) {
        float[] p = esquinas(l);
        float lim = 26f * densidad;
        int mejor = -1;
        float min = lim;
        for (int i = 0; i < 4; i++) {
            float d = (float) Math.hypot(p[i * 2] - x, p[i * 2 + 1] - y);
            if (d < min) {
                min = d;
                mejor = i;
            }
        }
        return mejor;
    }

    /** Capa visible más alta con un píxel opaco cerca del punto, o -1. */
    private int capaEn(float x, float y) {
        Document d = document;
        if (d == null) return -1;
        float r = 10f * densidad;
        float[][] offs = {{0, 0}, {r, 0}, {-r, 0}, {0, r}, {0, -r},
                {r * .7f, r * .7f}, {-r * .7f, r * .7f}, {r * .7f, -r * .7f}, {-r * .7f, -r * .7f}};
        for (int i = d.layers.size() - 1; i >= 0; i--) {
            Layer l = d.layers.get(i);
            if (l.esEmoji()) {
                if (l.visible && l.opacity >= 10 && dentroDeCapa(l, x, y)) return i;
                continue;
            }
            if (l.esCollage()) {
                if (!l.visible || l.opacity < 10) continue;
                float[] p = enCapa(l, x, y);
                if (p != null && p[0] >= 0 && p[1] >= 0 && p[0] <= l.collage.ancho && p[1] <= l.collage.alto) return i;
                continue;
            }
            Bitmap b = l.display;
            if (!l.visible || b == null || b.isRecycled() || l.opacity < 10) continue;
            l.matrizDibujo(tmp);
            tmp.postConcat(viewMatrix);
            Matrix inv = new Matrix();
            if (!tmp.invert(inv)) continue;
            for (float[] o : offs) {
                float[] p = {x + o[0], y + o[1]};
                inv.mapPoints(p);
                int px = (int) p[0];
                int py = (int) p[1];
                if (px < 0 || py < 0 || px >= b.getWidth() || py >= b.getHeight()) continue;
                if ((b.getPixel(px, py) >>> 24) > 24) return i;
            }
        }
        return -1;
    }

    private void applyViewScale(float factor, float fx, float fy) {
        float cur = getViewScale();
        if (cur <= 0f) return;
        float min = fitScale * 0.5f;
        float max = fitScale * 16f;
        float target = Math.max(min, Math.min(max, cur * factor));
        factor = target / cur;
        viewMatrix.postScale(factor, factor, fx, fy);
    }

    private void clampViewTranslation() {
        Document d = document;
        if (d == null) return;
        RectF r = new RectF(0, 0, d.width, d.height);
        viewMatrix.mapRect(r);
        float vw = getWidth();
        float vh = getHeight();
        float keepX = vw * 0.15f;
        float keepY = vh * 0.15f;
        float dx = 0f;
        float dy = 0f;
        if (r.right < keepX) dx = keepX - r.right;
        else if (r.left > vw - keepX) dx = (vw - keepX) - r.left;
        if (r.bottom < keepY) dy = keepY - r.bottom;
        else if (r.top > vh - keepY) dy = (vh - keepY) - r.top;
        if (dx != 0f || dy != 0f) viewMatrix.postTranslate(dx, dy);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        pararAnimacion(true);
        if (autoFit) fit();
    }

    // ------------------------------------------------------------------
    // Gestos
    // ------------------------------------------------------------------

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (locked) {
            gestoBloqueado(e);
            return true;
        }
        Document d = document;
        if (d == null || d.layers.isEmpty()) return true;

        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                pararAnimacion(true);
                float x = e.getX();
                float y = e.getY();
                downX = lastX = x;
                downY = lastY = y;
                movido = false;
                capaCambiada = false;
                id0 = e.getPointerId(0);
                Layer sel = d.activeLayer();
                if ((herramienta == LAZO || herramienta == PINCEL) && sel != null) {
                    modo = TRAZO;
                    empezarTrazo(x, y);
                } else if (varita || sel == null) {
                    modo = VISTA;
                } else if (sel.esCollage() && empezarCollage(sel, x, y)) {
                    // Modo ya elegido: línea, foto o encuadre.
                } else if (esquinaCercana(sel, x, y) >= 0) {
                    modo = ESQUINA;
                    RectF caja = sel.contenido();
                    float[] c = {caja.centerX(), caja.centerY()};
                    sel.matrix.mapPoints(c);
                    viewMatrix.mapPoints(c);
                    centroX = c[0];
                    centroY = c[1];
                } else if (dentroDeCapa(sel, x, y)) {
                    modo = CAPA;
                } else {
                    modo = VISTA;
                }
                if (modo == ESQUINA) empezarIman(sel);
                break;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                if (e.getPointerCount() == 2) {
                    movido = true;
                    if (trazando) cancelarTrazo();
                    id0 = e.getPointerId(0);
                    id1 = e.getPointerId(1);
                    Layer sel = d.activeLayer();
                    float x0 = e.getX(0), y0 = e.getY(0), x1 = e.getX(1), y1 = e.getY(1);
                    if (modo == HUECO) {
                        // Dos dedos en el hueco: zoom de la foto dentro de él.
                        modo = HUECO2;
                        iniciarDos(e);
                        break;
                    }
                    if (modo == DIVISOR || modo == ARRASTRE_FOTO) {
                        if (modo == DIVISOR && sel != null && collageInicio != null) sel.collage = collageInicio;
                        arrastrando = false;
                        cambioCollage = null;
                    }
                    boolean sobre = !varita && sel != null && (dentroDeCapa(sel, x0, y0)
                            || dentroDeCapa(sel, x1, y1)
                            || dentroDeCapa(sel, (x0 + x1) / 2f, (y0 + y1) / 2f));
                    modo = sobre ? CAPA2 : VISTA2;
                    if (sobre) empezarIman(sel);
                    iniciarDos(e);
                }
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                if (modo == VISTA2 || modo == CAPA2) {
                    dosDedos(e);
                    break;
                }
                if (modo == HUECO2) {
                    zoomHueco(e);
                    break;
                }
                int idx = e.findPointerIndex(id0);
                if (idx < 0) idx = 0;
                float x = e.getX(idx);
                float y = e.getY(idx);
                if (modo == TRAZO) {
                    seguirTrazo(x, y);
                    break;
                }
                if (!movido) {
                    if (Math.hypot(x - downX, y - downY) < slop) break;
                    movido = true;
                }
                if (modo == DIVISOR || modo == ARRASTRE_FOTO || modo == HUECO) {
                    moverCollage(x, y);
                    lastX = x;
                    lastY = y;
                    break;
                }
                unDedo(x, y);
                lastX = x;
                lastY = y;
                break;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                int sale = e.getActionIndex();
                if (e.getPointerCount() > 2) {
                    // Quedan al menos dos: se sigue con los dos primeros que no salen.
                    int a = -1;
                    int b = -1;
                    for (int i = 0; i < e.getPointerCount(); i++) {
                        if (i == sale) continue;
                        if (a < 0) a = i;
                        else if (b < 0) b = i;
                    }
                    id0 = e.getPointerId(a);
                    id1 = e.getPointerId(b);
                    iniciarDos(e);
                } else {
                    int queda = sale == 0 ? 1 : 0;
                    id0 = e.getPointerId(queda);
                    lastX = e.getX(queda);
                    lastY = e.getY(queda);
                    if (modo == CAPA2) modo = CAPA;
                    else if (modo == VISTA2) modo = VISTA;
                    else if (modo == HUECO2) modo = HUECO;
                }
                break;
            }
            case MotionEvent.ACTION_UP: {
                if (modo == TRAZO) {
                    terminarTrazo();
                } else if (!movido) {
                    toque(e.getX(), e.getY());
                } else if (modo == ARRASTRE_FOTO) {
                    soltarFoto();
                }
                terminarGesto();
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                if (trazando) cancelarTrazo();
                if ((modo == DIVISOR || modo == HUECO || modo == HUECO2) && collageInicio != null) {
                    Layer sel = d.activeLayer();
                    if (sel != null && sel.esCollage()) sel.collage = collageInicio;
                    cambioCollage = null;
                }
                terminarGesto();
                break;
        }
        return true;
    }

    // ------------------------------------------------------------------
    // Lazo y pincel
    // ------------------------------------------------------------------

    private void empezarTrazo(float x, float y) {
        trazando = true;
        trazoPuntos.clear();
        trazoRuta.reset();
        trazoRuta.moveTo(x, y);
        anadirPunto(x, y);
        cursorX = x;
        cursorY = y;
        invalidate();
    }

    private void seguirTrazo(float x, float y) {
        if (!trazando) return;
        int n = trazoPuntos.size();
        if (n >= 2) {
            float[] ultimo = docAPantalla(trazoPuntos.get(n - 2), trazoPuntos.get(n - 1));
            if (Math.hypot(x - ultimo[0], y - ultimo[1]) < 2f * densidad) return;
        }
        trazoRuta.lineTo(x, y);
        anadirPunto(x, y);
        cursorX = x;
        cursorY = y;
        invalidate();
    }

    private void anadirPunto(float x, float y) {
        float[] p = screenToDoc(x, y);
        trazoPuntos.add(p[0]);
        trazoPuntos.add(p[1]);
    }

    private float[] docAPantalla(float x, float y) {
        float[] p = {x, y};
        viewMatrix.mapPoints(p);
        return p;
    }

    private void terminarTrazo() {
        if (!trazando) return;
        trazando = false;
        cursorX = cursorY = -1;
        int n = trazoPuntos.size();
        boolean vale = herramienta == PINCEL ? n >= 2 : n >= 6;
        float[] pts = new float[n];
        for (int i = 0; i < n; i++) pts[i] = trazoPuntos.get(i);
        trazoPuntos.clear();
        trazoRuta.reset();
        invalidate();
        if (vale && oyente != null) {
            float radio = pincelDp * densidad / 2f / Math.max(0.0001f, getViewScale());
            oyente.alTrazo(pts, radio);
        }
    }

    private void cancelarTrazo() {
        trazando = false;
        cursorX = cursorY = -1;
        trazoPuntos.clear();
        trazoRuta.reset();
        invalidate();
    }

    // ------------------------------------------------------------------
    // Imán de giro a 0/90/180/270° (±4°)
    // ------------------------------------------------------------------

    private static float anguloDe(Layer l) {
        float[] v = new float[9];
        l.matrix.getValues(v);
        return (float) Math.toDegrees(Math.atan2(v[Matrix.MSKEW_Y], v[Matrix.MSCALE_X]));
    }

    private void empezarIman(Layer l) {
        if (l == null) return;
        anguloLibre = anguloDe(l);
        imanPegado = Math.abs(normalizar(anguloLibre - Math.round(anguloLibre / 90f) * 90f)) < 0.01f;
    }

    private static float normalizar(float a) {
        while (a > 180f) a -= 360f;
        while (a < -180f) a += 360f;
        return a;
    }

    /** Gira la capa {@code dAng} grados alrededor de (px, py) con imán a los ángulos rectos. */
    private void girarConIman(Layer l, float dAng, float px, float py) {
        anguloLibre = normalizar(anguloLibre + dAng);
        float recto = Math.round(anguloLibre / 90f) * 90f;
        boolean pega = Math.abs(normalizar(anguloLibre - recto)) <= 4f;
        float destino = pega ? recto : anguloLibre;
        float delta = normalizar(destino - anguloDe(l));
        if (delta != 0f) l.matrix.postRotate(delta, px, py);
        if (pega && !imanPegado) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        imanPegado = pega;
    }

    // ------------------------------------------------------------------
    // Collage: líneas, intercambio de fotos y encuadre dentro del hueco
    // ------------------------------------------------------------------

    /** Elige el modo al tocar un collage seleccionado. False si es un gesto normal de capa. */
    private boolean empezarCollage(Layer sel, float x, float y) {
        Collage c = sel.collage;
        float[] p = enCapa(sel, x, y);
        if (p == null) return false;
        collageInicio = c;
        inicioCollage = p;
        dedoX = x;
        dedoY = y;
        arrastrando = false;
        cambioCollage = null;
        if (huecoEditado >= 0 && capaHueco == sel && !huecoValido()) setHuecoEditado(null, -1);
        if (huecoEditado >= 0 && capaHueco == sel) {
            if (c.huecoEn(p[0], p[1]) == huecoEditado && c.fotoEn(huecoEditado) != null) {
                modo = HUECO;
                return true;
            }
            return false;
        }
        if (esquinaCercana(sel, x, y) >= 0) return false;
        float escala = Math.max(0.0001f, escalaMatriz(sel) * getViewScale());
        Collage.Divisor dv = c.divisorEn(p[0], p[1], 14f * densidad / escala);
        if (dv != null) {
            modo = DIVISOR;
            divisor = dv;
            return true;
        }
        int h = c.huecoEn(p[0], p[1]);
        if (h >= 0 && c.fotoEn(h) != null && c.numHuecos() > 1) {
            modo = ARRASTRE_FOTO;
            huecoOrigen = h;
            huecoDestino = -1;
            return true;
        }
        return false;
    }

    private void moverCollage(float x, float y) {
        Layer sel = document.activeLayer();
        if (sel == null || !sel.esCollage() || collageInicio == null) return;
        float[] p = enCapa(sel, x, y);
        if (p == null) return;
        dedoX = x;
        dedoY = y;
        if (modo == DIVISOR) {
            float delta = divisor.vertical ? p[0] - inicioCollage[0] : p[1] - inicioCollage[1];
            sel.collage = collageInicio.moverDivisor(divisor, delta);
            cambioCollage = "Tamaño de los huecos";
        } else if (modo == ARRASTRE_FOTO) {
            arrastrando = true;
            huecoDestino = sel.collage.huecoEn(p[0], p[1]);
        } else if (modo == HUECO) {
            float[] q = enCapa(sel, lastX, lastY);
            if (q == null) return;
            Collage c = sel.collage;
            if (c == null || capaHueco != sel || !huecoValido()) {
                setHuecoEditado(null, -1);
                return;
            }
            Collage.Hueco h = c.huecos()[huecoEditado];
            float[] a = Collage.local(h, q[0], q[1]);
            float[] b = Collage.local(h, p[0], p[1]);
            Collage.Foto f = c.fotoEn(huecoEditado);
            if (f == null) return;
            sel.collage = c.conAjuste(huecoEditado,
                    Collage.moverEncuadre(h, f, c.ajusteEn(huecoEditado), b[0] - a[0], b[1] - a[1]));
            cambioCollage = "Encuadre de la foto";
        }
        invalidate();
    }

    private void zoomHueco(MotionEvent e) {
        int i0 = e.findPointerIndex(id0);
        int i1 = e.findPointerIndex(id1);
        Layer sel = document.activeLayer();
        if (i0 < 0 || i1 < 0 || sel == null || !sel.esCollage() || huecoEditado < 0) return;
        float x0 = e.getX(i0), y0 = e.getY(i0), x1 = e.getX(i1), y1 = e.getY(i1);
        float dist = (float) Math.hypot(x1 - x0, y1 - y0);
        float factor = prevDist > 8 * densidad && dist > 8 * densidad ? dist / prevDist : 1f;
        Collage c = sel.collage;
        if (c == null || capaHueco != sel || !huecoValido()) return;
        Collage.Ajuste a = c.ajusteEn(huecoEditado);
        sel.collage = c.conAjuste(huecoEditado, new Collage.Ajuste(a.zoom * factor, a.dx, a.dy));
        cambioCollage = "Encuadre de la foto";
        prevDist = dist;
        prevMidX = (x0 + x1) / 2f;
        prevMidY = (y0 + y1) / 2f;
        movido = true;
        invalidate();
    }

    private void soltarFoto() {
        Layer sel = document.activeLayer();
        if (sel == null || !sel.esCollage() || !arrastrando) return;
        if (huecoDestino >= 0 && huecoDestino != huecoOrigen) {
            sel.collage = sel.collage.intercambiar(huecoOrigen, huecoDestino);
            cambioCollage = "Intercambiar fotos";
        }
    }

    private void terminarGesto() {
        if (cambioCollage != null) {
            String etiqueta = cambioCollage;
            cambioCollage = null;
            if (oyente != null) oyente.alTerminarCollage(etiqueta);
        }
        arrastrando = false;
        huecoOrigen = huecoDestino = -1;
        collageInicio = null;
        divisor = null;
        boolean vista = (modo == VISTA || modo == VISTA2) && movido;
        if (modo == VISTA || modo == VISTA2) clampViewTranslation();
        if (vista && oyente != null) oyente.alTerminarVista();
        modo = NADA;
        id0 = id1 = -1;
        invalidate();
        if (capaCambiada) {
            capaCambiada = false;
            if (oyente != null) oyente.alTerminarGesto();
        }
    }

    private void unDedo(float x, float y) {
        Layer sel = document.activeLayer();
        if (modo == CAPA && sel != null) {
            float[] cur = screenToDoc(x, y);
            float[] prev = screenToDoc(lastX, lastY);
            sel.matrix.postTranslate(cur[0] - prev[0], cur[1] - prev[1]);
            capaCambiada = true;
        } else if (modo == ESQUINA && sel != null) {
            float vx0 = lastX - centroX;
            float vy0 = lastY - centroY;
            float vx1 = x - centroX;
            float vy1 = y - centroY;
            float d0 = (float) Math.hypot(vx0, vy0);
            float d1 = (float) Math.hypot(vx1, vy1);
            if (d0 > 4 * densidad && d1 > 4 * densidad) {
                float factor = limitarEscala(sel, d1 / d0);
                float ang = (float) Math.toDegrees(Math.atan2(vy1, vx1) - Math.atan2(vy0, vx0));
                float[] c = screenToDoc(centroX, centroY);
                sel.matrix.postScale(factor, factor, c[0], c[1]);
                girarConIman(sel, ang, c[0], c[1]);
                capaCambiada = true;
            }
        } else {
            viewMatrix.postTranslate(x - lastX, y - lastY);
            autoFit = false;
            if (hojaAbierta) vistaTocada = true;
        }
        invalidate();
    }

    private void iniciarDos(MotionEvent e) {
        int i0 = e.findPointerIndex(id0);
        int i1 = e.findPointerIndex(id1);
        if (i0 < 0 || i1 < 0) return;
        float x0 = e.getX(i0), y0 = e.getY(i0), x1 = e.getX(i1), y1 = e.getY(i1);
        prevMidX = (x0 + x1) / 2f;
        prevMidY = (y0 + y1) / 2f;
        prevDist = (float) Math.hypot(x1 - x0, y1 - y0);
        prevAng = (float) Math.toDegrees(Math.atan2(y1 - y0, x1 - x0));
    }

    private void dosDedos(MotionEvent e) {
        int i0 = e.findPointerIndex(id0);
        int i1 = e.findPointerIndex(id1);
        if (i0 < 0 || i1 < 0) return;
        float x0 = e.getX(i0), y0 = e.getY(i0), x1 = e.getX(i1), y1 = e.getY(i1);
        float midX = (x0 + x1) / 2f;
        float midY = (y0 + y1) / 2f;
        float dist = (float) Math.hypot(x1 - x0, y1 - y0);
        float ang = (float) Math.toDegrees(Math.atan2(y1 - y0, x1 - x0));
        float factor = prevDist > 8 * densidad && dist > 8 * densidad ? dist / prevDist : 1f;
        float dAng = ang - prevAng;
        if (dAng > 180) dAng -= 360;
        if (dAng < -180) dAng += 360;

        Layer sel = document.activeLayer();
        if (modo == CAPA2 && sel != null) {
            float[] m = screenToDoc(midX, midY);
            float[] pm = screenToDoc(prevMidX, prevMidY);
            sel.matrix.postTranslate(m[0] - pm[0], m[1] - pm[1]);
            float f = limitarEscala(sel, factor);
            sel.matrix.postScale(f, f, m[0], m[1]);
            girarConIman(sel, dAng, m[0], m[1]);
            capaCambiada = true;
        } else {
            applyViewScale(factor, midX, midY);
            viewMatrix.postTranslate(midX - prevMidX, midY - prevMidY);
            autoFit = false;
            if (hojaAbierta) vistaTocada = true;
        }
        prevMidX = midX;
        prevMidY = midY;
        prevDist = dist;
        prevAng = ang;
        invalidate();
    }

    /** Evita que una capa se haga diminuta (menos de 24 dp) o enorme. */
    private float limitarEscala(Layer l, float factor) {
        float[] c = esquinas(l);
        float lado = Math.max((float) Math.hypot(c[2] - c[0], c[3] - c[1]),
                (float) Math.hypot(c[6] - c[0], c[7] - c[1]));
        if (factor < 1f && lado * factor < 24f * densidad) return 1f;
        if (factor > 1f && lado * factor > 40f * Math.max(getWidth(), getHeight())) return 1f;
        return factor;
    }

    private void toque(float x, float y) {
        long ahora = SystemClock.uptimeMillis();
        boolean doble = ahora - ultimoToque < ViewConfiguration.getDoubleTapTimeout()
                && Math.hypot(x - ultimoX, y - ultimoY) < 40f * densidad;
        ultimoToque = doble ? 0 : ahora;
        ultimoX = x;
        ultimoY = y;
        if (oyente == null) return;

        if (herramienta == VARITA) {
            float[] p = screenToDoc(x, y);
            oyente.alTocarVarita(p[0], p[1]);
            return;
        }
        int hit = capaEn(x, y);
        Layer sel = document.activeLayer();
        if (huecoEditado >= 0) {
            boolean dentro = false;
            if (sel != null && sel == capaHueco && sel.esCollage()) {
                float[] p = enCapa(sel, x, y);
                dentro = p != null && sel.collage.huecoEn(p[0], p[1]) == huecoEditado;
            }
            if (!dentro) {
                oyente.alSalirHueco();
                return;
            }
        }
        if (sel != null && sel.esCollage() && hit == document.active) {
            float[] p = enCapa(sel, x, y);
            int h = p == null ? -1 : sel.collage.huecoEn(p[0], p[1]);
            if (h >= 0 && doble) {
                oyente.alDobleToqueHueco(hit, h);
                return;
            }
            if (h >= 0 && sel.collage.fotoEn(h) == null) {
                oyente.alTocarHuecoVacio(hit, h);
                return;
            }
        }
        if (hit < 0 && doble && sel != null && sel.esTexto() && dentroDeCapa(sel, x, y)) hit = document.active;
        if (hit >= 0) {
            if (hit != document.active) oyente.alSeleccionar(hit);
            else if (doble && document.layers.get(hit).esTexto()) oyente.alDobleToqueTexto(hit);
        } else if (sel != null && dentroDeCapa(sel, x, y)) {
            // Un toque en un hueco de la capa seleccionada no la suelta.
            return;
        } else {
            if (sel != null) oyente.alSeleccionar(-1);
            if (doble) {
                if (hojaAbierta) vistaTocada = true;
                fit();
            }
        }
    }

    // ------------------------------------------------------------------
    // Bloqueo: con el desbloqueo táctil activado, dos dedos quietos durante 3 s
    // ------------------------------------------------------------------

    public void setDesbloqueoTactil(boolean si) {
        desbloqueoTactil = si;
        if (!si) cancelarDesbloqueo();
    }

    private void gestoBloqueado(MotionEvent e) {
        // Por defecto el tacto no desbloquea: la mano y el lápiz sobre el folio lo activaban sin querer.
        if (!desbloqueoTactil) return;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_POINTER_DOWN:
                if (e.getPointerCount() == 2) {
                    desId0 = e.getPointerId(0);
                    desId1 = e.getPointerId(1);
                    desbloqueoInicio[0] = e.getX(0);
                    desbloqueoInicio[1] = e.getY(0);
                    desbloqueoInicio[2] = e.getX(1);
                    desbloqueoInicio[3] = e.getY(1);
                    anilloX = (e.getX(0) + e.getX(1)) / 2f;
                    anilloY = (e.getY(0) + e.getY(1)) / 2f;
                    desbloqueoDesde = SystemClock.uptimeMillis();
                    desbloqueando = true;
                    removeCallbacks(tic);
                    postOnAnimation(tic);
                } else {
                    cancelarDesbloqueo();
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (!desbloqueando) break;
                if (e.getPointerCount() != 2) {
                    cancelarDesbloqueo();
                    break;
                }
                int i0 = e.findPointerIndex(desId0);
                int i1 = e.findPointerIndex(desId1);
                float lim = 28f * densidad;
                if (i0 < 0 || i1 < 0
                        || Math.hypot(e.getX(i0) - desbloqueoInicio[0], e.getY(i0) - desbloqueoInicio[1]) > lim
                        || Math.hypot(e.getX(i1) - desbloqueoInicio[2], e.getY(i1) - desbloqueoInicio[3]) > lim) {
                    cancelarDesbloqueo();
                }
                break;
            case MotionEvent.ACTION_DOWN:
                break;
            default:
                cancelarDesbloqueo();
                break;
        }
    }

    private void cancelarDesbloqueo() {
        if (desbloqueando) {
            desbloqueando = false;
            invalidate();
        }
        removeCallbacks(tic);
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelarDesbloqueo();
        pararAnimacion(true);
        super.onDetachedFromWindow();
    }

    private static boolean isDark(int color) {
        int lum = (((color >> 16) & 255) * 299 + ((color >> 8) & 255) * 587 + (color & 255) * 114) / 1000;
        return lum < 128;
    }
}
