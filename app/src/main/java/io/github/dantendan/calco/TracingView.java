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
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * Lienzo de calco por capas: dibuja el documento (fondo + capas), permite
 * zoom/arrastre de la vista o de la capa activa, rejilla y bloqueo del tacto.
 */
public class TracingView extends View {

    public interface OnImageTapListener {
        void onImageTap(float x, float y);
    }

    private final Matrix viewMatrix = new Matrix();
    private final Matrix inverseView = new Matrix();
    private final Matrix tmpInverse = new Matrix();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;
    private Runnable pendingTap;

    private Document document;
    private float fitScale = 1f;
    private boolean autoFit = true;
    private boolean locked = false;
    private boolean grid = false;
    private Layer gestureLayer;
    private boolean layerMode = false;
    private OnImageTapListener tapListener;

    private ColorMatrix adjustment;
    private boolean globalInvert;
    private ColorMatrixColorFilter baseFilter;
    private ColorMatrixColorFilter lineFilter;
    private ColorMatrixColorFilter invertOnly;

    private float lastX;
    private float lastY;

    public TracingView(Context context) {
        this(context, null);
    }

    public TracingView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setClickable(true);
        setFocusable(true);

        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setColor(0xFFFFC857);

        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                if (locked || document == null) return false;
                autoFit = false;
                if (layerMode && gestureLayer != null) {
                    float[] p = screenToDoc(detector.getFocusX(), detector.getFocusY());
                    gestureLayer.matrix.postScale(detector.getScaleFactor(), detector.getScaleFactor(), p[0], p[1]);
                    invalidate();
                } else {
                    applyViewScale(detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                }
                return true;
            }
        });

        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                if (locked || document == null || tapListener == null) return false;
                float[] pt = {e.getX(), e.getY()};
                if (!viewMatrix.invert(inverseView)) return false;
                inverseView.mapPoints(pt);
                if (pt[0] >= 0 && pt[1] >= 0 && pt[0] < document.width && pt[1] < document.height) {
                    final float ix = pt[0];
                    final float iy = pt[1];
                    cancelPendingTap();
                    pendingTap = () -> {
                        pendingTap = null;
                        if (!locked && tapListener != null) tapListener.onImageTap(ix, iy);
                    };
                    handler.postDelayed(pendingTap, ViewConfiguration.getDoubleTapTimeout() + 40L);
                    return true;
                }
                return false;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                cancelPendingTap();
                if (locked || document == null) return false;
                if (getViewScale() > fitScale * 1.5f) {
                    fit();
                } else {
                    zoomViewTo(fitScale * 2.5f, e.getX(), e.getY());
                }
                return true;
            }
        });
    }

    // ------------------------------------------------------------------
    // Documento y capas
    // ------------------------------------------------------------------

    public void setDocument(Document doc) {
        document = doc;
        autoFit = true;
        if (doc != null && getWidth() > 0) {
            fit();
        }
        invalidate();
    }

    public Document getDocument() {
        return document;
    }

    public void refresh() {
        invalidate();
    }

    public boolean hasContent() {
        return document != null && document.hasContent();
    }

    public void setLayerGestureTarget(Layer layer, boolean enabled) {
        gestureLayer = layer;
        layerMode = enabled;
        invalidate();
    }

    public void setCanvasColor(int color) {
        if (document != null) {
            document.bgColor = color;
        }
        invalidate();
    }

    public int getCanvasColor() {
        return document == null ? Color.WHITE : document.bgColor;
    }

    /** Matriz global de color; el blanco de las líneas se decide al dibujar. */
    public void setAdjustments(ColorMatrix matrix, boolean invertGlobal) {
        adjustment = matrix == null ? null : new ColorMatrix(matrix);
        globalInvert = invertGlobal;
        baseFilter = matrix == null ? null : new ColorMatrixColorFilter(matrix);

        ColorMatrix line = matrix == null ? new ColorMatrix() : new ColorMatrix(matrix);
        line.postConcat(invertMatrix());
        lineFilter = new ColorMatrixColorFilter(line);
        invertOnly = new ColorMatrixColorFilter(invertMatrix());
        invalidate();
    }

    public void setTapListener(OnImageTapListener l) {
        tapListener = l;
    }

    public void setLocked(boolean value) {
        locked = value;
        if (locked) cancelPendingTap();
        if (!locked) requestFocus();
    }

    public boolean isLocked() {
        return locked;
    }

    public void setGridEnabled(boolean value) {
        grid = value;
        invalidate();
    }

    public boolean isGridEnabled() {
        return grid;
    }

    public void fit() {
        if (document == null || document.width <= 0 || document.height <= 0
                || getWidth() == 0 || getHeight() == 0) {
            autoFit = true;
            return;
        }
        float sx = (float) getWidth() / document.width;
        float sy = (float) getHeight() / document.height;
        fitScale = Math.min(sx, sy);
        if (fitScale <= 0f) fitScale = 1f;
        viewMatrix.reset();
        viewMatrix.postScale(fitScale, fitScale);
        viewMatrix.postTranslate(
                (getWidth() - document.width * fitScale) / 2f,
                (getHeight() - document.height * fitScale) / 2f);
        autoFit = true;
        invalidate();
    }

    /**
     * Compone las capas en un bitmap. No incluye el zoom/arrastre de la vista.
     *
     * @param withBackground      pinta el color de fondo del documento
     * @param applyAdjustments    aplica saturación/contraste/brillo/invertir
     * @param lineColorForBg      pone las líneas en blanco si el fondo es oscuro
     */
    public Bitmap renderComposite(boolean withBackground, boolean applyAdjustments, boolean lineColorForBg) {
        Document d = document;
        if (d == null || d.width <= 0 || d.height <= 0) return null;
        Bitmap out = Bitmap.createBitmap(d.width, d.height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        if (withBackground) canvas.drawColor(d.bgColor);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        for (Layer layer : d.layers) {
            if (!layer.visible || layer.display == null) continue;
            p.setColorFilter(filterFor(layer, applyAdjustments, lineColorForBg));
            p.setAlpha(layer.opacity);
            int save = canvas.save();
            canvas.concat(layer.matrix);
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
        if (applyAdjustments) {
            return lineOnDark ? lineFilter : baseFilter;
        }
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
        if (d == null) return;

        canvas.drawColor(d.bgColor);
        canvas.save();
        canvas.concat(viewMatrix);

        for (Layer layer : d.layers) {
            if (!layer.visible || layer.display == null) continue;
            paint.setColorFilter(filterFor(layer, true, true));
            paint.setAlpha(layer.opacity);
            int save = canvas.save();
            canvas.concat(layer.matrix);
            canvas.drawBitmap(layer.display, 0f, 0f, paint);
            canvas.restoreToCount(save);
        }
        paint.setAlpha(255);
        paint.setColorFilter(null);

        if (!locked && layerMode && gestureLayer != null && gestureLayer.display != null) {
            float scale = Math.max(0.0001f, getViewScale());
            edgePaint.setStrokeWidth(1.6f / scale);
            edgePaint.setPathEffect(new DashPathEffect(new float[]{9f / scale, 6f / scale}, 0));
            int save = canvas.save();
            canvas.concat(gestureLayer.matrix);
            canvas.drawRect(0f, 0f, gestureLayer.display.getWidth(),
                    gestureLayer.display.getHeight(), edgePaint);
            canvas.restoreToCount(save);
        }

        if (grid) {
            float scale = Math.max(0.0001f, getViewScale());
            int lum = (((d.bgColor >> 16) & 255) * 299
                    + ((d.bgColor >> 8) & 255) * 587
                    + (d.bgColor & 255) * 114) / 1000;
            gridPaint.setColor(lum < 128 ? 0x55FFFFFF : 0x40000000);
            gridPaint.setStrokeWidth(1.2f / scale);
            for (int i = 1; i < 8; i++) {
                float x = d.width * i / 8f;
                float y = d.height * i / 8f;
                canvas.drawLine(x, 0, x, d.height, gridPaint);
                canvas.drawLine(0, y, d.width, y, gridPaint);
            }
        }
        canvas.restore();
    }

    // ------------------------------------------------------------------
    // Gestos
    // ------------------------------------------------------------------

    private float getViewScale() {
        float[] v = new float[9];
        viewMatrix.getValues(v);
        return Math.abs(v[Matrix.MSCALE_X]);
    }

    private void applyViewScale(float factor, float fx, float fy) {
        float cur = getViewScale();
        if (cur <= 0f) return;
        float min = fitScale * 0.55f;
        float max = fitScale * 16f;
        float target = Math.max(min, Math.min(max, cur * factor));
        factor = target / cur;
        viewMatrix.postScale(factor, factor, fx, fy);
        clampViewTranslation();
        invalidate();
    }

    private void zoomViewTo(float targetScale, float fx, float fy) {
        float cur = getViewScale();
        if (cur <= 0f || targetScale <= 0f) return;
        viewMatrix.postScale(targetScale / cur, targetScale / cur, fx, fy);
        clampViewTranslation();
        invalidate();
    }

    private void clampViewTranslation() {
        Document d = document;
        if (d == null) return;
        RectF r = new RectF(0, 0, d.width, d.height);
        viewMatrix.mapRect(r);
        float vw = getWidth();
        float vh = getHeight();
        float keepX = vw * 0.12f;
        float keepY = vh * 0.12f;
        float dx = 0f;
        float dy = 0f;
        if (r.right < keepX) dx = keepX - r.right;
        else if (r.left > vw - keepX) dx = (vw - keepX) - r.left;
        if (r.bottom < keepY) dy = keepY - r.bottom;
        else if (r.top > vh - keepY) dy = (vh - keepY) - r.top;
        if (dx != 0f || dy != 0f) viewMatrix.postTranslate(dx, dy);
    }

    private float[] screenToDoc(float x, float y) {
        float[] p = {x, y};
        if (viewMatrix.invert(tmpInverse)) tmpInverse.mapPoints(p);
        return p;
    }

    private void cancelPendingTap() {
        if (pendingTap != null) {
            handler.removeCallbacks(pendingTap);
            pendingTap = null;
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (autoFit) fit();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (locked) return true;
        if (document == null) return true;

        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                autoFit = false;
                lastX = event.getX();
                lastY = event.getY();
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                autoFit = false;
                break;
            case MotionEvent.ACTION_MOVE:
                if (!scaleDetector.isInProgress()) {
                    float x = event.getX();
                    float y = event.getY();
                    if (layerMode && gestureLayer != null) {
                        float[] cur = screenToDoc(x, y);
                        float[] prev = screenToDoc(lastX, lastY);
                        gestureLayer.matrix.postTranslate(cur[0] - prev[0], cur[1] - prev[1]);
                        invalidate();
                    } else {
                        float dx = x - lastX;
                        float dy = y - lastY;
                        if (dx != 0f || dy != 0f) {
                            viewMatrix.postTranslate(dx, dy);
                            clampViewTranslation();
                            invalidate();
                        }
                    }
                    lastX = x;
                    lastY = y;
                } else {
                    lastX = event.getX();
                    lastY = event.getY();
                }
                break;
            case MotionEvent.ACTION_POINTER_UP: {
                int index = event.getActionIndex();
                int keep = index == 0 ? 1 : 0;
                lastX = event.getX(keep);
                lastY = event.getY(keep);
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!layerMode) clampViewTranslation();
                invalidate();
                break;
        }
        return true;
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelPendingTap();
        super.onDetachedFromWindow();
    }

    private static boolean isDark(int color) {
        int lum = (((color >> 16) & 255) * 299 + ((color >> 8) & 255) * 587 + (color & 255) * 114) / 1000;
        return lum < 128;
    }
}
