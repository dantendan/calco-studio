package io.github.dantendan.calco;

import android.graphics.Bitmap;
import android.graphics.ColorMatrix;
import android.graphics.Matrix;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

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
            if (l.display == null || !ImageEngine.clave(l).equals(l.displayKey)) motor.procesar(l);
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
        layer.name = "Capa " + (++secuencia);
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
        confirmar(primera ? "Abrir imagen" : "Añadir capa");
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
        doc.active = -1;
        refrescar();
        confirmar("Borrar capa");
    }

    public boolean duplicarSeleccionada() {
        Layer l = doc.activeLayer();
        if (l == null) return false;
        if (lleno()) return false;
        Layer c = l.duplicar(l.name + " (copia)");
        float d = Math.max(doc.width, doc.height) * 0.04f;
        c.matrix.postTranslate(d, d);
        int at = doc.active + 1;
        doc.layers.add(at, c);
        doc.active = at;
        refrescar();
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
        refrescar();
        confirmar("Centrar capa");
    }

    public void girarSeleccionada() {
        Layer l = doc.activeLayer();
        if (l != null && l.esTexto()) {
            float[] c = centroCapa(l);
            l.matrix.postRotate(90, c[0], c[1]);
            refrescar();
            confirmar("Girar capa");
            return;
        }
        transformarImagen(true);
    }

    public void espejarSeleccionada() {
        transformarImagen(false);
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
    public boolean fusionar() {
        if (lienzo == null || !doc.hasContent() || visibles() < 2) return false;
        Bitmap composite = lienzo.renderComposite(false, false, true);
        if (composite == null) return false;
        cancelarReproceso();
        Layer flat = new Layer();
        flat.name = "Colapsada";
        flat.flat = true;
        flat.removeBg = false;
        flat.lineArt = false;
        flat.source = composite;
        flat.data = ImageEngine.createData(composite);
        flat.display = composite;
        flat.displayKey = ImageEngine.clave(flat);
        List<Layer> quedan = new ArrayList<>();
        int sitio = 0;
        for (Layer l : doc.layers) {
            if (l.visible) {
                motor.cancelar(l);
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
        return true;
    }

    /** Quita todas las capas (se puede deshacer). */
    public void vaciar() {
        if (doc.layers.isEmpty()) return;
        cancelarReproceso();
        for (Layer l : doc.layers) motor.cancelar(l);
        doc.layers.clear();
        doc.active = -1;
        refrescar();
        confirmar("Vaciar lienzo");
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
        if (l == null || l.esTexto() || nivel < 0 || nivel >= NIVELES.length) return;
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
            if (l.visible && !l.esTexto() && !l.flat && !l.removeBg && l.manual == null) return true;
        }
        return false;
    }

    /** Quita el fondo (nivel Normal) a las capas de imagen visibles que lo conservan. */
    public void quitarFondoVisibles() {
        boolean alguna = false;
        for (Layer l : doc.layers) {
            if (!l.visible || l.esTexto() || l.flat || l.removeBg || l.manual != null) continue;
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
        if (l == null || l.esTexto()) return;
        if (l.contorno == radio && l.contornoColor == color) return;
        l.contorno = Math.max(0, Math.min(24, radio));
        l.contornoColor = color;
        reprocesar(l, 90);
    }

    public void setSombra(int opacidad, int distancia) {
        Layer l = doc.activeLayer();
        if (l == null || l.esTexto()) return;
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
            motor.procesar(l);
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

    private void avisar() {
        if (oyente != null) oyente.alCambiar();
    }
}
