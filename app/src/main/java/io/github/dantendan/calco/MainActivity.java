package io.github.dantendan.calco;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.io.InputStream;

import io.github.dantendan.calco.ui.Anfitrion;
import io.github.dantendan.calco.ui.Avisos;
import io.github.dantendan.calco.ui.BarraInferior;
import io.github.dantendan.calco.ui.BarraSuperior;
import io.github.dantendan.calco.ui.Hoja;
import io.github.dantendan.calco.ui.HojaAnadir;
import io.github.dantendan.calco.ui.HojaExportar;
import io.github.dantendan.calco.ui.HojaStickers;
import io.github.dantendan.calco.ui.HojaTexto;
import io.github.dantendan.calco.ui.PanelCapas;
import io.github.dantendan.calco.ui.Tema;

/**
 * Calco Studio: mesa de luz y editor por capas. Esta actividad solo monta la
 * pantalla y coordina las piezas: el modelo vive en {@link Editor}, el lienzo
 * en {@link TracingView} y cada panel en el paquete {@code ui}.
 */
public class MainActivity extends Activity implements Anfitrion, Editor.Oyente, TracingView.Oyente {

    private static final int REQ_OPEN = 101;

    private FrameLayout root;
    private TracingView tracing;
    private Editor editor;
    private Exportador exportador;
    private BarraSuperior barraSup;
    private BarraInferior barraInf;
    private FrameLayout hojaContenedor;
    private Hoja hoja;
    private View emptyView;
    private LinearLayout pildora;
    private LinearLayout lockHint;
    private Avisos avisos;

    private int insetTop;
    private int insetBottom;
    private int insetLeft;
    private int insetRight;
    private int insetIme;
    private int herramienta = TracingView.SIN_HERRAMIENTA;
    private int lazoModo = ImageEngine.LAZO_CONSERVAR;
    private int pincelModo = ImageEngine.PINCEL_BORRAR;

    private boolean locked;
    private boolean varita;
    private boolean rejillaOn;
    private boolean destroyed;
    private boolean volumeUpHeld;
    private boolean volumeDownHeld;
    private long unlockGraceUntil;
    private int lastOrientation;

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

        editor = new Editor(presupuestoHistorial());
        editor.setOyente(this);
        exportador = new Exportador(this);

        buildUi();
        setContentView(root);
        editor.setLienzo(tracing);

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                insetTop = i.top;
                insetBottom = i.bottom;
                insetLeft = i.left;
                insetRight = i.right;
                insetIme = insets.getInsets(WindowInsets.Type.ime()).bottom;
            } else {
                insetTop = insets.getSystemWindowInsetTop();
                insetBottom = insets.getStableInsetBottom();
                insetLeft = insets.getSystemWindowInsetLeft();
                insetRight = insets.getSystemWindowInsetRight();
                int sis = insets.getSystemWindowInsetBottom();
                insetIme = sis > insetBottom ? sis : 0;
            }
            aplicarInsets();
            return insets;
        });

        alCambiar();
        Uri uri = extractImageUri(getIntent());
        if (uri != null) loadUri(uri);
    }

    /** Memoria para el historial: 1/8 de la RAM, entre 96 y 512 MB. */
    private long presupuestoHistorial() {
        long total = 2048L << 20;
        try {
            ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            if (mi.totalMem > 0) total = mi.totalMem;
        } catch (Exception ignored) {
        }
        return Math.max(96L << 20, Math.min(512L << 20, total / 8));
    }

    // ------------------------------------------------------------------
    // Construcción de la interfaz
    // ------------------------------------------------------------------

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Tema.NOCHE);

        tracing = new TracingView(this);
        tracing.setOyente(this);
        root.addView(tracing, match());

        buildEmptyView();

        barraSup = new BarraSuperior(this);
        root.addView(barraSup.vista, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        buildPildora();

        barraInf = new BarraInferior(this);
        root.addView(barraInf.vista, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        hojaContenedor = new FrameLayout(this);
        root.addView(hojaContenedor, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        avisos = new Avisos(this, root);
        buildLockHint();

        View.OnLayoutChangeListener rel = (v, l, t, r, b, ol, ot, or, ob) -> actualizarRelleno();
        barraSup.vista.addOnLayoutChangeListener(rel);
        barraInf.vista.addOnLayoutChangeListener(rel);
        hojaContenedor.addOnLayoutChangeListener(rel);
    }

    private void buildEmptyView() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(28), dp(24), dp(28), dp(24));

        ImageView punto = new ImageView(this);
        punto.setImageResource(R.drawable.punto_idle);
        punto.setAdjustViewBounds(true);
        punto.setContentDescription("Punto, la mascota de Calco Studio");
        box.addView(punto, new LinearLayout.LayoutParams(dp(170), dp(186)));
        ObjectAnimator flota = ObjectAnimator.ofFloat(punto, "translationY", 0f, -dp(8));
        flota.setDuration(1800);
        flota.setRepeatMode(ValueAnimator.REVERSE);
        flota.setRepeatCount(ValueAnimator.INFINITE);
        flota.setInterpolator(new DecelerateInterpolator());
        flota.start();

        TextView title = Tema.texto(this, "Calco Studio", 36f, Tema.CREMA);
        title.setTypeface(Tema.fuenteTitulo(this));
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(10), 0, 0);
        box.addView(title);

        TextView sub = Tema.texto(this, "Calca, recorta y crea", 16f, Tema.SUAVE);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(2), 0, dp(24));
        box.addView(sub);

        LinearLayout open = Tema.botonPrincipal(this, R.drawable.ic_anadir_imagen, "Abrir una imagen",
                this::abrirImagen);
        open.setMinimumHeight(dp(56));
        open.setPadding(dp(24), dp(10), dp(28), dp(10));
        box.addView(open, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout misStickers = Tema.botonSecundario(this, R.drawable.ic_sticker, "Mis stickers",
                this::mostrarStickers);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dp(12);
        box.addView(misStickers, mlp);

        TextView note = Tema.texto(this,
                "Quítale el fondo, conviértela en sticker o bloquea la pantalla para calcarla en papel.",
                13.5f, Tema.SUAVE);
        note.setGravity(Gravity.CENTER);
        note.setLineSpacing(dp(2), 1f);
        note.setMaxWidth(dp(300));
        note.setPadding(0, dp(20), 0, 0);
        box.addView(note);

        sv.addView(box, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        emptyView = sv;
        root.addView(emptyView, match());
    }

    private void buildPildora() {
        pildora = new LinearLayout(this);
        pildora.setOrientation(LinearLayout.VERTICAL);
        pildora.setBackground(Tema.redondo(0xF21F2843, dp(26), Tema.TURQUESA, dp(1.5f)));
        pildora.setElevation(dp(8));
        pildora.setPadding(dp(14), dp(2), dp(2), dp(2));
        pildora.setClickable(true);
        pildora.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.leftMargin = lp.rightMargin = dp(8);
        root.addView(pildora, lp);
    }

    /** Píldora flotante que muestra la herramienta activa, sus opciones y ✕ para salir. */
    private void rellenarPildora() {
        pildora.removeAllViews();
        if (herramienta == TracingView.SIN_HERRAMIENTA) return;
        LinearLayout fila = new LinearLayout(this);
        fila.setOrientation(LinearLayout.HORIZONTAL);
        fila.setGravity(Gravity.CENTER_VERTICAL);
        int icono = herramienta == TracingView.VARITA ? R.drawable.ic_varita
                : herramienta == TracingView.LAZO ? R.drawable.ic_lazo : R.drawable.ic_pincel;
        ImageView iv = Tema.icono(this, icono, Tema.TURQUESA, 22);
        ((LinearLayout.LayoutParams) iv.getLayoutParams()).rightMargin = dp(10);
        fila.addView(iv);
        if (herramienta == TracingView.VARITA) {
            TextView t = Tema.texto(this, "Varita · toca el fondo para borrarlo", 14f, Tema.TEXTO);
            t.setSingleLine(true);
            fila.addView(t);
        } else if (herramienta == TracingView.LAZO) {
            fila.addView(fichaPildora("Conservar dentro", lazoModo == ImageEngine.LAZO_CONSERVAR,
                    () -> { lazoModo = ImageEngine.LAZO_CONSERVAR; rellenarPildora(); }));
            fila.addView(fichaPildora("Borrar dentro", lazoModo == ImageEngine.LAZO_BORRAR,
                    () -> { lazoModo = ImageEngine.LAZO_BORRAR; rellenarPildora(); }));
        } else {
            fila.addView(fichaPildora("Borrar", pincelModo == ImageEngine.PINCEL_BORRAR,
                    () -> { pincelModo = ImageEngine.PINCEL_BORRAR; rellenarPildora(); }));
            fila.addView(fichaPildora("Restaurar", pincelModo == ImageEngine.PINCEL_RESTAURAR,
                    () -> { pincelModo = ImageEngine.PINCEL_RESTAURAR; rellenarPildora(); }));
        }
        String salir = herramienta == TracingView.VARITA ? "Salir de la varita"
                : herramienta == TracingView.LAZO ? "Salir del lazo" : "Salir del pincel";
        fila.addView(Tema.botonIcono(this, R.drawable.ic_cerrar, salir, () -> herramienta(TracingView.SIN_HERRAMIENTA)));
        pildora.addView(fila, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(50)));
        if (herramienta == TracingView.PINCEL) {
            tracing.setPincel(tracing.pincelDp(), pincelModo == ImageEngine.PINCEL_RESTAURAR ? Tema.TURQUESA : Tema.NARANJA);
            Tema.Deslizador tam = new Tema.Deslizador(this, "Tamaño del pincel", 8, 90, " dp",
                    v -> tracing.setPincel(v, pincelModo == ImageEngine.PINCEL_RESTAURAR ? Tema.TURQUESA : Tema.NARANJA),
                    null);
            tam.poner(tracing.pincelDp());
            tam.vista.setPadding(0, 0, dp(12), dp(2));
            pildora.addView(tam.vista, new LinearLayout.LayoutParams(dp(280), ViewGroup.LayoutParams.WRAP_CONTENT));
        } else if (herramienta == TracingView.LAZO) {
            tracing.setPincel(tracing.pincelDp(), lazoModo == ImageEngine.LAZO_BORRAR ? Tema.NARANJA : Tema.TURQUESA);
        }
    }

    private TextView fichaPildora(String texto, boolean marcada, Runnable r) {
        TextView t = Tema.ficha(this, texto, r);
        t.setMinHeight(dp(38));
        t.setTextSize(13f);
        Tema.marcarFicha(this, t, marcada);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(38));
        lp.rightMargin = dp(6);
        t.setLayoutParams(lp);
        return t;
    }

    private void buildLockHint() {
        lockHint = new LinearLayout(this);
        lockHint.setOrientation(LinearLayout.VERTICAL);
        lockHint.setGravity(Gravity.CENTER);
        lockHint.setPadding(dp(26), dp(22), dp(26), dp(22));
        lockHint.setBackground(Tema.redondo(0xE6141A2E, dp(22), 0x552EC4B6, dp(1)));
        ImageView iv = Tema.icono(this, R.drawable.ic_candado, Tema.TURQUESA, 34);
        lockHint.addView(iv);
        TextView t = Tema.texto(this, "Mesa de luz bloqueada", 22f, Tema.CREMA);
        t.setTypeface(Tema.fuenteTitulo(this));
        t.setPadding(0, dp(10), 0, dp(8));
        lockHint.addView(t, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView s = Tema.texto(this, "Para salir: VOL+ y VOL− a la vez,\n"
                + "o dos dedos quietos 3 segundos.", 15f, Tema.TEXTO);
        s.setGravity(Gravity.CENTER);
        s.setLineSpacing(dp(3), 1f);
        lockHint.addView(s, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        lockHint.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        lp.leftMargin = lp.rightMargin = dp(20);
        root.addView(lockHint, lp);
    }

    private void aplicarInsets() {
        barraSup.vista.setPadding(dp(4) + insetLeft, dp(4) + insetTop, dp(8) + insetRight, dp(4));
        barraInf.vista.setPadding(insetLeft, 0, insetRight, insetBottom);
        emptyView.setPadding(insetLeft, insetTop + dp(56), insetRight, insetBottom);
        limitarHoja();
        actualizarRelleno();
    }

    /** Con el teclado abierto, la hoja sube encima de él y se hace más baja. */
    private void limitarHoja() {
        if (hoja == null) return;
        int relleno = Math.max(insetBottom, insetIme);
        hoja.limitar(alturaMaxHoja() + relleno, relleno);
    }

    private int alturaMaxHoja() {
        int h = root.getHeight() > 0 ? root.getHeight() : getResources().getDisplayMetrics().heightPixels;
        int max = Math.round(h * 0.45f);
        if (insetIme > 0) {
            int libre = h - insetIme - barraSup.vista.getHeight() - dp(150);
            max = Math.max(dp(150), Math.min(max, libre));
        }
        return max;
    }

    /** Lo que tapan las barras, para encajar el lienzo y colocar avisos y píldora. */
    private void actualizarRelleno() {
        if (locked) return;
        int top = barraSup.vista.getHeight();
        int bottom;
        if (hoja != null) bottom = hojaContenedor.getHeight();
        else if (barraInf.vista.getVisibility() == View.VISIBLE) bottom = barraInf.vista.getHeight();
        else bottom = insetBottom;
        tracing.setRelleno(top, bottom);
        avisos.margenes(bottom, top);
        FrameLayout.LayoutParams plp = (FrameLayout.LayoutParams) pildora.getLayoutParams();
        if (plp.topMargin != top + dp(10)) {
            plp.topMargin = top + dp(10);
            pildora.setLayoutParams(plp);
        }
    }

    // ------------------------------------------------------------------
    // Estado de la pantalla
    // ------------------------------------------------------------------

    @Override
    public void alCambiar() {
        if (destroyed) return;
        barraSup.actualizar(editor);
        barraInf.actualizar(editor);
        if (herramienta != TracingView.SIN_HERRAMIENTA && editor.seleccionada() == null) {
            herramienta(TracingView.SIN_HERRAMIENTA);
        }
        if (hoja != null) {
            if (hoja.requiereCapa() && editor.seleccionada() == null) cerrarHoja();
            else hoja.sincronizar();
        }
        emptyView.setVisibility(editor.vacio() && !locked ? View.VISIBLE : View.GONE);
        boolean barra = !locked && hoja == null && herramienta == TracingView.SIN_HERRAMIENTA && !editor.vacio();
        barraInf.vista.setVisibility(barra ? View.VISIBLE : View.GONE);
        // Con la hoja de Exportar abierta se ve el resultado tal cual, sin marco.
        tracing.setMarcoVisible(!(hoja instanceof HojaExportar));
        actualizarRelleno();
    }

    @Override
    public void alOcupado(boolean ocupado) {
        if (!destroyed) barraSup.ocupado(ocupado && !locked);
    }

    @Override
    public void alSinMemoria() {
        aviso("Imagen demasiado grande para la memoria", null, null);
    }

    // ------------------------------------------------------------------
    // Anfitrion
    // ------------------------------------------------------------------

    @Override
    public Activity actividad() {
        return this;
    }

    @Override
    public Editor editor() {
        return editor;
    }

    @Override
    public TracingView lienzo() {
        return tracing;
    }

    @Override
    public void abrirImagen() {
        if (locked) return;
        if (editor.lleno()) {
            aviso("Máximo " + Editor.MAX_CAPAS + " capas. Colapsa o borra alguna.", null, null);
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        try {
            startActivityForResult(intent, REQ_OPEN);
        } catch (Exception e) {
            Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
            fallback.setType("image/*");
            try {
                startActivityForResult(fallback, REQ_OPEN);
            } catch (Exception e2) {
                aviso("No hay ninguna app para elegir imágenes", null, null);
            }
        }
    }

    @Override
    public void mostrarExportar() {
        if (locked) return;
        if (!tracing.hasContent()) {
            aviso("No hay ninguna capa visible", null, null);
            return;
        }
        abrirHoja(new HojaExportar(this, exportador));
    }

    @Override
    public void mostrarCapas() {
        if (locked || editor.vacio()) return;
        if (hoja instanceof PanelCapas) {
            cerrarHoja();
            return;
        }
        abrirHoja(new PanelCapas(this));
        if (editor.numCapas() > 1) {
            pista("reordenar", "Arrastra el asa ⋮⋮ para cambiar el orden de las capas");
        }
    }

    @Override
    public void abrirHoja(Hoja nueva) {
        if (locked) return;
        if (nueva.requiereCapa() && editor.seleccionada() == null) return;
        if (herramienta != TracingView.SIN_HERRAMIENTA) herramienta(TracingView.SIN_HERRAMIENTA);
        quitarHoja();
        hoja = nueva;
        avisos.ocultar();
        limitarHoja();
        hoja.sincronizar();
        hojaContenedor.addView(hoja.vista, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        hoja.vista.setTranslationY(dp(260));
        hoja.vista.animate().translationY(0).setDuration(200)
                .setInterpolator(new DecelerateInterpolator()).start();
        alCambiar();
    }

    @Override
    public void cerrarHoja() {
        if (hoja == null) return;
        ocultarTeclado();
        Hoja h = hoja;
        hoja = null;
        h.alCerrar();
        h.vista.animate().translationY(h.vista.getHeight()).setDuration(160)
                .setInterpolator(new AccelerateInterpolator())
                .withEndAction(() -> hojaContenedor.removeView(h.vista)).start();
        alCambiar();
    }

    private void quitarHoja() {
        if (hoja == null) return;
        ocultarTeclado();
        hoja.alCerrar();
        hoja.vista.animate().cancel();
        hojaContenedor.removeAllViews();
        hoja = null;
    }

    @Override
    public void activarVarita(boolean si) {
        herramienta(si ? TracingView.VARITA : TracingView.SIN_HERRAMIENTA);
    }

    @Override
    public void herramienta(int h) {
        boolean si = h != TracingView.SIN_HERRAMIENTA;
        if (si && (locked || editor.seleccionada() == null)) return;
        if (si) quitarHoja();
        herramienta = h;
        varita = si;
        tracing.setHerramienta(h);
        rellenarPildora();
        pildora.setVisibility(si ? View.VISIBLE : View.GONE);
        if (h == TracingView.LAZO) pista("lazo", "Rodea con el dedo la zona: conserva o borra lo de dentro");
        if (h == TracingView.PINCEL) pista("pincel", "Pinta para borrar; «Restaurar» devuelve lo borrado");
        alCambiar();
    }

    @Override
    public void editarTexto(boolean nueva) {
        Layer l = editor.seleccionada();
        if (l == null || !l.esTexto()) return;
        abrirHoja(new HojaTexto(this, nueva));
    }

    @Override
    public void mostrarAnadir() {
        if (locked) return;
        if (editor.vacio()) {
            abrirImagen();
            return;
        }
        abrirHoja(new HojaAnadir(this));
    }

    @Override
    public void mostrarStickers() {
        if (locked) return;
        abrirHoja(new HojaStickers(this));
    }

    @Override
    public void ocultarTeclado() {
        View f = getCurrentFocus();
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow((f != null ? f : root).getWindowToken(), 0);
        if (f != null) f.clearFocus();
    }

    @Override
    public void alternarRejilla() {
        rejillaOn = !rejillaOn;
        tracing.setGridEnabled(rejillaOn);
        barraInf.actualizar(editor);
    }

    @Override
    public boolean rejilla() {
        return rejillaOn;
    }

    @Override
    public void deshacer() {
        if (locked) return;
        String paso = editor.deshacer();
        if (paso != null) aviso("Deshecho: " + paso, null, null);
    }

    @Override
    public void rehacer() {
        if (locked) return;
        String paso = editor.rehacer();
        if (paso != null) aviso("Rehecho: " + paso, null, null);
    }

    @Override
    public void aviso(String texto, String accion, Runnable alPulsar) {
        if (!locked && !destroyed) avisos.aviso(texto, accion, alPulsar);
    }

    @Override
    public void pista(String clave, String texto) {
        if (!locked && !destroyed) avisos.pista(clave, texto);
    }

    // ------------------------------------------------------------------
    // Lienzo
    // ------------------------------------------------------------------

    @Override
    public void alSeleccionar(int indice) {
        editor.seleccionar(indice);
    }

    @Override
    public void alTerminarGesto() {
        editor.gestoTerminado();
    }

    @Override
    public void alDobleToqueTexto(int indice) {
        editor.seleccionar(indice);
        editarTexto(false);
    }

    @Override
    public void alTerminarVista() {
        editor.ajustarNitidez();
    }

    @Override
    public void alTrazo(float[] puntos, float radio) {
        int modo = herramienta == TracingView.LAZO ? lazoModo : pincelModo;
        if (!editor.trazo(puntos, radio, modo)) aviso("Elige una capa de imagen", null, null);
    }

    @Override
    public void alTocarVarita(float docX, float docY) {
        if (!editor.varita(docX, docY)) aviso("Toca dentro de la capa seleccionada", null, null);
    }

    @Override
    public void alDesbloquear() {
        unlockScreen();
    }

    // ------------------------------------------------------------------
    // Apertura de imágenes
    // ------------------------------------------------------------------

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OPEN && resultCode == RESULT_OK && data != null && data.getData() != null) {
            loadUri(data.getData());
        }
    }

    private void loadUri(Uri uri) {
        new Thread(() -> {
            try {
                Bitmap bitmap = decode(uri);
                runOnUiThread(() -> {
                    if (destroyed) {
                        bitmap.recycle();
                        return;
                    }
                    boolean primera = editor.vacio();
                    boolean anadida;
                    try {
                        anadida = editor.anadirImagen(bitmap);
                    } catch (OutOfMemoryError e) {
                        bitmap.recycle();
                        alSinMemoria();
                        return;
                    }
                    if (!anadida) {
                        bitmap.recycle();
                        aviso("Máximo " + Editor.MAX_CAPAS + " capas", null, null);
                        return;
                    }
                    if (primera) {
                        pista("mover14", "Mueve la capa con el dedo y pellizca para escalarla. "
                                + "Para quitarle el fondo, usa «Quitar fondo» abajo.");
                    } else if (editor.numCapas() == 2) {
                        pista("capas", "En «Capas» puedes ordenarlas, ocultarlas y colapsarlas");
                    }
                });
            } catch (Throwable t) {
                final boolean memoria = t instanceof OutOfMemoryError;
                runOnUiThread(() -> {
                    if (destroyed) return;
                    if (memoria) alSinMemoria();
                    else aviso("No se pudo abrir la imagen", null, null);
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
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new IOException("imagen no válida");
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
                orientation = new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION,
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
            Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), m, true);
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

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == Exportador.REQ_PERMISO) exportador.alResultadoPermiso(grantResults);
    }

    // ------------------------------------------------------------------
    // Bloqueo (mesa de luz)
    // ------------------------------------------------------------------

    @Override
    public void bloquear() {
        if (locked) return;
        if (!tracing.hasContent()) {
            aviso("Abre una imagen primero", null, null);
            return;
        }
        quitarHoja();
        if (herramienta != TracingView.SIN_HERRAMIENTA) herramienta(TracingView.SIN_HERRAMIENTA);
        avisos.ocultarTodo();
        locked = true;
        volumeUpHeld = false;
        volumeDownHeld = false;
        barraSup.vista.setVisibility(View.GONE);
        barraInf.vista.setVisibility(View.GONE);
        emptyView.setVisibility(View.GONE);
        barraSup.ocupado(false);
        tracing.setLocked(true);

        lockHint.animate().cancel();
        lockHint.setAlpha(1f);
        lockHint.setVisibility(View.VISIBLE);
        lockHint.animate().alpha(0f).setStartDelay(4200).setDuration(700)
                .withEndAction(() -> lockHint.setVisibility(View.GONE)).start();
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
        barraSup.vista.setVisibility(View.VISIBLE);
        alCambiar();
        aviso("Pantalla desbloqueada", null, null);
    }

    private void enterImmersive() {
        setScreenBrightness(1f);
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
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
        if (!locked && isVolume && SystemClock.uptimeMillis() < unlockGraceUntil) return true;
        if (locked) {
            if (isVolume) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    if (event.getRepeatCount() == 0) {
                        if (code == KeyEvent.KEYCODE_VOLUME_UP) volumeUpHeld = true;
                        else volumeDownHeld = true;
                        if (volumeUpHeld && volumeDownHeld) unlockScreen();
                    }
                } else if (event.getAction() == KeyEvent.ACTION_UP) {
                    if (code == KeyEvent.KEYCODE_VOLUME_UP) volumeUpHeld = false;
                    else volumeDownHeld = false;
                }
                return true;
            }
            // Ninguna otra tecla saca del bloqueo ni llega a la interfaz.
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        if (locked) return;
        if (hoja != null) {
            cerrarHoja();
            return;
        }
        if (herramienta != TracingView.SIN_HERRAMIENTA) {
            herramienta(TracingView.SIN_HERRAMIENTA);
            return;
        }
        if (editor.seleccionada() != null) {
            editor.seleccionar(-1);
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        Uri uri = extractImageUri(intent);
        if (uri != null && !locked) loadUri(uri);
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
            Uri u = intent.getClipData().getItemAt(0).getUri();
            if (u != null && "content".equals(u.getScheme())) return u;
        }
        return null;
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && locked && !destroyed) enterImmersive();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (locked) enterImmersive();
        // Deshacer y rehacer se pintan siempre según el historial real.
        alCambiar();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (newConfig.orientation != lastOrientation) {
            lastOrientation = newConfig.orientation;
            if (hoja != null) hoja.limitar(alturaMaxHoja(), insetBottom);
            tracing.postDelayed(() -> {
                if (!destroyed) tracing.fit();
            }, 80);
        }
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        editor.cerrar();
        exportador.liberar();
        super.onDestroy();
    }

    // ------------------------------------------------------------------
    // Utilidades
    // ------------------------------------------------------------------

    private int dp(float value) {
        return Tema.dp(this, value);
    }

    private static FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }
}
