package io.github.dantendan.calco;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.util.Locale;
import java.util.Objects;

/**
 * Capas de texto: estilo inmutable y su dibujo.
 *
 * Las medidas del estilo van en «unidades de capa» (1 unidad = 1 px del
 * documento con la capa a escala 1). El bitmap se dibuja a la escala que se
 * pida para que el texto se vea nítido al ampliar; la capa guarda esa escala.
 */
public final class Texto {

    public static final int ANTON = 0;
    public static final int LILITA = 1;
    public static final int SANS = 2;
    public static final int SERIF = 3;
    public static final String[] NOMBRES_FUENTE = {"Anton", "Lilita", "Sans", "Serif"};

    public static final int IZQUIERDA = 0;
    public static final int CENTRO = 1;
    public static final int DERECHA = 2;

    /** Lado máximo del bitmap de una capa de texto. */
    public static final int LADO_MAX = 2400;

    private static Typeface anton;
    private static Typeface lilita;

    private Texto() {
    }

    /** Estilo completo de una capa de texto. Nunca se modifica: cada cambio crea otro. */
    public static final class Estilo {
        public final String texto;
        public final int fuente;
        /** Tamaño de letra (con ajuste automático, el máximo). */
        public final float tamano;
        /** Ancho de caja en unidades: si es > 0, el tamaño se ajusta para caber. */
        public final float ancho;
        /** Máximo de líneas del ajuste automático (0 = libre). */
        public final int maxLineas;
        public final int color;
        public final int contornoColor;
        /** Grosor del contorno como fracción del tamaño de letra (0 = sin contorno). */
        public final float contorno;
        public final boolean sombra;
        public final int alinear;
        public final boolean mayusculas;
        public final boolean caja;
        public final int cajaColor;
        /** Redondez de la caja (0..1). */
        public final float cajaRadio;
        /** Punto fijo al cambiar de alto: 0 arriba, 0.5 centro, 1 abajo. */
        public final float ancla;

        public Estilo(String texto, int fuente, float tamano, float ancho, int maxLineas, int color,
                      int contornoColor, float contorno, boolean sombra, int alinear, boolean mayusculas,
                      boolean caja, int cajaColor, float cajaRadio, float ancla) {
            this.texto = texto == null ? "" : texto;
            this.fuente = fuente;
            this.tamano = tamano;
            this.ancho = ancho;
            this.maxLineas = maxLineas;
            this.color = color;
            this.contornoColor = contornoColor;
            this.contorno = contorno;
            this.sombra = sombra;
            this.alinear = alinear;
            this.mayusculas = mayusculas;
            this.caja = caja;
            this.cajaColor = cajaColor;
            this.cajaRadio = cajaRadio;
            this.ancla = ancla;
        }

        /** Texto libre por defecto (Lilita, blanco con contorno oscuro). */
        public static Estilo libre(String texto, float tamano) {
            return new Estilo(texto, LILITA, tamano, 0, 0, 0xFFFFFFFF, 0xFF141A2E, 0.1f, true,
                    CENTRO, false, false, 0xFFFFFFFF, 0.5f, 0.5f);
        }

        public Estilo conTexto(String t) {
            return new Estilo(t, fuente, tamano, ancho, maxLineas, color, contornoColor, contorno, sombra,
                    alinear, mayusculas, caja, cajaColor, cajaRadio, ancla);
        }

        public Estilo conFuente(int f) {
            return new Estilo(texto, f, tamano, ancho, maxLineas, color, contornoColor, contorno, sombra,
                    alinear, mayusculas, caja, cajaColor, cajaRadio, ancla);
        }

        public Estilo conColor(int c) {
            return new Estilo(texto, fuente, tamano, ancho, maxLineas, c, contornoColor, contorno, sombra,
                    alinear, mayusculas, caja, cajaColor, cajaRadio, ancla);
        }

        public Estilo conContorno(int c, float grosor) {
            return new Estilo(texto, fuente, tamano, ancho, maxLineas, color, c, grosor, sombra,
                    alinear, mayusculas, caja, cajaColor, cajaRadio, ancla);
        }

        public Estilo conSombra(boolean s) {
            return new Estilo(texto, fuente, tamano, ancho, maxLineas, color, contornoColor, contorno, s,
                    alinear, mayusculas, caja, cajaColor, cajaRadio, ancla);
        }

        public Estilo conAlinear(int a) {
            return new Estilo(texto, fuente, tamano, ancho, maxLineas, color, contornoColor, contorno, sombra,
                    a, mayusculas, caja, cajaColor, cajaRadio, ancla);
        }

        public Estilo conMayusculas(boolean m) {
            return new Estilo(texto, fuente, tamano, ancho, maxLineas, color, contornoColor, contorno, sombra,
                    alinear, m, caja, cajaColor, cajaRadio, ancla);
        }

        public Estilo conCaja(boolean si, int c, float radio) {
            return new Estilo(texto, fuente, tamano, ancho, maxLineas, color, contornoColor, contorno, sombra,
                    alinear, mayusculas, si, c, radio, ancla);
        }

        /** Texto tal y como se dibuja (con MAYÚSCULAS si toca). */
        public String visible() {
            String t = mayusculas ? texto.toUpperCase(new Locale("es")) : texto;
            return t.isEmpty() ? " " : t;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Estilo)) return false;
            Estilo e = (Estilo) o;
            return texto.equals(e.texto) && fuente == e.fuente && Float.compare(tamano, e.tamano) == 0
                    && Float.compare(ancho, e.ancho) == 0 && maxLineas == e.maxLineas && color == e.color
                    && contornoColor == e.contornoColor && Float.compare(contorno, e.contorno) == 0
                    && sombra == e.sombra && alinear == e.alinear && mayusculas == e.mayusculas
                    && caja == e.caja && cajaColor == e.cajaColor && Float.compare(cajaRadio, e.cajaRadio) == 0
                    && Float.compare(ancla, e.ancla) == 0;
        }

        @Override
        public int hashCode() {
            return Objects.hash(texto, fuente, tamano, ancho, maxLineas, color, contornoColor, contorno,
                    sombra, alinear, mayusculas, caja, cajaColor, cajaRadio);
        }
    }

    public static Typeface fuente(Context c, int f) {
        switch (f) {
            case ANTON:
                if (anton == null) anton = cargar(c, R.font.anton, Typeface.DEFAULT_BOLD);
                return anton;
            case LILITA:
                if (lilita == null) lilita = cargar(c, R.font.lilita_one, Typeface.DEFAULT_BOLD);
                return lilita;
            case SERIF:
                return Typeface.create(Typeface.SERIF, Typeface.BOLD);
            default:
                return Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD);
        }
    }

    private static Typeface cargar(Context c, int res, Typeface defecto) {
        try {
            Typeface t = c.getResources().getFont(res);
            return t != null ? t : defecto;
        } catch (Exception e) {
            return defecto;
        }
    }

    /** Medidas del texto en unidades de capa. */
    static final class Medida {
        float tamano;
        float anchoTexto;
        float pad;
        float ancho;
        float alto;
    }

    private static TextPaint pintura(Context c, Estilo e, float tamanoPx) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setTypeface(fuente(c, e.fuente));
        p.setTextSize(tamanoPx);
        return p;
    }

    private static Layout.Alignment alineacion(int a) {
        return a == IZQUIERDA ? Layout.Alignment.ALIGN_NORMAL
                : a == DERECHA ? Layout.Alignment.ALIGN_OPPOSITE : Layout.Alignment.ALIGN_CENTER;
    }

    private static StaticLayout layout(CharSequence t, TextPaint p, int ancho, int alinear) {
        return StaticLayout.Builder.obtain(t, 0, t.length(), p, Math.max(1, ancho))
                .setAlignment(alineacion(alinear))
                .setIncludePad(true)
                .setLineSpacing(0f, 1f)
                .build();
    }

    /** Ancho natural de la línea más larga. */
    private static float anchoNatural(String t, TextPaint p) {
        float max = 1f;
        for (String linea : t.split("\n", -1)) max = Math.max(max, p.measureText(linea));
        return max;
    }

    /** True si el texto cabe en el ancho con ese tamaño (sin partir palabras). */
    private static boolean cabe(Context c, Estilo e, String t, float tam) {
        TextPaint p = pintura(c, e, tam);
        for (String palabra : t.split("\\s+")) {
            if (p.measureText(palabra) > e.ancho) return false;
        }
        StaticLayout l = layout(t, p, Math.round(e.ancho), e.alinear);
        return e.maxLineas <= 0 || l.getLineCount() <= e.maxLineas;
    }

    static Medida medir(Context c, Estilo e) {
        Medida m = new Medida();
        String t = e.visible();
        float tam = e.tamano;
        if (e.ancho > 0) {
            // Búsqueda binaria del tamaño más grande que cabe.
            float lo = Math.max(4f, e.tamano * 0.06f);
            float hi = e.tamano;
            if (!cabe(c, e, t, hi)) {
                for (int i = 0; i < 14; i++) {
                    float mid = (lo + hi) / 2f;
                    if (cabe(c, e, t, mid)) lo = mid;
                    else hi = mid;
                }
                tam = lo;
            }
        }
        m.tamano = tam;
        TextPaint p = pintura(c, e, tam);
        m.anchoTexto = e.ancho > 0 ? e.ancho : anchoNatural(t, p);
        StaticLayout l = layout(t, p, (int) Math.ceil(m.anchoTexto), e.alinear);
        m.pad = tam * (e.contorno + 0.06f + (e.sombra ? 0.08f : 0f) + (e.caja ? 0.32f : 0f));
        m.ancho = m.anchoTexto + 2 * m.pad;
        m.alto = l.getHeight() + 2 * m.pad;
        return m;
    }

    /** Escala máxima (px por unidad) que respeta el lado máximo del bitmap. */
    public static float escalaMaxima(Context c, Estilo e) {
        Medida m = medir(c, e);
        return Math.max(0.05f, LADO_MAX / Math.max(m.ancho, m.alto));
    }

    /** Ancho y alto (en unidades) que ocupará el texto. */
    public static float[] tamano(Context c, Estilo e) {
        Medida m = medir(c, e);
        return new float[]{m.ancho, m.alto};
    }

    /** Dibuja el texto a {@code escala} px por unidad. */
    public static Bitmap dibujar(Context c, Estilo e, float escala) {
        Medida m = medir(c, e);
        float r = Math.min(escala, LADO_MAX / Math.max(m.ancho, m.alto));
        int w = Math.max(1, Math.round(m.ancho * r));
        int h = Math.max(1, Math.round(m.alto * r));
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        // Se dibuja en píxeles reales (s px por unidad) para que el contorno salga fino.
        cv.save();
        float s = w / m.ancho;
        float pad = m.pad * s;
        TextPaint p = pintura(c, e, m.tamano * s);
        String t = e.visible();
        int anchoLayout = (int) Math.ceil(m.anchoTexto * s * 1.01f);
        if (e.ancho <= 0) {
            // El ancho del texto no crece justo en proporción al tamaño (hinting,
            // kerning): se mide al tamaño real para que una línea nunca se parta
            // en un espacio y su resto quede fuera del dibujo. El margen lo absorbe.
            anchoLayout = Math.max(anchoLayout, (int) Math.ceil(anchoNatural(t, p)) + 2);
        }
        StaticLayout l = layout(t, p, anchoLayout, e.alinear);
        float tx = pad - (m.anchoTexto * s * 0.005f);

        if (e.caja) {
            float minL = Float.MAX_VALUE;
            float maxR = 0;
            for (int i = 0; i < l.getLineCount(); i++) {
                minL = Math.min(minL, l.getLineLeft(i));
                maxR = Math.max(maxR, l.getLineRight(i));
            }
            float bp = m.tamano * s * 0.22f;
            RectF caja = new RectF(tx + minL - bp, pad - bp * 0.6f, tx + maxR + bp, pad + l.getHeight() + bp * 0.6f);
            Paint cp = new Paint(Paint.ANTI_ALIAS_FLAG);
            cp.setColor(e.cajaColor);
            float rad = e.cajaRadio * Math.min(caja.height() / 2f, m.tamano * s * 0.6f);
            cv.drawRoundRect(caja, rad, rad, cp);
        }

        cv.translate(tx, pad);
        if (e.sombra) {
            TextPaint sp = new TextPaint(p);
            sp.setColor(0x66000000);
            if (e.contorno > 0) {
                sp.setStyle(Paint.Style.FILL_AND_STROKE);
                sp.setStrokeWidth(e.contorno * m.tamano * s * 2f);
                sp.setStrokeJoin(Paint.Join.ROUND);
            }
            sp.setMaskFilter(new android.graphics.BlurMaskFilter(Math.max(1f, m.tamano * s * 0.05f),
                    android.graphics.BlurMaskFilter.Blur.NORMAL));
            cv.save();
            cv.translate(m.tamano * s * 0.03f, m.tamano * s * 0.05f);
            layout(t, sp, l.getWidth(), e.alinear).draw(cv);
            cv.restore();
        }
        if (e.contorno > 0) {
            TextPaint sp = new TextPaint(p);
            sp.setStyle(Paint.Style.STROKE);
            sp.setStrokeWidth(e.contorno * m.tamano * s * 2f);
            sp.setStrokeJoin(Paint.Join.ROUND);
            sp.setStrokeMiter(2f);
            sp.setColor(e.contornoColor);
            layout(t, sp, l.getWidth(), e.alinear).draw(cv);
        }
        p.setColor(e.color);
        l.draw(cv);
        cv.restore();
        return out;
    }
}
