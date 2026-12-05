package io.github.dantendan.calco;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.ExifInterface;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * Calco: mesa de luz por capas para calcar dibujos, exportar PNG/JPG y crear
 * stickers recortados para WhatsApp.
 */
public class MainActivity extends Activity {

    private static final int REQ_OPEN = 101;
    private static final int REQ_SAVE_PERM = 102;

    private static final int MAX_LAYERS = 8;

    private static final int ACCENT = 0xFFFFC857;
    private static final int TEXT = 0xFFF1F1F4;
    private static final int MUTED = 0xFF9B9BA5;
    private static final int CHIP = 0xFF232329;
    private static final int CHIP_SELECTED = 0xFF3B3B46;
    private static final int BAR_BG = 0xCC0E0E11;
    private static final int PANEL_BG = 0xFC141418;

    private static final int WHITE = 0xFFFFFFFF;
    private static final int BLACK = 0xFF000000;
    private static final int GRAY = 0xFF7A7A80;

    private FrameLayout root;
    private TracingView tracing;
    private HorizontalScrollView topBarScroll;
    private LinearLayout topBar;

    private ScrollView panelScroll;
    private LinearLayout panel;
    private TextView settingsSubtitle;

    private ScrollView layersScroll;
    private LinearLayout layersPanel;
    private LinearLayout layerList;

    private View emptyView;
    private TextView lockHint;
    private ProgressBar busy;

    private TextView chipWhite;
    private TextView chipBlack;
    private TextView chipGray;

    private CheckBox removeBgBox;
    private CheckBox lineArtBox;
    private CheckBox invertBox;
    private CheckBox wandBox;
    private CheckBox moveLayerBox;
    private SeekBar sbTolerance;
    private SeekBar sbFeather;
    private SeekBar sbThreshold;
    private SeekBar sbOpacity;

    private ImageEngine engine;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Runnable pendingRebuild;

    private Document document;
    private int layerSeq;
    private int bgColor = WHITE;

    private Layer pendingRotateLayer;
    private int pendingRotateOldW;
    private int pendingRotateOldH;
    private boolean pendingAddAsLayer;

    private boolean locked;
    private boolean settingsOpen;
    private boolean layersOpen;
    private boolean wandMode;
    private boolean gridOn;
    private boolean layerMode;
    private boolean syncingUi;
    private boolean destroyed;
    private boolean volumeUpHeld;
    private boolean volumeDownHeld;
    private long unlockGraceUntil;

    private int saturation = 100;
    private int contrast = 100;
    private int brightness = 0;
    private boolean invert;

    private int lastOrientation;

    private Bitmap pendingSave;
    private String pendingSaveName;
    private String pendingSaveMime;
    private String pendingSaveExt;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }

        lastOrientation = getResources().getConfiguration().orientation;

        engine = new ImageEngine();
        engine.setListener(new ImageEngine.Listener() {
            @Override
            public void onProcessed(Bitmap bitmap) {
                if (destroyed) {
                    bitmap.recycle();
                    return;
                }
                Layer layer = activeLayer();
                if (layer == null) {
                    bitmap.recycle();
                    return;
                }
                Bitmap old = layer.display;
                layer.display = bitmap;
                layer.data = engine.currentData();
                if (layer.data != null) layer.source = layer.data.source;

                if (pendingRotateLayer == layer) {
                    adjustLayerAfterRotate(layer, pendingRotateOldW, pendingRotateOldH);
                    pendingRotateLayer = null;
                }

                if (old != null && old != bitmap) old.recycle();
                tracing.refresh();
                updateEmptyState();
            }

            @Override
            public void onBusyChanged(boolean isBusy) {
                if (destroyed) return;
                busy.setVisibility(isBusy && !locked ? View.VISIBLE : View.GONE);
            }
        });

        buildUi();
        setContentView(root);

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top;
            int bottom;
            int left;
            int right;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                top = i.top;
                bottom = i.bottom;
                left = i.left;
                right = i.right;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
                left = insets.getSystemWindowInsetLeft();
                right = insets.getSystemWindowInsetRight();
            }
            topBar.setPadding(dp(8) + left, dp(8) + top, dp(8) + right, dp(8));
            panel.setPadding(dp(18) + left, dp(9), dp(18) + right, dp(14) + bottom);
            layersPanel.setPadding(dp(18) + left, dp(9), dp(18) + right, dp(14) + bottom);
            if (busy.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) busy.getLayoutParams();
                lp.topMargin = top + dp(62);
                lp.rightMargin = dp(16);
                busy.setLayoutParams(lp);
            }
            return insets;
        });

        updateFilter();

        Uri uri = extractImageUri(getIntent());
        if (uri != null) {
            loadUri(uri, false, false);
        }
    }

    // ------------------------------------------------------------------
    // Construcción de interfaz
    // ------------------------------------------------------------------

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        tracing = new TracingView(this);
        root.addView(tracing, match());

        buildEmptyView();

        topBarScroll = new HorizontalScrollView(this);
        topBarScroll.setHorizontalScrollBarEnabled(false);
        topBarScroll.setFillViewport(false);
        topBarScroll.setBackgroundColor(BAR_BG);
        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setPadding(dp(8), dp(8), dp(8), dp(8));
        topBarScroll.addView(topBar, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        root.addView(topBarScroll, tlp);

        topBar.addView(barButton("Abrir", this::openImageFlow));
        topBar.addView(barButton("Capas", this::toggleLayersPanel));
        topBar.addView(barButton("Ajustes", this::toggleSettingsPanel));
        topBar.addView(accentBarButton("Bloquear", this::lockScreen));
        topBar.addView(barButton("Exportar", this::showExportDialog));

        buildSettingsPanel();
        buildLayersPanel();

        busy = new ProgressBar(this);
        busy.setIndeterminate(true);
        if (busy.getIndeterminateDrawable() != null) {
            busy.getIndeterminateDrawable().setTint(ACCENT);
        }
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                dp(28), dp(28), Gravity.TOP | Gravity.END);
        blp.topMargin = dp(62);
        blp.rightMargin = dp(16);
        busy.setLayoutParams(blp);
        busy.setVisibility(View.GONE);
        root.addView(busy);

        lockHint = new TextView(this);
        lockHint.setText("Pantalla bloqueada\n\nPara salir, pulsa\na la vez  VOL+  y  VOL−");
        lockHint.setTextColor(0xFFF5F5F8);
        lockHint.setTextSize(16f);
        lockHint.setGravity(Gravity.CENTER);
        lockHint.setLineSpacing(dp(3), 1f);
        lockHint.setPadding(dp(26), dp(22), dp(26), dp(22));
        GradientDrawable hintBg = new GradientDrawable();
        hintBg.setColor(0xD9101014);
        hintBg.setCornerRadius(dp(18));
        hintBg.setStroke(dp(1), 0x33FFFFFF);
        lockHint.setBackground(hintBg);
        lockHint.setClickable(false);
        lockHint.setFocusable(false);
        lockHint.setVisibility(View.GONE);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        root.addView(lockHint, hlp);

        tracing.setTapListener((docX, docY) -> {
            if (!wandMode || locked) return;
            Layer layer = activeLayer();
            if (layer == null || !layer.removeBg) return;
            Matrix inverse = new Matrix();
            if (!layer.matrix.invert(inverse)) return;
            float[] p = {docX, docY};
            inverse.mapPoints(p);
            int w = engine.getImageWidth();
            int h = engine.getImageHeight();
            if (p[0] >= 0 && p[1] >= 0 && p[0] < w && p[1] < h) {
                if (pendingRebuild != null) {
                    ui.removeCallbacks(pendingRebuild);
                    pendingRebuild = null;
                }
                engine.wandTap(p[0], p[1]);
            }
        });

        updateEmptyState();
    }

    private void buildEmptyView() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(28), dp(28), dp(28), dp(28));
        box.setClickable(true);
        box.setFocusable(true);
        box.setOnClickListener(v -> openImageFlow());

        TextView title = new TextView(this);
        title.setText("Calco Studio");
        title.setTextSize(34f);
        title.setTextColor(TEXT);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setGravity(Gravity.CENTER);
        box.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Calca, recorta y crea");
        sub.setTextSize(15f);
        sub.setTextColor(MUTED);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(6), 0, dp(22));
        box.addView(sub);

        TextView open = new TextView(this);
        open.setText("Abrir una imagen");
        open.setTextSize(16f);
        open.setTextColor(0xFF15150F);
        open.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        open.setGravity(Gravity.CENTER);
        open.setPadding(dp(26), dp(14), dp(26), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ACCENT);
        bg.setCornerRadius(dp(16));
        open.setBackground(bg);
        box.addView(open);

        TextView note = new TextView(this);
        note.setText("Añade más imágenes como capas, ajusta cada una y colócalas.\n"
                + "Exporta en PNG con transparencia o JPG, o crea un sticker de WhatsApp.\n"
                + "Pulsa «Bloquear»: el tacto se apaga y se sale con VOL+ y VOL− a la vez.");
        note.setTextSize(12.5f);
        note.setTextColor(0xFF7E7E88);
        note.setGravity(Gravity.CENTER);
        note.setLineSpacing(dp(2), 1f);
        note.setPadding(0, dp(22), 0, 0);
        box.addView(note);

        emptyView = box;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        root.addView(emptyView, lp);
    }

    private void buildSettingsPanel() {
        panelScroll = new ScrollView(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PANEL_BG);
        float r = dp(22);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        panelScroll.setBackground(bg);
        panelScroll.setClipToOutline(true);
        panelScroll.setVerticalScrollBarEnabled(true);

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18), dp(9), dp(18), dp(14));
        panelScroll.addView(panel, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("AJUSTES");
        title.setTextSize(11.5f);
        title.setLetterSpacing(0.18f);
        title.setTextColor(MUTED);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        head.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(smallChip("Cerrar", this::toggleSettingsPanel));
        panel.addView(head);

        settingsSubtitle = new TextView(this);
        settingsSubtitle.setText("Sin capa activa");
        settingsSubtitle.setTextSize(13f);
        settingsSubtitle.setTextColor(0xFFD7D7DE);
        settingsSubtitle.setPadding(0, dp(8), 0, 0);
        panel.addView(settingsSubtitle);

        section(panel, "FONDO DEL LIENZO");

        LinearLayout bgRow = new LinearLayout(this);
        bgRow.setOrientation(LinearLayout.HORIZONTAL);
        chipWhite = choiceChip("Blanco", () -> selectBg(WHITE));
        chipBlack = choiceChip("Negro", () -> selectBg(BLACK));
        chipGray = choiceChip("Gris", () -> selectBg(GRAY));
        bgRow.addView(chipWhite);
        bgRow.addView(chipBlack);
        bgRow.addView(chipGray);
        panel.addView(bgRow);
        updateBgChips();

        section(panel, "CAPA ACTIVA");

        removeBgBox = check(panel, "Quitar el fondo automáticamente", true,
                (buttonView, isChecked) -> {
                    if (syncingUi) return;
                    Layer l = activeLayer();
                    if (l == null) return;
                    l.removeBg = isChecked;
                    engine.setRemoveBg(isChecked);
                    if (wandBox != null) {
                        wandBox.setEnabled(isChecked);
                        if (!isChecked && wandBox.isChecked()) wandBox.setChecked(false);
                    }
                    scheduleRebuild(30);
                });

        sbTolerance = slider(panel, "Tolerancia del fondo", 0, 100, 26, v -> {
            if (syncingUi) return;
            Layer l = activeLayer();
            if (l == null) return;
            l.tolerance = v;
            engine.setTolerance(v);
            scheduleRebuild(110);
        });
        sbFeather = slider(panel, "Suavizado de bordes", 0, 4, 1, v -> {
            if (syncingUi) return;
            Layer l = activeLayer();
            if (l == null) return;
            l.feather = v;
            engine.setFeather(v);
            scheduleRebuild(70);
        });

        lineArtBox = check(panel, "Sólo líneas (alto contraste)", false,
                (buttonView, isChecked) -> {
                    if (syncingUi) return;
                    Layer l = activeLayer();
                    if (l == null) return;
                    l.lineArt = isChecked;
                    engine.setLineArt(isChecked);
                    scheduleRebuild(30);
                });
        sbThreshold = slider(panel, "Umbral de línea", 10, 240, 120, v -> {
            if (syncingUi) return;
            Layer l = activeLayer();
            if (l == null) return;
            l.threshold = v;
            engine.setThreshold(v);
            scheduleRebuild(90);
        });

        wandBox = check(panel, "Varita: toca el fondo para borrarlo", false,
                (buttonView, isChecked) -> {
                    if (syncingUi) return;
                    wandMode = isChecked;
                    if (isChecked) toast("Toca el fondo de la capa activa para borrarlo");
                });

        LinearLayout wandRow = new LinearLayout(this);
        wandRow.setOrientation(LinearLayout.HORIZONTAL);
        wandRow.setPadding(0, dp(8), 0, 0);
        wandRow.addView(smallChip("Deshacer", () -> {
            if (activeLayer() != null) engine.undo();
        }));
        wandRow.addView(smallChip("Borrar retoques", () -> {
            if (activeLayer() != null) {
                engine.resetManual();
                toast("Retoques borrados");
            }
        }));
        panel.addView(wandRow);

        section(panel, "COLOR (TODO EL LIENZO)");

        slider(panel, "Saturación", 0, 200, 100, v -> {
            saturation = v;
            updateFilter();
        });
        slider(panel, "Contraste", 50, 150, 100, v -> {
            contrast = v;
            updateFilter();
        });
        slider(panel, "Brillo", -50, 50, 0, v -> {
            brightness = v;
            updateFilter();
        });
        invertBox = check(panel, "Invertir colores", false, (buttonView, isChecked) -> {
            if (syncingUi) return;
            invert = isChecked;
            updateFilter();
        });

        section(panel, "VISTA");
        LinearLayout viewRow = new LinearLayout(this);
        viewRow.setOrientation(LinearLayout.HORIZONTAL);
        viewRow.addView(smallChip("Encajar", () -> tracing.fit()));
        viewRow.addView(smallChip("Girar capa", this::rotateImage));
        viewRow.addView(smallChip("Espejo capa", this::flipImage));
        viewRow.addView(smallChip("Rejilla", this::toggleGrid));
        panel.addView(viewRow);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (int) (getResources().getDisplayMetrics().heightPixels * 0.66f),
                Gravity.BOTTOM);
        panelScroll.setVisibility(View.GONE);
        root.addView(panelScroll, lp);
    }

    private void buildLayersPanel() {
        layersScroll = new ScrollView(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PANEL_BG);
        float r = dp(22);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        layersScroll.setBackground(bg);
        layersScroll.setClipToOutline(true);

        layersPanel = new LinearLayout(this);
        layersPanel.setOrientation(LinearLayout.VERTICAL);
        layersPanel.setPadding(dp(18), dp(9), dp(18), dp(14));
        layersScroll.addView(layersPanel, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("CAPAS");
        title.setTextSize(11.5f);
        title.setLetterSpacing(0.18f);
        title.setTextColor(MUTED);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        head.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(smallChip("Cerrar", this::toggleLayersPanel));
        layersPanel.addView(head);

        TextView sub = new TextView(this);
        sub.setText("Toca una capa para activarla. La capa activa es la que ajustas, mueves y recortas.");
        sub.setTextSize(12.5f);
        sub.setTextColor(0xFFB9B9C3);
        sub.setLineSpacing(dp(2), 1f);
        sub.setPadding(0, dp(8), 0, dp(10));
        layersPanel.addView(sub);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.addView(smallChip("+ Capa", () -> {
            pendingAddAsLayer = true;
            openPicker();
        }));
        actions.addView(smallChip("Colapsar", this::confirmCollapse));
        actions.addView(smallChip("Centrar", this::centerActiveLayer));
        actions.addView(smallChip("Borrar", this::confirmDeleteLayer));
        layersPanel.addView(actions);

        moveLayerBox = check(layersPanel, "Mover la capa activa con el dedo", false,
                (buttonView, isChecked) -> {
                    if (syncingUi) return;
                    layerMode = isChecked;
                    tracing.setLayerGestureTarget(activeLayer(), layerMode);
                    if (isChecked) toast("Arrastra y pellizca para mover y escalar la capa");
                });

        sbOpacity = slider(layersPanel, "Opacidad de la capa", 0, 100, 100, v -> {
            if (syncingUi) return;
            Layer l = activeLayer();
            if (l == null) return;
            l.opacity = Math.round(v * 255f / 100f);
            tracing.refresh();
        });

        section(layersPanel, "ORDEN");

        LinearLayout order = new LinearLayout(this);
        order.setOrientation(LinearLayout.HORIZONTAL);
        order.addView(smallChip("Subir", () -> moveActiveLayer(1)));
        order.addView(smallChip("Bajar", () -> moveActiveLayer(-1)));
        layersPanel.addView(order);

        layerList = new LinearLayout(this);
        layerList.setOrientation(LinearLayout.VERTICAL);
        layerList.setPadding(0, dp(6), 0, 0);
        layersPanel.addView(layerList, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView hint = new TextView(this);
        hint.setText("Se dibujan de abajo arriba. «Colapsar» funde todas las capas visibles en una sola y reinicia sus ajustes.");
        hint.setTextSize(11.5f);
        hint.setTextColor(0xFF80808A);
        hint.setLineSpacing(dp(2), 1f);
        hint.setPadding(0, dp(14), 0, 0);
        layersPanel.addView(hint);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (int) (getResources().getDisplayMetrics().heightPixels * 0.62f),
                Gravity.BOTTOM);
        layersScroll.setVisibility(View.GONE);
        root.addView(layersScroll, lp);
    }

    private TextView barButton(String label, Runnable action) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(TEXT);
        b.setTextSize(13.5f);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(13), dp(8), dp(13), dp(8));
        b.setBackground(chipBg(false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, dp(6), 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private TextView accentBarButton(String label, Runnable action) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(0xFF17170F);
        b.setTextSize(13.5f);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(15), dp(8), dp(15), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ACCENT);
        bg.setCornerRadius(dp(11));
        b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, dp(6), 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private TextView smallChip(String label, Runnable action) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(0xFFE3E3E8);
        b.setTextSize(12.5f);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(12), dp(7), dp(12), dp(7));
        b.setBackground(chipBg(false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, dp(6), dp(6));
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private TextView choiceChip(String label, Runnable action) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(TEXT);
        b.setTextSize(13f);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(16), dp(8), dp(16), dp(8));
        b.setBackground(chipBg(false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(0, 0, dp(6), 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private GradientDrawable chipBg(boolean selected) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(selected ? CHIP_SELECTED : CHIP);
        d.setCornerRadius(dp(11));
        if (selected) d.setStroke(dp(1), ACCENT);
        return d;
    }

    private void updateBgChips() {
        if (chipWhite == null) return;
        chipWhite.setBackground(chipBg(bgColor == WHITE));
        chipBlack.setBackground(chipBg(bgColor == BLACK));
        chipGray.setBackground(chipBg(bgColor == GRAY));
    }

    private void section(LinearLayout parent, String title) {
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(11f);
        t.setLetterSpacing(0.18f);
        t.setTextColor(0xFF8E8E98);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(0, dp(18), 0, dp(6));
        parent.addView(t);
    }

    private CheckBox check(LinearLayout parent, String text, boolean checked,
                           android.widget.CompoundButton.OnCheckedChangeListener listener) {
        CheckBox c = new CheckBox(this);
        c.setText(text);
        c.setTextColor(TEXT);
        c.setTextSize(14.5f);
        c.setChecked(checked);
        c.setButtonTintList(ColorStateList.valueOf(ACCENT));
        c.setPadding(0, dp(7), 0, dp(7));
        c.setOnCheckedChangeListener(listener);
        parent.addView(c);
        return c;
    }

    private SeekBar slider(LinearLayout parent, String title, int min, int max, int value,
                           IntConsumer onChange) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(8), 0, 0);
        TextView label = new TextView(this);
        label.setText(title + "   " + value);
        label.setTextColor(0xFFDCDCE2);
        label.setTextSize(13f);
        row.addView(label);
        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(value - min);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int v = min + progress;
                label.setText(title + "   " + v);
                if (fromUser) onChange.accept(v);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) { }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) { }
        });
        row.addView(sb);
        parent.addView(row);
        return sb;
    }

    // ------------------------------------------------------------------
    // Capas
    // ------------------------------------------------------------------

    private Layer activeLayer() {
        return document == null ? null : document.activeLayer();
    }

    private Layer createLayer(Bitmap source, String name) {
        Layer layer = new Layer();
        layer.name = name;
        layer.source = source;
        layer.data = ImageEngine.createData(source);
        return layer;
    }

    private void startDocument(Bitmap bitmap) {
        if (document != null) {
            for (Layer l : document.layers) {
                if (l.display != null) l.display.recycle();
            }
        }
        Document doc = new Document();
        doc.width = bitmap.getWidth();
        doc.height = bitmap.getHeight();
        doc.bgColor = bgColor;
        Layer layer = createLayer(bitmap, "Capa 1");
        layer.matrix.reset();
        doc.layers.add(layer);
        doc.active = 0;
        layerSeq = 1;
        document = doc;
        tracing.setDocument(doc);
        selectLayer(0);
        updateEmptyState();
    }

    private void addLayer(Bitmap bitmap) {
        if (document == null) {
            startDocument(bitmap);
            return;
        }
        if (document.layers.size() >= MAX_LAYERS) {
            bitmap.recycle();
            toast("Máximo " + MAX_LAYERS + " capas");
            return;
        }
        // Si la capa nueva es mayor que el lienzo, se guarda ya escalada:
        // se vería igual y ahorra mucha memoria con varias capas.
        float needed = Math.min((float) document.width / bitmap.getWidth(),
                (float) document.height / bitmap.getHeight());
        if (needed < 1f) {
            Bitmap scaled = Bitmap.createScaledBitmap(bitmap,
                    Math.max(1, Math.round(bitmap.getWidth() * needed)),
                    Math.max(1, Math.round(bitmap.getHeight() * needed)), true);
            if (scaled != bitmap) bitmap.recycle();
            bitmap = scaled;
        }
        Layer layer = createLayer(bitmap, "Capa " + (++layerSeq));
        fitLayerIntoDocument(layer);
        document.layers.add(layer);
        document.active = document.layers.size() - 1;
        tracing.setLayerGestureTarget(layer, layerMode);
        selectLayer(document.active);
        refreshLayerList();
        updateEmptyState();
    }

    private void fitLayerIntoDocument(Layer layer) {
        if (document == null) return;
        Bitmap b = layer.display != null ? layer.display : layer.source;
        if (b == null || b.getWidth() <= 0 || b.getHeight() <= 0) return;
        float scale = Math.min((float) document.width / b.getWidth(),
                (float) document.height / b.getHeight());
        layer.matrix.reset();
        layer.matrix.postScale(scale, scale);
        layer.matrix.postTranslate(
                (document.width - b.getWidth() * scale) / 2f,
                (document.height - b.getHeight() * scale) / 2f);
    }

    private void selectLayer(int index) {
        if (document == null || index < 0 || index >= document.layers.size()) return;
        if (pendingRebuild != null) {
            ui.removeCallbacks(pendingRebuild);
            pendingRebuild = null;
        }
        document.active = index;
        Layer layer = document.layers.get(index);
        if (layer.data == null && layer.source != null) {
            layer.data = ImageEngine.createData(layer.source);
        }

        syncingUi = true;
        removeBgBox.setChecked(layer.removeBg);
        sbTolerance.setProgress(Math.round(layer.tolerance));
        sbFeather.setProgress(layer.feather);
        lineArtBox.setChecked(layer.lineArt);
        sbThreshold.setProgress(Math.max(0, layer.threshold - 10));
        sbOpacity.setProgress(Math.round(layer.opacity * 100f / 255f));
        syncingUi = false;

        if (!layer.removeBg) {
            wandMode = false;
            if (wandBox.isChecked()) {
                syncingUi = true;
                wandBox.setChecked(false);
                syncingUi = false;
            }
        }
        wandBox.setEnabled(layer.removeBg);

        engine.setTolerance(layer.tolerance);
        engine.setFeather(layer.feather);
        engine.setRemoveBg(layer.removeBg);
        engine.setLineArt(layer.lineArt);
        engine.setThreshold(layer.threshold);
        if (layer.data != null) {
            engine.attach(layer.data);
            engine.rebuild();
        }

        tracing.setLayerGestureTarget(layer, layerMode);
        tracing.refresh();
        updatePanelSubtitle();
        refreshLayerList();
    }

    private void updatePanelSubtitle() {
        if (settingsSubtitle == null) return;
        Layer layer = activeLayer();
        if (layer == null) {
            settingsSubtitle.setText("Sin capa activa");
        } else {
            settingsSubtitle.setText("Capa " + (document.active + 1)
                    + (layer.flat ? " · colapsada" : "")
                    + " · solo esta capa");
        }
    }

    private void refreshLayerList() {
        if (layerList == null) return;
        layerList.removeAllViews();
        if (document == null || document.layers.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No hay capas. Abre una imagen o añade una capa.");
            empty.setTextColor(MUTED);
            empty.setTextSize(13f);
            empty.setPadding(dp(4), dp(14), dp(4), dp(14));
            layerList.addView(empty);
            updatePanelSubtitle();
            return;
        }

        for (int i = document.layers.size() - 1; i >= 0; i--) {
            Layer layer = document.layers.get(i);
            final int index = i;

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(5), dp(6), dp(5));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(i == document.active ? 0xFF34343E : 0x00000000);
            bg.setCornerRadius(dp(10));
            if (i == document.active) bg.setStroke(dp(1), 0x66FFC857);
            row.setBackground(bg);
            row.setOnClickListener(v -> selectLayer(index));

            TextView name = new TextView(this);
            name.setText((i + 1) + ".  " + (layer.flat ? "Colapsada" : "Capa " + (i + 1)));
            name.setTextColor(i == document.active ? 0xFFFFE1A1 : 0xFFE8E8EC);
            name.setTextSize(14f);
            name.setPadding(0, dp(5), 0, dp(5));
            row.addView(name, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            CheckBox visible = new CheckBox(this);
            visible.setChecked(layer.visible);
            visible.setButtonTintList(ColorStateList.valueOf(ACCENT));
            visible.setContentDescription("Visible");
            visible.setOnCheckedChangeListener((buttonView, isChecked) -> {
                layer.visible = isChecked;
                tracing.refresh();
                updateEmptyState();
            });
            row.addView(visible);

            layerList.addView(row);
        }
        updatePanelSubtitle();
    }

    private void moveActiveLayer(int delta) {
        if (document == null) return;
        int i = document.active;
        int j = i + delta;
        if (j < 0 || j >= document.layers.size()) return;
        Collections.swap(document.layers, i, j);
        document.active = j;
        refreshLayerList();
        tracing.refresh();
    }

    private void toggleLayerVisibility(int index) {
        if (document == null || index < 0 || index >= document.layers.size()) return;
        Layer layer = document.layers.get(index);
        layer.visible = !layer.visible;
        refreshLayerList();
        tracing.refresh();
        updateEmptyState();
    }

    private void centerActiveLayer() {
        Layer layer = activeLayer();
        if (layer == null) {
            toast("No hay capa activa");
            return;
        }
        fitLayerIntoDocument(layer);
        tracing.refresh();
    }

    private void confirmDeleteLayer() {
        Layer layer = activeLayer();
        if (layer == null) {
            toast("No hay capa activa");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Borrar capa")
                .setMessage("Se quitará la capa «" + layer.name + "» del lienzo.")
                .setPositiveButton("Borrar", (d, w) -> deleteActiveLayer())
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void deleteActiveLayer() {
        if (document == null) return;
        int index = document.active;
        Layer layer = document.layers.remove(index);
        if (layer.display != null) layer.display.recycle();

        if (document.layers.isEmpty()) {
            document = null;
            tracing.setDocument(null);
            tracing.setLayerGestureTarget(null, false);
            engine.attach(null);
            refreshLayerList();
            updateEmptyState();
            updatePanelSubtitle();
            return;
        }
        document.active = Math.min(index, document.layers.size() - 1);
        selectLayer(document.active);
        refreshLayerList();
        updateEmptyState();
    }

    private void confirmCollapse() {
        if (document == null || !document.hasContent()) {
            toast("No hay nada que colapsar");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Colapsar capas")
                .setMessage("Se fundirán todas las capas visibles en una sola. "
                        + "Se pierde la separación por capas y sus ajustes.")
                .setPositiveButton("Colapsar", (d, w) -> collapseLayers())
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void collapseLayers() {
        if (document == null) return;
        Bitmap composite = tracing.renderComposite(false, false, true);
        if (composite == null) {
            toast("No se pudo colapsar");
            return;
        }

        Layer flat = createLayer(composite, "Colapsada");
        flat.flat = true;
        flat.removeBg = false;
        flat.lineArt = false;
        flat.matrix.reset();

        for (Layer l : document.layers) {
            if (l.display != null) l.display.recycle();
        }
        document.layers.clear();
        document.layers.add(flat);
        document.active = 0;

        tracing.setLayerGestureTarget(flat, layerMode);
        selectLayer(0);
        refreshLayerList();
        updateEmptyState();
        toast("Capas colapsadas");
    }

    private void adjustLayerAfterRotate(Layer layer, int oldW, int oldH) {
        if (layer.display == null || oldW <= 0 || oldH <= 0) return;
        float[] v = new float[9];
        layer.matrix.getValues(v);
        v[Matrix.MTRANS_X] += v[Matrix.MSCALE_X] * (oldW - layer.display.getWidth()) / 2f;
        v[Matrix.MTRANS_Y] += v[Matrix.MSCALE_Y] * (oldH - layer.display.getHeight()) / 2f;
        layer.matrix.setValues(v);
        tracing.refresh();
    }

    private void rotateImage() {
        Layer layer = activeLayer();
        if (locked || layer == null) return;
        Bitmap b = layer.display != null ? layer.display : layer.source;
        if (b == null) return;
        pendingRotateLayer = layer;
        pendingRotateOldW = b.getWidth();
        pendingRotateOldH = b.getHeight();
        engine.rotate();
    }

    private void flipImage() {
        if (locked || activeLayer() == null) return;
        engine.flip();
    }

    // ------------------------------------------------------------------
    // Paneles
    // ------------------------------------------------------------------

    private void toggleSettingsPanel() {
        if (locked) return;
        if (layersOpen) {
            layersOpen = false;
            layersScroll.setVisibility(View.GONE);
        }
        settingsOpen = !settingsOpen;
        panelScroll.setVisibility(settingsOpen ? View.VISIBLE : View.GONE);
    }

    private void toggleLayersPanel() {
        if (locked) return;
        if (settingsOpen) {
            settingsOpen = false;
            panelScroll.setVisibility(View.GONE);
        }
        layersOpen = !layersOpen;
        if (layersOpen) refreshLayerList();
        layersScroll.setVisibility(layersOpen ? View.VISIBLE : View.GONE);
    }

    private void closePanels() {
        settingsOpen = false;
        layersOpen = false;
        if (panelScroll != null) panelScroll.setVisibility(View.GONE);
        if (layersScroll != null) layersScroll.setVisibility(View.GONE);
    }

    private void updateEmptyState() {
        boolean empty = document == null || document.layers.isEmpty();
        emptyView.setVisibility(empty && !locked ? View.VISIBLE : View.GONE);
    }

    // ------------------------------------------------------------------
    // Ajustes globales y de capa
    // ------------------------------------------------------------------

    private void selectBg(int color) {
        bgColor = color;
        if (document != null) document.bgColor = color;
        tracing.setCanvasColor(color);
        updateBgChips();
        Layer layer = activeLayer();
        if (color == BLACK && layer != null && !layer.lineArt) {
            toast("Consejo: activa «Sólo líneas» para ver el dibujo en blanco sobre negro");
        }
    }

    private void updateFilter() {
        ColorMatrix matrix = new ColorMatrix();
        matrix.setSaturation(saturation / 100f);

        float c = contrast / 100f;
        float t = 127.5f * (1f - c) + brightness;
        ColorMatrix contrastMatrix = new ColorMatrix(new float[]{
                c, 0, 0, 0, t,
                0, c, 0, 0, t,
                0, 0, c, 0, t,
                0, 0, 0, 1, 0
        });
        matrix.postConcat(contrastMatrix);

        if (invert) {
            matrix.postConcat(new ColorMatrix(new float[]{
                    -1, 0, 0, 0, 255,
                    0, -1, 0, 0, 255,
                    0, 0, -1, 0, 255,
                    0, 0, 0, 1, 0
            }));
        }
        tracing.setAdjustments(matrix, invert);
    }

    private void toggleGrid() {
        gridOn = !gridOn;
        tracing.setGridEnabled(gridOn);
        toast(gridOn ? "Rejilla activada" : "Rejilla desactivada");
    }

    private void scheduleRebuild(long delayMs) {
        if (pendingRebuild != null) ui.removeCallbacks(pendingRebuild);
        pendingRebuild = () -> {
            pendingRebuild = null;
            engine.rebuild();
        };
        ui.postDelayed(pendingRebuild, delayMs);
    }

    // ------------------------------------------------------------------
    // Apertura de imágenes
    // ------------------------------------------------------------------

    private void openImageFlow() {
        if (locked) return;
        if (document == null || document.layers.isEmpty()) {
            pendingAddAsLayer = false;
            openPicker();
        } else {
            new AlertDialog.Builder(this)
                    .setTitle("Abrir imagen")
                    .setItems(new String[]{"Añadir como capa", "Empezar de cero"},
                            (dialog, which) -> {
                                pendingAddAsLayer = which == 0;
                                openPicker();
                            })
                    .setNegativeButton("Cancelar", null)
                    .show();
        }
    }

    private void openPicker() {
        if (locked) return;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQ_OPEN);
        } catch (Exception e) {
            Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
            fallback.setType("image/*");
            startActivityForResult(fallback, REQ_OPEN);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OPEN && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            boolean add = pendingAddAsLayer;
            pendingAddAsLayer = false;
            loadUri(uri, add, true);
        }
    }

    private void loadUri(Uri uri, boolean addAsLayer, boolean closeOverlays) {
        toast("Abriendo imagen…");
        new Thread(() -> {
            try {
                Bitmap bitmap = decode(uri);
                runOnUiThread(() -> {
                    if (destroyed) {
                        bitmap.recycle();
                        return;
                    }
                    if (addAsLayer && document != null && !document.layers.isEmpty()) {
                        addLayer(bitmap);
                    } else {
                        startDocument(bitmap);
                    }
                    if (closeOverlays) closePanels();
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    if (!destroyed) toast("No se pudo abrir la imagen");
                });
            }
        }, "calco-decode").start();
    }

    private Bitmap decode(Uri uri) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("sin flujo");
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("imagen no válida");
        }
        // Límite defensivo: imágenes de más de 60 Mpx no se abren (evita agotar la memoria).
        if ((long) bounds.outWidth * bounds.outHeight > 60_000_000L) {
            throw new IOException("imagen demasiado grande");
        }

        int sample = 1;
        int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
        while (maxDim / sample > 2400) sample *= 2;

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bitmap;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("sin flujo");
            bitmap = BitmapFactory.decodeStream(in, null, opts);
        }
        if (bitmap == null) throw new IOException("no se pudo decodificar");

        int orientation = ExifInterface.ORIENTATION_NORMAL;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in != null) {
                ExifInterface exif = new ExifInterface(in);
                orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL);
            }
        } catch (Exception ignored) {
        }

        Matrix m = new Matrix();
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
                break;
            case ExifInterface.ORIENTATION_ROTATE_90:
                m.postRotate(90);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                m.postRotate(270);
                m.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                m.postRotate(270);
                break;
            default:
                break;
        }
        if (!m.isIdentity()) {
            Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0,
                    bitmap.getWidth(), bitmap.getHeight(), m, true);
            if (rotated != bitmap) bitmap.recycle();
            bitmap = rotated;
        }

        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        int dim = Math.max(w, h);
        if (dim > 1800) {
            float s = 1800f / dim;
            Bitmap scaled = Bitmap.createScaledBitmap(bitmap,
                    Math.max(1, Math.round(w * s)), Math.max(1, Math.round(h * s)), true);
            bitmap.recycle();
            bitmap = scaled;
        }
        return bitmap;
    }

    // ------------------------------------------------------------------
    // Exportar
    // ------------------------------------------------------------------

    private void showExportDialog() {
        if (locked) return;
        if (!tracing.hasContent()) {
            toast("No hay ninguna capa visible");
            return;
        }
        String[] options = {
                "PNG con fondo",
                "PNG transparente",
                "JPG con fondo",
                "Sticker para WhatsApp (recortado)"
        };
        new AlertDialog.Builder(this)
                .setTitle("Exportar")
                .setItems(options, (dialog, which) -> {
                    switch (which) {
                        case 0:
                            exportPng(true);
                            break;
                        case 1:
                            exportPng(false);
                            break;
                        case 2:
                            exportJpg();
                            break;
                        case 3:
                            exportSticker();
                            break;
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void exportPng(boolean withBackground) {
        Bitmap bitmap = tracing.renderComposite(withBackground, true, true);
        if (bitmap == null) {
            toast("No se pudo exportar");
            return;
        }
        String name = "calco_" + timestamp() + (withBackground ? "" : "_transparente") + ".png";
        saveBitmap(bitmap, name, "image/png", "png");
    }

    private void exportJpg() {
        Bitmap bitmap = tracing.renderComposite(true, true, true);
        if (bitmap == null) {
            toast("No se pudo exportar");
            return;
        }
        String name = "calco_" + timestamp() + ".jpg";
        saveBitmap(bitmap, name, "image/jpeg", "jpg");
    }

    private void exportSticker() {
        Bitmap composite = tracing.renderComposite(false, true, false);
        if (composite == null) {
            toast("No se pudo crear el sticker");
            return;
        }
        try {
            StickerManager.addSticker(this, composite);
            composite.recycle();
            if (!StickerManager.openWhatsApp(this)) {
                toast("Sticker guardado en el paquete Calco, pero WhatsApp no está instalado");
            }
        } catch (Exception e) {
            composite.recycle();
            toast("No se pudo crear el sticker: " + e.getMessage());
        }
    }

    private void saveBitmap(Bitmap bitmap, String name, String mime, String ext) {
        if (Build.VERSION.SDK_INT >= 29) {
            saveToMediaStore(bitmap, name, mime);
        } else {
            if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED) {
                pendingSave = bitmap;
                pendingSaveName = name;
                pendingSaveMime = mime;
                pendingSaveExt = ext;
                requestPermissions(
                        new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_SAVE_PERM);
            } else {
                saveLegacy(bitmap, name, mime, ext);
            }
        }
    }

    private void saveToMediaStore(Bitmap bitmap, String name, String mime) {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        values.put(MediaStore.Images.Media.MIME_TYPE, mime);
        values.put(MediaStore.Images.Media.RELATIVE_PATH,
                Environment.DIRECTORY_PICTURES + "/Calco");

        Uri uri = null;
        try {
            uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new IOException("inserción nula");
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new IOException("flujo nulo");
                Bitmap.CompressFormat format = mime.startsWith("image/jpeg")
                        ? Bitmap.CompressFormat.JPEG : Bitmap.CompressFormat.PNG;
                int quality = mime.startsWith("image/jpeg") ? 95 : 100;
                if (!bitmap.compress(format, quality, os)) {
                    throw new IOException("compresión fallida");
                }
            }
            toast("Guardado en Pictures/Calco");
        } catch (Exception e) {
            if (uri != null) {
                try {
                    getContentResolver().delete(uri, null, null);
                } catch (Exception ignored) {
                }
            }
            toast("No se pudo guardar la imagen");
        } finally {
            bitmap.recycle();
        }
    }

    private void saveLegacy(Bitmap bitmap, String name, String mime, String ext) {
        File dir = new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_PICTURES), "Calco");
        if (!dir.exists() && !dir.mkdirs()) {
            bitmap.recycle();
            toast("No se pudo crear la carpeta");
            return;
        }
        File file = new File(dir, name);
        try (FileOutputStream fos = new FileOutputStream(file)) {
            Bitmap.CompressFormat format = mime.startsWith("image/jpeg")
                    ? Bitmap.CompressFormat.JPEG : Bitmap.CompressFormat.PNG;
            int quality = mime.startsWith("image/jpeg") ? 95 : 100;
            if (!bitmap.compress(format, quality, fos)) {
                throw new IOException("compresión fallida");
            }
            MediaScannerConnection.scanFile(this,
                    new String[]{file.getAbsolutePath()}, new String[]{mime}, null);
            toast("Guardado en Pictures/Calco");
        } catch (Exception e) {
            toast("No se pudo guardar la imagen");
        } finally {
            bitmap.recycle();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_SAVE_PERM) return;
        Bitmap bitmap = pendingSave;
        String name = pendingSaveName;
        String mime = pendingSaveMime;
        String ext = pendingSaveExt;
        pendingSave = null;
        pendingSaveName = null;
        pendingSaveMime = null;
        pendingSaveExt = null;
        if (bitmap == null) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            saveLegacy(bitmap, name, mime, ext);
        } else {
            bitmap.recycle();
            toast("Permiso denegado: no se guardó la imagen");
        }
    }

    // ------------------------------------------------------------------
    // Bloqueo de pantalla
    // ------------------------------------------------------------------

    private void lockScreen() {
        if (locked) return;
        if (!tracing.hasContent()) {
            toast("Abre una imagen primero");
            return;
        }
        locked = true;
        volumeUpHeld = false;
        volumeDownHeld = false;
        closePanels();
        topBarScroll.setVisibility(View.GONE);
        emptyView.setVisibility(View.GONE);
        busy.setVisibility(View.GONE);
        tracing.setLocked(true);

        lockHint.setAlpha(1f);
        lockHint.setVisibility(View.VISIBLE);
        lockHint.animate().cancel();
        lockHint.animate().alpha(0f).setStartDelay(3200).setDuration(700).start();

        enterImmersive();
    }

    private void unlockScreen() {
        if (!locked) return;
        locked = false;
        volumeUpHeld = false;
        volumeDownHeld = false;
        unlockGraceUntil = SystemClock.uptimeMillis() + 800;
        lockHint.animate().cancel();
        lockHint.setVisibility(View.GONE);
        tracing.setLocked(false);
        exitImmersive();
        topBarScroll.setVisibility(View.VISIBLE);
        updateEmptyState();
        toast("Pantalla desbloqueada");
    }

    private void enterImmersive() {
        setScreenBrightness(1f);
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    private void exitImmersive() {
        setScreenBrightness(-1f);
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.show(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    private void setScreenBrightness(float value) {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = value;
        getWindow().setAttributes(lp);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        boolean isVolume = code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN;
        if (!locked && isVolume && SystemClock.uptimeMillis() < unlockGraceUntil) {
            return true;
        }
        if (locked) {
            if (isVolume) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    if (event.getRepeatCount() == 0) {
                        if (code == KeyEvent.KEYCODE_VOLUME_UP) {
                            volumeUpHeld = true;
                        } else {
                            volumeDownHeld = true;
                        }
                        if (volumeUpHeld && volumeDownHeld) {
                            unlockScreen();
                        }
                    }
                } else if (event.getAction() == KeyEvent.ACTION_UP) {
                    if (code == KeyEvent.KEYCODE_VOLUME_UP) {
                        volumeUpHeld = false;
                    } else {
                        volumeDownHeld = false;
                    }
                }
                return true;
            }
            if (code == KeyEvent.KEYCODE_BACK) {
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        if (locked) return;
        if (settingsOpen || layersOpen) {
            closePanels();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        Uri uri = extractImageUri(intent);
        if (uri != null) loadUri(uri, false, true);
    }

    private Uri extractImageUri(Intent intent) {
        if (intent == null) return null;
        String action = intent.getAction();
        if (Intent.ACTION_SEND.equals(action)) {
            Object extra = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (extra instanceof Uri && "content".equals(((Uri) extra).getScheme())) return (Uri) extra;
        }
        if (Intent.ACTION_VIEW.equals(action) && intent.getData() != null
                && "content".equals(intent.getData().getScheme())) {
            return intent.getData();
        }
        if (intent.getClipData() != null && intent.getClipData().getItemCount() > 0) {
            return intent.getClipData().getItemAt(0).getUri();
        }
        return null;
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && locked && !destroyed) {
            enterImmersive();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (locked) enterImmersive();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (newConfig.orientation != lastOrientation) {
            lastOrientation = newConfig.orientation;
            tracing.postDelayed(() -> {
                if (!destroyed) tracing.fit();
            }, 80);
        }
    }

    // ------------------------------------------------------------------
    // Utilidades
    // ------------------------------------------------------------------

    @Override
    protected void onDestroy() {
        destroyed = true;
        ui.removeCallbacksAndMessages(null);
        if (pendingSave != null) {
            pendingSave.recycle();
            pendingSave = null;
        }
        engine.setListener(null);
        engine.shutdown();
        super.onDestroy();
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private String timestamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }
}
