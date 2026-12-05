package io.github.dantendan.calco;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.Choreographer;

/** Recurso de un emoji y su medida en unidades del lienzo. */
public final class EmojiCapa {
    private static final int MAX_BITMAP = 1536;

    private final Resources recursos;
    public final int recurso;
    final int lado;

    EmojiCapa(Resources recursos, int recurso, int lado) {
        this.recursos = recursos;
        this.recurso = recurso;
        this.lado = lado;
    }

    Drawable nuevoDibujo() {
        Drawable drawable = recursos.getDrawable(recurso, null).mutate();
        if (drawable instanceof BitmapDrawable) ((BitmapDrawable) drawable).setFilterBitmap(true);
        return drawable;
    }

    static float escala(Matrix matriz) {
        return matriz.mapRadius(1f);
    }

    /** Limita también el espacio que ocuparán el contorno y la sombra. */
    ImageEngine.Clave efectos(Layer l, float escala) {
        return efectos(ImageEngine.clave(l), escala);
    }

    ImageEngine.Clave efectos(ImageEngine.Clave unidad, float escala) {
        return unidad.aEscala(pixelesConEfectos(unidad, escala) / (float) lado);
    }

    private int pixelesConEfectos(ImageEngine.Clave efectos, float escala) {
        int maximo = Math.max(1, Math.min(MAX_BITMAP, Math.round(lado * escala)));
        if (cabeConMargen(efectos, maximo)) return maximo;
        int minimo = 1;
        while (minimo < maximo) {
            int mitad = (minimo + maximo + 1) / 2;
            if (cabeConMargen(efectos, mitad)) minimo = mitad;
            else maximo = mitad - 1;
        }
        return minimo;
    }

    private boolean cabeConMargen(ImageEngine.Clave efectos, int pixeles) {
        return pixeles + 2 * efectos.margen(pixeles / (float) lado) <= MAX_BITMAP;
    }

    static void dibujar(Drawable drawable, Canvas canvas, int lado, float escala, Paint pintura) {
        int pixels = Math.max(1, Math.round(lado * Math.min(escala, MAX_BITMAP / (float) lado)));
        drawable.setAlpha(pintura.getAlpha());
        drawable.setColorFilter(pintura.getColorFilter());
        try {
            dibujarEscalado(drawable, canvas, lado, pixels);
        } catch (OutOfMemoryError e) {
            dibujarEscalado(drawable, canvas, lado, Math.max(1, pixels / 2));
        }
    }

    private static void dibujarEscalado(Drawable drawable, Canvas canvas, int lado, int pixels) {
        int save = canvas.save();
        try {
            canvas.scale(lado / (float) pixels, lado / (float) pixels);
            drawable.setBounds(0, 0, pixels, pixels);
            drawable.draw(canvas);
        } finally {
            canvas.restoreToCount(save);
        }
    }

    /** Resultado independiente del historial, con su escala real tras un posible reintento. */
    static final class Dibujo {
        final Bitmap bitmap;
        final ImageEngine.Clave clave;
        final float escala;
        final int margen;

        Dibujo(Bitmap bitmap, ImageEngine.Clave clave, float escala, int margen) {
            this.bitmap = bitmap;
            this.clave = clave;
            this.escala = escala;
            this.margen = margen;
        }

        /** Se llama en el hilo de la vista, después de quitar el dibujo de la capa. */
        void retirarDeVista() {
            Choreographer cuadros = Choreographer.getInstance();
            // La vista tiene tiempo de grabar un cuadro sin el bitmap retirado.
            cuadros.postFrameCallback(t -> cuadros.postFrameCallback(s -> bitmap.recycle()));
        }

        void dibujar(Canvas canvas, Paint pintura) {
            int save = canvas.save();
            canvas.scale(1f / escala, 1f / escala);
            canvas.drawBitmap(bitmap, -margen, -margen, pintura);
            canvas.restoreToCount(save);
        }
    }

    Dibujo rasterizar(ImageEngine.Clave clave) {
        try {
            return rasterizar(clave, clave.escala);
        } catch (OutOfMemoryError e) {
            return rasterizar(clave, clave.escala / 2f);
        }
    }

    private Dibujo rasterizar(ImageEngine.Clave clave, float escala) {
        int pixeles = pixelesConEfectos(clave, escala);
        float real = pixeles / (float) lado;
        int margen = clave.margen(real);
        Drawable drawable = nuevoDibujo();
        Bitmap fuente = Bitmap.createBitmap(pixeles, pixeles, Bitmap.Config.ARGB_8888);
        try {
            drawable.setBounds(0, 0, pixeles, pixeles);
            drawable.draw(new Canvas(fuente));
            Bitmap efectos = ImageEngine.efectos(fuente, clave.contorno * real, clave.contornoColor,
                    clave.sombra, clave.sombraDist * real, ImageEngine.desenfoque(clave, real), margen, null);
            return new Dibujo(efectos, clave, real, margen);
        } finally {
            fuente.recycle();
        }
    }
}
