package io.github.dantendan.calco;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;

import java.util.ArrayList;
import java.util.List;

/** Captura las capas visibles en el hilo de la vista y las dibuja en el motor. */
final class Composicion {
    private static final class Capa {
        final Collage collage;
        final EmojiCapa emoji;
        final ImageEngine.Clave efectos;
        final Bitmap bitmap;
        final Matrix matriz = new Matrix();
        final ColorFilter filtro;
        final int opacidad;
        final boolean video;

        Capa(Layer l, ColorFilter filtro) {
            collage = l.collage;
            emoji = l.emoji;
            efectos = emoji == null ? null : ImageEngine.clave(l);
            bitmap = l.display;
            video = l.clip != null;
            this.filtro = filtro;
            opacidad = l.opacity;
            if (collage != null || emoji != null) matriz.set(l.matrix);
            else l.matrizDibujo(matriz);
        }

        void dibujar(Canvas canvas, Paint pintura, float escala, Bitmap fotograma) {
            pintura.setAlpha(opacidad);
            pintura.setColorFilter(filtro);
            int save = canvas.save();
            canvas.concat(matriz);
            if (collage != null) {
                if (opacidad != 255 || filtro != null) {
                    canvas.saveLayer(0, 0, collage.ancho, collage.alto, pintura);
                }
                collage.dibujar(canvas, false);
            } else if (emoji != null) {
                float escalaEmoji = escala * EmojiCapa.escala(matriz);
                if (efectos.conEfectos()) {
                    EmojiCapa.Dibujo dibujo = emoji.rasterizar(emoji.efectos(efectos, escalaEmoji));
                    try {
                        dibujo.dibujar(canvas, pintura);
                    } finally {
                        dibujo.bitmap.recycle(); // lienzo de software y bitmap privado de la composición
                    }
                } else {
                    EmojiCapa.dibujar(emoji.nuevoDibujo(), canvas, emoji.lado, escalaEmoji, pintura);
                }
            } else if (video && fotograma != null) {
                canvas.scale(bitmap.getWidth() / (float) fotograma.getWidth(),
                        bitmap.getHeight() / (float) fotograma.getHeight());
                canvas.drawBitmap(fotograma, 0f, 0f, pintura);
            } else {
                canvas.drawBitmap(bitmap, 0f, 0f, pintura);
            }
            canvas.restoreToCount(save);
        }
    }

    private final RectF lienzo;
    private final boolean conFondo;
    private final int fondo;
    private final List<Capa> capas = new ArrayList<>();
    final List<Bitmap> fuentes = new ArrayList<>();

    Composicion(Document d, boolean conFondo) {
        lienzo = new RectF(0, 0, d.width, d.height);
        this.conFondo = conFondo;
        fondo = d.bgColor;
    }

    void anadir(Layer l, ColorFilter filtro) {
        Capa capa = new Capa(l, filtro);
        capas.add(capa);
        if (capa.bitmap != null) fuentes.add(capa.bitmap);
    }

    Bitmap renderizar(int maxLado) {
        return dibujar(lienzo, Math.min(1f, maxLado / (float) Math.max(lienzo.width(), lienzo.height())));
    }

    /** Fotograma del vídeo usado al dibujar la capa de vídeo (null: su portada). */
    private Bitmap fotograma;

    /** Tamaño de salida con el lado mayor {@code maxLado} (sin ampliar). */
    int[] tamano(int maxLado) {
        float k = Math.min(1f, maxLado / (float) Math.max(lienzo.width(), lienzo.height()));
        return new int[]{Math.max(1, Math.round(lienzo.width() * k)), Math.max(1, Math.round(lienzo.height() * k))};
    }

    /** El documento entero con este fotograma en la capa de vídeo. */
    Bitmap renderizarCon(Bitmap fotogramaVideo, int maxLado) {
        fotograma = fotogramaVideo;
        try {
            return renderizar(maxLado);
        } finally {
            fotograma = null;
        }
    }

    /** Mide el alfa en una muestra acotada y vuelve a dibujar solo el recorte. */
    Bitmap paraSticker() {
        try {
            return paraSticker(1024, 512);
        } catch (OutOfMemoryError e) {
            return paraSticker(512, 256);
        }
    }

    private Bitmap paraSticker(int ladoMuestra, int ladoSalida) {
        RectF recorte = medirRecorte(ladoMuestra);
        if (recorte == null) return null;
        return dibujar(recorte, ladoSalida / Math.max(recorte.width(), recorte.height()));
    }

    private RectF medirRecorte(int ladoMuestra) {
        Bitmap base = renderizar(ladoMuestra);
        if (base == null) return null;
        try {
            int[] caja = StickerManager.alphaBounds(base);
            if (caja == null) return null;
            float x = lienzo.width() / base.getWidth();
            float y = lienzo.height() / base.getHeight();
            // El margen compensa la pérdida de precisión al medir a menor resolución.
            RectF recorte = new RectF((caja[0] - 2) * x, (caja[1] - 2) * y,
                    (caja[0] + caja[2] + 2) * x, (caja[1] + caja[3] + 2) * y);
            return recorte.intersect(lienzo) ? recorte : null;
        } finally {
            base.recycle();
        }
    }

    private Bitmap dibujar(RectF region, float escala) {
        if (region.isEmpty()) return null;
        Bitmap resultado = Bitmap.createBitmap(Math.max(1, Math.round(region.width() * escala)),
                Math.max(1, Math.round(region.height() * escala)), Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(resultado);
            canvas.scale(escala, escala);
            canvas.translate(-region.left, -region.top);
            canvas.clipRect(lienzo);
            if (conFondo) canvas.drawColor(fondo);
            Paint pintura = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
            for (Capa capa : capas) capa.dibujar(canvas, pintura, escala, fotograma);
            return resultado;
        } catch (RuntimeException | OutOfMemoryError e) {
            resultado.recycle();
            throw e;
        }
    }
}
