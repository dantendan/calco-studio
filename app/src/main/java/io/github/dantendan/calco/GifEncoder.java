package io.github.dantendan.calco;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * GIF animado sin bibliotecas (escrito para Calco Studio): una paleta global de
 * 256 colores por corte de la mediana sobre unos fotogramas de muestra,
 * tramado ordenado (Bayer 4×4, estable entre fotogramas) y compresión LZW.
 * Bucle infinito (NETSCAPE2.0). Trabaja con píxeles ARGB opacos en int[].
 */
public final class GifEncoder {

    private final OutputStream out;
    private final int ancho;
    private final int alto;
    private final int[] paleta;
    /** Color de 15 bits → índice de la paleta (−1 = aún no calculado). */
    private final int[] lut = new int[1 << 15];
    private final byte[] indices;
    /** Índice que se ve ahora en cada píxel (para no repetir lo que no cambia). */
    private final byte[] mostrado;
    private boolean primero = true;
    /** Índice transparente: «deja el píxel como estaba». */
    private static final int TRANSPARENTE = 255;
    /** Diferencia de color por debajo de la cual un píxel se da por igual (menos peso, sin cambio visible). */
    private static final int UMBRAL = 9 * 64;
    private final int[] dic = new int[1 << 20];

    private static final int[] BAYER = {0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5};

    /** Escribe la cabecera; después, un {@link #fotograma} por fotograma y {@link #terminar}. */
    public GifEncoder(OutputStream out, int ancho, int alto, int[] paleta) throws IOException {
        if (ancho < 1 || alto < 1 || ancho > 65535 || alto > 65535) throw new IllegalArgumentException("tamaño");
        this.out = out;
        this.ancho = ancho;
        this.alto = alto;
        this.paleta = Arrays.copyOf(paleta, 256);
        this.paleta[TRANSPARENTE] = 0xFF000000; // reservado
        indices = new byte[ancho * alto];
        mostrado = new byte[ancho * alto];
        Arrays.fill(lut, -1);
        out.write(new byte[]{'G', 'I', 'F', '8', '9', 'a'});
        corto(ancho);
        corto(alto);
        out.write(0xF7); // paleta global de 256 colores, 8 bits por canal
        out.write(0);
        out.write(0);
        for (int i = 0; i < 256; i++) {
            int c = this.paleta[i];
            out.write((c >> 16) & 0xFF);
            out.write((c >> 8) & 0xFF);
            out.write(c & 0xFF);
        }
        // NETSCAPE2.0: repetir siempre.
        out.write(new byte[]{0x21, (byte) 0xFF, 0x0B, 'N', 'E', 'T', 'S', 'C', 'A', 'P', 'E', '2', '.', '0',
                0x03, 0x01, 0x00, 0x00, 0x00});
    }

    /** Añade un fotograma (ARGB, ancho×alto) que dura {@code centesimas} de segundo. */
    public void fotograma(int[] argb, int centesimas) throws IOException {
        if (argb.length < ancho * alto) throw new IllegalArgumentException("fotograma");
        for (int y = 0, p = 0; y < alto; y++) {
            int fila = (y & 3) << 2;
            for (int x = 0; x < ancho; x++, p++) {
                int c = argb[p];
                int d = (BAYER[fila | (x & 3)] - 8) * 3 / 2; // −12…+10
                int r = lim(((c >> 16) & 0xFF) + d);
                int g = lim(((c >> 8) & 0xFF) + d);
                int b = lim((c & 0xFF) + d);
                int k = (r >> 3) << 10 | (g >> 3) << 5 | (b >> 3);
                int i = lut[k];
                if (i < 0) i = lut[k] = cercano(k);
                if (!primero) {
                    int j = mostrado[p] & 0xFF;
                    if (j == i || distancia(paleta[i], paleta[j]) < UMBRAL) {
                        indices[p] = (byte) TRANSPARENTE;
                        continue;
                    }
                }
                mostrado[p] = (byte) i;
                indices[p] = (byte) i;
            }
        }
        // Control gráfico: duración, sin transparencia, el siguiente fotograma lo tapa todo.
        out.write(new byte[]{0x21, (byte) 0xF9, 0x04, 0x05});
        corto(Math.max(2, Math.min(65535, centesimas)));
        out.write(TRANSPARENTE);
        out.write(0);
        primero = false;
        out.write(0x2C);
        corto(0);
        corto(0);
        corto(ancho);
        corto(alto);
        out.write(0);
        lzw();
    }

    public void terminar() throws IOException {
        out.write(0x3B);
        out.flush();
    }

    private static int lim(int v) {
        return v < 0 ? 0 : v > 255 ? 255 : v;
    }

    private int cercano(int k) {
        int r = ((k >> 10) & 31) << 3 | 4;
        int g = ((k >> 5) & 31) << 3 | 4;
        int b = (k & 31) << 3 | 4;
        int mejor = 0;
        int dist = Integer.MAX_VALUE;
        for (int i = 0; i < 255; i++) {
            int c = paleta[i];
            int dr = ((c >> 16) & 0xFF) - r;
            int dg = ((c >> 8) & 0xFF) - g;
            int db = (c & 0xFF) - b;
            int d = 3 * dr * dr + 4 * dg * dg + 2 * db * db;
            if (d < dist) {
                dist = d;
                mejor = i;
            }
        }
        return mejor;
    }

    private static int distancia(int a, int b) {
        int dr = ((a >> 16) & 0xFF) - ((b >> 16) & 0xFF);
        int dg = ((a >> 8) & 0xFF) - ((b >> 8) & 0xFF);
        int db = (a & 0xFF) - (b & 0xFF);
        return 3 * dr * dr + 4 * dg * dg + 2 * db * db;
    }

    private void corto(int v) throws IOException {
        out.write(v & 0xFF);
        out.write((v >> 8) & 0xFF);
    }

    // ------------------------------------------------------------------
    // LZW (código mínimo de 8 bits, hasta 12)
    // ------------------------------------------------------------------

    private final byte[] bloque = new byte[256];
    private int enBloque;
    private int acumulado;
    private int bitsAcumulados;

    private void lzw() throws IOException {
        final int limpiar = 256;
        final int fin = 257;
        out.write(8);
        enBloque = 0;
        acumulado = 0;
        bitsAcumulados = 0;
        Arrays.fill(dic, -1);
        int bits = 9;
        int siguiente = 258;
        emitir(limpiar, bits);
        int n = ancho * alto;
        int prefijo = indices[0] & 0xFF;
        for (int i = 1; i < n; i++) {
            int k = indices[i] & 0xFF;
            int clave = prefijo << 8 | k;
            int c = dic[clave];
            if (c >= 0) {
                prefijo = c;
                continue;
            }
            emitir(prefijo, bits);
            if (siguiente < 4096) {
                dic[clave] = siguiente++;
                if (siguiente > (1 << bits) && bits < 12) bits++;
            } else {
                emitir(limpiar, bits);
                Arrays.fill(dic, -1);
                bits = 9;
                siguiente = 258;
            }
            prefijo = k;
        }
        emitir(prefijo, bits);
        emitir(fin, bits);
        if (bitsAcumulados > 0) byteBloque(acumulado & 0xFF);
        if (enBloque > 0) volcar();
        out.write(0);
    }

    private void emitir(int codigo, int bits) throws IOException {
        acumulado |= codigo << bitsAcumulados;
        bitsAcumulados += bits;
        while (bitsAcumulados >= 8) {
            byteBloque(acumulado & 0xFF);
            acumulado >>>= 8;
            bitsAcumulados -= 8;
        }
    }

    private void byteBloque(int b) throws IOException {
        bloque[enBloque++] = (byte) b;
        if (enBloque == 255) volcar();
    }

    private void volcar() throws IOException {
        out.write(enBloque);
        out.write(bloque, 0, enBloque);
        enBloque = 0;
    }

    // ------------------------------------------------------------------
    // Paleta por corte de la mediana
    // ------------------------------------------------------------------

    /** Paleta de hasta 256 colores (RGB) para los fotogramas de muestra (ARGB opacos). */
    public static int[] paleta(List<int[]> muestras) {
        int[] hist = new int[1 << 15];
        for (int[] f : muestras) {
            for (int c : f) hist[((c >> 19) & 31) << 10 | ((c >> 11) & 31) << 5 | ((c >> 3) & 31)]++;
        }
        List<int[]> cajas = new ArrayList<>(); // {r0,r1,g0,g1,b0,b1} en 5 bits, inclusivos, y su recuento
        cajas.add(ajustar(hist, new int[]{0, 31, 0, 31, 0, 31}));
        while (cajas.size() < 255) {
            // Parte la caja con más píxeles × volumen que aún se pueda partir.
            int mejor = -1;
            long peso = 0;
            for (int i = 0; i < cajas.size(); i++) {
                int[] c = cajas.get(i);
                if (c == null) continue;
                long lado = Math.max(c[1] - c[0], Math.max(c[3] - c[2], c[5] - c[4]));
                if (lado == 0) continue;
                long p = (long) c[6] * (lado + 1);
                if (p > peso) {
                    peso = p;
                    mejor = i;
                }
            }
            if (mejor < 0) break;
            int[] c = cajas.get(mejor);
            int eje = (c[1] - c[0] >= c[3] - c[2] && c[1] - c[0] >= c[5] - c[4]) ? 0
                    : (c[3] - c[2] >= c[5] - c[4]) ? 1 : 2;
            long total = c[6];
            long suma = 0;
            int corte = c[eje * 2];
            for (int v = c[eje * 2]; v < c[eje * 2 + 1]; v++) {
                int[] capa = c.clone();
                capa[eje * 2] = v;
                capa[eje * 2 + 1] = v;
                suma += contar(hist, capa);
                corte = v;
                if (suma * 2 >= total) break;
            }
            int[] a = c.clone();
            int[] b = c.clone();
            a[eje * 2 + 1] = corte;
            b[eje * 2] = corte + 1;
            cajas.set(mejor, ajustar(hist, a));
            cajas.add(ajustar(hist, b));
        }
        int[] pal = new int[256];
        int n = 0;
        for (int[] c : cajas) {
            if (c == null || n >= 255) continue;
            long r = 0, g = 0, b = 0, t = 0;
            for (int x = c[0]; x <= c[1]; x++)
                for (int y = c[2]; y <= c[3]; y++)
                    for (int z = c[4]; z <= c[5]; z++) {
                        int h = hist[x << 10 | y << 5 | z];
                        if (h == 0) continue;
                        r += (long) h * (x << 3 | 4);
                        g += (long) h * (y << 3 | 4);
                        b += (long) h * (z << 3 | 4);
                        t += h;
                    }
            if (t == 0) continue;
            pal[n++] = 0xFF000000 | (int) (r / t) << 16 | (int) (g / t) << 8 | (int) (b / t);
        }
        if (n == 0) pal[n++] = 0xFF000000;
        for (int i = n; i < 255; i++) pal[i] = pal[0];
        return pal;
    }

    private static long contar(int[] hist, int[] c) {
        long t = 0;
        for (int x = c[0]; x <= c[1]; x++)
            for (int y = c[2]; y <= c[3]; y++)
                for (int z = c[4]; z <= c[5]; z++) t += hist[x << 10 | y << 5 | z];
        return t;
    }

    /** Encoge la caja a los colores que de verdad aparecen (null si está vacía). */
    private static int[] ajustar(int[] hist, int[] c) {
        int r0 = 32, r1 = -1, g0 = 32, g1 = -1, b0 = 32, b1 = -1;
        int total = 0;
        for (int x = c[0]; x <= c[1]; x++)
            for (int y = c[2]; y <= c[3]; y++)
                for (int z = c[4]; z <= c[5]; z++) {
                    int h = hist[x << 10 | y << 5 | z];
                    if (h == 0) continue;
                    total += h;
                    r0 = Math.min(r0, x);
                    r1 = Math.max(r1, x);
                    g0 = Math.min(g0, y);
                    g1 = Math.max(g1, y);
                    b0 = Math.min(b0, z);
                    b1 = Math.max(b1, z);
                }
        return r1 < 0 ? null : new int[]{r0, r1, g0, g1, b0, b1, total};
    }
}
