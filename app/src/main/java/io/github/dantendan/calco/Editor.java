package io.github.dantendan.calco;

import android.graphics.Bitmap;
import android.graphics.ColorMatrix;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.Consumer;

/**
 * Modelo de trabajo: el documento, sus operaciones, el historial de
 * deshacer/rehacer y el motor de procesado. No sabe nada de la interfaz:
 * avisa de los cambios con {@link Oyente}.
 *
 * Regla de memoria: los bitmaps de capas nunca se reciclan mientras los use
 * el documento, el historial o el hilo de procesado; solo se liberan cuando
 * salen del historial y ya nadie los referencia.
 */
public final class Editor implements ImageEngine.Listener {

    public interface Oyente {
        /** Cambió el documento, la selección o el historial. */
        void alCambiar();

        void alOcupado(boolean ocupado);

        /** Un procesado falló por falta de memoria. */
        default void alSinMemoria() {
        }
    }

    public static final int MAX_CAPAS = 8;

    private final Document doc = new Document();
    private final ImageEngine motor = new ImageEngine();
    private final Historial historial;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Oyente oyente;
    private TracingView lienzo;
    private int secuencia;
    private Runnable reproceso;
    private boolean ocupado;

    public Editor(long presupuestoBytes) {
        historial = new Historial(presupuestoBytes);
        historial.reiniciar(new Historial.Instantanea(doc, ""), new ArrayList<>());
        motor.setListener(this);
    }

    public void setOyente(Oyente o) {
        oyente = o;
    }

    public void setLienzo(TracingView v) {
        lienzo = v;
        v.setDocument(doc);
        aplicarColor();
    }

    public void cerrar() {
        ui.removeCallbacksAndMessages(null);
        motor.shutdown();
        for (Layer l : doc.layers) {
            if (l.esEmoji()) l.soltarVistaEmoji();
        }
    }

    // ------------------------------------------------------------------
    // Consultas
    // ------------------------------------------------------------------

    public Document documento() {
        return doc;
    }

    public Layer seleccionada() {
        return doc.activeLayer();
    }

    public int indiceSeleccionada() {
        return doc.activeLayer() == null ? -1 : doc.active;
    }

    public boolean vacio() {
        return doc.layers.isEmpty();
    }

    public int numCapas() {
        return doc.layers.size();
    }

    public boolean lleno() {
        return doc.layers.size() >= MAX_CAPAS;
    }

    public boolean puedeDeshacer() {
        return historial.puedeDeshacer();
    }

    public boolean puedeRehacer() {
        return historial.puedeRehacer();
    }

    public boolean ocupado() {
        return ocupado;
    }

    // ------------------------------------------------------------------
    // Historial
    // ------------------------------------------------------------------

    /** Guarda el estado actual como un paso (si cambió algo). */
    public boolean confirmar(String etiqueta) {
        List<Bitmap> candidatos = new ArrayList<>();
        boolean ok = historial.confirmar(new Historial.Instantanea(doc, etiqueta), candidatos);
        liberar(candidatos);
        avisar();
        return ok;
    }

    /** Deshace el último paso. Devuelve su etiqueta o null si no había. */
    public String deshacer() {
        String etiqueta = historial.etiquetaDeshacer();
        Historial.Instantanea s = historial.deshacer();
        if (s == null) return null;
        restaurar(s);
        return etiqueta;
    }

    public String rehacer() {
        String etiqueta = historial.etiquetaRehacer();
        Historial.Instantanea s = historial.rehacer();
        if (s == null) return null;
        restaurar(s);
        return etiqueta;
    }

    private void restaurar(Historial.Instantanea s) {
        cancelarReproceso();
        Layer antes = doc.activeLayer();
        boolean otroTamano = doc.width != s.ancho || doc.height != s.alto;
        boolean estabaVacio = doc.layers.isEmpty();
        List<Layer> previas = new ArrayList<>(doc.layers);

        doc.layers.clear();
        for (Historial.EstadoCapa e : s.capas) {
            Layer l = e.capa;
            motor.cancelar(l);
            e.aplicar(l);
            doc.layers.add(l);
        }
        for (Layer l : previas) {
            if (l.esEmoji() && !doc.layers.contains(l)) l.soltarVistaEmoji();
        }
        doc.width = s.ancho;
        doc.height = s.alto;
        doc.bgColor = s.fondo;
        doc.saturation = s.saturacion;
        doc.contrast = s.contraste;
        doc.brightness = s.brillo;
        doc.invert = s.invertir;
        doc.baseW = s.baseAncho;
        doc.baseH = s.baseAlto;
        doc.proporcion = s.proporcion;
        doc.margenSup = s.margenSup;
        doc.margenInf = s.margenInf;

        // Si la capa que estaba seleccionada sigue ahí, sigue seleccionada; si
        // no, se elige la que reaparece (p. ej. al deshacer un borrado).
        int idx = antes == null ? -1 : doc.layers.indexOf(antes);
        if (idx < 0 && s.activa >= 0 && s.activa < doc.layers.size()
                && !previas.contains(doc.layers.get(s.activa))) {
            idx = s.activa;
        }
        if (idx < 0) {
            for (int i = doc.layers.size() - 1; i >= 0; i--) {
                if (!previas.contains(doc.layers.get(i))) {
                    idx = i;
                    break;
                }
            }
        }
        if (idx < 0 && antes != null) idx = s.activa < doc.layers.size() ? s.activa : -1;
        doc.active = idx;

        for (Layer l : doc.layers) {
            if (l.esEmoji()) ajustarEmoji(l);
            else if (l.display == null || !ImageEngine.clave(l).equals(l.displayKey)) motor.procesar(l);
        }
        aplicarColor();
        if (lienzo != null) {
            if (otroTamano || (estabaVacio && !doc.layers.isEmpty())) lienzo.fit();
            lienzo.refresh();
        }
        avisar();
    }

    // ------------------------------------------------------------------
    // Capas
    // ------------------------------------------------------------------

    /** Añade una imagen: si el lienzo está vacío, lo crea a su medida. */
    public boolean anadirImagen(Bitmap bitmap) {
        if (lleno()) return false;
        boolean primera = doc.layers.isEmpty();
        if (primera) {
            doc.width = doc.baseW = bitmap.getWidth();
            doc.height = doc.baseH = bitmap.getHeight();
            doc.proporcion = 0;
            doc.margenSup = 0;
            doc.margenInf = 0;
        } else {
            // Si la capa nueva es mayor que el lienzo, se guarda ya escalada:
            // se vería igual y ahorra mucha memoria con varias capas.
            float needed = Math.min((float) doc.width / bitmap.getWidth(),
                    (float) doc.height / bitmap.getHeight());
            if (needed < 1f) {
                Bitmap scaled = Bitmap.createScaledBitmap(bitmap,
                        Math.max(1, Math.round(bitmap.getWidth() * needed)),
                        Math.max(1, Math.round(bitmap.getHeight() * needed)), true);
                if (scaled != bitmap) bitmap.recycle(); // aún no lo conoce nadie
                bitmap = scaled;
            }
        }
        Layer layer = new Layer();
        layer.name = clipPendiente != null ? "Vídeo" : "Capa " + (++secuencia);
        layer.clip = clipPendiente;
        layer.source = bitmap;
        layer.data = ImageEngine.createData(bitmap);
        if (primera) {
            layer.matrix.reset();
        } else {
            encajarCapa(layer);
        }
        doc.layers.add(layer);
        doc.active = doc.layers.size() - 1;
        motor.procesar(layer);
        if (primera && lienzo != null) lienzo.fit();
        confirmar(clipPendiente != null ? "Abrir vídeo" : primera ? "Abrir imagen" : "Añadir capa");
        return true;
    }

    public void seleccionar(int index) {
        doc.active = index >= 0 && index < doc.layers.size() ? index : -1;
        if (lienzo != null) lienzo.refresh();
        avisar();
    }

    public void borrarSeleccionada() {
        Layer l = doc.activeLayer();
        if (l == null) return;
        motor.cancelar(l);
        doc.layers.remove(l);
        if (l.esEmoji()) l.soltarVistaEmoji();
        doc.active = -1;
        refrescar();
        confirmar("Borrar capa");
    }

    public boolean duplicarSeleccionada() {
        Layer l = doc.activeLayer();
        if (l == null || l.esVideo()) return false;
        if (lleno()) return false;
        Layer c = l.duplicar(l.name + " (copia)");
        float d = Math.max(doc.width, doc.height) * 0.04f;
        c.matrix.postTranslate(d, d);
        int at = doc.active + 1;
        doc.layers.add(at, c);
        doc.active = at;
        refrescar();
        if (c.esEmoji()) ajustarEmoji(c);
        confirmar("Duplicar capa");
        return true;
    }

    /** Mueve una capa de posición en la pila (0 = abajo). */
    public void moverCapa(int desde, int hasta) {
        int n = doc.layers.size();
        if (desde < 0 || desde >= n || hasta < 0 || hasta >= n || desde == hasta) return;
        Layer sel = doc.activeLayer();
        Layer l = doc.layers.remove(desde);
        doc.layers.add(hasta, l);
        doc.active = sel == null ? -1 : doc.layers.indexOf(sel);
        refrescar();
        confirmar("Reordenar capas");
    }

    public void alternarVisible(int index) {
        if (index < 0 || index >= doc.layers.size()) return;
        Layer l = doc.layers.get(index);
        l.visible = !l.visible;
        if (l.esEmoji()) ajustarEmoji(l);
        refrescar();
        confirmar(l.visible ? "Mostrar capa" : "Ocultar capa");
    }

    /** Opacidad en vivo (0-255); se confirma al soltar el deslizador. */
    public void setOpacidad(int alpha) {
        Layer l = doc.activeLayer();
        if (l == null) return;
        l.opacity = Math.max(0, Math.min(255, alpha));
        refrescar();
    }

    public void centrarSeleccionada() {
        Layer l = doc.activeLayer();
        if (l == null) return;
        encajarCapa(l);
        if (l.esEmoji()) ajustarEmoji(l);
        refrescar();
        confirmar("Centrar capa");
    }

    public void girarSeleccionada() {
        Layer l = doc.activeLayer();
        if (l != null && (l.esTexto() || l.esCollage() || l.esEmoji() || l.esVideo())) {
            float[] c = centroCapa(l);
            l.matrix.postRotate(90, c[0], c[1]);
            refrescar();
            confirmar("Girar capa");
            return;
        }
        transformarImagen(true);
    }

    public void espejarSeleccionada() {
        Layer l = doc.activeLayer();
        if (l != null && l.esVideo()) {
            // Los fotogramas se leen del vídeo: se espeja con la matriz, no los píxeles.
            float[] c = centroCapa(l);
            l.matrix.postScale(-1f, 1f, c[0], c[1]);
            refrescar();
            confirmar("Espejar capa");
            return;
        }
        transformarImagen(false);
    }

    // ------------------------------------------------------------------
    // Vídeo
    // ------------------------------------------------------------------

    /** Abre un vídeo en un lienzo nuevo: su portada es la capa y el clip la acompaña. */
    public boolean abrirVideo(Bitmap portada, Clip clip) {
        if (!doc.layers.isEmpty()) return false;
        clipPendiente = clip;
        try {
            return anadirImagen(portada);
        } finally {
            clipPendiente = null;
        }
    }

    /** Clip de la próxima capa que se añada (solo dentro de {@link #abrirVideo}). */
    private Clip clipPendiente;

    /** Captura para exportar el vídeo (en el hilo de la vista). */
    Composicion capturarParaVideo(boolean fondo) {
        return lienzo.capturar(fondo, true, fondo);
    }

    /** Trabajo largo de exportación en el hilo del motor, con las fuentes protegidas. */
    <T> boolean enFondo(Composicion c, java.util.function.Supplier<T> trabajo, Consumer<T> listo) {
        if (lienzo == null || motor.cerrado()) return false;
        return motor.componer(c.fuentes, trabajo, listo::accept);
    }

    /** La capa de vídeo del documento, o null. */
    public Layer capaVideo() {
        for (Layer l : doc.layers) if (l.clip != null) return l;
        return null;
    }

    public boolean tieneVideo() {
        return capaVideo() != null;
    }

    /** Sustituye el clip (tramo, velocidad, orden o filtro); un paso de deshacer. */
    public void cambiarClip(Layer l, Clip nuevo, String etiqueta) {
        if (l == null || l.clip == null || nuevo == null) return;
        l.clip = nuevo;
        refrescar();
        confirmar(etiqueta);
    }

    /** Gira 90° o espeja la imagen de la capa, conservando los retoques y su centro. */
    private void transformarImagen(boolean girar) {
        Layer l = doc.activeLayer();
        if (l == null || l.data == null || l.source == null || l.esTexto()) return;
        cancelarReproceso();
        float[] centro = centroCapa(l);
        Matrix m = new Matrix();
        if (girar) m.postRotate(90);
        else m.preScale(-1, 1);

        ImageEngine.ImageData viejo = l.data;
        Bitmap src = l.source;
        Bitmap nueva = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, girar);
        Bitmap disp = null;
        if (l.display != null && l.display != src && !l.display.isRecycled()) {
            disp = Bitmap.createBitmap(l.display, 0, 0, l.display.getWidth(),
                    l.display.getHeight(), m, girar);
        }
        l.source = nueva;
        l.data = ImageEngine.createData(nueva);
        l.manual = girar
                ? ImageEngine.girarMascara(l.manual, viejo.mw, viejo.mh)
                : ImageEngine.espejarMascara(l.manual, viejo.mw, viejo.mh);
        // Mientras se recalcula, se ve el resultado anterior girado (si no lleva contorno).
        if (disp != null && l.margen() != 0) {
            disp.recycle(); // recién creado: nadie más lo conoce
            disp = null;
        }
        l.display = disp != null ? disp : nueva;
        l.displayKey = null;
        recentrar(l, centro);
        motor.procesar(l);
        refrescar();
        confirmar(girar ? "Girar capa" : "Espejar capa");
    }

    /** Número de capas visibles. */
    public int visibles() {
        int n = 0;
        for (Layer l : doc.layers) if (l.visible) n++;
        return n;
    }

    /**
     * Colapsa las capas visibles en una sola (se puede deshacer). Las ocultas
     * se quedan como estaban; la colapsada ocupa el sitio de la visible más alta.
     */
    public void fusionar(Consumer<Boolean> alTerminar) {
        if (lienzo == null || !doc.hasContent() || visibles() < 2) return;
        if (tieneVideo()) {
            // Colapsar congelaría el vídeo en su portada.
            alTerminar.accept(false);
            return;
        }
        Historial.Instantanea antes = new Historial.Instantanea(doc, "");
        Composicion composicion = lienzo.capturar(false, false, true);
        boolean enCola = motor.componer(composicion.fuentes, () -> {
            Bitmap bitmap = composicion.renderizar(Integer.MAX_VALUE);
            if (bitmap == null) return null;
            try {
                return ImageEngine.createData(bitmap);
            } catch (OutOfMemoryError | RuntimeException e) {
                bitmap.recycle();
                throw e;
            }
        }, datos -> {
            if (datos == null) {
                alTerminar.accept(false);
                return;
            }
            if (motor.cerrado() || !antes.igual(new Historial.Instantanea(doc, ""))) {
                datos.source().recycle();
                alTerminar.accept(false);
                return;
            }
            aplicarFusion(datos);
            alTerminar.accept(true);
        });
        if (!enCola) alTerminar.accept(false);
    }

    private void aplicarFusion(ImageEngine.ImageData datos) {
        cancelarReproceso();
        Layer flat = new Layer();
        flat.name = "Colapsada";
        flat.flat = true;
        flat.removeBg = false;
        flat.lineArt = false;
        flat.source = datos.source();
        flat.data = datos;
        flat.display = flat.source;
        flat.displayKey = ImageEngine.clave(flat);
        List<Layer> quedan = new ArrayList<>();
        int sitio = 0;
        for (Layer l : doc.layers) {
            if (l.visible) {
                motor.cancelar(l);
                if (l.esEmoji()) l.soltarVistaEmoji();
                sitio = quedan.size();
            } else {
                quedan.add(l);
            }
        }
        quedan.add(sitio, flat);
        doc.layers.clear();
        doc.layers.addAll(quedan);
        doc.active = sitio;
        refrescar();
        confirmar("Colapsar capas");
    }

    /** Compone una captura del estado para exportar, sin depender del zoom ni de las cachés. */
    public boolean exportar(int formato, boolean contorno, int limite, Consumer<Bitmap> listo) {
        if (motor.cerrado()) return false;
        boolean sticker = formato == Exportador.STICKER;
        Composicion composicion = lienzo.capturar(!sticker && formato != Exportador.PNG_TRANSPARENTE,
                true, !sticker);
        return motor.componer(composicion.fuentes, () -> {
            if (!sticker) return composicion.renderizar(limite);
            Bitmap recorte = composicion.paraSticker();
            if (recorte == null) return null;
            try {
                return StickerManager.vistaPrevia(recorte, contorno);
            } finally {
                recorte.recycle();
            }
        }, listo::accept);
    }

    public void componerSticker(Consumer<Bitmap> listo) {
        Composicion composicion = lienzo.capturar(false, true, false);
        if (!motor.componer(composicion.fuentes, composicion::paraSticker, listo::accept)) listo.accept(null);
    }

    /** Quita todas las capas (se puede deshacer). */
    public void vaciar() {
        if (doc.layers.isEmpty()) return;
        cancelarReproceso();
        for (Layer l : doc.layers) {
            motor.cancelar(l);
            if (l.esEmoji()) l.soltarVistaEmoji();
        }
        doc.layers.clear();
        doc.active = -1;
        refrescar();
        confirmar("Vaciar lienzo");
    }

    /**
     * Cierra el dibujo: quita las capas, devuelve el lienzo, el fondo y el color
     * a los de serie y empieza un historial nuevo, como al abrir la app.
     */
    public void cerrarDibujo() {
        cancelarReproceso();
        for (Layer l : doc.layers) {
            motor.cancelar(l);
            if (l.esEmoji()) l.soltarVistaEmoji();
        }
        doc.layers.clear();
        restaurar(new Historial.Instantanea(new Document(), ""));
        doc.active = -1;
        secuencia = 0;
        List<Bitmap> candidatos = new ArrayList<>();
        historial.reiniciar(new Historial.Instantanea(doc, ""), candidatos);
        liberar(candidatos);
        avisar();
    }

    /** Fin de un gesto que movió, escaló o giró la capa. */
    public void gestoTerminado() {
        ajustarNitidez();
        confirmar("Mover capa");
    }

    // ------------------------------------------------------------------
    // Fondo y color global
    // ------------------------------------------------------------------

    public void setFondo(int color) {
        if (doc.bgColor == color) return;
        doc.bgColor = color;
        refrescar();
        confirmar("Fondo");
    }

    /** Color global en vivo; se confirma al soltar. */
    public void setColor(int saturacion, int contraste, int brillo, boolean invertir) {
        doc.saturation = saturacion;
        doc.contrast = contraste;
        doc.brightness = brillo;
        doc.invert = invertir;
        aplicarColor();
    }

    private void aplicarColor() {
        if (lienzo == null) return;
        ColorMatrix matrix = new ColorMatrix();
        matrix.setSaturation(doc.saturation / 100f);
        float c = doc.contrast / 100f;
        float t = 127.5f * (1f - c) + doc.brightness;
        matrix.postConcat(new ColorMatrix(new float[]{
                c, 0, 0, 0, t,
                0, c, 0, 0, t,
                0, 0, c, 0, t,
                0, 0, 0, 1, 0
        }));
        if (doc.invert) {
            matrix.postConcat(new ColorMatrix(new float[]{
                    -1, 0, 0, 0, 255,
                    0, -1, 0, 0, 255,
                    0, 0, -1, 0, 255,
                    0, 0, 0, 1, 0
            }));
        }
        lienzo.setAdjustments(matrix, doc.invert);
    }

    // ------------------------------------------------------------------
    // Recorte, líneas y varita (capa seleccionada)
    // ------------------------------------------------------------------

    /** Niveles de «Quitar fondo»: No, Suave, Normal y Fuerte (tolerancia y suavizado). */
    public static final String[] NIVELES = {"No", "Suave", "Normal", "Fuerte"};
    private static final int[] NIVEL_TOLERANCIA = {0, 12, 24, 42};
    private static final int[] NIVEL_SUAVIZADO = {0, 1, 1, 2};

    /** Nivel de la capa (0 = sin quitar), o -1 si es un ajuste personalizado. */
    public static int nivelFondo(Layer l) {
        if (l == null || !l.removeBg) return 0;
        for (int i = 1; i < NIVELES.length; i++) {
            if (Math.round(l.tolerance) == NIVEL_TOLERANCIA[i] && l.feather == NIVEL_SUAVIZADO[i]) return i;
        }
        return -1;
    }

    /** Elige un nivel de quitar el fondo (un paso de deshacer). */
    public void setNivelFondo(int nivel) {
        Layer l = doc.activeLayer();
        if (l == null || l.esTexto() || l.esEmoji() || nivel < 0 || nivel >= NIVELES.length) return;
        if (nivelFondo(l) == nivel) return;
        if (nivel == 0) {
            l.removeBg = false;
        } else {
            l.removeBg = true;
            l.tolerance = NIVEL_TOLERANCIA[nivel];
            l.feather = NIVEL_SUAVIZADO[nivel];
        }
        procesarYa(l);
        confirmar(nivel == 0 ? "Mantener fondo" : "Quitar fondo: " + NIVELES[nivel]);
    }

    /** True si alguna capa de imagen visible conserva todo su fondo. */
    public boolean hayFondoSinQuitar() {
        for (Layer l : doc.layers) {
            if (l.visible && !l.esTexto() && !l.esCollage() && !l.esEmoji() && !l.esVideo() && !l.flat
                    && !l.removeBg && l.manual == null) return true;
        }
        return false;
    }

    /** Quita el fondo (nivel Normal) a las capas de imagen visibles que lo conservan. */
    public void quitarFondoVisibles() {
        boolean alguna = false;
        for (Layer l : doc.layers) {
            if (!l.visible || l.esTexto() || l.esCollage() || l.esEmoji() || l.esVideo() || l.flat || l.removeBg
                    || l.manual != null) continue;
            l.removeBg = true;
            l.tolerance = NIVEL_TOLERANCIA[2];
            l.feather = NIVEL_SUAVIZADO[2];
            motor.procesar(l);
            alguna = true;
        }
        if (alguna) confirmar("Quitar fondo");
    }

    public void setQuitarFondo(boolean v) {
        Layer l = doc.activeLayer();
        if (l == null || l.removeBg == v) return;
        l.removeBg = v;
        procesarYa(l);
        confirmar(v ? "Quitar fondo" : "Mantener fondo");
    }

    /** En vivo; se confirma al soltar. */
    public void setTolerancia(int v) {
        Layer l = doc.activeLayer();
        if (l == null) return;
        l.tolerance = v;
        reprocesar(l, 110);
    }

    public void setSuavizado(int v) {
        Layer l = doc.activeLayer();
        if (l == null) return;
        l.feather = v;
        reprocesar(l, 70);
    }

    public void setLineas(boolean v) {
        Layer l = doc.activeLayer();
        if (l == null || l.lineArt == v) return;
        l.lineArt = v;
        procesarYa(l);
        confirmar(v ? "Sólo líneas" : "Quitar «Sólo líneas»");
    }

    public void setUmbral(int v) {
        Layer l = doc.activeLayer();
        if (l == null) return;
        l.threshold = v;
        reprocesar(l, 90);
    }

    public boolean tieneRetoques() {
        Layer l = doc.activeLayer();
        return l != null && l.manual != null;
    }

    public void borrarRetoques() {
        Layer l = doc.activeLayer();
        if (l == null || l.manual == null) return;
        l.manual = null;
        procesarYa(l);
        confirmar("Borrar retoques");
    }

    /**
     * Toque de varita en coordenadas del documento. Devuelve false si el
     * toque cae fuera de la capa seleccionada.
     */
    public boolean varita(float docX, float docY) {
        Layer l = doc.activeLayer();
        if (l == null || l.data == null) return false;
        Matrix inverse = new Matrix();
        if (!l.matrix.invert(inverse)) return false;
        float[] p = {docX, docY};
        inverse.mapPoints(p);
        if (p[0] < 0 || p[1] < 0 || p[0] >= l.data.width || p[1] >= l.data.height) return false;
        final byte[] base = l.manual;
        final ImageEngine.ImageData data = l.data;
        cancelarReproceso();
        motor.varita(l, p[0], p[1], nuevo -> {
            // Si entretanto se deshizo o cambió la capa, el toque ya no vale.
            if (nuevo == null || l.manual != base || l.data != data || !doc.layers.contains(l)) return;
            l.manual = nuevo;
            motor.procesar(l);
            confirmar("Varita");
        });
        return true;
    }

    // ------------------------------------------------------------------
    // Texto
    // ------------------------------------------------------------------

    private android.content.Context ctx() {
        return lienzo == null ? null : lienzo.getContext();
    }

    private static float escalaMatriz(Layer l) {
        float[] v = new float[9];
        l.matrix.getValues(v);
        return (float) Math.hypot(v[Matrix.MSCALE_X], v[Matrix.MSKEW_Y]);
    }

    /** Escala de dibujo ideal para un texto: nítido en pantalla y en el documento. */
    private float escalaIdeal(Layer l, Texto.Estilo e) {
        float vista = lienzo == null ? 1f : lienzo.escalaVista();
        float s = escalaMatriz(l);
        float r = s * Math.max(1f, vista);
        return Math.max(0.25f, Math.min(r, Texto.escalaMaxima(ctx(), e)));
    }

    /**
     * Crea una capa de texto centrada en (cx, cy) del documento y la
     * selecciona. No confirma el paso: lo hace quien la crea (al cerrar la hoja).
     */
    public Layer anadirTexto(Texto.Estilo e, float cx, float cy, String nombre) {
        if (lleno() || ctx() == null || doc.layers.isEmpty()) return null;
        Layer l = new Layer();
        l.name = nombre;
        l.texto = e;
        l.removeBg = false;
        l.lineArt = false;
        float[] t = Texto.tamano(ctx(), e);
        l.matrix.setTranslate(cx - t[0] / 2f, cy - t[1] / 2f);
        dibujarTexto(l, e, escalaIdeal(l, e));
        if (l.source == null) return null;
        doc.layers.add(l);
        doc.active = doc.layers.size() - 1;
        refrescar();
        avisar();
        return l;
    }

    /** Cambia el estilo (o el texto) de la capa de texto seleccionada, en vivo. */
    public void setEstiloTexto(Texto.Estilo e) {
        Layer l = doc.activeLayer();
        if (l == null || !l.esTexto() || e.equals(l.texto) || ctx() == null) return;
        float[] antes = {l.width(), l.height()};
        float[] ahora = Texto.tamano(ctx(), e);
        float k = e.ancla;
        // Mantiene fijo el punto de anclaje (arriba, centro o abajo) al cambiar de tamaño.
        l.matrix.preTranslate(antes[0] / 2f - ahora[0] / 2f, antes[1] * k - ahora[1] * k);
        l.texto = e;
        dibujarTexto(l, e, escalaIdeal(l, e));
        refrescar();
        avisar();
    }

    /**
     * Dibuja un texto; si no hay memoria, lo intenta a la mitad de escala.
     * Devuelve null si tampoco cabe.
     */
    private Bitmap dibujarSeguro(Texto.Estilo e, float escala) {
        try {
            return Texto.dibujar(ctx(), e, escala);
        } catch (OutOfMemoryError oom) {
            try {
                return Texto.dibujar(ctx(), e, Math.max(0.1f, escala / 2f));
            } catch (OutOfMemoryError oom2) {
                return null;
            }
        }
    }

    private void dibujarTexto(Layer l, Texto.Estilo e, float escala) {
        Bitmap vieja = l.source;
        Bitmap b = dibujarSeguro(e, escala);
        float[] t = Texto.tamano(ctx(), e);
        if (b == null) {
            // Sin memoria: se conserva el dibujo anterior (estirado a la medida nueva).
            if (vieja != null) l.escala = vieja.getWidth() / Math.max(1f, t[0]);
            onSinMemoria();
            return;
        }
        l.source = b;
        l.display = b;
        l.displayKey = null;
        l.data = null;
        l.escala = b.getWidth() / t[0];
        if (vieja != null) {
            List<Bitmap> c = new ArrayList<>();
            c.add(vieja);
            liberar(c);
        }
    }

    /**
     * Tras un zoom o un gesto, vuelve a dibujar los textos que se verían
     * borrosos (o que gastan memoria de más). No es un paso de deshacer.
     */
    public void ajustarNitidez() {
        if (ctx() == null) return;
        boolean cambio = false;
        List<Bitmap> fuera = new ArrayList<>();
        for (Layer l : doc.layers) {
            if (l.esEmoji()) ajustarEmoji(l);
            if (!l.esTexto() || !l.visible || l.source == null) continue;
            float ideal = escalaIdeal(l, l.texto);
            float q = ideal / l.escala;
            if (q > 0.8f && q < 1.25f) continue;
            Bitmap vieja = l.source;
            Bitmap b = dibujarSeguro(l.texto, ideal);
            if (b == null) continue; // sin memoria: se queda el dibujo que había
            float[] t = Texto.tamano(ctx(), l.texto);
            float escala = b.getWidth() / t[0];
            fuera.addAll(historial.parchearFuente(l, vieja, b, escala));
            fuera.add(vieja);
            l.source = b;
            l.display = b;
            l.displayKey = null;
            l.data = null;
            l.escala = escala;
            cambio = true;
        }
        liberar(fuera);
        if (cambio) refrescar();
    }

    /** Añade un emoji centrado como su propia capa. */
    public boolean anadirEmoji(int recurso, String nombre) {
        if (lleno() || doc.layers.isEmpty() || ctx() == null) return false;
        int lado = Math.max(32, Math.round(Math.min(doc.width, doc.altoContenido()) * 0.24f));
        Layer l = new Layer(new EmojiCapa(ctx().getResources(), recurso, lado));
        l.name = nombre;
        l.matrix.setTranslate((doc.width - lado) / 2f, doc.margenSup + (doc.altoContenido() - lado) / 2f);
        doc.layers.add(l);
        doc.active = doc.layers.size() - 1;
        refrescar();
        confirmar("Añadir emoji");
        return true;
    }

    private void ajustarEmoji(Layer l) {
        ImageEngine.Clave unidad = ImageEngine.clave(l);
        if (!l.visible) {
            l.soltarVistaEmoji();
            return;
        }
        if (!unidad.conEfectos()) {
            l.emojiPeticion = null;
            l.ponerEfectoEmoji(null);
            return;
        }
        float escala = escalaMatriz(l) * (lienzo == null ? 1f : lienzo.escalaVista());
        ImageEngine.Clave peticion = l.emoji.efectos(l, escala);
        ImageEngine.Clave anterior = l.emojiPeticion;
        if (anterior != null && l.emoji.efectos(l, anterior.escala).equals(anterior)
                && peticion.escala > anterior.escala * 0.8f && peticion.escala < anterior.escala * 1.25f) return;
        l.emojiPeticion = peticion;
        boolean enCola = motor.componer(java.util.Collections.emptyList(),
                () -> l.emojiPeticion == peticion ? l.emoji.rasterizar(peticion) : null, dibujo -> {
            if (dibujo == null) {
                if (l.emojiPeticion == peticion) l.emojiPeticion = null;
                return;
            }
            if (motor.cerrado() || l.emojiPeticion != peticion || !doc.layers.contains(l)) {
                dibujo.bitmap.recycle();
                return;
            }
            l.ponerEfectoEmoji(dibujo);
            if (lienzo != null) lienzo.invalidate();
        });
        if (!enCola) l.emojiPeticion = null;
    }

    // ------------------------------------------------------------------
    // Memes
    // ------------------------------------------------------------------

    public static final int MEME_CLASICO = 0;
    public static final int MEME_FRANJA = 1;
    public static final int MEME_ABAJO = 2;

    /**
     * Aplica un formato de meme a la foto: crea las capas de texto (y la
     * franja si toca) en un solo paso. Devuelve la capa de texto que se debe
     * editar primero, o null si no cabe.
     */
    public Layer aplicarMeme(int tipo) {
        if (doc.layers.isEmpty() || ctx() == null) return null;
        int libres = MAX_CAPAS - doc.layers.size();
        if (libres < 2) return null;
        // La foto de un meme se usa entera: si se le quitó el fondo automáticamente, se repone.
        Layer foto = doc.layers.get(0);
        if (!foto.esTexto() && foto.removeBg && foto.manual == null) {
            foto.removeBg = false;
            motor.procesar(foto);
        }
        int w = doc.width;
        int ch = doc.altoContenido();
        Layer primera;
        if (tipo == MEME_CLASICO) {
            float tam = Math.min(w, ch) * 0.16f;
            Texto.Estilo arriba = new Texto.Estilo("TEXTO DE ARRIBA", Texto.ANTON, tam, w * 0.92f, 2,
                    0xFFFFFFFF, 0xFF000000, 0.09f, false, Texto.CENTRO, true, false, 0xFFFFFFFF, 0.5f, 0f);
            Texto.Estilo abajo = new Texto.Estilo("TEXTO DE ABAJO", Texto.ANTON, tam, w * 0.92f, 2,
                    0xFFFFFFFF, 0xFF000000, 0.09f, false, Texto.CENTRO, true, false, 0xFFFFFFFF, 0.5f, 1f);
            float[] ta = Texto.tamano(ctx(), arriba);
            float[] tb = Texto.tamano(ctx(), abajo);
            float top = doc.margenSup;
            primera = anadirTexto(arriba, w / 2f, top + ch * 0.02f + ta[1] / 2f, "Texto de arriba");
            anadirTexto(abajo, w / 2f, top + ch * 0.98f - tb[1] / 2f, "Texto de abajo");
        } else {
            boolean franja = tipo == MEME_FRANJA;
            int banda = Math.round(ch * (franja ? 0.26f : 0.24f));
            setLienzoInterno(doc.proporcion, franja ? banda : 0, franja ? 0 : banda);
            // La franja es una capa de color: sale también en PNG transparente y en stickers.
            Layer f = capaColor(franja ? 0xFFFFFFFF : 0xFF000000, w, banda, franja ? "Franja blanca" : "Franja negra");
            if (f == null) return null;
            f.matrix.setTranslate(0, franja ? 0 : doc.height - banda);
            doc.layers.add(f);
            float tam = banda * (franja ? 0.34f : 0.42f);
            Texto.Estilo e = new Texto.Estilo(franja ? "TEXTO DE ARRIBA" : "TEXTO DE ABAJO",
                    franja ? Texto.SANS : Texto.SERIF, tam, w * 0.9f, franja ? 3 : 2,
                    franja ? 0xFF000000 : 0xFFFFFFFF, 0xFF000000, 0f, false, Texto.CENTRO, false,
                    false, 0xFFFFFFFF, 0.5f, 0.5f);
            float cy = franja ? banda / 2f : doc.height - banda / 2f;
            primera = anadirTexto(e, w / 2f, cy, franja ? "Texto de arriba" : "Texto de abajo");
        }
        if (lienzo != null) lienzo.fit();
        int idx = primera == null ? -1 : doc.layers.indexOf(primera);
        if (idx >= 0) doc.active = idx;
        confirmar(tipo == MEME_CLASICO ? "Meme clásico" : tipo == MEME_FRANJA ? "Meme con franja" : "Meme póster");
        return primera;
    }

    /** Capa rectangular de un color (las franjas de los memes). Null si no hay memoria. */
    private Layer capaColor(int color, int w, int h, String nombre) {
        Bitmap b;
        try {
            b = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888);
        } catch (OutOfMemoryError e) {
            return null;
        }
        b.eraseColor(color);
        Layer l = new Layer();
        l.name = nombre;
        l.flat = true;
        l.removeBg = false;
        l.lineArt = false;
        l.source = b;
        l.data = ImageEngine.createData(b);
        l.display = b;
        l.displayKey = ImageEngine.clave(l);
        return l;
    }

    /** True si la capa es una franja de color de un meme. */
    public static boolean esFranja(Layer l) {
        return l.flat && l.name != null && l.name.startsWith("Franja");
    }

    /** Color de la franja seleccionada (un paso). La franja se sustituye por otra: nada se pinta en el sitio. */
    public boolean setColorFranja(int color) {
        Layer l = doc.activeLayer();
        if (l == null || !esFranja(l) || l.source == null || l.source.isRecycled()) return false;
        if (l.source.getPixel(0, 0) == color) return true;
        Layer nueva = capaColor(color, l.source.getWidth(), l.source.getHeight(), l.name);
        if (nueva == null) {
            onSinMemoria();
            return false;
        }
        List<Bitmap> viejas = new ArrayList<>();
        viejas.add(l.source);
        if (l.display != l.source) viejas.add(l.display);
        l.source = nueva.source;
        l.data = nueva.data;
        l.display = nueva.display;
        l.displayKey = ImageEngine.clave(l);
        refrescar();
        confirmar("Color de la franja");
        liberar(viejas);
        return true;
    }

    // ------------------------------------------------------------------
    // Collage
    // ------------------------------------------------------------------

    /** Collage seleccionado, o null. */
    public Layer collageSeleccionado() {
        Layer l = doc.activeLayer();
        return l != null && l.esCollage() ? l : null;
    }

    /** El collage de más arriba (aunque no esté seleccionado), o null. */
    public Layer ultimoCollage() {
        for (int i = doc.layers.size() - 1; i >= 0; i--) {
            if (doc.layers.get(i).esCollage()) return doc.layers.get(i);
        }
        return null;
    }

    public int capasLibres() {
        return MAX_CAPAS - doc.layers.size();
    }

    /** Crea un collage (si el lienzo está vacío, lo crea a su medida). Un paso de deshacer. */
    public Layer crearCollage(Collage c, String etiqueta) {
        if (lleno() || c == null) return null;
        boolean primera = doc.layers.isEmpty();
        Layer l = nuevaCapaCollage(c);
        if (primera) {
            lienzoParaCollage(c, null);
            l.matrix.reset();
        } else {
            encajarCapa(l);
        }
        doc.layers.add(l);
        doc.active = doc.layers.size() - 1;
        crearTextos(l, c);
        doc.active = doc.layers.indexOf(l);
        if (primera && lienzo != null) lienzo.fit();
        refrescar();
        confirmar(etiqueta);
        return l;
    }

    /**
     * Sustituye unas capas de imagen por un collage hecho con ellas (Auto con
     * fotos sueltas). Si alguna era la de abajo, el lienzo toma la medida del
     * collage. Un paso de deshacer.
     */
    public Layer reemplazarPorCollage(List<Layer> quitar, Collage c, String etiqueta) {
        if (c == null || quitar.isEmpty()) return null;
        cancelarReproceso();
        int sitio = Integer.MAX_VALUE;
        boolean base = false;
        for (Layer q : quitar) {
            int i = doc.layers.indexOf(q);
            if (i < 0) continue;
            sitio = Math.min(sitio, i);
            if (i == 0) base = true;
            motor.cancelar(q);
        }
        if (sitio == Integer.MAX_VALUE) return null;
        doc.layers.removeAll(quitar);
        Layer l = nuevaCapaCollage(c);
        if (base || doc.layers.isEmpty()) {
            lienzoParaCollage(c, null);
            l.matrix.reset();
        } else {
            encajarCapa(l);
        }
        doc.layers.add(Math.min(sitio, doc.layers.size()), l);
        doc.active = doc.layers.indexOf(l);
        crearTextos(l, c);
        doc.active = doc.layers.indexOf(l);
        if (lienzo != null) lienzo.fit();
        refrescar();
        confirmar(etiqueta);
        return l;
    }

    private Layer nuevaCapaCollage(Collage c) {
        Layer l = new Layer();
        l.name = "Collage";
        l.collage = c;
        l.removeBg = false;
        l.lineArt = false;
        return l;
    }

    /** Pone el lienzo a la medida del collage y recoloca proporcionalmente las demás capas. */
    private void lienzoParaCollage(Collage nuevo, Layer collage) {
        int ow = doc.width;
        int oh = doc.height;
        doc.width = doc.baseW = nuevo.ancho;
        doc.height = doc.baseH = nuevo.alto;
        doc.proporcion = 0;
        doc.margenSup = 0;
        doc.margenInf = 0;
        if (ow <= 0 || oh <= 0 || (ow == doc.width && oh == doc.height)) return;
        float k = (float) Math.min(doc.width, doc.height) / Math.min(ow, oh);
        for (Layer o : doc.layers) {
            if (o == collage) continue;
            float[] c = centroCapa(o);
            float nx = c[0] / ow * doc.width;
            float ny = c[1] / oh * doc.height;
            o.matrix.postScale(k, k, c[0], c[1]);
            o.matrix.postTranslate(nx - c[0], ny - c[1]);
        }
    }

    /** True si el collage ocupa el lienzo tal cual (es su base). */
    private boolean esBase(Layer l, Collage viejo) {
        return l.matrix.isIdentity() && doc.width == viejo.ancho && doc.height == viejo.alto;
    }

    /** Pone otro modelo al collage (si cambia de medida, ajusta el lienzo o la capa). */
    private void ponerModelo(Layer l, Collage nuevo) {
        Collage viejo = l.collage;
        l.collage = nuevo;
        if (viejo == null || (viejo.ancho == nuevo.ancho && viejo.alto == nuevo.alto)) return;
        if (esBase(l, viejo)) {
            lienzoParaCollage(nuevo, l);
            if (lienzo != null) lienzo.fit();
        } else {
            // Capa suelta: mismo centro y mismo lado mayor.
            float f = (float) Math.max(viejo.ancho, viejo.alto) / Math.max(nuevo.ancho, nuevo.alto);
            l.matrix.preTranslate(viejo.ancho / 2f, viejo.alto / 2f);
            l.matrix.preScale(f, f);
            l.matrix.preTranslate(-nuevo.ancho / 2f, -nuevo.alto / 2f);
        }
    }

    /** Cambio en vivo del collage (deslizadores, gestos); se confirma al soltar. */
    public void setCollageVivo(Layer l, Collage c) {
        if (l == null || c == null || !doc.layers.contains(l)) return;
        ponerModelo(l, c);
        refrescar();
    }

    /** Cambia el collage y lo confirma como un paso. */
    public void setCollage(Layer l, Collage c, String etiqueta) {
        if (l == null || c == null || !doc.layers.contains(l)) return;
        ponerModelo(l, c);
        refrescar();
        confirmar(etiqueta);
    }

    /**
     * Aplica otra plantilla (propuesta o Sorpréndeme): cambia el modelo, quita
     * los textos de la plantilla anterior que nadie ha cambiado y pone los de
     * la nueva. Un paso de deshacer.
     */
    public void aplicarPlantilla(Layer l, Collage c, String etiqueta) {
        if (l == null || c == null || !doc.layers.contains(l)) return;
        Layer sel = doc.activeLayer();
        List<Layer> fuera = new ArrayList<>();
        for (Layer o : doc.layers) {
            if (o.deCollage == l.id && o.esTexto() && o.textoInicial != null && o.textoInicial.equals(o.texto.texto)) {
                fuera.add(o);
            }
        }
        doc.layers.removeAll(fuera);
        ponerModelo(l, c);
        crearTextos(l, c);
        int i = doc.layers.indexOf(sel != null && doc.layers.contains(sel) ? sel : l);
        doc.active = i;
        refrescar();
        confirmar(etiqueta);
    }

    /** Capas de texto que la plantilla pide (comparación, Polaroid, bocadillo, meme). */
    private void crearTextos(Layer l, Collage c) {
        silencio++;
        try {
            crearTextosSinAviso(l, c);
        } finally {
            silencio--;
        }
    }

    private void crearTextosSinAviso(Layer l, Collage c) {
        int tipo = c.plantilla.textos();
        if (tipo == Collage.TEXTOS_NADA || ctx() == null) return;
        if (capasLibres() < c.plantilla.numTextos()) return;
        float s = escalaMatriz(l);
        Collage.Hueco[] hs = c.huecos();
        if (hs.length == 0) return;
        switch (tipo) {
            case Collage.TEXTOS_COMPARACION: {
                String[] t = {"ANTES", "DESPUÉS"};
                for (int i = 0; i < Math.min(2, hs.length); i++) {
                    RectF r = hs[i].r;
                    float tam = Math.min(r.width(), r.height()) * 0.13f;
                    Texto.Estilo e = new Texto.Estilo(t[i], Texto.ANTON, tam * s, r.width() * 0.9f * s, 1,
                            0xFFFFFFFF, 0xFF000000, 0.09f, false, Texto.CENTRO, true, false, 0xFFFFFFFF, 0.5f, 1f);
                    textoEn(l, e, r.centerX(), r.bottom - tam * 0.95f, 0f, i == 0 ? "Antes" : "Después");
                }
                break;
            }
            case Collage.TEXTOS_POLAROID: {
                Collage.Hueco h = hs[0];
                RectF t = h.exterior();
                float alto = t.bottom - h.r.bottom;
                Texto.Estilo e = new Texto.Estilo("Escribe aquí", Texto.LILITA, alto * 0.36f * s, t.width() * 0.84f * s, 1,
                        0xFF3A3A48, 0xFF141A2E, 0f, false, Texto.CENTRO, false, false, 0xFFFFFFFF, 0.5f, 0.5f);
                float[] p = rotado(h, t.centerX(), (h.r.bottom + t.bottom) / 2f);
                textoEn(l, e, p[0], p[1], h.angulo, "Pie de foto");
                break;
            }
            case Collage.TEXTOS_COMIC: {
                RectF r = hs[0].r;
                float tam = Math.min(r.width(), r.height()) * 0.11f;
                Texto.Estilo e = new Texto.Estilo("¡Hola!", Texto.LILITA, tam * s, 0, 0,
                        0xFF111111, 0xFF111111, 0f, false, Texto.CENTRO, false, true, 0xFFFFFFFF, 1f, 0.5f);
                textoEn(l, e, r.left + r.width() * 0.32f, r.top + r.height() * 0.2f, 0f, "Bocadillo");
                break;
            }
            case Collage.TEXTOS_MEME: {
                float w = c.ancho;
                float tam = Math.min(c.ancho, c.alto) * 0.14f;
                Texto.Estilo arriba = new Texto.Estilo("TEXTO DE ARRIBA", Texto.ANTON, tam * s, w * 0.92f * s, 2,
                        0xFFFFFFFF, 0xFF000000, 0.09f, false, Texto.CENTRO, true, false, 0xFFFFFFFF, 0.5f, 0f);
                Texto.Estilo abajo = new Texto.Estilo("TEXTO DE ABAJO", Texto.ANTON, tam * s, w * 0.92f * s, 2,
                        0xFFFFFFFF, 0xFF000000, 0.09f, false, Texto.CENTRO, true, false, 0xFFFFFFFF, 0.5f, 1f);
                float[] ta = Texto.tamano(ctx(), arriba);
                float[] tb = Texto.tamano(ctx(), abajo);
                textoEn(l, arriba, w / 2f, c.alto * 0.02f + ta[1] / s / 2f, 0f, "Texto de arriba");
                textoEn(l, abajo, w / 2f, c.alto * 0.98f - tb[1] / s / 2f, 0f, "Texto de abajo");
                break;
            }
            default:
                break;
        }
    }

    private static float[] rotado(Collage.Hueco h, float x, float y) {
        float[] p = {x, y};
        if (h.angulo != 0f) {
            Matrix m = new Matrix();
            m.setRotate(h.angulo, h.r.centerX(), h.r.centerY());
            m.mapPoints(p);
        }
        return p;
    }

    /** Texto colocado en coordenadas del collage. */
    private void textoEn(Layer collage, Texto.Estilo e, float x, float y, float angulo, String nombre) {
        float[] p = {x, y};
        collage.matrix.mapPoints(p);
        Layer t = anadirTexto(e, p[0], p[1], nombre);
        if (t == null) return;
        float giro = angulo + anguloMatriz(collage);
        if (giro != 0f) t.matrix.postRotate(giro, p[0], p[1]);
        t.deCollage = collage.id;
        t.textoInicial = e.texto;
    }

    private static float anguloMatriz(Layer l) {
        float[] v = new float[9];
        l.matrix.getValues(v);
        return (float) Math.toDegrees(Math.atan2(v[Matrix.MSKEW_Y], v[Matrix.MSCALE_X]));
    }

    // ------------------------------------------------------------------
    // Lienzo: proporción y franjas
    // ------------------------------------------------------------------

    /** Cambia proporción y franjas en vivo (sin confirmar). */
    public void setLienzo(int proporcion, int margenSup, int margenInf) {
        if (doc.layers.isEmpty() && doc.baseW <= 0) return;
        if (proporcion == doc.proporcion && margenSup == doc.margenSup && margenInf == doc.margenInf) return;
        setLienzoInterno(proporcion, margenSup, margenInf);
        if (lienzo != null) lienzo.fit();
        refrescar();
        avisar();
    }

    private void setLienzoInterno(int proporcion, int margenSup, int margenInf) {
        float cxViejo = doc.width / 2f;
        float cyViejo = doc.margenSup + doc.altoContenido() / 2f;
        int[] c = doc.contenidoPara(proporcion);
        doc.proporcion = proporcion;
        doc.margenSup = Math.max(0, margenSup);
        doc.margenInf = Math.max(0, margenInf);
        doc.width = c[0];
        doc.height = c[1] + doc.margenSup + doc.margenInf;
        float dx = doc.width / 2f - cxViejo;
        float dy = doc.margenSup + c[1] / 2f - cyViejo;
        for (Layer l : doc.layers) l.matrix.postTranslate(dx, dy);
    }

    // ------------------------------------------------------------------
    // Contorno y sombra de la capa
    // ------------------------------------------------------------------

    /** En vivo; se confirma al soltar. */
    public void setContorno(int radio, int color) {
        Layer l = doc.activeLayer();
        if (l == null || l.esTexto() || l.esCollage()) return;
        if (l.contorno == radio && l.contornoColor == color) return;
        l.contorno = Math.max(0, Math.min(24, radio));
        l.contornoColor = color;
        reprocesar(l, 90);
    }

    public void setSombra(int opacidad, int distancia) {
        Layer l = doc.activeLayer();
        if (l == null || l.esTexto() || l.esCollage()) return;
        if (l.sombra == opacidad && l.sombraDist == distancia) return;
        l.sombra = Math.max(0, Math.min(100, opacidad));
        l.sombraDist = Math.max(0, Math.min(60, distancia));
        reprocesar(l, 90);
    }

    // ------------------------------------------------------------------
    // Lazo y pincel
    // ------------------------------------------------------------------

    /**
     * Un trazo de lazo o pincel en coordenadas del documento (radio también
     * en px del documento). Un trazo = un paso de deshacer.
     */
    public boolean trazo(float[] puntosDoc, float radioDoc, int modo) {
        Layer l = doc.activeLayer();
        if (l == null || l.data == null || l.esTexto() || puntosDoc.length < 2) return false;
        Matrix inv = new Matrix();
        if (!l.matrix.invert(inv)) return false;
        float[] p = puntosDoc.clone();
        inv.mapPoints(p);
        float radio = radioDoc / Math.max(0.0001f, escalaMatriz(l));
        final byte[] base = l.manual;
        final ImageEngine.ImageData data = l.data;
        cancelarReproceso();
        final String etiqueta = modo == ImageEngine.LAZO_CONSERVAR || modo == ImageEngine.LAZO_BORRAR
                ? "Lazo" : modo == ImageEngine.PINCEL_RESTAURAR ? "Pincel: restaurar" : "Pincel: borrar";
        motor.trazo(l, p, radio, modo, nuevo -> {
            if (nuevo == null || l.manual != base || l.data != data || !doc.layers.contains(l)) return;
            l.manual = nuevo;
            motor.procesar(l);
            confirmar(etiqueta);
        });
        return true;
    }

    // ------------------------------------------------------------------
    // Motor
    // ------------------------------------------------------------------

    @Override
    public void onProcessed(Layer layer, ImageEngine.Clave clave, Bitmap bitmap) {
        // Resultado tardío de una capa que ya no está en el documento ni en el
        // historial: nadie lo va a dibujar.
        boolean viva = doc.layers.contains(layer) || historial.contieneCapa(layer);
        if (!viva || !clave.equals(ImageEngine.clave(layer))) {
            List<Bitmap> fuera = new ArrayList<>();
            if (bitmap != clave.data.source()) fuera.add(bitmap);
            liberar(fuera);
            return;
        }
        List<Bitmap> candidatos = new ArrayList<>();
        if (layer.display != bitmap) candidatos.add(layer.display);
        layer.display = bitmap;
        layer.displayKey = clave;
        // Las capas duplicadas con los mismos ajustes comparten el resultado.
        for (Layer o : doc.layers) {
            if (o != layer && !clave.equals(o.displayKey) && clave.equals(ImageEngine.clave(o))) {
                candidatos.add(o.display);
                o.display = bitmap;
                o.displayKey = clave;
            }
        }
        candidatos.addAll(historial.parchear(clave, bitmap));
        liberar(candidatos);
        refrescar();
        avisar();
    }

    @Override
    public void onSinMemoria() {
        if (oyente != null) oyente.alSinMemoria();
    }

    @Override
    public void onFuenteLibre(Bitmap fuente) {
        List<Bitmap> l = new ArrayList<>();
        l.add(fuente);
        liberar(l);
    }

    @Override
    public void onBusyChanged(boolean busy) {
        ocupado = busy;
        if (oyente != null) oyente.alOcupado(busy);
    }

    private void procesarYa(Layer l) {
        cancelarReproceso();
        motor.procesar(l);
    }

    private void reprocesar(Layer l, long ms) {
        cancelarReproceso();
        reproceso = () -> {
            reproceso = null;
            if (l.esEmoji()) {
                ajustarEmoji(l);
                if (lienzo != null) lienzo.invalidate();
            } else {
                motor.procesar(l);
            }
        };
        ui.postDelayed(reproceso, ms);
    }

    private void cancelarReproceso() {
        if (reproceso != null) {
            ui.removeCallbacks(reproceso);
            Runnable r = reproceso;
            reproceso = null;
            r.run(); // lo pendiente se lanza ya para no perder el último ajuste
        }
    }

    // ------------------------------------------------------------------
    // Memoria
    // ------------------------------------------------------------------

    /** Recicla los bitmaps que ya no usa nadie (documento, historial ni motor). */
    private void liberar(List<Bitmap> candidatos) {
        if (candidatos.isEmpty()) return;
        IdentityHashMap<Bitmap, Boolean> vistos = new IdentityHashMap<>();
        for (Bitmap b : candidatos) {
            if (b == null || b.isRecycled() || vistos.put(b, Boolean.TRUE) != null) continue;
            if (usadoEnDocumento(b) || historial.referencia(b) || motor.enUso(b)) continue;
            b.recycle();
        }
    }

    private boolean usadoEnDocumento(Bitmap b) {
        for (Layer l : doc.layers) {
            if (l.display == b || l.source == b || (l.data != null && l.data.source() == b)) return true;
        }
        return false;
    }

    /** Memoria aproximada del historial, para diagnóstico. */
    public long bytesHistorial() {
        return historial.bytes();
    }

    // ------------------------------------------------------------------
    // Utilidades
    // ------------------------------------------------------------------

    private void encajarCapa(Layer layer) {
        int w = layer.width();
        int h = layer.height();
        if (w <= 0 || h <= 0 || doc.width <= 0 || doc.height <= 0) return;
        float scale = Math.min((float) doc.width / w, (float) doc.height / h);
        layer.matrix.reset();
        layer.matrix.postScale(scale, scale);
        layer.matrix.postTranslate((doc.width - w * scale) / 2f, (doc.height - h * scale) / 2f);
    }

    private static float[] centroCapa(Layer l) {
        float[] p = {l.width() / 2f, l.height() / 2f};
        l.matrix.mapPoints(p);
        return p;
    }

    private static void recentrar(Layer l, float[] centro) {
        float[] p = centroCapa(l);
        l.matrix.postTranslate(centro[0] - p[0], centro[1] - p[1]);
    }

    private void refrescar() {
        if (lienzo != null) lienzo.refresh();
    }

    /** Durante una operación compuesta (plantilla + textos) no se avisa a medias. */
    private int silencio;

    private void avisar() {
        if (oyente != null && silencio == 0) oyente.alCambiar();
    }
}
