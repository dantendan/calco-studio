package io.github.dantendan.calco;

import java.util.ArrayList;
import java.util.List;

import io.github.dantendan.calco.Collage.Nodo;
import io.github.dantendan.calco.Collage.Plantilla;

/**
 * Catálogo de plantillas de collage, generadas por código (sin imágenes):
 * rejillas regulares y asimétricas, tira de película, cabina de fotos,
 * Polaroid, cinta adhesiva, viñetas de cómic, comparación, cosido, formas,
 * fotos sueltas y, con una sola foto, marcos.
 */
public final class Plantillas {

    private static final List<List<Plantilla>> cache = new ArrayList<>();

    private Plantillas() {
    }

    /** Plantillas con exactamente n huecos (1 a 9). */
    public static synchronized List<Plantilla> para(int n) {
        n = Math.max(1, Math.min(Collage.MAX_FOTOS, n));
        while (cache.size() <= n) cache.add(null);
        if (cache.get(n) == null) cache.set(n, crear(n));
        return cache.get(n);
    }

    public static Plantilla buscar(int n, String id) {
        for (Plantilla p : para(n)) if (p.id.equals(id)) return p;
        return null;
    }

    // ------------------------------------------------------------------

    /** Construye árboles numerando los huecos en orden. */
    private static final class B {
        int n;

        Nodo h() {
            return new Nodo(n++);
        }

        Nodo c(Nodo... k) {
            return new Nodo(true, unos(k.length), k);
        }

        Nodo f(Nodo... k) {
            return new Nodo(false, unos(k.length), k);
        }

        Nodo cp(float[] p, Nodo... k) {
            return new Nodo(true, p, k);
        }

        Nodo fp(float[] p, Nodo... k) {
            return new Nodo(false, p, k);
        }

        /** Rejilla por filas lo más pareja posible. */
        Nodo filas(int n) {
            int r = Math.max(1, Math.round((float) Math.sqrt(n)));
            Nodo[] fs = new Nodo[r];
            int base = n / r;
            int extra = n % r;
            for (int i = 0; i < r; i++) {
                int k = base + (i < extra ? 1 : 0);
                Nodo[] hs = new Nodo[k];
                for (int j = 0; j < k; j++) hs[j] = h();
                fs[i] = k == 1 ? hs[0] : c(hs);
            }
            return r == 1 ? fs[0] : f(fs);
        }

        /** Igual por columnas. */
        Nodo columnas(int n) {
            int r = Math.max(1, Math.round((float) Math.sqrt(n)));
            Nodo[] cs = new Nodo[r];
            int base = n / r;
            int extra = n % r;
            for (int i = 0; i < r; i++) {
                int k = base + (i < extra ? 1 : 0);
                Nodo[] hs = new Nodo[k];
                for (int j = 0; j < k; j++) hs[j] = h();
                cs[i] = k == 1 ? hs[0] : f(hs);
            }
            return r == 1 ? cs[0] : c(cs);
        }

        Nodo tira(int n, boolean columnas) {
            Nodo[] hs = new Nodo[n];
            for (int i = 0; i < n; i++) hs[i] = h();
            return n == 1 ? hs[0] : columnas ? c(hs) : f(hs);
        }
    }

    private static float[] unos(int n) {
        float[] p = new float[n];
        java.util.Arrays.fill(p, 1f);
        return p;
    }

    private static float[] p(float... v) {
        return v;
    }

    private static Plantilla rejilla(String id, String nombre, int n, Nodo arbol, float sesgo) {
        Plantilla p = new Plantilla(id, nombre, "Rejilla", n);
        p.arbol = arbol;
        p.sesgo = sesgo;
        return p;
    }

    /** Cajas para fotos sueltas: rejilla de celdas algo solapadas. */
    private static float[][] sueltas(int n, float tam, float angBase) {
        float[][] out = new float[n][];
        if (n == 1) {
            out[0] = new float[]{0.5f, 0.5f, tam, tam, angBase};
            return out;
        }
        int filas = Math.max(1, Math.round((float) Math.sqrt(n)));
        int base = n / filas;
        int extra = n % filas;
        int k = 0;
        for (int f = 0; f < filas; f++) {
            int cols = base + (f < extra ? 1 : 0);
            float ch = 1f / filas;
            float cw = 1f / cols;
            for (int c = 0; c < cols; c++) {
                float cx = (c + 0.5f) * cw;
                float cy = (f + 0.5f) * ch;
                float ang = (k % 2 == 0 ? -1 : 1) * angBase * (1 + (k % 3) * 0.3f);
                out[k++] = new float[]{cx, cy, cw * tam * 1.08f, ch * tam * 1.08f, ang};
            }
        }
        return out;
    }

    private static List<Plantilla> crear(int n) {
        List<Plantilla> l = new ArrayList<>();
        B b;
        if (n == 1) {
            Plantilla pol = new Plantilla("polaroid1", "Polaroid", "Polaroid", 1);
            pol.cajas = sueltas(1, 0.9f, -2f);
            pol.decor = Collage.DEC_POLAROID;
            pol.auto = true;
            pol.proporcion = 0.8f;
            pol.textos = Collage.TEXTOS_POLAROID;
            pol.sesgo = 0.02f;
            l.add(pol);

            Plantilla cinta = new Plantilla("cinta1", "Cinta", "Cinta", 1);
            cinta.cajas = sueltas(1, 0.84f, 2f);
            cinta.ajustarAFoto = true;
            cinta.decor = Collage.DEC_CINTA;
            cinta.color = Collage.CREMA;
            cinta.sesgo = 0.04f;
            l.add(cinta);

            b = new B();
            Plantilla marco = rejilla("marco", "Marco", 1, b.h(), 0f);
            marco.familia = "Marco";
            marco.grosor = 0.06f;
            marco.radio = 0.16f;
            marco.auto = true;
            l.add(marco);

            b = new B();
            Plantilla meme = rejilla("meme", "Meme", 1, b.h(), 0.03f);
            meme.familia = "Meme";
            meme.grosor = 0f;
            meme.color = 0xFF000000;
            meme.textos = Collage.TEXTOS_MEME;
            l.add(meme);

            Plantilla st = new Plantilla("sticker1", "Sticker", "Sticker", 1);
            st.cajas = sueltas(1, 0.9f, 0f);
            st.ajustarAFoto = true;
            st.radio = 0.3f;
            st.decor = Collage.DEC_STICKER;
            st.color = Collage.TRANSPARENTE;
            st.sesgo = 0.05f;
            l.add(st);

            Plantilla stc = new Plantilla("sticker_circulo", "Sticker redondo", "Sticker", 1);
            stc.cajas = sueltas(1, 0.9f, 0f);
            stc.forma = Collage.CIRCULO;
            stc.decor = Collage.DEC_STICKER;
            stc.color = Collage.TRANSPARENTE;
            stc.proporcion = 1f;
            stc.sesgo = 0.06f;
            l.add(stc);

            formas(l, 1);
            return l;
        }

        // --- Rejillas regulares y asimétricas ---
        switch (n) {
            case 2:
                b = new B();
                l.add(rejilla("r2c", "Díptico", 2, b.c(b.h(), b.h()), 0f));
                b = new B();
                l.add(rejilla("r2f", "Díptico vertical", 2, b.f(b.h(), b.h()), 0f));
                b = new B();
                l.add(rejilla("r2a", "Grande y pequeña", 2, b.cp(p(2, 1), b.h(), b.h()), 0.03f));
                break;
            case 3:
                b = new B();
                l.add(rejilla("r3c", "Tres columnas", 3, b.c(b.h(), b.h(), b.h()), 0f));
                b = new B();
                l.add(rejilla("r3f", "Tres filas", 3, b.f(b.h(), b.h(), b.h()), 0f));
                b = new B();
                l.add(rejilla("r3a", "Una grande a la izquierda", 3, b.cp(p(2, 1), b.h(), b.f(b.h(), b.h())), 0f));
                b = new B();
                l.add(rejilla("r3b", "Una grande arriba", 3, b.fp(p(2, 1), b.h(), b.c(b.h(), b.h())), 0f));
                break;
            case 4:
                b = new B();
                l.add(rejilla("r4", "Rejilla 2×2", 4, b.f(b.c(b.h(), b.h()), b.c(b.h(), b.h())), 0f));
                b = new B();
                l.add(rejilla("r4a", "Una grande y tres", 4, b.cp(p(2, 1), b.h(), b.f(b.h(), b.h(), b.h())), 0.01f));
                b = new B();
                l.add(rejilla("r4b", "Una arriba y tres", 4, b.fp(p(2, 1), b.h(), b.c(b.h(), b.h(), b.h())), 0.01f));
                b = new B();
                l.add(rejilla("r4c", "Cuatro columnas", 4, b.tira(4, true), 0.03f));
                break;
            case 5:
                b = new B();
                l.add(rejilla("r5", "Dos y tres", 5, b.f(b.c(b.h(), b.h()), b.c(b.h(), b.h(), b.h())), 0f));
                b = new B();
                l.add(rejilla("r5a", "Una grande y cuatro", 5,
                        b.cp(p(1.4f, 1), b.h(), b.f(b.c(b.h(), b.h()), b.c(b.h(), b.h()))), 0.01f));
                b = new B();
                l.add(rejilla("r5b", "Columnas dos y tres", 5, b.c(b.f(b.h(), b.h()), b.f(b.h(), b.h(), b.h())), 0f));
                break;
            case 6:
                b = new B();
                l.add(rejilla("r6", "Rejilla 3×2", 6, b.f(b.c(b.h(), b.h(), b.h()), b.c(b.h(), b.h(), b.h())), 0f));
                b = new B();
                l.add(rejilla("r6v", "Rejilla 2×3", 6, b.f(b.c(b.h(), b.h()), b.c(b.h(), b.h()), b.c(b.h(), b.h())), 0f));
                b = new B();
                l.add(rejilla("r6a", "Una grande y cinco", 6,
                        b.fp(p(2, 1), b.cp(p(2, 1), b.h(), b.f(b.h(), b.h())), b.c(b.h(), b.h(), b.h())), 0.01f));
                break;
            case 7:
                b = new B();
                l.add(rejilla("r7", "Tres, dos y dos", 7, b.filas(7), 0f));
                b = new B();
                l.add(rejilla("r7a", "Una grande y seis", 7,
                        b.fp(p(1.6f, 1, 1), b.cp(p(2, 1), b.h(), b.f(b.h(), b.h())), b.c(b.h(), b.h()), b.c(b.h(), b.h())), 0.01f));
                b = new B();
                l.add(rejilla("r7c", "En columnas", 7, b.columnas(7), 0f));
                break;
            case 8:
                b = new B();
                l.add(rejilla("r8", "Tres, tres y dos", 8, b.filas(8), 0f));
                b = new B();
                l.add(rejilla("r8b", "Rejilla 4×2", 8, b.f(b.tira(4, true), b.tira(4, true)), 0.01f));
                b = new B();
                l.add(rejilla("r8v", "Rejilla 2×4", 8, b.f(b.c(b.h(), b.h()), b.c(b.h(), b.h()), b.c(b.h(), b.h()), b.c(b.h(), b.h())), 0.01f));
                break;
            default:
                b = new B();
                l.add(rejilla("r9", "Rejilla 3×3", 9, b.filas(9), 0f));
                b = new B();
                l.add(rejilla("r9a", "Una grande y ocho", 9,
                        b.fp(p(2, 1, 1), b.cp(p(2, 1), b.h(), b.f(b.h(), b.h())), b.c(b.h(), b.h(), b.h()), b.c(b.h(), b.h(), b.h())), 0.01f));
                b = new B();
                l.add(rejilla("r9c", "Tres columnas desiguales", 9,
                        b.cp(p(1, 1.3f, 1), b.f(b.h(), b.h(), b.h()), b.f(b.h(), b.h(), b.h()), b.f(b.h(), b.h(), b.h())), 0.02f));
                break;
        }

        // --- Comparación (antes/después) ---
        if (n == 2) {
            b = new B();
            Plantilla cmp = rejilla("antes_despues", "Antes / después", 2, b.c(b.h(), b.h()), 0.015f);
            cmp.familia = "Comparación";
            cmp.grosor = 0.008f;
            cmp.textos = Collage.TEXTOS_COMPARACION;
            l.add(cmp);
            b = new B();
            Plantilla cmp2 = rejilla("arriba_abajo", "Arriba / abajo", 2, b.f(b.h(), b.h()), 0.015f);
            cmp2.familia = "Comparación";
            cmp2.grosor = 0.008f;
            cmp2.textos = Collage.TEXTOS_COMPARACION;
            l.add(cmp2);
        }

        // --- Tira de película ---
        if (n <= 6) {
            b = new B();
            Plantilla pel = new Plantilla("pelicula", "Tira de película", "Película", n);
            pel.arbol = b.tira(n, false);
            pel.fondo = Collage.FONDO_PELICULA;
            pel.color = 0xFF15151A;
            pel.grosor = 0.02f;
            pel.radio = 0.06f;
            pel.proporcion = n <= 2 ? 0.66f : n == 3 ? 0.5f : 0.42f;
            pel.sesgo = 0.06f;
            l.add(pel);
        }

        // --- Cabina de fotos ---
        if (n == 3 || n == 4) {
            b = new B();
            Plantilla cab = new Plantilla("cabina", "Cabina de fotos", "Cabina", n);
            cab.arbol = b.tira(n, false);
            cab.grosor = 0.07f;
            cab.extraAbajo = 0.06f;
            cab.proporcion = n == 3 ? 0.42f : 0.34f;
            cab.sesgo = 0.06f;
            l.add(cab);
        }

        // --- Polaroids, cinta y fotos sueltas ---
        if (n <= 6) {
            Plantilla pol = new Plantilla("polaroids", "Polaroids", "Polaroid", n);
            pol.cajas = sueltas(n, 0.96f, 3f);
            pol.decor = Collage.DEC_POLAROID;
            pol.auto = true;
            pol.sesgo = 0.1f;
            l.add(pol);

            Plantilla ci = new Plantilla("cinta", "Cinta adhesiva", "Cinta", n);
            ci.cajas = sueltas(n, 0.9f, 2.5f);
            ci.ajustarAFoto = true;
            ci.decor = Collage.DEC_CINTA;
            ci.color = Collage.CREMA;
            ci.sesgo = 0.1f;
            l.add(ci);
        }
        Plantilla lib = new Plantilla("libre", "Fotos sueltas", "Libre", n);
        lib.cajas = sueltas(n, 0.98f, 4f);
        lib.ajustarAFoto = true;
        lib.decor = Collage.DEC_FOTO;
        lib.auto = true;
        // Con muchas fotos sueltas se tapan unas a otras: mejor una rejilla.
        lib.sesgo = n <= 2 ? 0.12f : 0.06f + 0.035f * n;
        l.add(lib);

        // --- Cómic ---
        if (n <= 6) {
            b = new B();
            Plantilla com = new Plantilla("comic", "Viñetas de cómic", "Cómic", n);
            com.arbol = n == 3 ? b.fp(p(1, 1), b.h(), b.cp(p(1, 1.4f), b.h(), b.h())) : b.filas(n);
            com.decor = Collage.DEC_COMIC;
            com.grosor = 0.03f;
            com.textos = Collage.TEXTOS_COMIC;
            com.sesgo = 0.07f;
            l.add(com);
        }

        // --- Cosido ---
        Plantilla cv = new Plantilla("cosido_v", "Cosido vertical", "Cosido", n);
        cv.cosido = 1;
        cv.grosor = 0f;
        cv.sesgo = n <= 3 ? 0.06f : 0.14f;
        l.add(cv);
        Plantilla ch = new Plantilla("cosido_h", "Cosido horizontal", "Cosido", n);
        ch.cosido = 2;
        ch.grosor = 0f;
        ch.sesgo = n <= 3 ? 0.07f : 0.16f;
        l.add(ch);

        formas(l, n);
        return l;
    }

    private static void formas(List<Plantilla> l, int n) {
        String[] ids = {"corazon", "circulo", "estrella"};
        String[] nombres = {"Corazón", "Círculo", "Estrella"};
        int[] siluetas = {Collage.CORAZON, Collage.CIRCULO, Collage.ESTRELLA};
        for (int i = 0; i < 3; i++) {
            B b = new B();
            Plantilla f = new Plantilla(ids[i], nombres[i], "Forma", n);
            f.arbol = n == 1 ? b.h() : b.filas(n);
            f.silueta = siluetas[i];
            f.proporcion = 1f;
            f.grosor = n == 1 ? 0f : 0.008f;
            f.color = 0xFFFFFFFF;
            f.sesgo = 0.12f + i * 0.02f;
            l.add(f);
        }
    }
}
