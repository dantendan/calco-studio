package io.github.dantendan.calco;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import io.github.dantendan.calco.Collage.Foto;
import io.github.dantendan.calco.Collage.Hueco;
import io.github.dantendan.calco.Collage.Plantilla;

/**
 * Modo automático: puntúa cada plantilla con tantos huecos como fotos y
 * propone las que menos imagen pierden al recortar.
 *
 * Para cada plantilla (y cada proporción de lienzo, si la plantilla no
 * impone una) se asigna cada foto a un hueco de forma óptima (programación
 * dinámica sobre subconjuntos, n ≤ 9) minimizando la pérdida: la fracción de
 * la foto que queda fuera al recortarla para cubrir el hueco, ponderada por el
 * área del hueco. Se ordena de menos a más pérdida (más un pequeño sesgo por
 * familia) y se eligen propuestas de familias distintas.
 */
public final class AutoCollage {

    private AutoCollage() {
    }

    /** Una propuesta ya montada con su puntuación. */
    public static final class Propuesta {
        /** Lo que se verá (con lo que el usuario ha tocado). */
        public final Collage collage;
        /** La plantilla con sus valores, para aplicarla sobre el collage del momento. */
        public final Collage base;
        public final float puntos;

        Propuesta(Collage c, float p) {
            this(c, c, p);
        }

        Propuesta(Collage c, Collage base, float p) {
            collage = c;
            this.base = base;
            puntos = p;
        }

        public String nombre() {
            return collage.plantilla.nombre;
        }
    }

    /**
     * Mejores propuestas para las fotos de {@code actual} (o {@code fotos} si
     * no hay collage). Si hay collage, cada propuesta conserva lo que el usuario
     * ha tocado. {@code textosLibres}: capas de texto que caben.
     */
    public static List<Propuesta> proponer(Foto[] fotos, Collage actual, int max, int textosLibres) {
        Foto[] fs = actual != null ? actual.fotos : fotos;
        int n = Math.max(1, Math.min(Collage.MAX_FOTOS, fs.length));
        List<Propuesta> todas = new ArrayList<>();
        for (Plantilla p : Plantillas.para(n)) {
            if (p.numTextos() > textosLibres) continue;
            Propuesta mejor = null;
            for (int prop : proporciones(p, actual)) {
                int[] asig = asignar(p, prop, fs);
                Collage c = Collage.crear(p, fs, asig, prop, p.id.hashCode());
                float puntos = perdida(c) + p.sesgo;
                if (mejor == null || puntos < mejor.puntos) mejor = new Propuesta(c, puntos);
            }
            if (mejor != null) todas.add(mejor);
        }
        Collections.sort(todas, (a, b) -> Float.compare(a.puntos, b.puntos));
        // Variedad: primero la mejor de cada familia, luego el resto por puntos.
        List<Propuesta> out = new ArrayList<>();
        Set<String> familias = new HashSet<>();
        for (Propuesta p : todas) {
            if (out.size() >= max) break;
            if (familias.add(p.collage.plantilla.familia)) out.add(p);
        }
        for (Propuesta p : todas) {
            if (out.size() >= max) break;
            if (!out.contains(p)) out.add(p);
        }
        Collections.sort(out, (a, b) -> Float.compare(a.puntos, b.puntos));
        if (actual != null) {
            List<Propuesta> conservadas = new ArrayList<>();
            for (Propuesta p : out) conservadas.add(new Propuesta(actual.conPlantilla(p.collage), p.collage, p.puntos));
            return conservadas;
        }
        return out;
    }

    /** Todas las plantillas (para el carrusel completo), ordenadas por pérdida. */
    public static List<Propuesta> todas(Collage actual, int textosLibres) {
        return proponer(null, actual, 99, textosLibres);
    }

    private static int[] proporciones(Plantilla p, Collage actual) {
        if (p.cosido != 0 || p.proporcion > 0) return new int[]{0};
        if (actual != null && (actual.tocado & Collage.TOCADO_PROPORCION) != 0) return new int[]{actual.proporcion};
        return new int[]{1, 2, 3, 4, 5};
    }

    /** Imagen perdida al recortar (0 = nada), ponderada por el área de cada hueco. */
    public static float perdida(Collage c) {
        Plantilla p = c.plantilla;
        Hueco[] hs = c.huecos();
        float total = 0;
        float area = 0;
        for (int i = 0; i < hs.length; i++) {
            float w = hs[i].r.width();
            float h = hs[i].r.height();
            float a = w * h;
            area += a;
            Foto f = c.fotoEn(i);
            if (f == null) {
                total += a;
                continue;
            }
            float perd = p.cosido != 0 || (p.ajustarAFoto && p.forma == Collage.RECT) ? 0f
                    : perdidaDe(f.aspecto(), w / Math.max(1f, h));
            // Huecos muy estrechos se ven mal aunque la foto encaje.
            float as = w / Math.max(1f, h);
            if (as > 3.2f || as < 1f / 3.2f) perd += 0.15f;
            total += a * perd;
        }
        float r = area <= 0 ? 1f : total / area;
        // Cosidos muy alargados son incómodos de compartir.
        float asp = (float) c.ancho / c.alto;
        float largo = Math.max(asp, 1f / asp);
        if (largo > 2.2f) r += 0.06f * (largo - 2.2f);
        if (largo > 3f) r += 0.1f;
        return r;
    }

    /** Fracción de la foto (proporción ap) que se recorta para cubrir un hueco de proporción as. */
    static float perdidaDe(float ap, float as) {
        return 1f - Math.min(ap / as, as / ap);
    }

    /**
     * Asigna fotos a huecos con la mínima pérdida total (óptimo exacto por
     * programación dinámica sobre subconjuntos; n ≤ 9 → 512 estados).
     */
    public static int[] asignar(Plantilla p, int proporcion, Foto[] fotos) {
        int n = p.n;
        int m = fotos == null ? 0 : Math.min(n, fotos.length);
        int[] ident = new int[n];
        for (int i = 0; i < n; i++) ident[i] = i < m ? i : -1;
        if (p.cosido != 0 || p.ajustarAFoto || m <= 1) return ident;
        // La programación dinámica es 2^m: nunca más de 9 fotos, y ninguna nula.
        if (m > Collage.MAX_FOTOS) return ident;
        for (int i = 0; i < m; i++) if (fotos[i] == null) return ident;
        Collage base = Collage.crear(p, fotos, ident, proporcion, 0);
        Hueco[] hs = base.huecos();
        float area = 0;
        for (Hueco h : hs) area += h.r.width() * h.r.height();
        float[][] coste = new float[n][m];
        for (int j = 0; j < n; j++) {
            float w = hs[j].r.width();
            float h = hs[j].r.height();
            float peso = w * h / Math.max(1f, area);
            for (int i = 0; i < m; i++) coste[j][i] = peso * perdidaDe(fotos[i].aspecto(), w / Math.max(1f, h));
        }
        // dp[mask]: coste mínimo asignando las fotos de mask a los primeros |mask| huecos.
        int full = 1 << m;
        float[] dp = new float[full];
        int[] elegido = new int[full];
        java.util.Arrays.fill(dp, Float.MAX_VALUE);
        dp[0] = 0;
        for (int mask = 0; mask < full; mask++) {
            if (dp[mask] == Float.MAX_VALUE) continue;
            int j = Integer.bitCount(mask);
            if (j >= n) continue;
            for (int i = 0; i < m; i++) {
                if ((mask & (1 << i)) != 0) continue;
                int nm = mask | (1 << i);
                float v = dp[mask] + coste[j][i];
                if (v < dp[nm]) {
                    dp[nm] = v;
                    elegido[nm] = i;
                }
            }
        }
        int[] asig = new int[n];
        java.util.Arrays.fill(asig, -1);
        int mask = full - 1;
        for (int j = m - 1; j >= 0; j--) {
            int i = elegido[mask];
            asig[j] = i;
            mask &= ~(1 << i);
        }
        return asig;
    }

    /**
     * Sorpréndeme: plantilla, proporción, color (de la paleta dominante),
     * borde y esquinas al azar con una semilla. Conserva fotos y encuadres.
     */
    public static Collage sorprender(Collage actual, long semilla, int textosLibres) {
        Random r = new Random(semilla);
        List<Plantilla> ps = new ArrayList<>();
        for (Plantilla p : Plantillas.para(actual.fotos.length)) {
            if (p.numTextos() > textosLibres || p.id.equals(actual.plantilla.id)) continue;
            // Con muchas fotos, una tira cosida sale demasiado alargada para ser una sorpresa agradable.
            if (p.cosido != 0 && actual.fotos.length > 4) continue;
            ps.add(p);
        }
        if (ps.isEmpty()) ps.add(actual.plantilla);
        Plantilla p = ps.get(r.nextInt(ps.size()));
        int prop = p.cosido != 0 || p.proporcion > 0 ? 0 : 1 + r.nextInt(Collage.PROPORCIONES.length - 1);
        int[] asig = asignar(p, prop, actual.fotos);
        Collage c = Collage.crear(p, actual.fotos, asig, prop, semilla);
        List<Integer> paleta = actual.paleta();
        paleta.add(0xFFFFFFFF);
        paleta.add(0xFF141A2E);
        paleta.add(Collage.CREMA);
        int color = paleta.get(r.nextInt(paleta.size()));
        if (p.color == Collage.TRANSPARENTE) color = Collage.TRANSPARENTE;
        float[] radios = {0f, 0.12f, 0.3f, 0.6f};
        float[] grosores = {0.006f, 0.014f, 0.024f, 0.036f};
        float g = p.cosido != 0 ? r.nextInt(3) * 0.008f : grosores[r.nextInt(grosores.length)];
        if (p.n == 1 && p.arbol != null && p.textos == Collage.TEXTOS_MEME) g = 0f;
        c = c.conEstilo(g, radios[r.nextInt(radios.length)], color, false, prop, 0);
        return c.conAjustes(actual.ajustes);
    }
}
