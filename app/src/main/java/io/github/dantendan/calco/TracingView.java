package io.github.dantendan.calco;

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
    private Oyente oyente;

    private boolean globalInvert;
    private ColorMatrixColorFilter baseFilter;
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

    // Desbloqueo con dos dedos.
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
        document = doc;
        autoFit = true;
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
        baseFilter = matrix == null ? null : new ColorMatrixColorFilter(matrix);
        ColorMatrix line = matrix == null ? new ColorMatrix() : new ColorMatrix(matrix);
        line.postConcat(invertMatrix());
        lineFilter = new ColorMatrixColorFilter(line);
        invertOnly = new ColorMatrixColorFilter(invertMatrix());
        invalidate();
    }

    public void setLocked(boolean value) {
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

    private boolean marcoVisible = true;

    /** Muestra u oculta el marco de selección (p. ej. con la hoja de Exportar). */
    public void setMarcoVisible(boolean v) {
        if (marcoVisible == v) return;
        marcoVisible = v;
        invalidate();
    }

    /** Herramienta de toque: varita, lazo o pincel (o ninguna). */
    public void setHerramienta(int h) {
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
        if (top == padTop && bottom == padBottom) return;
        padTop = top;
        padBottom = bottom;
        if (autoFit) fit();
    }

    public void fit() {
        Document d = document;
        if (d == null || d.width <= 0 || d.height <= 0 || getWidth() == 0 || getHeight() == 0) {
            autoFit = true;
            return;
        }
        float m = 10f * densidad;
        float aw = getWidth() - 2 * m;
        float ah = getHeight() - padTop - padBottom - 2 * m;
        if (ah < getHeight() * 0.3f) ah = getHeight() - 2 * m;
        fitScale = Math.min(aw / d.width, ah / d.height);
        if (fitScale <= 0f) fitScale = 1f;
        float top = ah == getHeight() - 2 * m ? m : padTop + m;
        viewMatrix.reset();
        viewMatrix.postScale(fitScale, fitScale);
        viewMatrix.postTranslate((getWidth() - d.width * fitScale) / 2f,
                top + (ah - d.height * fitScale) / 2f);
        autoFit = true;
        invalidate();
    }

    /**
     * Compone las capas en un bitmap. No incluye el zoom/arrastre de la vista.
     *
     * @param withBackground   pinta el color de fondo del documento
     * @param applyAdjustments aplica saturación/contraste/brillo/invertir
     * @param lineColorForBg   pone las líneas en blanco si el fondo es oscuro
     */
    public Bitmap renderComposite(boolean withBackground, boolean applyAdjustments, boolean lineColorForBg) {
        Document d = document;
        if (d == null || d.width <= 0 || d.height <= 0) return null;
        Bitmap out = Bitmap.createBitmap(d.width, d.height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        if (withBackground) canvas.drawColor(d.bgColor);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        Matrix m = new Matrix();
        for (Layer layer : d.layers) {
            if (!layer.visible || layer.display == null || layer.display.isRecycled()) continue;
            p.setColorFilter(filterFor(layer, applyAdjustments, lineColorForBg));
            p.setAlpha(layer.opacity);
            int save = canvas.save();
            layer.matrizDibujo(m);
            canvas.concat(m);
            canvas.drawBitmap(layer.display, 0f, 0f, p);
            canvas.restoreToCount(save);
        }
        return out;
    }

    // ------------------------------------------------------------------
    // Dibujo
    // ------------------------------------------------------------------

    private ColorMatrixColorFilter filterFor(Layer layer, boolean applyAdjustments, boolean lineColorForBg) {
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
        if (!vacio) {
            canvas.save();
            canvas.concat(viewMatrix);
            // Lo que sale del lienzo no se exporta: tampoco se dibuja.
            canvas.clipRect(0, 0, d.width, d.height);
            if (!locked) {
                paint.setColor(d.bgColor);
                canvas.drawRect(0, 0, d.width, d.height, paint);
            }
            for (Layer layer : d.layers) {
                if (!layer.visible || layer.display == null || layer.display.isRecycled()) continue;
                paint.setColorFilter(filterFor(layer, true, true));
                paint.setAlpha(layer.opacity);
                int save = canvas.save();
                layer.matrizDibujo(tmp);
                canvas.concat(tmp);
                canvas.drawBitmap(layer.display, 0f, 0f, paint);
                canvas.restoreToCount(save);
            }
            paint.setAlpha(255);
            paint.setColorFilter(null);

            if (grid) {
                float scale = Math.max(0.0001f, getViewScale());
                gridPaint.setColor(isDark(d.bgColor) ? 0x55FFFFFF : 0x40000000);
                gridPaint.setStrokeWidth(1.2f / scale);
                for (int i = 1; i < 8; i++) {
                    float x = d.width * i / 8f;
                    float y = d.height * i / 8f;
                    canvas.drawLine(x, 0, x, d.height, gridPaint);
                    canvas.drawLine(0, y, d.width, y, gridPaint);
                }
            }
            canvas.restore();

            if (!locked) {
                RectF r = new RectF(0, 0, d.width, d.height);
                viewMatrix.mapRect(r);
                canvas.drawRect(r, borde);
                Layer sel = d.activeLayer();
                if (marcoVisible && sel != null && sel.width() > 0) dibujarSeleccion(canvas, sel);
                dibujarTrazo(canvas);
            }
        }
        if (locked && desbloqueando) dibujarAnillo(canvas);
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
                }
                break;
            }
            case MotionEvent.ACTION_UP: {
                if (modo == TRAZO) {
                    terminarTrazo();
                } else if (!movido) {
                    toque(e.getX(), e.getY());
                }
                terminarGesto();
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                if (trazando) cancelarTrazo();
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

    private void terminarGesto() {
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
        if (hit < 0 && doble && sel != null && sel.esTexto() && dentroDeCapa(sel, x, y)) hit = document.active;
        if (hit >= 0) {
            if (hit != document.active) oyente.alSeleccionar(hit);
            else if (doble && document.layers.get(hit).esTexto()) oyente.alDobleToqueTexto(hit);
        } else if (sel != null && dentroDeCapa(sel, x, y)) {
            // Un toque en un hueco de la capa seleccionada no la suelta.
            return;
        } else {
            if (sel != null) oyente.alSeleccionar(-1);
            if (doble) fit();
        }
    }

    // ------------------------------------------------------------------
    // Bloqueo: solo dos dedos quietos durante 3 s
    // ------------------------------------------------------------------

    private void gestoBloqueado(MotionEvent e) {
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
        super.onDetachedFromWindow();
    }

    private static boolean isDark(int color) {
        int lum = (((color >> 16) & 255) * 299 + ((color >> 8) & 255) * 587 + (color & 255) * 114) / 1000;
        return lum < 128;
    }
}
