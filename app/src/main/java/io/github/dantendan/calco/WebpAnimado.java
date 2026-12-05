package io.github.dantendan.calco;

import android.graphics.Bitmap;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * WebP animado a partir de fotogramas, sin bibliotecas: Android solo escribe
 * WebP estático, así que cada fotograma se comprime con Bitmap.compress y sus
 * trozos (ALPH + VP8, o VP8L) se meten en un contenedor animado
 * (VP8X + ANIM + un ANMF por fotograma), como describe la especificación de
 * WebP. Bucle infinito, fondo transparente y fotogramas completos sin mezcla.
 */
public final class WebpAnimado {

    private WebpAnimado() {
    }

    /**
     * Codifica los fotogramas (todos del mismo tamaño) con la duración de cada
     * uno en ms. Baja la calidad hasta que quepa en {@code maxBytes}; null si no cabe.
     */
    public static byte[] codificar(List<Bitmap> fotogramas, int[] duraciones, int maxBytes) {
        if (fotogramas.isEmpty()) return null;
        for (int calidad : new int[]{80, 70, 60, 50, 40, 30}) {
            byte[] b = codificarCon(fotogramas, duraciones, calidad);
            if (b != null && b.length <= maxBytes) return b;
        }
        return null;
    }

    private static byte[] codificarCon(List<Bitmap> fotogramas, int[] duraciones, int calidad) {
        return codificar(fotogramas.size(), fotogramas::get, false, duraciones, calidad);
    }

    /**
     * Codifica {@code n} fotogramas que se piden de uno en uno (y se reciclan
     * después si {@code reciclar}), a una calidad fija. Null si falla.
     */
    @SuppressWarnings("deprecation")
    public static byte[] codificar(int n, java.util.function.IntFunction<Bitmap> fuente, boolean reciclar,
                                   int[] duraciones, int calidad) {
        if (n < 1) return null;
        int w = -1;
        int h = -1;
        ByteArrayOutputStream cuerpo = new ByteArrayOutputStream();
        Bitmap.CompressFormat formato = Build.VERSION.SDK_INT >= 30
                ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.WEBP;
        for (int i = 0; i < n; i++) {
            Bitmap f = fuente.apply(i);
            if (f == null) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            boolean ok;
            try {
                if (w < 0) {
                    w = f.getWidth();
                    h = f.getHeight();
                    // VP8X: animación (0x02) y transparencia (0x10), lienzo w×h.
                    byte[] vp8x = new byte[10];
                    vp8x[0] = 0x12;
                    put24(vp8x, 4, w - 1);
                    put24(vp8x, 7, h - 1);
                    trozo(cuerpo, "VP8X", vp8x);
                    // ANIM: fondo transparente y bucle infinito (0).
                    trozo(cuerpo, "ANIM", new byte[6]);
                }
                ok = f.getWidth() == w && f.getHeight() == h && f.compress(formato, calidad, out);
            } finally {
                if (reciclar) f.recycle();
            }
            if (!ok) return null;
            List<byte[]> datos = trozosImagen(out.toByteArray());
            if (datos == null) return null;
            ByteArrayOutputStream anmf = new ByteArrayOutputStream();
            byte[] cab = new byte[16];
            // x = y = 0; ancho y alto − 1; duración; 0x02 = sin mezcla, sin borrar.
            put24(cab, 6, w - 1);
            put24(cab, 9, h - 1);
            put24(cab, 12, Math.max(10, Math.min(0xFFFFFF, duraciones[Math.min(i, duraciones.length - 1)])));
            cab[15] = 0x02;
            anmf.write(cab, 0, cab.length);
            for (byte[] d : datos) anmf.write(d, 0, d.length);
            trozo(cuerpo, "ANMF", anmf.toByteArray());
        }
        byte[] c = cuerpo.toByteArray();
        ByteArrayOutputStream riff = new ByteArrayOutputStream();
        riff.write('R');
        riff.write('I');
        riff.write('F');
        riff.write('F');
        byte[] tam = new byte[4];
        put32(tam, 0, 4 + c.length);
        riff.write(tam, 0, 4);
        riff.write('W');
        riff.write('E');
        riff.write('B');
        riff.write('P');
        riff.write(c, 0, c.length);
        return riff.toByteArray();
    }

    /** De un WebP estático, sus trozos de imagen ya enmarcados: [ALPH] + VP8, o VP8L. */
    private static List<byte[]> trozosImagen(byte[] webp) {
        if (webp.length < 20 || webp[0] != 'R' || webp[8] != 'W') return null;
        List<byte[]> out = new ArrayList<>();
        int p = 12;
        while (p + 8 <= webp.length) {
            String cc = new String(webp, p, 4, java.nio.charset.StandardCharsets.US_ASCII);
            int n = (webp[p + 4] & 0xFF) | (webp[p + 5] & 0xFF) << 8 | (webp[p + 6] & 0xFF) << 16
                    | (webp[p + 7] & 0xFF) << 24;
            if (n < 0 || n > webp.length - p - 8) return null;
            int total = 8 + n + (n & 1);
            if (cc.equals("ALPH") || cc.equals("VP8 ") || cc.equals("VP8L")) {
                byte[] t = new byte[Math.min(total, webp.length - p)];
                System.arraycopy(webp, p, t, 0, t.length);
                if (t.length < total) {
                    byte[] t2 = new byte[total];
                    System.arraycopy(t, 0, t2, 0, t.length);
                    t = t2;
                }
                out.add(t);
            }
            p += total;
        }
        return out.isEmpty() ? null : out;
    }

    private static void trozo(ByteArrayOutputStream out, String cc, byte[] datos) {
        byte[] cab = new byte[8];
        for (int i = 0; i < 4; i++) cab[i] = (byte) cc.charAt(i);
        put32(cab, 4, datos.length);
        out.write(cab, 0, 8);
        out.write(datos, 0, datos.length);
        if ((datos.length & 1) == 1) out.write(0);
    }

    private static void put24(byte[] b, int o, int v) {
        b[o] = (byte) v;
        b[o + 1] = (byte) (v >> 8);
        b[o + 2] = (byte) (v >> 16);
    }

    private static void put32(byte[] b, int o, int v) {
        put24(b, o, v);
        b[o + 3] = (byte) (v >> 24);
    }

    /** ¿Es un WebP animado? (VP8X con el bit de animación.) */
    public static boolean esAnimado(byte[] b) {
        return b != null && b.length > 20 && b[0] == 'R' && b[8] == 'W'
                && b[12] == 'V' && b[13] == 'P' && b[14] == '8' && b[15] == 'X' && (b[20] & 0x02) != 0;
    }
}
