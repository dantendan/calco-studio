package io.github.dantendan.calco;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.net.Uri;

import java.util.ArrayList;
import java.util.List;

/**
 * Collage: una capa contenedor con una plantilla de huecos y una foto por hueco.
 *
 * Es inmutable, como {@link Texto.Estilo}: cada cambio (plantilla, borde,
 * intercambio, encuadre…) crea otro objeto que comparte las fotos por
 * referencia. Así el historial solo guarda modelos pequeños y las fotos una
 * vez. Las fotos de un collage nunca se reciclan: las libera el recolector
 * cuando nadie (documento, historial ni miniaturas) las usa.
 *
 * Se dibuja en vivo ({@link #dibujar}) en el lienzo, al exportar y en las
 * miniaturas, siempre con el mismo código.
 */
public final class Collage {

    // Formas de hueco y de silueta.
    public static final int RECT = 0;
    public static final int CIRCULO = 1;
    public static final int CORAZON = 2;
    public static final int ESTRELLA = 3;

    // Decoración de cada hueco.
    public static final int DEC_NADA = 0;
    public static final int DEC_POLAROID = 1;
    public static final int DEC_CINTA = 2;
    public static final int DEC_FOTO = 3;
    public static final int DEC_COMIC = 4;
    public static final int DEC_STICKER = 5;

    // Fondo global.
    public static final int FONDO_PLANO = 0;
    public static final int FONDO_PELICULA = 1;

    // Textos que la plantilla crea como capas de texto normales.
    public static final int TEXTOS_NADA = 0;
    public static final int TEXTOS_COMPARACION = 1;
    public static final int TEXTOS_POLAROID = 2;
    public static final int TEXTOS_COMIC = 3;
    public static final int TEXTOS_MEME = 4;

    // Parámetros que el usuario ha tocado (se conservan al cambiar de propuesta).
    public static final int TOCADO_GROSOR = 1;
    public static final int TOCADO_RADIO = 2;
    public static final int TOCADO_COLOR = 4;
    public static final int TOCADO_PROPORCION = 8;
    public static final int TOCADO_ORDEN = 16;

    public static final String[] NOMBRES_PROPORCION = {"Auto", "1:1", "4:5", "3:4", "9:16", "16:9"};
    /** Ancho / alto (0 = la que prefiera la plantilla). */
    public static final float[] PROPORCIONES = {0f, 1f, 0.8f, 0.75f, 9f / 16f, 16f / 9f};

    /** Lado mayor del lienzo del collage en px. */
    public static final int LADO = 2000;
    /** Lado mayor máximo de un cosido (memoria al exportar). */
    public static final int LADO_MAX_COSIDO = 3600;
    public static final int MAX_FOTOS = 9;

    public static final int TRANSPARENTE = 0x00000000;
    public static final int CREMA = 0xFFF4ECDC;

    // ------------------------------------------------------------------
    // Foto: la fuente de un hueco
    // ------------------------------------------------------------------

    /**
     * Una foto del collage. Se carga a la resolución que necesita su hueco y,
     * si un hueco crece, se vuelve a leer más grande desde su URI: la imagen es
     * la misma, solo cambia su nitidez, así que se sustituye para todos los
     * pasos del historial a la vez (hilo UI).
     */
    public static final class Foto {
        /** Origen para recargar a más resolución (null si vino de una capa). */
        public final Uri uri;
        /** Medida original ya orientada. */
        public final int anchoOrig;
        public final int altoOrig;
        private volatile Bitmap bmp;
        /** Paleta dominante (hasta 3 colores) y su peso. */
        public final int[] paleta;
        public final float[] pesos;
        /** Centro de las caras (normalizado) o NaN. */
        public final float caraX;
        public final float caraY;

        public Foto(Uri uri, int anchoOrig, int altoOrig, Bitmap bmp, int[] paleta, float[] pesos,
                    float caraX, float caraY) {
            this.uri = uri;
            this.anchoOrig = anchoOrig;
            this.altoOrig = altoOrig;
            this.bmp = bmp;
            this.paleta = paleta;
            this.pesos = pesos;
            this.caraX = caraX;
            this.caraY = caraY;
        }

        public Bitmap bitmap() {
            Bitmap b = bmp;
            return b == null || b.isRecycled() ? null : b;
        }

        /** Sustituye por una versión más nítida (solo hilo UI). */
        public void mejorar(Bitmap nuevo) {
            if (nuevo != null) bmp = nuevo;
        }

        public float aspecto() {
            return altoOrig <= 0 ? 1f : (float) anchoOrig / altoOrig;
        }

        public int dominante() {
            return paleta == null || paleta.length == 0 ? 0xFF808080 : paleta[0];
        }

        public long bytes() {
            Bitmap b = bmp;
            return b == null || b.isRecycled() ? 0 : b.getAllocationByteCount();
        }
    }

    /** Encuadre de una foto dentro de su hueco (zoom ≥ 1 y desplazamiento normalizado). */
    public static final class Ajuste {
        public static final Ajuste NINGUNO = new Ajuste(1f, 0f, 0f);
        public final float zoom;
        public final float dx;
        public final float dy;

        public Ajuste(float zoom, float dx, float dy) {
            this.zoom = Math.max(1f, Math.min(6f, zoom));
            this.dx = Math.max(-1f, Math.min(1f, dx));
            this.dy = Math.max(-1f, Math.min(1f, dy));
        }

        public boolean tocado() {
            return zoom != 1f || dx != 0f || dy != 0f;
        }
    }

    // ------------------------------------------------------------------
    // Árbol de rejilla: los huecos se reparten con líneas que se arrastran
    // ------------------------------------------------------------------

    public static final class Nodo {
        /** Hijos lado a lado (true) o uno encima de otro (false). */
        public final boolean columnas;
        public final float[] pesos;
        public final Nodo[] hijos;
        /** Índice del hueco si es una hoja; -1 si reparte. */
        public final int hueco;

        Nodo(int hueco) {
            this.columnas = false;
            this.pesos = null;
            this.hijos = null;
            this.hueco = hueco;
        }

        Nodo(boolean columnas, float[] pesos, Nodo[] hijos) {
            this.columnas = columnas;
            this.pesos = pesos;
            this.hijos = hijos;
            this.hueco = -1;
        }

        /** Copia con otros pesos en el nodo de la ruta. */
        Nodo conPesos(int[] ruta, int nivel, float[] nuevos) {
            if (nivel == ruta.length) return new Nodo(columnas, nuevos, hijos);
            Nodo[] hs = hijos.clone();
            hs[ruta[nivel]] = hijos[ruta[nivel]].conPesos(ruta, nivel + 1, nuevos);
            return new Nodo(columnas, pesos, hs);
        }

        Nodo en(int[] ruta) {
            Nodo n = this;
            for (int i : ruta) n = n.hijos[i];
            return n;
        }
    }

    /** Una línea entre huecos que se puede arrastrar. */
    public static final class Divisor {
        /** Zona del hueco entre los dos hijos (coordenadas del collage). */
        public final RectF zona;
        /** Línea vertical (se arrastra en horizontal). */
        public final boolean vertical;
        final int[] ruta;
        final int indice;
        /** Px por unidad de peso en ese nodo. */
        final float pxPorPeso;

        Divisor(RectF zona, boolean vertical, int[] ruta, int indice, float pxPorPeso) {
            this.zona = zona;
            this.vertical = vertical;
            this.ruta = ruta;
            this.indice = indice;
            this.pxPorPeso = pxPorPeso;
        }
    }

    /** Geometría de un hueco ya colocado (px del collage, sin girar). */
    public static final class Hueco {
        public final RectF r;
        /** Giro en grados alrededor del centro de {@link #r}. */
        public final float angulo;
        public final int forma;
        public final float radioPx;
        /** Tarjeta de la Polaroid o borde de la copia (null si no hay). */
        public final RectF tarjeta;

        Hueco(RectF r, float angulo, int forma, float radioPx, RectF tarjeta) {
            this.r = r;
            this.angulo = angulo;
            this.forma = forma;
            this.radioPx = radioPx;
            this.tarjeta = tarjeta;
        }

        /** Rectángulo que ocupa con su decoración. */
        public RectF exterior() {
            return tarjeta != null ? tarjeta : r;
        }
    }

    // ------------------------------------------------------------------
    // Plantilla
    // ------------------------------------------------------------------

    /** Una plantilla del catálogo. Se configura al crearla y ya no cambia. */
    public static final class Plantilla {
        public final String id;
        public final String nombre;
        public String familia;
        public final int n;
        Nodo arbol;
        /** Cajas {cx, cy, ancho, alto, ángulo} normalizadas (sin árbol). */
        float[][] cajas;
        /** El hueco toma la proporción de la foto (se ve entera). */
        boolean ajustarAFoto;
        /** 0 no; 1 en vertical; 2 en horizontal. */
        int cosido;
        int forma = RECT;
        int decor = DEC_NADA;
        int fondo = FONDO_PLANO;
        int silueta = RECT;
        int textos = TEXTOS_NADA;
        /** Ancho/alto preferido; 0 = lo elige el automático. */
        float proporcion;
        float grosor = 0.018f;
        float radio = 0f;
        /** Color del fondo y del borde (si no es automático). */
        int color = 0xFFFFFFFF;
        /** Color automático: el dominante de las fotos. */
        boolean auto;
        /** Margen inferior extra (cabina de fotos), fracción del alto. */
        float extraAbajo;
        /** Sesgo para ordenar (más bajo, antes). */
        float sesgo;

        Plantilla(String id, String nombre, String familia, int n) {
            this.id = id;
            this.nombre = nombre;
            this.familia = familia;
            this.n = n;
        }

        public boolean rejilla() {
            return arbol != null;
        }

        /** Cosido: la medida del lienzo sale de las fotos. */
        public boolean cosido() {
            return cosido != 0;
        }

        public int textos() {
            return textos;
        }

        /** Capas de texto que añade. */
        public int numTextos() {
            switch (textos) {
                case TEXTOS_COMPARACION:
                case TEXTOS_MEME:
                    return 2;
                case TEXTOS_POLAROID:
                case TEXTOS_COMIC:
                    return 1;
                default:
                    return 0;
            }
        }
    }

    // ------------------------------------------------------------------
    // Estado
    // ------------------------------------------------------------------

    public final Plantilla plantilla;
    public final Nodo arbol;
    public final Foto[] fotos;
    /** Hueco → índice en {@link #fotos} (-1 vacío). */
    public final int[] asignacion;
    /** Encuadre por foto (mismo índice que {@link #fotos}). */
    public final Ajuste[] ajustes;
    public final int proporcion;
    public final int ancho;
    public final int alto;
    public final float grosor;
    public final float radio;
    public final int color;
    public final boolean colorAuto;
    public final int tocado;
    public final long semilla;

    /**
     * Huecos y líneas: se calculan en el constructor y son finales, así que se
     * publican de forma segura a otros hilos (las miniaturas se dibujan en el
     * hilo de fotos).
     */
    private final Hueco[] huecos;
    private final List<Divisor> divisores;

    private Collage(Plantilla p, Nodo arbol, Foto[] fotos, int[] asig, Ajuste[] ajustes, int proporcion,
                    float grosor, float radio, int color, boolean colorAuto, int tocado, long semilla) {
        this.plantilla = p;
        this.arbol = arbol;
        this.fotos = fotos;
        this.asignacion = asig;
        this.ajustes = ajustes;
        this.proporcion = proporcion;
        this.grosor = grosor;
        this.radio = radio;
        this.colorAuto = colorAuto;
        this.color = colorAuto ? colorAutomatico(p, fotos) : color;
        this.tocado = tocado;
        this.semilla = semilla;
        int[] m = medida(p, proporcion, fotos, asig);
        ancho = m[0];
        alto = m[1];
        List<Divisor> divs = new ArrayList<>();
        huecos = repartir(divs);
        divisores = java.util.Collections.unmodifiableList(divs);
    }

    /** Collage nuevo con la plantilla y sus valores por defecto. */
    public static Collage crear(Plantilla p, Foto[] fotos, int[] asignacion, int proporcion, long semilla) {
        Ajuste[] aj = new Ajuste[fotos.length];
        java.util.Arrays.fill(aj, Ajuste.NINGUNO);
        return new Collage(p, p.arbol, fotos, asignacion, aj, proporcion, p.grosor, p.radio,
                p.color, p.auto, 0, semilla);
    }

    private Collage copia(Plantilla p, Nodo arbol, int[] asig, Ajuste[] aj, int prop, float gro, float rad,
                          int col, boolean auto, int toc, long sem, Foto[] fs) {
        return new Collage(p, arbol, fs, asig, aj, prop, gro, rad, col, auto, toc, sem);
    }

    public Collage conGrosor(float g) {
        return copia(plantilla, arbol, asignacion, ajustes, proporcion, Math.max(0f, Math.min(0.08f, g)), radio,
                color, colorAuto, tocado | TOCADO_GROSOR, semilla, fotos);
    }

    public Collage conRadio(float r) {
        return copia(plantilla, arbol, asignacion, ajustes, proporcion, grosor, Math.max(0f, Math.min(1f, r)),
                color, colorAuto, tocado | TOCADO_RADIO, semilla, fotos);
    }

    /** Color del borde y del fondo; {@code auto} = color dominante de las fotos. */
    public Collage conColor(int c, boolean auto) {
        return copia(plantilla, arbol, asignacion, ajustes, proporcion, grosor, radio, c, auto,
                tocado | TOCADO_COLOR, semilla, fotos);
    }

    public Collage conProporcion(int p) {
        return copia(plantilla, arbol, asignacion, ajustes, Math.max(0, Math.min(PROPORCIONES.length - 1, p)),
                grosor, radio, color, colorAuto, tocado | TOCADO_PROPORCION, semilla, fotos);
    }

    /** Otros parámetros sin marcarlos como tocados (propuestas y Sorpréndeme). */
    public Collage conEstilo(float g, float r, int c, boolean auto, int prop, int toc) {
        return copia(plantilla, arbol, asignacion, ajustes, prop, g, r, c, auto, toc, semilla, fotos);
    }

    public Collage conAjustes(Ajuste[] aj) {
        return copia(plantilla, arbol, asignacion, aj, proporcion, grosor, radio, color, colorAuto, tocado,
                semilla, fotos);
    }

    /** Encuadre de la foto del hueco. */
    public Collage conAjuste(int hueco, Ajuste a) {
        int f = fotoDe(hueco);
        if (f < 0) return this;
        Ajuste[] aj = ajustes.clone();
        aj[f] = a;
        return conAjustes(aj);
    }

    /** Intercambia las fotos de dos huecos. */
    public Collage intercambiar(int a, int b) {
        if (a == b || a < 0 || b < 0 || a >= asignacion.length || b >= asignacion.length) return this;
        int[] s = asignacion.clone();
        int t = s[a];
        s[a] = s[b];
        s[b] = t;
        return copia(plantilla, arbol, s, ajustes, proporcion, grosor, radio, color, colorAuto,
                tocado | TOCADO_ORDEN, semilla, fotos);
    }

    /** Pone una foto en un hueco (sustituye la que hubiera). */
    public Collage conFoto(int hueco, Foto f) {
        if (hueco < 0 || hueco >= asignacion.length || f == null) return this;
        int vieja = asignacion[hueco];
        Foto[] fs;
        Ajuste[] aj;
        int[] s = asignacion.clone();
        if (vieja >= 0) {
            fs = fotos.clone();
            fs[vieja] = f;
            aj = ajustes.clone();
            aj[vieja] = Ajuste.NINGUNO;
        } else {
            fs = java.util.Arrays.copyOf(fotos, fotos.length + 1);
            fs[fotos.length] = f;
            aj = java.util.Arrays.copyOf(ajustes, ajustes.length + 1);
            aj[ajustes.length] = Ajuste.NINGUNO;
            s[hueco] = fotos.length;
        }
        return copia(plantilla, arbol, s, aj, proporcion, grosor, radio, color, colorAuto, tocado, semilla, fs);
    }

    /** Deja el hueco vacío (la foto sale del collage). */
    public Collage sinFoto(int hueco) {
        int f = fotoDe(hueco);
        if (f < 0) return this;
        List<Foto> fs = new ArrayList<>();
        List<Ajuste> aj = new ArrayList<>();
        int[] mapa = new int[fotos.length];
        for (int i = 0; i < fotos.length; i++) {
            if (i == f) {
                mapa[i] = -1;
                continue;
            }
            mapa[i] = fs.size();
            fs.add(fotos[i]);
            aj.add(ajustes[i]);
        }
        int[] s = new int[asignacion.length];
        for (int i = 0; i < s.length; i++) s[i] = asignacion[i] < 0 ? -1 : mapa[asignacion[i]];
        return copia(plantilla, arbol, s, aj.toArray(new Ajuste[0]), proporcion, grosor, radio, color,
                colorAuto, tocado, semilla, fs.toArray(new Foto[0]));
    }

    /** Arrastra la línea {@code d} {@code delta} px (desde el collage en que se midió). */
    public Collage moverDivisor(Divisor d, float delta) {
        if (arbol == null || d == null) return this;
        Nodo n = arbol.en(d.ruta);
        float[] p = n.pesos.clone();
        float dw = delta / Math.max(0.0001f, d.pxPorPeso);
        float suma = p[d.indice] + p[d.indice + 1];
        float min = 0f;
        for (float v : p) min += v;
        min *= 0.1f; // ningún hueco por debajo del 10 % de su fila
        float a = Math.max(min, Math.min(suma - min, p[d.indice] + dw));
        p[d.indice] = a;
        p[d.indice + 1] = suma - a;
        return copia(plantilla, arbol.conPesos(d.ruta, 0, p), asignacion, ajustes, proporcion, grosor, radio,
                color, colorAuto, tocado, semilla, fotos);
    }

    /** Cambia de plantilla conservando fotos, encuadres y lo que el usuario tocó. */
    public Collage conPlantilla(Collage propuesta) {
        Collage p = propuesta;
        float g = (tocado & TOCADO_GROSOR) != 0 ? grosor : p.grosor;
        float r = (tocado & TOCADO_RADIO) != 0 ? radio : p.radio;
        boolean auto = (tocado & TOCADO_COLOR) != 0 ? colorAuto : p.colorAuto;
        int c = (tocado & TOCADO_COLOR) != 0 ? color : p.color;
        int prop = (tocado & TOCADO_PROPORCION) != 0 ? proporcion : p.proporcion;
        int[] asig = p.asignacion;
        if ((tocado & TOCADO_ORDEN) != 0 && p.fotos == fotos && asignacion.length == p.asignacion.length) {
            asig = asignacion;
        }
        Ajuste[] aj = p.fotos == fotos ? ajustes : p.ajustes;
        return new Collage(p.plantilla, p.arbol, p.fotos, asig, aj, prop, g, r, c, auto,
                tocado & ~TOCADO_ORDEN | (asig == asignacion ? tocado & TOCADO_ORDEN : 0), p.semilla);
    }

    public int numHuecos() {
        return asignacion.length;
    }

    public int fotoDe(int hueco) {
        return hueco < 0 || hueco >= asignacion.length ? -1 : asignacion[hueco];
    }

    public Foto fotoEn(int hueco) {
        int f = fotoDe(hueco);
        return f < 0 || f >= fotos.length ? null : fotos[f];
    }

    public Ajuste ajusteEn(int hueco) {
        int f = fotoDe(hueco);
        return f < 0 || f >= ajustes.length ? Ajuste.NINGUNO : ajustes[f];
    }

    public int huecosVacios() {
        int n = 0;
        for (int a : asignacion) if (a < 0) n++;
        return n;
    }

    /** Paleta de todas las fotos (colores dominantes por orden de peso). */
    public List<Integer> paleta() {
        List<Integer> out = new ArrayList<>();
        for (Foto f : fotos) {
            if (f == null || f.paleta == null) continue;
            for (int c : f.paleta) {
                boolean parecido = false;
                for (int o : out) if (distancia(o, c) < 40) parecido = true;
                if (!parecido) out.add(c);
            }
        }
        return out;
    }

    static int distancia(int a, int b) {
        return Math.abs(Color.red(a) - Color.red(b)) + Math.abs(Color.green(a) - Color.green(b))
                + Math.abs(Color.blue(a) - Color.blue(b));
    }

    /** Color «Auto»: el dominante de las fotos (los marcos de foto prefieren tonos claros). */
    static int colorAutomatico(Plantilla p, Foto[] fotos) {
        float[] r = new float[3];
        float peso = 0;
        int mejor = 0xFFFFFFFF;
        float mejorPeso = -1;
        for (Foto f : fotos) {
            if (f == null || f.paleta == null) continue;
            for (int i = 0; i < f.paleta.length; i++) {
                float w = f.pesos != null && i < f.pesos.length ? f.pesos[i] : 1f;
                if (w > mejorPeso) {
                    mejorPeso = w;
                    mejor = f.paleta[i];
                }
            }
        }
        if (mejorPeso < 0) return 0xFFFFFFFF;
        if (p.decor == DEC_POLAROID || p.decor == DEC_FOTO || p.decor == DEC_CINTA) {
            // Bajo copias de papel, un tono suave del dominante.
            return mezclar(mejor, 0xFFFFFFFF, 0.55f);
        }
        return 0xFF000000 | mejor;
    }

    static int mezclar(int a, int b, float t) {
        return Color.rgb(Math.round(Color.red(a) * (1 - t) + Color.red(b) * t),
                Math.round(Color.green(a) * (1 - t) + Color.green(b) * t),
                Math.round(Color.blue(a) * (1 - t) + Color.blue(b) * t));
    }

    /** Memoria de las fotos (cada una una vez). */
    public void fotosEn(java.util.IdentityHashMap<Object, Boolean> vistos, long[] total) {
        for (Foto f : fotos) {
            if (f != null && vistos.put(f, Boolean.TRUE) == null) total[0] += f.bytes();
        }
    }

    // ------------------------------------------------------------------
    // Medidas y reparto
    // ------------------------------------------------------------------

    static int[] medida(Plantilla p, int proporcion, Foto[] fotos, int[] asig) {
        if (p.cosido != 0) return medidaCosido(p, fotos, asig);
        float r = proporcion > 0 ? PROPORCIONES[proporcion] : (p.proporcion > 0 ? p.proporcion : 1f);
        if (r >= 1f) return new int[]{LADO, Math.max(1, Math.round(LADO / r))};
        return new int[]{Math.max(1, Math.round(LADO * r)), LADO};
    }

    private static float aspectoHueco(Foto[] fotos, int[] asig, int i) {
        int f = asig[i];
        return f >= 0 && f < fotos.length && fotos[f] != null ? fotos[f].aspecto() : 1f;
    }

    private static int[] medidaCosido(Plantilla p, Foto[] fotos, int[] asig) {
        boolean vertical = p.cosido == 1;
        // Lado fijo 1600 y el otro la suma; si se pasa, se reduce todo.
        float fijo = 1600f;
        float suma = 0;
        for (int i = 0; i < asig.length; i++) {
            float a = aspectoHueco(fotos, asig, i);
            suma += vertical ? fijo / a : fijo * a;
        }
        float k = suma > LADO_MAX_COSIDO ? LADO_MAX_COSIDO / suma : 1f;
        int a = Math.max(1, Math.round(fijo * k));
        int b = Math.max(1, Math.round(suma * k));
        return vertical ? new int[]{a, b} : new int[]{b, a};
    }

    /** Huecos colocados (se calculan una vez por objeto). */
    public Hueco[] huecos() {
        return huecos;
    }

    public List<Divisor> divisores() {
        return divisores;
    }

    /** Grosor del borde en px. */
    public float grosorPx() {
        return grosor * Math.min(ancho, alto);
    }

    private Hueco[] repartir(List<Divisor> divs) {
        int n = asignacion.length;
        Hueco[] out = new Hueco[n];
        float g = grosorPx();
        Plantilla p = plantilla;
        RectF caja = new RectF(g, g, ancho - g, alto - g);
        if (p.fondo == FONDO_PELICULA) {
            float lado = Math.min(ancho, alto) * 0.11f;
            if (alto >= ancho) caja.set(lado, Math.max(g, lado * 0.3f), ancho - lado, alto - Math.max(g, lado * 0.3f));
            else caja.set(Math.max(g, lado * 0.3f), lado, ancho - Math.max(g, lado * 0.3f), alto - lado);
        }
        if (p.extraAbajo > 0) caja.bottom -= alto * p.extraAbajo;
        if (p.silueta != RECT) {
            // La silueta recorta: se deja un poco de aire para que no corte las puntas.
            caja.inset(Math.min(ancho, alto) * 0.02f, Math.min(ancho, alto) * 0.02f);
        }

        if (p.cosido != 0) {
            boolean vertical = p.cosido == 1;
            float total = 0;
            float[] tam = new float[n];
            for (int i = 0; i < n; i++) {
                float a = aspectoHueco(fotos, asignacion, i);
                tam[i] = vertical ? 1f / a : a;
                total += tam[i];
            }
            float disp = (vertical ? caja.height() : caja.width()) - g * (n - 1);
            float pos = vertical ? caja.top : caja.left;
            for (int i = 0; i < n; i++) {
                float len = disp * tam[i] / Math.max(0.0001f, total);
                RectF r = vertical ? new RectF(caja.left, pos, caja.right, pos + len)
                        : new RectF(pos, caja.top, pos + len, caja.bottom);
                out[i] = new Hueco(r, 0f, p.forma, radioDe(r), null);
                pos += len + g;
            }
        } else if (arbol != null) {
            repartirNodo(arbol, caja, g, new int[0], out, divs);
        } else if (p.cajas != null) {
            java.util.Random rnd = new java.util.Random(semilla);
            for (int i = 0; i < n && i < p.cajas.length; i++) {
                float[] cj = p.cajas[i];
                float cx = cj[0] * ancho;
                float cy = cj[1] * alto;
                float bw = cj[2] * ancho;
                float bh = cj[3] * alto;
                float ang = cj[4];
                if (p.decor == DEC_FOTO || p.decor == DEC_POLAROID || p.decor == DEC_CINTA) {
                    if (n > 1) {
                        // Un poco de desorden, siempre el mismo para una semilla.
                        ang += (rnd.nextFloat() - 0.5f) * 7f;
                        cx += (rnd.nextFloat() - 0.5f) * bw * 0.06f;
                        cy += (rnd.nextFloat() - 0.5f) * bh * 0.06f;
                    }
                }
                out[i] = colocarCaja(p, cx, cy, bw, bh, ang, aspectoHueco(fotos, asignacion, i));
            }
        }
        for (int i = 0; i < n; i++) {
            if (out[i] == null) out[i] = new Hueco(new RectF(0, 0, 1, 1), 0, RECT, 0, null);
        }
        return out;
    }

    private Hueco colocarCaja(Plantilla p, float cx, float cy, float bw, float bh, float ang, float aspecto) {
        if (p.decor == DEC_POLAROID) {
            // Tarjeta blanca con foto casi cuadrada y espacio abajo para escribir.
            float m = 0.06f;
            float mb = 0.27f;
            float fa = 0.95f; // proporción de la foto
            float pw = Math.min(bw / (1 + 2 * m), bh / (1 / fa + m + mb));
            float ph = pw / fa;
            RectF tarjeta = new RectF(cx - pw * (0.5f + m), cy - (ph + pw * (m + mb)) / 2f,
                    cx + pw * (0.5f + m), cy + (ph + pw * (m + mb)) / 2f);
            RectF r = new RectF(tarjeta.left + pw * m, tarjeta.top + pw * m,
                    tarjeta.right - pw * m, tarjeta.top + pw * m + ph);
            return new Hueco(r, ang, RECT, 0, tarjeta);
        }
        float w = bw;
        float h = bh;
        if (p.ajustarAFoto) {
            if (aspecto > bw / bh) h = bw / aspecto;
            else w = bh * aspecto;
        }
        if (p.forma == CIRCULO || p.forma == CORAZON || p.forma == ESTRELLA) {
            float s = Math.min(bw, bh);
            w = h = s;
        }
        float borde = 0;
        if (p.decor == DEC_FOTO || p.decor == DEC_CINTA) {
            borde = Math.min(w, h) * 0.04f;
            w -= borde * 2;
            h -= borde * 2;
        } else if (p.decor == DEC_STICKER) {
            borde = Math.min(w, h) * 0.05f;
            w -= borde * 2;
            h -= borde * 2;
        }
        RectF r = new RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);
        RectF tarjeta = null;
        if (p.decor == DEC_FOTO || p.decor == DEC_CINTA) {
            tarjeta = new RectF(r);
            tarjeta.inset(-borde, -borde);
        }
        return new Hueco(r, ang, p.forma, radioDe(r), tarjeta);
    }

    private float radioDe(RectF r) {
        return radio * Math.min(r.width(), r.height()) / 2f;
    }

    private void repartirNodo(Nodo nodo, RectF r, float g, int[] ruta, Hueco[] out, List<Divisor> divs) {
        if (nodo.hueco >= 0) {
            if (nodo.hueco < out.length) out[nodo.hueco] = new Hueco(r, 0f, plantilla.forma, radioDe(r), null);
            return;
        }
        int k = nodo.hijos.length;
        float suma = 0;
        for (float w : nodo.pesos) suma += w;
        float total = nodo.columnas ? r.width() : r.height();
        float disp = Math.max(1f, total - g * (k - 1));
        float pos = nodo.columnas ? r.left : r.top;
        for (int i = 0; i < k; i++) {
            float len = disp * nodo.pesos[i] / suma;
            RectF h = nodo.columnas ? new RectF(pos, r.top, pos + len, r.bottom)
                    : new RectF(r.left, pos, r.right, pos + len);
            int[] sub = java.util.Arrays.copyOf(ruta, ruta.length + 1);
            sub[ruta.length] = i;
            repartirNodo(nodo.hijos[i], h, g, sub, out, divs);
            pos += len;
            if (i < k - 1) {
                RectF z = nodo.columnas ? new RectF(pos, r.top, pos + g, r.bottom)
                        : new RectF(r.left, pos, r.right, pos + g);
                divs.add(new Divisor(z, nodo.columnas, ruta, i, disp / suma));
            }
            pos += g;
        }
    }

    // ------------------------------------------------------------------
    // Consultas de toque (coordenadas del collage)
    // ------------------------------------------------------------------

    /** Hueco bajo el punto (el de más arriba), o -1. */
    public int huecoEn(float x, float y) {
        Hueco[] hs = huecos();
        for (int i = hs.length - 1; i >= 0; i--) {
            float[] p = local(hs[i], x, y);
            if (hs[i].exterior().contains(p[0], p[1])) return i;
        }
        return -1;
    }

    /** Punto en el sistema sin girar del hueco. */
    public static float[] local(Hueco h, float x, float y) {
        float[] p = {x, y};
        if (h.angulo != 0f) {
            Matrix m = new Matrix();
            m.setRotate(-h.angulo, h.r.centerX(), h.r.centerY());
            m.mapPoints(p);
        }
        return p;
    }

    /** Línea entre huecos cerca del punto (tolerancia en px del collage), o null. */
    public Divisor divisorEn(float x, float y, float tol) {
        Divisor mejor = null;
        float min = Float.MAX_VALUE;
        for (Divisor d : divisores()) {
            RectF z = new RectF(d.zona);
            if (d.vertical) z.inset(-tol, 0);
            else z.inset(0, -tol);
            if (!z.contains(x, y)) continue;
            float dist = d.vertical ? Math.abs(x - z.centerX()) : Math.abs(y - z.centerY());
            if (dist < min) {
                min = dist;
                mejor = d;
            }
        }
        return mejor;
    }

    // ------------------------------------------------------------------
    // Dibujo
    // ------------------------------------------------------------------

    /**
     * Dibuja el collage en (0,0)-(ancho,alto) del canvas. Con {@code edicion}
     * los huecos vacíos se marcan (en la exportación no salen). Se puede
     * llamar desde cualquier hilo: no comparte pinturas.
     */
    public void dibujar(Canvas cv, boolean edicion) {
        Hueco[] hs = huecos();
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        Plantilla pl = plantilla;
        int capa = -1;
        if (pl.silueta != RECT) capa = cv.saveLayer(0, 0, ancho, alto, null);

        if (pl.fondo == FONDO_PELICULA) {
            dibujarPelicula(cv, p);
        } else if (Color.alpha(color) > 0) {
            p.setColor(color);
            cv.drawRect(0, 0, ancho, alto, p);
        }
        float mn = Math.min(ancho, alto);
        for (int i = 0; i < hs.length; i++) dibujarHueco(cv, i, hs[i], p, edicion, mn);

        if (capa >= 0) {
            Paint m = new Paint(Paint.ANTI_ALIAS_FLAG);
            m.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            float lado = Math.min(ancho, alto);
            RectF s = new RectF((ancho - lado) / 2f, (alto - lado) / 2f, (ancho + lado) / 2f, (alto + lado) / 2f);
            if (pl.silueta == CIRCULO) s.set(0, 0, ancho, alto);
            cv.drawPath(forma(pl.silueta, s, 0), m);
            cv.restoreToCount(capa);
        }
    }

    private void dibujarPelicula(Canvas cv, Paint p) {
        p.setColor(0xFF15151A);
        cv.drawRect(0, 0, ancho, alto, p);
        p.setColor(0xFFEDE6D6);
        float lado = Math.min(ancho, alto) * 0.11f;
        boolean vertical = alto >= ancho;
        float largo = vertical ? alto : ancho;
        float paso = lado * 0.62f;
        float hw = lado * 0.34f;
        float hh = lado * 0.24f;
        int n = (int) (largo / paso);
        float inicio = (largo - (n - 1) * paso) / 2f;
        for (int i = 0; i < n; i++) {
            float t = inicio + i * paso;
            for (int lado2 = 0; lado2 < 2; lado2++) {
                float c = lado2 == 0 ? lado / 2f : (vertical ? ancho : alto) - lado / 2f;
                RectF r = vertical ? new RectF(c - hw / 2f, t - hh / 2f, c + hw / 2f, t + hh / 2f)
                        : new RectF(t - hh / 2f, c - hw / 2f, t + hh / 2f, c + hw / 2f);
                cv.drawRoundRect(r, hh * 0.25f, hh * 0.25f, p);
            }
        }
    }

    private void dibujarHueco(Canvas cv, int i, Hueco h, Paint p, boolean edicion, float mn) {
        int save = cv.save();
        if (h.angulo != 0f) cv.rotate(h.angulo, h.r.centerX(), h.r.centerY());
        Plantilla pl = plantilla;
        Path ruta = forma(h.forma, h.r, h.radioPx);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);

        // Debajo: tarjeta, copia de papel o borde de pegatina, con una sombra suave.
        if (pl.decor == DEC_POLAROID || pl.decor == DEC_FOTO || pl.decor == DEC_CINTA) {
            RectF t = h.exterior();
            sombra(cv, p, t, Math.min(t.width(), t.height()) * 0.02f, 0);
            p.setColor(0xFFFFFFFF);
            cv.drawRect(t, p);
        } else if (pl.decor == DEC_STICKER) {
            float o = Math.min(h.r.width(), h.r.height()) * 0.05f;
            Paint s = new Paint(Paint.ANTI_ALIAS_FLAG);
            s.setStyle(Paint.Style.STROKE);
            s.setStrokeJoin(Paint.Join.ROUND);
            s.setStrokeWidth(o * 2f);
            int g = cv.save();
            cv.translate(o * 0.25f, o * 0.45f);
            s.setColor(0x40000000);
            cv.drawPath(ruta, s);
            s.setStyle(Paint.Style.FILL);
            cv.drawPath(ruta, s);
            cv.restoreToCount(g);
            s.setStyle(Paint.Style.STROKE);
            s.setColor(0xFFFFFFFF);
            cv.drawPath(ruta, s);
        }

        Foto f = fotoEn(i);
        Bitmap b = f == null ? null : f.bitmap();
        if (b != null) {
            BitmapShader sh = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            sh.setLocalMatrix(matrizFoto(h, f, ajusteEn(i), b.getWidth(), b.getHeight()));
            p.setShader(sh);
            p.setColor(0xFFFFFFFF);
            cv.drawPath(ruta, p);
            p.setShader(null);
        } else if (edicion) {
            p.setColor(0xFF2A3558);
            cv.drawPath(ruta, p);
            Paint mas = new Paint(Paint.ANTI_ALIAS_FLAG);
            mas.setColor(0xFF2EC4B6);
            mas.setStrokeCap(Paint.Cap.ROUND);
            float l = Math.min(h.r.width(), h.r.height()) * 0.12f;
            mas.setStrokeWidth(Math.max(2f, l * 0.22f));
            cv.drawLine(h.r.centerX() - l, h.r.centerY(), h.r.centerX() + l, h.r.centerY(), mas);
            cv.drawLine(h.r.centerX(), h.r.centerY() - l, h.r.centerX(), h.r.centerY() + l, mas);
        } else if (pl.decor == DEC_POLAROID || pl.decor == DEC_FOTO || pl.decor == DEC_CINTA) {
            p.setColor(0xFFE6E1D6);
            cv.drawPath(ruta, p);
        }

        // Encima: viñeta de cómic o cinta adhesiva.
        if (pl.decor == DEC_COMIC) {
            Paint s = new Paint(Paint.ANTI_ALIAS_FLAG);
            s.setStyle(Paint.Style.STROKE);
            s.setColor(0xFF111111);
            s.setStrokeWidth(Math.max(3f, mn * 0.008f));
            cv.drawPath(ruta, s);
        } else if (pl.decor == DEC_CINTA) {
            dibujarCinta(cv, h.exterior(), i);
        }
        cv.restoreToCount(save);
    }

    /** Dibuja solo un hueco (la foto que se arrastra). */
    public void dibujarHueco(Canvas cv, int i) {
        Hueco[] hs = huecos();
        if (i < 0 || i >= hs.length) return;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        dibujarHueco(cv, i, hs[i], p, true, Math.min(ancho, alto));
    }

    private static void sombra(Canvas cv, Paint p, RectF r, float d, float radio) {
        int[] alfas = {0x14, 0x12, 0x10};
        for (int k = 0; k < alfas.length; k++) {
            float e = d * (k + 1) * 0.6f;
            p.setColor(alfas[k] << 24);
            RectF s = new RectF(r.left - e * 0.4f, r.top + d * 0.3f, r.right + e * 0.4f, r.bottom + d * 0.6f + e);
            cv.drawRoundRect(s, radio + e, radio + e, p);
        }
    }

    private void dibujarCinta(Canvas cv, RectF t, int i) {
        Paint c = new Paint(Paint.ANTI_ALIAS_FLAG);
        c.setColor(0xC8EFE3BF);
        float w = Math.min(t.width(), t.height()) * 0.36f;
        float h = w * 0.28f;
        boolean dos = asignacion.length == 1 || i % 2 == 0;
        float[][] sitios = dos
                ? new float[][]{{t.left + w * 0.18f, t.top + h * 0.2f, -38f}, {t.right - w * 0.18f, t.top + h * 0.2f, 38f}}
                : new float[][]{{t.centerX(), t.top, -4f}};
        for (float[] s : sitios) {
            int g = cv.save();
            cv.rotate(s[2], s[0], s[1]);
            RectF r = new RectF(s[0] - w / 2f, s[1] - h / 2f, s[0] + w / 2f, s[1] + h / 2f);
            cv.drawRect(r, c);
            cv.restoreToCount(g);
        }
    }

    /** Matriz que coloca la foto cubriendo el hueco, con su encuadre. */
    public static Matrix matrizFoto(Hueco h, Foto f, Ajuste a, int bw, int bh) {
        float s = Math.max(h.r.width() / bw, h.r.height() / bh) * a.zoom;
        float wu = h.r.width() / (s * bw);
        float hu = h.r.height() / (s * bh);
        float fu = f != null && !Float.isNaN(f.caraX) ? f.caraX : 0.5f;
        float fv = f != null && !Float.isNaN(f.caraY) ? f.caraY : 0.5f;
        float cu = limitar(fu + a.dx * 0.5f, wu / 2f, 1f - wu / 2f);
        float cvv = limitar(fv + a.dy * 0.5f, hu / 2f, 1f - hu / 2f);
        Matrix m = new Matrix();
        m.setTranslate(-cu * bw, -cvv * bh);
        m.postScale(s, s);
        m.postTranslate(h.r.centerX(), h.r.centerY());
        return m;
    }

    private static float limitar(float v, float min, float max) {
        if (min > max) return 0.5f;
        return Math.max(min, Math.min(max, v));
    }

    /**
     * Desplazamiento normalizado que deja el centro del recorte en (cu, cv) de la
     * foto (inverso de {@link #matrizFoto}); para arrastrar la foto en su hueco.
     */
    public static Ajuste moverEncuadre(Hueco h, Foto f, Ajuste a, float dxPx, float dyPx) {
        Bitmap b = f.bitmap();
        if (b == null) return a;
        float s = Math.max(h.r.width() / b.getWidth(), h.r.height() / b.getHeight()) * a.zoom;
        // Arrastrar a la derecha muestra lo de la izquierda: el centro va al revés.
        float du = -dxPx / (s * b.getWidth());
        float dv = -dyPx / (s * b.getHeight());
        return new Ajuste(a.zoom, a.dx + du * 2f, a.dy + dv * 2f);
    }

    /** Ruta de una forma dentro de un rectángulo. */
    public static Path forma(int forma, RectF r, float radio) {
        Path p = new Path();
        switch (forma) {
            case CIRCULO:
                p.addOval(r, Path.Direction.CW);
                break;
            case CORAZON: {
                float w = r.width();
                float h = r.height();
                float x = r.left;
                float y = r.top;
                p.moveTo(x + w * 0.5f, y + h * 0.95f);
                p.cubicTo(x + w * 0.1f, y + h * 0.68f, x - w * 0.02f, y + h * 0.36f, x + w * 0.12f, y + h * 0.18f);
                p.cubicTo(x + w * 0.26f, y + h * 0.0f, x + w * 0.46f, y + h * 0.04f, x + w * 0.5f, y + h * 0.22f);
                p.cubicTo(x + w * 0.54f, y + h * 0.04f, x + w * 0.74f, y + h * 0.0f, x + w * 0.88f, y + h * 0.18f);
                p.cubicTo(x + w * 1.02f, y + h * 0.36f, x + w * 0.9f, y + h * 0.68f, x + w * 0.5f, y + h * 0.95f);
                p.close();
                break;
            }
            case ESTRELLA: {
                float cx = r.centerX();
                float cy = r.centerY() + r.height() * 0.04f;
                float ro = Math.min(r.width(), r.height()) * 0.52f;
                float ri = ro * 0.48f;
                for (int i = 0; i < 10; i++) {
                    double ang = Math.toRadians(-90 + i * 36);
                    float rr = i % 2 == 0 ? ro : ri;
                    float px = cx + (float) Math.cos(ang) * rr;
                    float py = cy + (float) Math.sin(ang) * rr;
                    if (i == 0) p.moveTo(px, py);
                    else p.lineTo(px, py);
                }
                p.close();
                break;
            }
            default:
                if (radio > 0.5f) p.addRoundRect(r, radio, radio, Path.Direction.CW);
                else p.addRect(r, Path.Direction.CW);
                break;
        }
        return p;
    }

    /** Miniatura del collage (cualquier hilo). Null si no hay memoria. */
    public Bitmap miniatura(int lado, boolean edicion) {
        try {
            float s = (float) lado / Math.max(ancho, alto);
            Bitmap b = Bitmap.createBitmap(Math.max(1, Math.round(ancho * s)), Math.max(1, Math.round(alto * s)),
                    Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            cv.scale(s, s);
            dibujar(cv, edicion);
            return b;
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    /** Lado (px) que necesita la foto de cada hueco para verse nítida. */
    public float ladoNecesario(int hueco) {
        Hueco h = huecos()[hueco];
        Foto f = fotoEn(hueco);
        if (f == null) return 0;
        float a = f.aspecto();
        float s = Math.max(h.r.width() / a, h.r.height()); // alto de la foto en px del collage
        float zoom = ajusteEn(hueco).zoom;
        return Math.max(s * a, s) * zoom;
    }
}
