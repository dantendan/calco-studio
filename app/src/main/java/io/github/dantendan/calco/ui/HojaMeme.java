package io.github.dantendan.calco.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.dantendan.calco.Editor;
import io.github.dantendan.calco.Layer;
import io.github.dantendan.calco.R;

/**
 * Memes con la foto del usuario: Clásico (texto arriba y abajo), Franja
 * (banda blanca arriba con leyenda) y Abajo (banda negra, estilo póster).
 */
public final class HojaMeme extends Hoja {

    private static final String[] NOMBRES = {"Clásico", "Franja", "Póster"};
    private static final String[] DESCRIPCION = {
            "Letras blancas con borde negro arriba y abajo",
            "Banda blanca arriba con texto negro",
            "Banda negra abajo con texto blanco"
    };

    public HojaMeme(Anfitrion anfitrion) {
        super(anfitrion, "Meme", R.drawable.ic_meme);
        LinearLayout f = new LinearLayout(c);
        f.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            final int tipo = i;
            LinearLayout b = new LinearLayout(c);
            b.setOrientation(LinearLayout.VERTICAL);
            b.setGravity(Gravity.CENTER_HORIZONTAL);
            b.setPadding(dp(6), dp(10), dp(6), dp(8));
            b.setBackground(Tema.redondo(Tema.PANEL2, dp(16), Tema.LINEA, dp(1)));
            b.setContentDescription("Meme " + NOMBRES[i] + ": " + DESCRIPCION[i]);
            b.setOnClickListener(v -> elegir(tipo));
            b.addView(new Muestra(c, i), new LinearLayout.LayoutParams(dp(70), dp(82)));
            TextView t = Tema.texto(c, NOMBRES[i], 14f, Tema.TEXTO);
            t.setTypeface(Tema.medio());
            t.setPadding(0, dp(6), 0, 0);
            b.addView(t);
            f.addView(b, peso(1f, i < 2 ? dp(10) : 0));
        }
        contenido.addView(f, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ayuda("Se usa tu foto. Después toca dos veces un texto para cambiarlo.");
    }

    private void elegir(int tipo) {
        Editor ed = ed();
        int faltan = tipo == Editor.MEME_CLASICO ? 2 : 1;
        if (Editor.MAX_CAPAS - ed.numCapas() < faltan) {
            a.aviso("No caben más capas. Colapsa o borra alguna.", null, null);
            return;
        }
        Layer l = ed.aplicarMeme(tipo);
        if (l == null) {
            a.aviso("No se pudo crear el meme", null, null);
            return;
        }
        a.editarTexto(false);
        if (tipo == Editor.MEME_CLASICO) a.pista("meme", "Toca dos veces el texto de abajo para cambiarlo");
    }

    @Override
    public void sincronizar() {
    }

    /** Dibujo pequeño de cada formato. */
    private static final class Muestra extends View {
        private final int tipo;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Muestra(Context c, int tipo) {
            super(c);
            this.tipo = tipo;
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth();
            float h = getHeight();
            float d = getResources().getDisplayMetrics().density;
            RectF foto = new RectF(0, 0, w, h);
            if (tipo == 1) {
                p.setColor(0xFFFFFFFF);
                cv.drawRoundRect(0, 0, w, h, 6 * d, 6 * d, p);
                foto.top = h * 0.3f;
            } else if (tipo == 2) {
                p.setColor(0xFF000000);
                cv.drawRoundRect(0, 0, w, h, 6 * d, 6 * d, p);
                foto.bottom = h * 0.7f;
                foto.inset(4 * d, 4 * d);
            }
            p.setColor(0xFF6FB7C9);
            cv.drawRect(foto, p);
            cv.save();
            cv.clipRect(foto);
            p.setColor(0xFF3E8A5E);
            cv.drawCircle(foto.left + foto.width() * 0.3f, foto.bottom, foto.width() * 0.35f, p);
            cv.drawCircle(foto.left + foto.width() * 0.8f, foto.bottom, foto.width() * 0.3f, p);
            p.setColor(0xFFFFD45E);
            cv.drawCircle(foto.right - foto.width() * 0.25f, foto.top + foto.height() * 0.25f, 5 * d, p);
            cv.restore();
            float lh = 5 * d;
            if (tipo == 0) {
                barra(cv, w * 0.15f, h * 0.08f, w * 0.85f, lh, 0xFFFFFFFF, 0xFF000000, d);
                barra(cv, w * 0.2f, h * 0.84f, w * 0.8f, lh, 0xFFFFFFFF, 0xFF000000, d);
            } else if (tipo == 1) {
                barra(cv, w * 0.12f, h * 0.08f, w * 0.88f, lh * 0.8f, 0xFF000000, 0, d);
                barra(cv, w * 0.25f, h * 0.18f, w * 0.75f, lh * 0.8f, 0xFF000000, 0, d);
            } else {
                barra(cv, w * 0.18f, h * 0.78f, w * 0.82f, lh, 0xFFFFFFFF, 0, d);
                barra(cv, w * 0.3f, h * 0.88f, w * 0.7f, lh * 0.6f, 0xFFBBBBBB, 0, d);
            }
        }

        private void barra(Canvas cv, float x0, float y, float x1, float alto, int color, int borde, float d) {
            if (borde != 0) {
                p.setColor(borde);
                cv.drawRoundRect(x0 - d, y - d, x1 + d, y + alto + d, alto, alto, p);
            }
            p.setColor(color);
            cv.drawRoundRect(x0, y, x1, y + alto, alto / 2f, alto / 2f, p);
        }
    }
}
