package io.github.dantendan.calco;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.annotation.TargetApi;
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
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import io.github.dantendan.calco.ui.Anfitrion;
import io.github.dantendan.calco.ui.Avisos;
import io.github.dantendan.calco.ui.BarraInferior;
import io.github.dantendan.calco.ui.BarraSuperior;
import io.github.dantendan.calco.ui.Dialogos;
import io.github.dantendan.calco.ui.Hoja;
import io.github.dantendan.calco.ui.HojaAnadir;
import io.github.dantendan.calco.ui.HojaAuto;
import io.github.dantendan.calco.ui.HojaExportar;
import io.github.dantendan.calco.ui.HojaHueco;
import io.github.dantendan.calco.ui.HojaMeme;
import io.github.dantendan.calco.ui.HojaModos;
import io.github.dantendan.calco.ui.HojaRecorte;
import io.github.dantendan.calco.ui.Inicio;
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
    private static final int REQ_COLLAGE = 103;
    private static final int REQ_HUECO = 104;
    private static final int REQ_PAQUETE = 105;
    private static final int REQ_VIDEO = 106;

    private FrameLayout root;
    private TracingView tracing;
    private Editor editor;
    private Exportador exportador;
    private ReproductorClip reproductor;
    private BarraSuperior barraSup;
    private BarraInferior barraInf;
    private FrameLayout hojaContenedor;
    private Hoja hoja;
    private final Deque<Hoja> hojasAnteriores = new ArrayDeque<>();
    private OnBackInvokedCallback callbackAtras;
    private View emptyView;
    private Inicio inicio;
    private MesaLuz mesa;
    private int modo = MODO_EDITAR;
    private int modoPendiente = -1;
    /** Fotos que esperan su collage (al elegir más de 9). */
    private final List<Uri> pendientes = new ArrayList<>();
    private Layer capaHuecoPendiente;
    private int huecoPendiente = -1;
    /** Sube al cerrar el dibujo: los trabajos en segundo plano de antes ya no tocan el lienzo nuevo. */
    private int sesion;
    private TextView lockParte;
    private boolean volCombo;
    private boolean herramientaDesdeRecorte;
    private boolean previaMesa;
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
        reproductor = new ReproductorClip(this, new ReproductorClip.Oyente() {
            @Override
            public void refrescar() {
                if (!destroyed) tracing.refresh();
            }

            @Override
            public void estado(boolean cargando, boolean reproduciendo) {
                if (hoja instanceof io.github.dantendan.calco.ui.HojaVideo) {
                    ((io.github.dantendan.calco.ui.HojaVideo) hoja).estadoReproductor(cargando, reproduciendo);
                }
            }
        });
        mesa = new MesaLuz(this);

        buildUi();
        setContentView(root);
        editor.setLienzo(tracing);
        mesa.aplicar(tracing, getResources().getDisplayMetrics());

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                insetTop = i.top;
                insetBottom = i.bottom;
                insetLeft = i.left;
                insetRight = i.right;
                insetIme = insets.isVisible(WindowInsets.Type.ime())
                        ? insets.getInsets(WindowInsets.Type.ime()).bottom : 0;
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
        Uri paqueteRecibido = extraerPaquete(getIntent());
        Uri uri = paqueteRecibido == null ? extractImageUri(getIntent()) : null;
        if (paqueteRecibido != null) importarDesde(paqueteRecibido);
        else if (uri != null) loadUri(uri);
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
        // La hoja y la píldora de herramienta cambian de altura (abrir, desplegar,
        // teclado…): el lienzo se vuelve a encajar en el hueco que queda libre.
        hojaContenedor.addOnLayoutChangeListener(rel);
        pildora.addOnLayoutChangeListener(rel);
    }

    private void buildEmptyView() {
        inicio = new Inicio(this);
        emptyView = inicio.vista;
        root.addView(emptyView, match());
        inicio.refrescarRecientes();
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

    /** Píldora flotante que muestra la herramienta activa, sus opciones y el botón de cierre. */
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
        TextView s = Tema.texto(this, "Para salir: VOL+ y VOL− a la vez.", 15f, Tema.TEXTO);
        lockHintTexto = s;
        s.setGravity(Gravity.CENTER);
        s.setLineSpacing(dp(3), 1f);
        lockHint.addView(s, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        lockHint.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        lp.leftMargin = lp.rightMargin = dp(20);
        root.addView(lockHint, lp);

        // «Parte 2 de 6» mientras se calca por partes.
        lockParte = Tema.texto(this, "", 15f, Tema.CREMA);
        lockParte.setTypeface(Tema.medio());
        lockParte.setPadding(dp(14), dp(6), dp(14), dp(6));
        lockParte.setBackground(Tema.redondo(0xCC141A2E, dp(14)));
        lockParte.setVisibility(View.GONE);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        plp.topMargin = dp(12);
        root.addView(lockParte, plp);
    }

    private TextView lockHintTexto;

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

    /**
     * Lo que tapan las barras, la hoja y la píldora, para encajar el lienzo y
     * colocar avisos y píldora. Mientras haya una hoja abierta (o una
     * herramienta lanzada desde Quitar fondo) el lienzo se encaja con
     * animación en el hueco libre y al cerrarla vuelve a la vista de antes.
     */
    private void actualizarRelleno() {
        if (locked) return;
        int top = barraSup.vista.getHeight();
        int bottom;
        boolean conHoja = hoja != null;
        if (conHoja) bottom = hoja.vista.getHeight();
        else if (barraInf.vista.getVisibility() == View.VISIBLE) bottom = barraInf.vista.getHeight();
        else bottom = insetBottom;
        boolean conHerramienta = herramienta != TracingView.SIN_HERRAMIENTA;
        int topLienzo = top;
        if (conHerramienta && pildora.getVisibility() == View.VISIBLE && pildora.getHeight() > 0) {
            topLienzo = top + dp(10) + pildora.getHeight();
        }
        // Una hoja recién añadida aún no tiene altura: la pondrá su primer layout.
        if (!conHoja || bottom > 0) {
            tracing.setRelleno(topLienzo, bottom, conHoja || (conHerramienta && herramientaDesdeRecorte));
        }
        if (conHoja && bottom == 0) bottom = hojaContenedor.getHeight();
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
        if (reproductor != null) reproductor.comprobar(editor.capaVideo());
        barraSup.ponerModo(modo);
        barraSup.actualizar(editor);
        barraInf.actualizar(editor);
        if (hoja != null && !hoja.disponible()) cerrarHoja();
        if (herramienta != TracingView.SIN_HERRAMIENTA && editor.seleccionada() == null) {
            herramienta(TracingView.SIN_HERRAMIENTA);
        }
        if (hoja != null) hoja.sincronizar();
        boolean verInicio = editor.vacio() && !locked;
        if (verInicio && emptyView.getVisibility() != View.VISIBLE) {
            inicio.refrescarRecientes();
            inicio.animar();
        } else if (!verInicio) {
            inicio.parar();
        }
        emptyView.setVisibility(verInicio ? View.VISIBLE : View.GONE);
        // Fondo de vista previa solo mientras se recorta (hoja o herramienta lanzada desde ella).
        boolean recorte = !locked && (hoja instanceof HojaRecorte
                || (herramienta != TracingView.SIN_HERRAMIENTA && herramientaDesdeRecorte));
        tracing.setFondoVista(recorte ? HojaRecorte.fondoVista(this) : -1);
        boolean barra = !locked && hoja == null && herramienta == TracingView.SIN_HERRAMIENTA && !editor.vacio();
        barraInf.vista.setVisibility(barra ? View.VISIBLE : View.GONE);
        // Con la hoja de Exportar abierta se ve el resultado tal cual, sin marco.
        tracing.setMarcoVisible(!(hoja instanceof HojaExportar));
        actualizarRelleno();
        actualizarCallbackAtras();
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
        if (editor.tieneVideo()) {
            abrirHojaPrincipal(new io.github.dantendan.calco.ui.HojaGif(this, exportador));
            return;
        }
        abrirHojaPrincipal(new HojaExportar(this, exportador));
    }

    @Override
    public void mostrarCapas() {
        if (locked || editor.vacio()) return;
        if (hoja instanceof PanelCapas) {
            cerrarHoja();
            return;
        }
        abrirHojaPrincipal(new PanelCapas(this));
        if (editor.numCapas() > 1) {
            pista("reordenar", "Arrastra el asa para cambiar el orden de las capas");
        }
    }

    /** Las acciones de la barra superior empiezan una navegación nueva. */
    private void abrirHojaPrincipal(Hoja nueva) {
        descartarHojas();
        ponerHerramienta(TracingView.SIN_HERRAMIENTA);
        mostrarHoja(nueva, true);
        alCambiar();
    }

    @Override
    public void abrirHoja(Hoja nueva) {
        if (locked || !nueva.disponible()) return;
        if (herramienta != TracingView.SIN_HERRAMIENTA) {
            ponerHerramienta(TracingView.SIN_HERRAMIENTA);
            restaurarHoja(false);
        }
        suspenderHoja();
        mostrarHoja(nueva, true);
        alCambiar();
    }

    private void mostrarHoja(Hoja nueva, boolean animar) {
        hoja = nueva;
        avisos.ocultar();
        limitarHoja();
        hojaContenedor.addView(nueva.vista, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        nueva.mostrar();
        nueva.vista.setTranslationY(animar ? dp(260) : 0f);
        if (animar) {
            nueva.vista.animate().translationY(0f).setDuration(200)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
    }

    private void suspenderHoja() {
        if (hoja == null) return;
        Hoja anterior = hoja;
        hoja = null;
        ocultarTeclado();
        anterior.ocultar();
        anterior.vista.animate().cancel();
        hojaContenedor.removeView(anterior.vista);
        hojasAnteriores.push(anterior);
    }

    private void restaurarHoja(boolean animar) {
        while (!hojasAnteriores.isEmpty()) {
            Hoja anterior = hojasAnteriores.pop();
            if (anterior.disponible()) {
                mostrarHoja(anterior, animar);
                return;
            }
            anterior.alCerrar();
        }
    }

    @Override
    public void cerrarHoja() {
        if (hoja == null) return;
        ocultarTeclado();
        Hoja saliente = hoja;
        hoja = null;
        saliente.ocultar();
        restaurarHoja(false);
        saliente.alCerrar();
        saliente.vista.bringToFront();
        saliente.vista.animate().translationY(saliente.vista.getHeight()).setDuration(160)
                .setInterpolator(new AccelerateInterpolator())
                .withEndAction(() -> hojaContenedor.removeView(saliente.vista)).start();
        alCambiar();
    }

    private void descartarHojas() {
        if (hoja != null) {
            Hoja saliente = hoja;
            hoja = null;
            ocultarTeclado();
            saliente.ocultar();
            saliente.vista.animate().cancel();
            saliente.alCerrar();
        }
        hojaContenedor.removeAllViews();
        while (!hojasAnteriores.isEmpty()) hojasAnteriores.pop().alCerrar();
    }

    @Override
    public void activarVarita(boolean si) {
        herramienta(si ? TracingView.VARITA : TracingView.SIN_HERRAMIENTA);
    }

    @Override
    public void herramienta(int h) {
        if (h == herramienta) return;
        boolean activa = h != TracingView.SIN_HERRAMIENTA;
        if (activa && (locked || editor.seleccionada() == null)) return;
        if (activa && hoja != null) suspenderHoja();
        ponerHerramienta(h);
        if (!activa) restaurarHoja(true);
        if (h == TracingView.LAZO) pista("lazo", "Rodea con el dedo la zona: conserva o borra lo de dentro");
        if (h == TracingView.PINCEL) pista("pincel", "Pinta para borrar; «Restaurar» devuelve lo borrado");
        alCambiar();
    }

    private void ponerHerramienta(int h) {
        if (h == herramienta) return;
        herramienta = h;
        boolean activa = h != TracingView.SIN_HERRAMIENTA;
        herramientaDesdeRecorte = activa && hojasAnteriores.peek() instanceof HojaRecorte;
        tracing.setHerramienta(h);
        rellenarPildora();
        pildora.setVisibility(activa ? View.VISIBLE : View.GONE);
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
        mesa.rejilla = !mesa.rejilla;
        mesa.guardar();
        aplicarMesa();
    }

    @Override
    public boolean rejilla() {
        return mesa.rejilla;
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
        if (requestCode == REQ_OPEN) {
            if (resultCode == RESULT_OK && data != null && esContent(data.getData())) {
                loadUri(data.getData());
            } else {
                if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                    aviso("No se pudo abrir la imagen", null, null);
                }
                modoPendiente = -1;
            }
        } else if (requestCode == 200) {
            // Respuesta de WhatsApp al añadir un paquete: si lo rechaza, dice por qué.
            String err = data == null ? null : data.getStringExtra("validation_error");
            if (resultCode != RESULT_OK && err != null) {
                aviso("WhatsApp no aceptó el paquete: " + err, null, null);
            }
        } else if (requestCode == REQ_VIDEO) {
            if (resultCode == RESULT_OK && data != null && esContent(data.getData())) {
                cargarVideo(data.getData());
            } else if (resultCode == RESULT_OK) {
                aviso("No se pudo abrir el vídeo", null, null);
            }
        } else if (requestCode == REQ_PAQUETE) {
            if (resultCode == RESULT_OK && data != null && esContent(data.getData())) {
                importarDesde(data.getData());
            }
        } else if (requestCode == REQ_COLLAGE) {
            if (resultCode == RESULT_OK && data != null) {
                List<Uri> uris = urisDe(data);
                if (uris.isEmpty()) aviso("No se pudieron abrir las fotos", null, null);
                else fotosElegidas(uris);
            }
        } else if (requestCode == REQ_HUECO) {
            if (resultCode == RESULT_OK && data != null && esContent(data.getData())) {
                fotoParaHueco(data.getData());
            } else {
                if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                    aviso("No se pudo abrir la imagen", null, null);
                }
                capaHuecoPendiente = null;
            }
        }
    }

    @Override
    public ReproductorClip reproductor() {
        return reproductor;
    }

    @Override
    public void abrirVideo() {
        if (locked) return;
        if (!editor.vacio()) {
            aviso("El vídeo se abre en un lienzo nuevo: vacía este primero", null, null);
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("video/*");
        try {
            startActivityForResult(intent, REQ_VIDEO);
        } catch (Exception e) {
            Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
            fallback.setType("video/*");
            try {
                startActivityForResult(fallback, REQ_VIDEO);
            } catch (Exception e2) {
                aviso("No hay ninguna app para elegir vídeos", null, null);
            }
        }
    }

    /** Lee los datos y la portada del vídeo en un hilo y lo abre en el lienzo. */
    private void cargarVideo(Uri uri) {
        aviso("Abriendo el vídeo…", null, null);
        new Thread(() -> {
            Bitmap portada = null;
            String error = null;
            Video.Info info = null;
            try {
                info = Video.info(this, uri);
                portada = Video.fotograma(this, uri, 0, 1080);
            } catch (OutOfMemoryError e) {
                error = "No hay memoria para abrir el vídeo";
            } catch (Exception e) {
                error = "No se pudo abrir el vídeo";
            }
            final Bitmap p = portada;
            final String err = error;
            final Video.Info datos = info;
            runOnUiThread(() -> {
                if (destroyed || err != null || p == null) {
                    if (p != null) p.recycle();
                    if (!destroyed) aviso(err != null ? err : "No se pudo abrir el vídeo", null, null);
                    return;
                }
                if (!editor.abrirVideo(p, new Clip(uri, datos.duracionMs))) {
                    p.recycle();
                    aviso("El vídeo se abre en un lienzo nuevo: vacía este primero", null, null);
                    return;
                }
                alCambiar();
                abrirHoja(new io.github.dantendan.calco.ui.HojaVideo(this));
                pista("video19", "Elige el tramo y pulsa «Reproducir». Con «Añadir» pones textos, "
                        + "emojis o stickers encima, y «GIF» arriba lo exporta.");
            });
        }, "calco-abrir-video").start();
    }

    /** Solo se aceptan URIs de contenido (nada de file:// ni otros esquemas). */
    private static boolean esContent(Uri u) {
        return u != null && "content".equals(u.getScheme());
    }

    private static List<Uri> urisDe(Intent data) {
        List<Uri> out = new ArrayList<>();
        android.content.ClipData cd = data.getClipData();
        if (cd != null) {
            for (int i = 0; i < cd.getItemCount(); i++) {
                Uri u = cd.getItemAt(i).getUri();
                if (esContent(u) && !out.contains(u)) out.add(u);
            }
        }
        if (out.isEmpty() && esContent(data.getData())) out.add(data.getData());
        return out;
    }

    // ------------------------------------------------------------------
    // Modos
    // ------------------------------------------------------------------

    @Override
    public int modo() {
        return modo;
    }

    @Override
    public void mostrarModos() {
        if (locked) return;
        abrirHoja(new HojaModos(this));
    }

    @Override
    public void cerrarDibujo() {
        if (locked || editor.vacio()) return;
        Dialogos.confirmarCerrarDibujo(this, () -> {
            if (locked || destroyed) return;
            descartarHojas();
            ponerHerramienta(TracingView.SIN_HERRAMIENTA);
            avisos.ocultarTodo();
            sesion++;
            modo = MODO_EDITAR;
            modoPendiente = -1;
            pendientes.clear();
            capaHuecoPendiente = null;
            huecoPendiente = -1;
            editor.cerrarDibujo();
            actualizarRelleno();
            alCambiar();
        });
    }

    @Override
    public void elegirModo(int m) {
        if (locked) return;
        modo = m;
        if (hoja instanceof HojaModos) cerrarHoja();
        if (m == MODO_COLLAGE) {
            Layer k = editor.ultimoCollage();
            if (k != null) {
                editor.seleccionar(editor.documento().layers.indexOf(k));
                abrirHoja(new HojaAuto(this));
            } else if (editor.vacio()) {
                abrirCollage();
            } else {
                autoCollage();
            }
            alCambiar();
            return;
        }
        if (editor.vacio()) {
            modoPendiente = m;
            alCambiar();
            abrirImagen();
            return;
        }
        accionDeModo(m, false);
        alCambiar();
    }

    /** Lo que hace cada modo con una imagen ya abierta. */
    private void accionDeModo(int m, boolean recienAbierta) {
        switch (m) {
            case MODO_CALCAR:
                editor.seleccionar(-1);
                pista("calcar15", "Pon el papel encima y pulsa «Calcar». La rejilla y la mesa de luz están abajo.");
                break;
            case MODO_STICKER: {
                Layer l = editor.seleccionada();
                if (l == null || l.esTexto() || l.esEmoji() || l.esCollage() || l.esVideo()) {
                    for (int i = editor.numCapas() - 1; i >= 0; i--) {
                        Layer o = editor.documento().layers.get(i);
                        if (!o.esTexto() && !o.esEmoji() && !o.esCollage() && !o.esVideo() && !Editor.esFranja(o)) {
                            editor.seleccionar(i);
                            break;
                        }
                    }
                }
                if (editor.seleccionada() != null && !editor.seleccionada().esTexto()
                        && !editor.seleccionada().esEmoji() && !editor.seleccionada().esVideo()) {
                    abrirHoja(new HojaRecorte(this));
                }
                pista("sticker15", "Elige cuánto fondo quitar y pulsa «Sticker» arriba para añadirlo a WhatsApp");
                break;
            }
            case MODO_MEME:
                abrirHoja(new HojaMeme(this));
                break;
            default:
                if (recienAbierta) {
                    pista("mover14", "Mueve la capa con el dedo y pellizca para escalarla. "
                            + "Para quitarle el fondo, usa «Quitar fondo» abajo.");
                }
                break;
        }
    }

    @Override
    public void mostrarExportar(int formato) {
        if (locked) return;
        if (!tracing.hasContent()) {
            aviso("No hay ninguna capa visible", null, null);
            return;
        }
        if (editor.tieneVideo()) {
            abrirHojaPrincipal(new io.github.dantendan.calco.ui.HojaGif(this, exportador));
            return;
        }
        abrirHojaPrincipal(new HojaExportar(this, exportador, formato));
    }

    @Override
    public void abrirUri(Uri uri) {
        if (locked || uri == null) return;
        if (editor.lleno()) {
            aviso("Máximo " + Editor.MAX_CAPAS + " capas. Colapsa o borra alguna.", null, null);
            return;
        }
        loadUri(uri);
    }

    // ------------------------------------------------------------------
    // Collage
    // ------------------------------------------------------------------

    @Override
    public void abrirCollage() {
        if (locked) return;
        if (editor.lleno()) {
            aviso("Máximo " + Editor.MAX_CAPAS + " capas. Un collage cuenta como una.", null, null);
            return;
        }
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(intent, REQ_COLLAGE);
            pista("collage_elegir", "Elige de 2 a 9 fotos (mantén pulsada una para marcar varias)");
        } catch (Exception e) {
            Intent doc = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            doc.addCategory(Intent.CATEGORY_OPENABLE);
            doc.setType("image/*");
            doc.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            try {
                startActivityForResult(doc, REQ_COLLAGE);
            } catch (Exception e2) {
                aviso("No hay ninguna app para elegir imágenes", null, null);
            }
        }
    }

    /** Llegan las fotos del selector: con más de 9 se propone dividir. */
    private void fotosElegidas(List<Uri> uris) {
        if (uris.isEmpty() || destroyed) return;
        if (uris.size() > Collage.MAX_FOTOS) {
            int n = uris.size();
            int partes = (n + Collage.MAX_FOTOS - 1) / Collage.MAX_FOTOS;
            String[] opciones = {"Dividir en " + partes + " collages (" + Collage.MAX_FOTOS + " + "
                    + (n - Collage.MAX_FOTOS) + (partes > 2 ? "…" : "") + ")",
                    "Solo las " + Collage.MAX_FOTOS + " primeras"};
            io.github.dantendan.calco.ui.Dialogos.elegir(this, "Has elegido " + n + " fotos; un collage admite "
                    + Collage.MAX_FOTOS, opciones, w -> {
                pendientes.clear();
                if (w == 0) pendientes.addAll(uris.subList(Collage.MAX_FOTOS, n));
                crearCollageDe(new ArrayList<>(uris.subList(0, Collage.MAX_FOTOS)));
            });
            return;
        }
        crearCollageDe(uris);
    }

    @Override
    public int fotosPendientes() {
        return pendientes.size();
    }

    @Override
    public void siguienteCollage() {
        if (pendientes.isEmpty() || locked) return;
        List<Uri> lote = new ArrayList<>(pendientes.subList(0, Math.min(Collage.MAX_FOTOS, pendientes.size())));
        pendientes.subList(0, lote.size()).clear();
        cerrarHoja();
        // Se sustituye solo el collage actual (y sus textos); el resto de capas se queda.
        Layer viejo = editor.collageSeleccionado();
        if (viejo == null) viejo = editor.ultimoCollage();
        crearCollageDe(lote, viejo);
    }

    private void crearCollageDe(List<Uri> uris) {
        crearCollageDe(uris, null);
    }

    /** Carga y analiza las fotos en segundo plano y crea el collage con la mejor propuesta. */
    private void crearCollageDe(List<Uri> uris, Layer sustituir) {
        final List<Layer> quitar = new ArrayList<>();
        if (sustituir != null) {
            quitar.add(sustituir);
            for (Layer o : editor.documento().layers) {
                if (o != sustituir && o.esTexto() && o.deCollage == sustituir.id) quitar.add(o);
            }
        }
        final int libresTexto = Math.max(0, Editor.MAX_CAPAS - (editor.numCapas() - quitar.size()) - 1);
        final android.content.ContentResolver cr = getContentResolver();
        aviso(uris.size() == 1 ? "Preparando la foto…" : "Preparando " + uris.size() + " fotos…", null, null);
        barraSup.ocupado(true);
        final int s = sesion;
        Fotos.enFondo(() -> {
            int lado = Fotos.ladoPara(uris.size());
            List<Collage.Foto> fs = new ArrayList<>();
            for (Uri u : uris) {
                try {
                    fs.add(Fotos.cargar(cr, u, lado));
                } catch (Throwable ignored) {
                    // Una foto que no se puede leer no impide el collage.
                }
            }
            if (fs.isEmpty()) return null;
            Collage.Foto[] arr = fs.toArray(new Collage.Foto[0]);
            List<AutoCollage.Propuesta> ps = AutoCollage.proponer(arr, null, 1, libresTexto);
            return ps.isEmpty() ? null : ps.get(0).collage;
        }, c -> {
            if (destroyed) return;
            barraSup.ocupado(editor.ocupado());
            if (s != sesion) return;
            if (c == null) {
                aviso("No se pudieron abrir las fotos", null, null);
                return;
            }
            if (c.fotos.length < uris.size()) aviso("Alguna foto no se pudo abrir", null, null);
            Layer l;
            if (!quitar.isEmpty() && editor.documento().layers.containsAll(quitar)) {
                l = editor.reemplazarPorCollage(quitar, c, "Siguiente collage");
                if (l != null) aviso("Collage anterior sustituido", "DESHACER", this::deshacer);
            } else {
                l = editor.crearCollage(c, "Collage");
            }
            if (l == null) {
                aviso("No caben más capas", null, null);
                return;
            }
            modo = MODO_COLLAGE;
            asegurar(c);
            abrirHoja(new HojaAuto(this));
            pista("collage15", "Toca otra propuesta para probarla, o pulsa «Sorpréndeme». Puedes deshacer los cambios.");
        }, t -> {
            if (destroyed) return;
            barraSup.ocupado(editor.ocupado());
            alSinMemoria();
        });
    }

    @Override
    public void autoCollage() {
        if (locked) return;
        if (editor.tieneVideo()) {
            aviso("Los collages son de fotos: este lienzo tiene un vídeo", null, null);
            return;
        }
        Layer k = editor.collageSeleccionado();
        if (k == null) k = editor.ultimoCollage();
        if (k != null) {
            editor.seleccionar(editor.documento().layers.indexOf(k));
            abrirHoja(new HojaAuto(this));
            return;
        }
        // Sin collage: las fotos del lienzo se convierten en uno (o en un marco si es una).
        List<Layer> capas = new ArrayList<>();
        for (int i = editor.numCapas() - 1; i >= 0 && capas.size() < Collage.MAX_FOTOS; i--) {
            Layer o = editor.documento().layers.get(i);
            if (o.visible && !o.esTexto() && !o.esEmoji() && !o.esCollage() && !Editor.esFranja(o)
                    && o.source != null && !o.source.isRecycled()) {
                capas.add(0, o);
            }
        }
        if (capas.isEmpty()) {
            abrirCollage();
            return;
        }
        // Copias propias: las fotos del collage no dependen de la vida de esas capas.
        final List<Bitmap> copias = new ArrayList<>();
        try {
            // Copias ya reducidas al tamaño de hueco: con 9 capas no se duplica la memoria de las fotos.
            int lado = Fotos.ladoPara(capas.size());
            for (Layer o : capas) {
                Bitmap src = o.source;
                float esc = Math.min(1f, lado / (float) Math.max(src.getWidth(), src.getHeight()));
                Bitmap b = esc < 1f
                        ? Bitmap.createScaledBitmap(src, Math.max(1, Math.round(src.getWidth() * esc)),
                        Math.max(1, Math.round(src.getHeight() * esc)), true)
                        : src.copy(Bitmap.Config.ARGB_8888, false);
                if (b == src) b = src.copy(Bitmap.Config.ARGB_8888, false);
                copias.add(b);
            }
        } catch (OutOfMemoryError e) {
            for (Bitmap b : copias) if (b != null) b.recycle();
            alSinMemoria();
            return;
        }
        final int libresTexto = Math.max(0, Editor.MAX_CAPAS - (editor.numCapas() - capas.size()) - 1);
        barraSup.ocupado(true);
        final int s = sesion;
        Fotos.enFondo(() -> {
            Collage.Foto[] arr = new Collage.Foto[copias.size()];
            for (int i = 0; i < arr.length; i++) {
                Bitmap b = copias.get(i);
                arr[i] = Fotos.analizar(null, b, b.getWidth(), b.getHeight());
            }
            List<AutoCollage.Propuesta> ps = AutoCollage.proponer(arr, null, 1, libresTexto);
            return ps.isEmpty() ? null : ps.get(0).collage;
        }, c -> {
            if (destroyed) return;
            barraSup.ocupado(editor.ocupado());
            if (c == null || s != sesion || !editor.documento().layers.containsAll(capas)) return;
            Layer l = editor.reemplazarPorCollage(capas, c, capas.size() == 1 ? "Marco automático" : "Collage automático");
            if (l == null) return;
            modo = MODO_COLLAGE;
            abrirHoja(new HojaAuto(this));
            aviso(capas.size() == 1 ? "Marcos para tu foto" : "Collage con tus " + capas.size() + " imágenes",
                    "DESHACER", this::deshacer);
        }, t -> {
            if (destroyed) return;
            barraSup.ocupado(editor.ocupado());
            alSinMemoria();
        });
    }

    @Override
    public void sorprender() {
        Layer l = editor.collageSeleccionado();
        if (l == null || locked) return;
        int libres = editor.capasLibres();
        for (Layer o : editor.documento().layers) {
            if (o.deCollage == l.id && o.esTexto() && o.textoInicial != null && o.textoInicial.equals(o.texto.texto)) {
                libres++;
            }
        }
        long semilla = System.nanoTime() ^ (long) (Math.random() * Long.MAX_VALUE);
        Collage c = AutoCollage.sorprender(l.collage, semilla, libres);
        editor.aplicarPlantilla(l, c, "Sorpréndeme");
        asegurar(l.collage);
        aviso(c.plantilla.nombre, "DESHACER", this::deshacer);
    }

    @Override
    public void editarHueco(int hueco) {
        Layer l = editor.collageSeleccionado();
        if (l == null || locked) return;
        if (hoja instanceof HojaHueco) cerrarHoja();
        abrirHoja(new HojaHueco(this, l, hueco));
    }

    @Override
    public void salirHueco() {
        if (hoja instanceof HojaHueco) cerrarHoja();
    }

    @Override
    public void cambiarFotoHueco(int hueco) {
        Layer l = editor.collageSeleccionado();
        if (l == null || locked) return;
        capaHuecoPendiente = l;
        huecoPendiente = hueco;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        try {
            startActivityForResult(intent, REQ_HUECO);
        } catch (Exception e) {
            Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
            fallback.setType("image/*");
            try {
                startActivityForResult(fallback, REQ_HUECO);
            } catch (Exception e2) {
                aviso("No hay ninguna app para elegir imágenes", null, null);
            }
        }
    }

    private void fotoParaHueco(Uri uri) {
        if (!esContent(uri)) {
            capaHuecoPendiente = null;
            return;
        }
        final Layer l = capaHuecoPendiente;
        final int h = huecoPendiente;
        capaHuecoPendiente = null;
        if (l == null || l.collage == null) return;
        final android.content.ContentResolver cr = getContentResolver();
        int lado = Math.max(600, Math.min(2400, Math.round(l.collage.huecos()[Math.min(h, l.collage.numHuecos() - 1)]
                .r.width() + l.collage.huecos()[Math.min(h, l.collage.numHuecos() - 1)].r.height())));
        barraSup.ocupado(true);
        Fotos.enFondo(() -> Fotos.cargar(cr, uri, lado), f -> {
            if (destroyed) return;
            barraSup.ocupado(editor.ocupado());
            if (f == null || !editor.documento().layers.contains(l) || l.collage == null || h >= l.collage.numHuecos()) {
                return;
            }
            editor.setCollage(l, l.collage.conFoto(h, f), "Cambiar foto");
            asegurar(l.collage);
        }, t -> {
            if (destroyed) return;
            barraSup.ocupado(editor.ocupado());
            aviso("No se pudo abrir la imagen", null, null);
        });
    }

    /** Recarga más grandes las fotos que lo necesiten (solo si siguen en el lienzo). */
    @Override
    public void asegurar(Collage c) {
        if (c == null || destroyed) return;
        Fotos.asegurarResolucion(getContentResolver(), c, this::fotoViva, () -> {
            if (!destroyed && !isFinishing()) tracing.refresh();
        });
    }

    /** ¿Está la foto en algún collage del documento? */
    private boolean fotoViva(Collage.Foto f) {
        if (destroyed || isFinishing()) return false;
        for (Layer l : editor.documento().layers) {
            if (l.collage == null) continue;
            for (Collage.Foto o : l.collage.fotos) if (o == f) return true;
        }
        return false;
    }

    @Override
    public void alTerminarCollage(String etiqueta) {
        editor.confirmar(etiqueta);
        Layer l = editor.collageSeleccionado();
        if (l != null) asegurar(l.collage);
        if ("Intercambiar fotos".equals(etiqueta)) aviso("Fotos intercambiadas", "DESHACER", this::deshacer);
    }

    @Override
    public void alDobleToqueHueco(int capa, int hueco) {
        editor.seleccionar(capa);
        editarHueco(hueco);
        pista("hueco15", "Arrastra para mover la foto en su hueco y pellizca para acercarla");
    }

    @Override
    public void alTocarHuecoVacio(int capa, int hueco) {
        editor.seleccionar(capa);
        cambiarFotoHueco(hueco);
    }

    // ------------------------------------------------------------------
    // Mesa de luz
    // ------------------------------------------------------------------

    @Override
    public MesaLuz mesa() {
        return mesa;
    }

    @Override
    public void aplicarMesa() {
        mesa.aplicar(tracing, getResources().getDisplayMetrics());
        barraInf.actualizar(editor);
        if (previaMesa) previaMesa(true);
    }

    @Override
    public void previaMesa(boolean si) {
        previaMesa = si;
        if (locked) return;
        setScreenBrightness(si ? mesa.brillo / 100f : -1f);
        tracing.setTinte(si ? mesa.tinte() : 0);
    }

    private void loadUri(Uri uri) {
        if (!esContent(uri)) {
            modoPendiente = -1;
            aviso("No se pudo abrir la imagen", null, null);
            return;
        }
        final int s = sesion;
        new Thread(() -> {
            try {
                Bitmap bitmap = Fotos.decodificar(getContentResolver(), uri, 1800, null);
                runOnUiThread(() -> {
                    if (destroyed || s != sesion) {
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
                    int m = modoPendiente;
                    modoPendiente = -1;
                    if (m >= 0) {
                        accionDeModo(m, true);
                    } else if (primera) {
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
                    modoPendiente = -1;
                    if (memoria) alSinMemoria();
                    else aviso("No se pudo abrir la imagen", null, null);
                });
            }
        }, "calco-decode").start();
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
        descartarHojas();
        ponerHerramienta(TracingView.SIN_HERRAMIENTA);
        // Sin hoja: el lienzo vuelve a su vista (setLocked termina la animación al instante).
        actualizarRelleno();
        avisos.ocultarTodo();
        locked = true;
        volumeUpHeld = false;
        volumeDownHeld = false;
        barraSup.vista.setVisibility(View.GONE);
        barraInf.vista.setVisibility(View.GONE);
        emptyView.setVisibility(View.GONE);
        barraSup.ocupado(false);
        volCombo = false;
        tracing.setLocked(true);
        tracing.setTinte(mesa.tinte());
        if (tracing.partes()) tracing.irParte(tracing.parte());
        String salir = mesa.desbloqueoTactil
                ? "Para salir: VOL+ y VOL− a la vez,\no dos dedos quietos 3 segundos."
                : "Para salir: VOL+ y VOL− a la vez.";
        lockHintTexto.setText(tracing.partes() ? salir + "\nVOL+ hoja siguiente · VOL− anterior." : salir);
        actualizarParte(false);

        mostrarPistaBloqueo(4200);
        actualizarCallbackAtras();
        enterImmersive();
    }

    private void mostrarPistaBloqueo(long tiempoVisible) {
        lockHint.animate().cancel();
        lockHint.setAlpha(1f);
        lockHint.setVisibility(View.VISIBLE);
        lockHint.animate().alpha(0f).setStartDelay(tiempoVisible).setDuration(700)
                .withEndAction(() -> lockHint.setVisibility(View.GONE)).start();
    }

    private void unlockScreen() {
        if (!locked) return;
        locked = false;
        volumeUpHeld = false;
        volumeDownHeld = false;
        unlockGraceUntil = SystemClock.uptimeMillis() + 800;
        lockHint.animate().cancel();
        lockHint.setVisibility(View.GONE);
        lockParte.animate().cancel();
        lockParte.setVisibility(View.GONE);
        tracing.setLocked(false);
        tracing.setTinte(previaMesa ? mesa.tinte() : 0);
        exitImmersive();
        barraSup.vista.setVisibility(View.VISIBLE);
        alCambiar();
        aviso("Pantalla desbloqueada", null, null);
    }

    /** «Parte 2 de 6» (visible mientras se calca por partes). */
    private void actualizarParte(boolean destacar) {
        if (!locked || !tracing.partes()) {
            lockParte.setVisibility(View.GONE);
            return;
        }
        lockParte.setText("Parte " + (tracing.parte() + 1) + " de " + tracing.numPartes());
        lockParte.setContentDescription(lockParte.getText());
        lockParte.setVisibility(View.VISIBLE);
        lockParte.animate().cancel();
        lockParte.setAlpha(1f);
        lockParte.animate().alpha(destacar ? 0.55f : 0.55f).setStartDelay(2500).setDuration(600).start();
    }

    private void enterImmersive() {
        setScreenBrightness(mesa.brillo / 100f);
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
    @SuppressLint("GestureBackNavigation") // Deja pasar ATRÁS al despacho del sistema.
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        boolean isVolume = code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN;
        if (!locked && isVolume && SystemClock.uptimeMillis() < unlockGraceUntil) return true;
        if (locked) {
            if (isVolume) {
                // Las dos a la vez desbloquean; una sola (al soltarla sin que la otra se
                // haya pulsado) pasa de hoja al calcar por partes.
                boolean subir = code == KeyEvent.KEYCODE_VOLUME_UP;
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    if (event.getRepeatCount() == 0) {
                        if (subir) volumeUpHeld = true;
                        else volumeDownHeld = true;
                        if (volumeUpHeld && volumeDownHeld) {
                            volCombo = true;
                            unlockScreen();
                        }
                    }
                } else if (event.getAction() == KeyEvent.ACTION_UP) {
                    boolean estaba = subir ? volumeUpHeld : volumeDownHeld;
                    if (subir) volumeUpHeld = false;
                    else volumeDownHeld = false;
                    if (estaba && !volCombo && tracing.partes()) {
                        int antes = tracing.parte();
                        tracing.irParte(antes + (subir ? 1 : -1));
                        if (tracing.parte() != antes) {
                            tracing.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                        }
                        actualizarParte(true);
                    }
                    if (!volumeUpHeld && !volumeDownHeld) volCombo = false;
                }
                return true;
            }
            // ATRÁS se procesa por la misma ruta que el gesto del sistema.
            if (code != KeyEvent.KEYCODE_BACK) return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void actualizarCallbackAtras() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registrarAtrasPredictivo(!destroyed && (locked || hoja != null
                    || herramienta != TracingView.SIN_HERRAMIENTA || !editor.vacio()));
        }
    }

    @TargetApi(Build.VERSION_CODES.TIRAMISU)
    private void registrarAtrasPredictivo(boolean interceptar) {
        if (interceptar && callbackAtras == null) {
            callbackAtras = this::volverAtras;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, callbackAtras);
        } else if (!interceptar && callbackAtras != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(callbackAtras);
            callbackAtras = null;
        }
    }

    @Override
    @SuppressLint("GestureBackNavigation") // Compatibilidad con API 26–32.
    public void onBackPressed() {
        volverAtras();
    }

    private void volverAtras() {
        // El teclado recibe ATRÁS primero. Si todavía está visible, solo se oculta.
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsets insets = root.getRootWindowInsets();
            if (insets != null && insets.isVisible(WindowInsets.Type.ime())) {
                WindowInsetsController controlador = getWindow().getInsetsController();
                if (controlador != null) controlador.hide(WindowInsets.Type.ime());
                return;
            }
        } else if (insetIme > 0) {
            ocultarTeclado();
            return;
        }
        if (locked) {
            mostrarPistaBloqueo(2000);
        } else if (herramienta != TracingView.SIN_HERRAMIENTA) {
            herramienta(TracingView.SIN_HERRAMIENTA);
        } else if (hoja != null) {
            if (hoja.cancelarTemporal()) return;
            if (hojasAnteriores.isEmpty() && hoja.desplegada()) hoja.desplegar(false);
            else cerrarHoja();
        } else if (editor.seleccionada() != null) {
            editor.seleccionar(-1);
        } else if (!editor.vacio()) {
            Dialogos.confirmarSalida(this, this::finish);
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (locked) return;
        Uri paqueteRecibido = extraerPaquete(intent);
        if (paqueteRecibido != null) {
            importarDesde(paqueteRecibido);
            return;
        }
        Uri uri = extractImageUri(intent);
        if (uri != null) loadUri(uri);
    }

    /** URI de un paquete de stickers que llega por VIEW o SEND (no una imagen); null si no lo es. */
    private Uri extraerPaquete(Intent intent) {
        if (intent == null) return null;
        String action = intent.getAction();
        Uri u = null;
        if (Intent.ACTION_VIEW.equals(action)) u = intent.getData();
        else if (Intent.ACTION_SEND.equals(action)) {
            Object extra = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (extra instanceof Uri) u = (Uri) extra;
        }
        if (u == null || !"content".equals(u.getScheme())) return null;
        return PaqueteArchivo.pareceArchivo(this, u, intent.getType()) ? u : null;
    }

    @Override
    public void importarPaquete() {
        if (locked) return;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        // Los .calcostickers llegan con tipos distintos según la app (zip, octet-stream…): se valida al leer.
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_PAQUETE);
        } catch (Exception e) {
            aviso("No hay ningún explorador de archivos", null, null);
        }
    }

    /** Importa en segundo plano y abre el paquete nuevo en «Mis stickers». */
    private void importarDesde(Uri uri) {
        aviso("Importando paquete…", null, null);
        new Thread(() -> {
            PaqueteArchivo.Importado hecho = null;
            String error = null;
            try {
                hecho = PaqueteArchivo.importar(this, uri);
            } catch (Exception e) {
                error = e.getMessage() == null ? "no se pudo leer el archivo" : e.getMessage();
            }
            final PaqueteArchivo.Importado h = hecho;
            final String err = error;
            runOnUiThread(() -> {
                if (destroyed || isFinishing()) return;
                if (h == null) {
                    aviso("No se pudo importar: " + err, null, null);
                    return;
                }
                String txt = "«" + h.nombre + "» importado"
                        + (h.autor.isEmpty() ? "" : " (de " + h.autor + ")")
                        + (h.descartados > 0 ? " · " + h.descartados + " stickers no válidos" : "");
                if (!locked) {
                    // Desde la lista de «Mis stickers» solo se abre el paquete encima (atrás vuelve a ella).
                    if (!(hoja instanceof HojaStickers && ((HojaStickers) hoja).esLista())) {
                        abrirHoja(new HojaStickers(this));
                    }
                    abrirHoja(HojaStickers.paquete(this, h.id));
                }
                // Después de abrir las hojas, que al mostrarse ocultan los avisos.
                aviso(txt, null, null);
            });
        }, "CalcoImportarPaquete").start();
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
        if (!hasFocus) soltarTeclasVolumen();
        if (hasFocus && locked && !destroyed) enterImmersive();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (reproductor != null) reproductor.parar();
        soltarTeclasVolumen();
        if (hoja instanceof HojaRecorte) hoja.cancelarTemporal();
        if (hoja instanceof HojaExportar) {
            ((HojaExportar) hoja).pararPrevia();
        }
        tracing.setVerOriginal(false);
    }

    /**
     * Si se pierde un ACTION_UP (diálogo del sistema, cambio de app), una tecla
     * quedaría «pulsada» y bastaría la otra para desbloquear: se olvidan.
     */
    private void soltarTeclasVolumen() {
        volumeUpHeld = false;
        volumeDownHeld = false;
        volCombo = false;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (locked) enterImmersive();
        if (editor.vacio() && !locked) {
            inicio.refrescarRecientes();
            inicio.animar();
        }
        if (hoja instanceof HojaExportar) {
            ((HojaExportar) hoja).reanudarPrevia();
        }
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
        actualizarCallbackAtras();
        descartarHojas();
        reproductor.liberar();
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
