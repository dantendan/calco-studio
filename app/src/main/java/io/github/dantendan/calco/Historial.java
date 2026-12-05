package io.github.dantendan.calco;

import android.graphics.Bitmap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * Deshacer y rehacer global con instantáneas del documento.
 *
 * Cada instantánea guarda el estado completo después de un paso: por capa la
 * matriz, la visibilidad, la opacidad y los ajustes, y por referencia la
 * imagen fuente, sus datos, la máscara de la varita y el resultado dibujado.
 * Como nada de eso se modifica en el sitio, compartir referencias es seguro y
 * cada paso solo cuesta la memoria de lo que cambió de verdad.
 *
 * Si la memoria total supera el presupuesto, primero se sueltan los resultados
 * dibujados de los pasos viejos (se recalculan al volver a ellos) y después se
 * descartan los pasos más antiguos.
 */
final class Historial {

    static final int MAX_PASOS = 30;

    /** Estado de una capa dentro de una instantánea. */
    static final class EstadoCapa {
        final Layer capa;
        final String nombre;
        // Fuente, datos y escala solo cambian al redibujar un texto más nítido.
        Bitmap source;
        ImageEngine.ImageData data;
        float escala;
        final Texto.Estilo texto;
        final Collage collage;
        final Clip clip;
        final int contorno;
        final int contornoColor;
        final int sombra;
        final int sombraDist;
        final byte[] manual;
        Bitmap display;
        ImageEngine.Clave displayKey;
        final float[] matriz = new float[9];
        final boolean visible;
        final int opacidad;
        final float tolerancia;
        final int suavizado;
        final boolean quitarFondo;
        final boolean lineas;
        final int umbral;
        final boolean plana;

        EstadoCapa(Layer l) {
            capa = l;
            nombre = l.name;
            source = l.source;
            data = l.data;
            manual = l.manual;
            display = l.display;
            displayKey = l.displayKey;
            l.matrix.getValues(matriz);
            visible = l.visible;
            opacidad = l.opacity;
            tolerancia = l.tolerance;
            suavizado = l.feather;
            quitarFondo = l.removeBg;
            lineas = l.lineArt;
            umbral = l.threshold;
            plana = l.flat;
            escala = l.escala;
            texto = l.texto;
            collage = l.collage;
            clip = l.clip;
            contorno = l.contorno;
            contornoColor = l.contornoColor;
            sombra = l.sombra;
            sombraDist = l.sombraDist;
        }

        void aplicar(Layer l) {
            l.name = nombre;
            l.source = source;
            l.data = data;
            l.manual = manual;
            l.escala = escala;
            l.texto = texto;
            l.collage = collage;
            l.clip = clip;
            l.contorno = contorno;
            l.contornoColor = contornoColor;
            l.sombra = sombra;
            l.sombraDist = sombraDist;
            if (display != null && !display.isRecycled()) {
                l.display = display;
                l.displayKey = displayKey;
            } else {
                // Se soltó para ahorrar memoria: se queda el dibujo anterior hasta
                // recalcularlo, salvo que ya se haya liberado o tenga otro margen
                // de contorno (entonces, la fuente).
                if (l.display == null || l.display.isRecycled() || l.margen() != 0) l.display = source;
                l.displayKey = null;
            }
            l.matrix.setValues(matriz);
            l.visible = visible;
            l.opacity = opacidad;
            l.tolerance = tolerancia;
            l.feather = suavizado;
            l.removeBg = quitarFondo;
            l.lineArt = lineas;
            l.threshold = umbral;
            l.flat = plana;
        }

        ImageEngine.Clave clave() {
            return new ImageEngine.Clave(data, manual, quitarFondo, lineas, tolerancia, suavizado, umbral,
                    contorno, contornoColor, sombra, sombraDist, escala);
        }

        boolean igual(EstadoCapa o) {
            return capa == o.capa && source == o.source && data == o.data && manual == o.manual
                    && visible == o.visible && opacidad == o.opacidad
                    && Float.compare(tolerancia, o.tolerancia) == 0 && suavizado == o.suavizado
                    && quitarFondo == o.quitarFondo && lineas == o.lineas && umbral == o.umbral
                    && plana == o.plana && Arrays.equals(matriz, o.matriz)
                    && Float.compare(escala, o.escala) == 0
                    && (texto == null ? o.texto == null : texto.equals(o.texto))
                    && collage == o.collage && clip == o.clip
                    && contorno == o.contorno && contornoColor == o.contornoColor
                    && sombra == o.sombra && sombraDist == o.sombraDist
                    && (nombre == null ? o.nombre == null : nombre.equals(o.nombre));
        }
    }

    /** Estado completo del documento después de un paso. */
    static final class Instantanea {
        final String etiqueta;
        final EstadoCapa[] capas;
        final int activa;
        final int ancho;
        final int alto;
        final int fondo;
        final int saturacion;
        final int contraste;
        final int brillo;
        final boolean invertir;
        final int baseAncho;
        final int baseAlto;
        final int proporcion;
        final int margenSup;
        final int margenInf;

        Instantanea(Document d, String etiqueta) {
            this.etiqueta = etiqueta;
            capas = new EstadoCapa[d.layers.size()];
            for (int i = 0; i < capas.length; i++) capas[i] = new EstadoCapa(d.layers.get(i));
            activa = d.active;
            ancho = d.width;
            alto = d.height;
            fondo = d.bgColor;
            saturacion = d.saturation;
            contraste = d.contrast;
            brillo = d.brightness;
            invertir = d.invert;
            baseAncho = d.baseW;
            baseAlto = d.baseH;
            proporcion = d.proporcion;
            margenSup = d.margenSup;
            margenInf = d.margenInf;
        }

        /** Igual a efectos de deshacer (la selección sola no cuenta como paso). */
        boolean igual(Instantanea o) {
            if (o == null || capas.length != o.capas.length) return false;
            if (ancho != o.ancho || alto != o.alto || fondo != o.fondo || saturacion != o.saturacion
                    || contraste != o.contraste || brillo != o.brillo || invertir != o.invertir
                    || baseAncho != o.baseAncho || baseAlto != o.baseAlto || proporcion != o.proporcion
                    || margenSup != o.margenSup || margenInf != o.margenInf) {
                return false;
            }
            for (int i = 0; i < capas.length; i++) {
                if (!capas[i].igual(o.capas[i])) return false;
            }
            return true;
        }
    }

    private final ArrayList<Instantanea> pila = new ArrayList<>();
    private int pos = -1;
    private final long presupuesto;

    Historial(long presupuestoBytes) {
        presupuesto = presupuestoBytes;
    }

    void reiniciar(Instantanea inicial, List<Bitmap> candidatos) {
        for (Instantanea s : pila) recoger(s, candidatos);
        pila.clear();
        pila.add(inicial);
        pos = 0;
    }

    /**
     * Añade el estado actual como paso nuevo (si cambió algo). Lo que se
     * descarta (rehacer pendiente o pasos viejos) deja sus bitmaps en
     * {@code candidatos} para liberarlos si ya nadie los usa.
     */
    boolean confirmar(Instantanea s, List<Bitmap> candidatos) {
        if (pos >= 0 && s.igual(pila.get(pos))) return false;
        while (pila.size() > pos + 1) recoger(pila.remove(pila.size() - 1), candidatos);
        pila.add(s);
        pos = pila.size() - 1;
        recortar(candidatos);
        return true;
    }

    private static void recoger(Instantanea s, List<Bitmap> out) {
        for (EstadoCapa e : s.capas) {
            if (e.display != null) out.add(e.display);
            if (e.source != null) out.add(e.source);
        }
    }

    boolean puedeDeshacer() {
        return pos > 0;
    }

    boolean puedeRehacer() {
        return pos >= 0 && pos < pila.size() - 1;
    }

    /** Etiqueta del paso que se desharía. */
    String etiquetaDeshacer() {
        return puedeDeshacer() ? pila.get(pos).etiqueta : null;
    }

    String etiquetaRehacer() {
        return puedeRehacer() ? pila.get(pos + 1).etiqueta : null;
    }

    Instantanea deshacer() {
        if (!puedeDeshacer()) return null;
        pos--;
        return pila.get(pos);
    }

    Instantanea rehacer() {
        if (!puedeRehacer()) return null;
        pos++;
        return pila.get(pos);
    }

    int pasos() {
        return pos;
    }

    /**
     * Un resultado nuevo de ImageEngine: lo apunta en los estados que tenían
     * esos mismos ajustes pero un dibujo viejo o pendiente. Devuelve los
     * bitmaps sustituidos (pueden haber quedado huérfanos).
     */
    List<Bitmap> parchear(ImageEngine.Clave clave, Bitmap bmp) {
        List<Bitmap> fuera = new ArrayList<>();
        for (Instantanea s : pila) {
            for (EstadoCapa e : s.capas) {
                if (clave.equals(e.displayKey) || !clave.equals(e.clave())) continue;
                if (e.display != null && e.display != bmp) fuera.add(e.display);
                e.display = bmp;
                e.displayKey = clave;
            }
        }
        return fuera;
    }

    /**
     * Un texto se ha vuelto a dibujar a otra escala (mismo aspecto, más o menos
     * nítido): se cambia en todos los pasos que tenían el dibujo viejo para que
     * no cuente como paso nuevo. Devuelve los bitmaps sustituidos.
     */
    List<Bitmap> parchearFuente(Layer l, Bitmap vieja, Bitmap nueva, float escala) {
        List<Bitmap> fuera = new ArrayList<>();
        for (Instantanea s : pila) {
            for (EstadoCapa e : s.capas) {
                if (e.capa != l || e.source != vieja) continue;
                if (e.display != null && e.display != nueva) fuera.add(e.display);
                fuera.add(e.source);
                e.source = nueva;
                e.data = null;
                e.escala = escala;
                e.display = nueva;
                e.displayKey = null;
            }
        }
        return fuera;
    }

    /** True si algún paso guarda esta capa. */
    boolean contieneCapa(Layer l) {
        for (Instantanea s : pila) {
            for (EstadoCapa e : s.capas) {
                if (e.capa == l) return true;
            }
        }
        return false;
    }

    boolean referencia(Bitmap b) {
        for (Instantanea s : pila) {
            for (EstadoCapa e : s.capas) {
                if (e.display == b || e.source == b || (e.data != null && e.data.source == b)) return true;
            }
        }
        return false;
    }

    /** Memoria aproximada de todo lo que retiene el historial (cada objeto una vez). */
    long bytes() {
        IdentityHashMap<Object, Boolean> vistos = new IdentityHashMap<>();
        long total = 0;
        for (Instantanea s : pila) {
            for (EstadoCapa e : s.capas) {
                total += bytesBitmap(e.source, vistos);
                total += bytesBitmap(e.display, vistos);
                if (e.data != null && vistos.put(e.data, Boolean.TRUE) == null) total += e.data.bytes();
                if (e.manual != null && vistos.put(e.manual, Boolean.TRUE) == null) total += e.manual.length;
                if (e.collage != null) {
                    long[] t = {0};
                    e.collage.fotosEn(vistos, t);
                    total += t[0];
                }
            }
        }
        return total;
    }

    private static long bytesBitmap(Bitmap b, IdentityHashMap<Object, Boolean> vistos) {
        if (b == null || b.isRecycled() || vistos.put(b, Boolean.TRUE) != null) return 0;
        return b.getAllocationByteCount();
    }

    private void recortar(List<Bitmap> candidatos) {
        while (pila.size() - 1 > MAX_PASOS && pos > 0) {
            recoger(pila.remove(0), candidatos);
            pos--;
        }
        if (bytes() <= presupuesto) return;

        // 1) Soltar los dibujos de los pasos viejos (se recalculan si se vuelve a ellos).
        for (int i = 0; i < pos - 1; i++) {
            Instantanea s = pila.get(i);
            boolean solto = false;
            for (EstadoCapa e : s.capas) {
                if (e.display != null && e.display != e.source) {
                    candidatos.add(e.display);
                    e.display = null;
                    e.displayKey = null;
                    solto = true;
                }
            }
            if (solto && bytes() <= presupuesto) return;
        }
        // 2) Descartar los pasos más antiguos (siempre queda al menos uno que deshacer).
        while (pos > 1 && bytes() > presupuesto) {
            recoger(pila.remove(0), candidatos);
            pos--;
        }
    }
}
