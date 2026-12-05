package io.github.dantendan.calco;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;

import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Lectura de vídeo sin bibliotecas: datos con MediaMetadataRetriever y
 * fotogramas con MediaCodec en orden (mucho más rápido que pedirlos uno a uno),
 * convertidos de YUV a RGB y reducidos al tamaño pedido.
 */
public final class Video {

    private Video() {
    }

    public static final class Info {
        public long duracionMs;
        /** Tamaño tal como se ve (ya girado). */
        public int ancho;
        public int alto;
        public int rotacion;
    }

    /** Recibe cada fotograma (el receptor se queda el bitmap); devuelve false para parar. */
    public interface Receptor {
        boolean recibir(Bitmap fotograma, long ms);
    }

    public static Info info(Context c, Uri uri) throws IOException {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(c, uri);
            Info i = new Info();
            i.duracionMs = num(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            int w = (int) num(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            int h = (int) num(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            i.rotacion = (int) num(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
            boolean girado = i.rotacion == 90 || i.rotacion == 270;
            i.ancho = girado ? h : w;
            i.alto = girado ? w : h;
            if (i.duracionMs <= 0 || i.ancho <= 0 || i.alto <= 0) throw new IOException("no es un vídeo");
            return i;
        } catch (RuntimeException e) {
            throw new IOException("no se pudo leer el vídeo", e);
        } finally {
            try {
                r.release();
            } catch (Exception ignored) {
            }
        }
    }

    private static long num(String s) {
        try {
            return s == null ? 0 : Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Un fotograma suelto (la portada), con el lado mayor como mucho {@code maxLado}. */
    public static Bitmap fotograma(Context c, Uri uri, long ms, int maxLado) throws IOException {
        final Bitmap[] out = new Bitmap[1];
        extraer(c, uri, ms, ms + 1, 1000f, maxLado, (b, t) -> {
            out[0] = b;
            return false;
        });
        if (out[0] == null) throw new IOException("no se pudo leer el fotograma");
        return out[0];
    }

    /**
     * Decodifica de {@code desdeMs} a {@code hastaMs} y entrega un fotograma cada
     * 1000/fps ms (el más cercano), con el lado mayor como mucho {@code maxLado}.
     */
    public static void extraer(Context c, Uri uri, long desdeMs, long hastaMs, float fps, int maxLado,
                               Receptor receptor) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec dec = null;
        try {
            ex.setDataSource(c, uri, null);
            int pista = -1;
            MediaFormat formato = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) {
                    pista = i;
                    formato = f;
                    break;
                }
            }
            if (pista < 0) throw new IOException("el archivo no tiene vídeo");
            ex.selectTrack(pista);
            int rotacion = formato.containsKey("rotation-degrees") ? formato.getInteger("rotation-degrees") : -1;
            if (rotacion < 0) rotacion = info(c, uri).rotacion;
            dec = MediaCodec.createDecoderByType(formato.getString(MediaFormat.KEY_MIME));
            formato.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
            dec.configure(formato, null, null, 0);
            dec.start();
            long desdeUs = Math.max(0, desdeMs) * 1000L;
            long hastaUs = Math.max(desdeUs + 1, hastaMs * 1000L);
            long pasoUs = (long) (1_000_000L / Math.max(0.1f, fps));
            ex.seekTo(desdeUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            long objetivo = desdeUs;
            boolean finEntrada = false;
            int vacias = 0;
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            while (true) {
                if (!finEntrada) {
                    int in = dec.dequeueInputBuffer(10_000);
                    if (in >= 0) {
                        ByteBuffer buf = dec.getInputBuffer(in);
                        int n = buf == null ? -1 : ex.readSampleData(buf, 0);
                        long t = ex.getSampleTime();
                        if (n < 0 || t > hastaUs + pasoUs) {
                            dec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            finEntrada = true;
                        } else {
                            dec.queueInputBuffer(in, 0, n, t, 0);
                            ex.advance();
                        }
                    }
                }
                int o = dec.dequeueOutputBuffer(bi, 10_000);
                if (o < 0) {
                    // Sin salida: si ya no entra nada y el códec no responde, se acaba.
                    if (finEntrada && ++vacias > 300) break;
                    continue;
                }
                vacias = 0;
                boolean fin = (bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                long pts = bi.presentationTimeUs;
                boolean seguir = true;
                if (bi.size > 0 && objetivo < hastaUs && pts + pasoUs / 2 >= objetivo) {
                    Bitmap b = null;
                    try (Image img = dec.getOutputImage(o)) {
                        if (img != null) b = convertir(img, rotacion, maxLado);
                    }
                    if (b != null) {
                        seguir = receptor.recibir(b, objetivo / 1000L);
                        // Si el vídeo tiene menos fotogramas que los pedidos, se saltan los huecos.
                        while (objetivo <= pts + pasoUs / 2) objetivo += pasoUs;
                    }
                }
                dec.releaseOutputBuffer(o, false);
                if (fin || !seguir || objetivo >= hastaUs) break;
            }
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw new IOException("no se pudo decodificar el vídeo", e);
        } finally {
            if (dec != null) {
                try {
                    dec.stop();
                } catch (Exception ignored) {
                }
                dec.release();
            }
            ex.release();
        }
    }

    /** YUV 4:2:0 flexible → ARGB reducido (muestreo por vecino) y girado. */
    private static Bitmap convertir(Image img, int rotacion, int maxLado) {
        Rect r = img.getCropRect();
        int cw = r.width();
        int ch = r.height();
        boolean girado = rotacion == 90 || rotacion == 270;
        int vistoW = girado ? ch : cw;
        int vistoH = girado ? cw : ch;
        float k = Math.min(1f, maxLado / (float) Math.max(vistoW, vistoH));
        int ow = Math.max(1, Math.round(cw * k));
        int oh = Math.max(1, Math.round(ch * k));
        Image.Plane[] p = img.getPlanes();
        ByteBuffer y = p[0].getBuffer();
        ByteBuffer u = p[1].getBuffer();
        ByteBuffer v = p[2].getBuffer();
        int ys = p[0].getRowStride();
        int yp = p[0].getPixelStride();
        int us = p[1].getRowStride();
        int up = p[1].getPixelStride();
        int vs = p[2].getRowStride();
        int vp = p[2].getPixelStride();
        int[] px = new int[ow * oh];
        for (int j = 0; j < oh; j++) {
            int sy = r.top + Math.min(ch - 1, (int) ((j + 0.5f) * ch / oh));
            int cy = sy >> 1;
            for (int i = 0; i < ow; i++) {
                int sx = r.left + Math.min(cw - 1, (int) ((i + 0.5f) * cw / ow));
                int cx = sx >> 1;
                int yy = (y.get(sy * ys + sx * yp) & 0xFF) - 16;
                int uu = (u.get(cy * us + cx * up) & 0xFF) - 128;
                int vv = (v.get(cy * vs + cx * vp) & 0xFF) - 128;
                int c = 1192 * Math.max(0, yy);
                int rr = (c + 1634 * vv) >> 10;
                int gg = (c - 833 * vv - 400 * uu) >> 10;
                int bb = (c + 2066 * uu) >> 10;
                px[j * ow + i] = 0xFF000000 | lim(rr) << 16 | lim(gg) << 8 | lim(bb);
            }
        }
        Bitmap b = Bitmap.createBitmap(px, ow, oh, Bitmap.Config.ARGB_8888);
        if (rotacion % 360 == 0) return b;
        Matrix m = new Matrix();
        m.postRotate(rotacion);
        Bitmap g = Bitmap.createBitmap(b, 0, 0, ow, oh, m, false);
        if (g != b) b.recycle();
        return g;
    }

    private static int lim(int v) {
        return v < 0 ? 0 : v > 255 ? 255 : v;
    }
}
