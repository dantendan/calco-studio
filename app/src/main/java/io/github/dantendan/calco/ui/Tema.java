package io.github.dantendan.calco.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.function.IntConsumer;

import io.github.dantendan.calco.R;

/**
 * Colores, medidas y fábricas de controles de Calco Studio. La paleta es la
 * de Punto y de la web: noche, paneles azulados, turquesa y naranja.
 */
public final class Tema {

    public static final int NOCHE = 0xFF141A2E;
    public static final int PANEL = 0xFF1F2843;
    public static final int PANEL2 = 0xFF2A3558;
    public static final int TURQUESA = 0xFF2EC4B6;
    public static final int NARANJA = 0xFFFF8A3D;
    public static final int CREMA = 0xFFF4ECDC;
    public static final int TEXTO = 0xFFE9EDF7;
    public static final int SUAVE = 0xFFA9B3CC;
    /** Texto sobre naranja o turquesa. */
    public static final int SOBRE_COLOR = 0xFF141A2E;
    public static final int BARRA = 0xF21F2843;
    public static final int LINEA = 0x22FFFFFF;

    private static Typeface titulo;

    private Tema() {
    }

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** Lilita One, la fuente de la marca (títulos). */
    public static Typeface fuenteTitulo(Context c) {
        if (titulo == null) {
            try {
                titulo = c.getResources().getFont(R.font.lilita_one);
            } catch (Exception e) {
                titulo = Typeface.DEFAULT_BOLD;
            }
        }
        return titulo;
    }

    public static Typeface medio() {
        return Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }

    public static GradientDrawable redondo(int color, float radioPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radioPx);
        return d;
    }

    public static GradientDrawable redondo(int color, float radioPx, int borde, int anchoBorde) {
        GradientDrawable d = redondo(color, radioPx);
        d.setStroke(anchoBorde, borde);
        return d;
    }

    /** Fondo con onda al pulsar. */
    public static Drawable onda(Context c, int color, float radioPx) {
        GradientDrawable mask = redondo(0xFFFFFFFF, radioPx);
        GradientDrawable fondo = color == 0 ? null : redondo(color, radioPx);
        return new RippleDrawable(ColorStateList.valueOf(0x402EC4B6), fondo, mask);
    }

    public static TextView texto(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    public static ImageView icono(Context c, int res, int color, int tamDp) {
        ImageView iv = new ImageView(c);
        iv.setImageResource(res);
        iv.setImageTintList(ColorStateList.valueOf(color));
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(c, tamDp), dp(c, tamDp)));
        return iv;
    }

    /** Botón cuadrado de 48 dp con solo icono (barra superior y cabeceras). */
    public static ImageView botonIcono(Context c, int res, String descripcion, Runnable accion) {
        ImageView b = new ImageView(c);
        b.setImageResource(res);
        b.setImageTintList(ColorStateList.valueOf(TEXTO));
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setContentDescription(descripcion);
        b.setTooltipText(descripcion);
        b.setBackground(onda(c, 0, dp(c, 14)));
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)));
        b.setOnClickListener(v -> accion.run());
        return b;
    }

    /** Botón de barra inferior: icono con texto debajo, al menos 64×60 dp. */
    public static LinearLayout botonHerramienta(Context c, int res, String texto, Runnable accion) {
        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        b.setMinimumWidth(dp(c, 64));
        b.setPadding(dp(c, 6), dp(c, 6), dp(c, 6), dp(c, 5));
        b.setBackground(onda(c, 0, dp(c, 14)));
        b.setContentDescription(texto);
        b.addView(icono(c, res, TEXTO, 24));
        TextView t = texto(c, texto, 11.5f, SUAVE);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setPadding(0, dp(c, 4), 0, 0);
        b.addView(t, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        b.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(c, 62)));
        b.setOnClickListener(v -> accion.run());
        return b;
    }

    /** Botón principal naranja (con icono opcional). */
    public static LinearLayout botonPrincipal(Context c, int icono, String texto, Runnable accion) {
        return botonPastilla(c, icono, texto, NARANJA, SOBRE_COLOR, accion);
    }

    /** Botón secundario sobre panel. */
    public static LinearLayout botonSecundario(Context c, int icono, String texto, Runnable accion) {
        return botonPastilla(c, icono, texto, PANEL2, TEXTO, accion);
    }

    public static LinearLayout botonPastilla(Context c, int icono, String texto, int fondo, int tinta,
                                             Runnable accion) {
        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER);
        b.setMinimumHeight(dp(c, 48));
        b.setPadding(dp(c, 16), dp(c, 8), dp(c, 18), dp(c, 8));
        b.setBackground(onda(c, fondo, dp(c, 24)));
        b.setContentDescription(texto);
        if (icono != 0) {
            ImageView iv = icono(c, icono, tinta, 22);
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) iv.getLayoutParams();
            lp.rightMargin = dp(c, 8);
            b.addView(iv);
        }
        TextView t = texto(c, texto, 15f, tinta);
        t.setTypeface(medio());
        t.setSingleLine(true);
        b.addView(t);
        b.setOnClickListener(v -> accion.run());
        return b;
    }

    /** Ficha seleccionable (formatos, fondos). */
    public static TextView ficha(Context c, String texto, Runnable accion) {
        TextView t = texto(c, texto, 13.5f, TEXTO);
        t.setTypeface(medio());
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(c, 44));
        t.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6));
        t.setOnClickListener(v -> accion.run());
        marcarFicha(c, t, false);
        return t;
    }

    public static void marcarFicha(Context c, View v, boolean marcada) {
        if (marcada) {
            v.setBackground(redondo(0x332EC4B6, dp(c, 14), TURQUESA, dp(c, 2)));
        } else {
            v.setBackground(redondo(PANEL2, dp(c, 14), LINEA, dp(c, 1)));
        }
        if (v instanceof TextView) ((TextView) v).setTextColor(marcada ? 0xFFBFF5EF : TEXTO);
        v.setSelected(marcada);
    }

    /** Interruptor con texto, a lo ancho. */
    public static Switch interruptor(Context c, String texto) {
        Switch s = new Switch(c);
        s.setText(texto);
        s.setTextColor(TEXTO);
        s.setTextSize(15f);
        s.setMinHeight(dp(c, 48));
        s.setSwitchPadding(dp(c, 12));
        int[][] estados = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(estados, new int[]{TURQUESA, 0xFFC9D1E4}));
        s.setTrackTintList(new ColorStateList(estados, new int[]{0x992EC4B6, 0x66A9B3CC}));
        s.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return s;
    }

    /** Deslizador con etiqueta y valor; avisa en vivo y al soltar. */
    public static final class Deslizador {
        public final LinearLayout vista;
        public final SeekBar barra;
        private final TextView valor;
        private final int min;
        private final String sufijo;
        private boolean sincronizando;
        /** Cómo se escribe el valor (por defecto, el número con su sufijo). */
        private java.util.function.IntFunction<String> formato;

        public Deslizador(Context c, String titulo, int min, int max, String sufijo,
                          IntConsumer enVivo, Runnable alSoltar) {
            this.min = min;
            this.sufijo = sufijo == null ? "" : sufijo;
            vista = new LinearLayout(c);
            vista.setOrientation(LinearLayout.VERTICAL);
            vista.setPadding(0, dp(c, 6), 0, 0);

            LinearLayout fila = new LinearLayout(c);
            fila.setOrientation(LinearLayout.HORIZONTAL);
            TextView t = texto(c, titulo, 14f, TEXTO);
            fila.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            valor = texto(c, "", 14f, SUAVE);
            valor.setTypeface(medio());
            fila.addView(valor);
            vista.addView(fila);

            barra = new SeekBar(c);
            barra.setMax(max - min);
            barra.setProgressTintList(ColorStateList.valueOf(TURQUESA));
            barra.setThumbTintList(ColorStateList.valueOf(TURQUESA));
            barra.setProgressBackgroundTintList(ColorStateList.valueOf(0x66A9B3CC));
            barra.setMinimumHeight(dp(c, 40));
            barra.setContentDescription(titulo);
            barra.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    valor.setText(rotulo(Deslizador.this.min + progress));
                    if (fromUser && !sincronizando) enVivo.accept(Deslizador.this.min + progress);
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                    if (alSoltar != null) alSoltar.run();
                }
            });
            vista.addView(barra, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 40)));
        }

        public void poner(int v) {
            sincronizando = true;
            barra.setProgress(v - min);
            valor.setText(rotulo(v));
            sincronizando = false;
        }

        public void ponerFormato(java.util.function.IntFunction<String> f) {
            formato = f;
            valor.setText(rotulo(min + barra.getProgress()));
        }

        private String rotulo(int v) {
            return formato != null ? formato.apply(v) : v + sufijo;
        }
    }

    /** Fondo de damero para ver la transparencia. */
    public static Drawable damero(Context c) {
        int s = dp(c, 8);
        Bitmap b = Bitmap.createBitmap(s * 2, s * 2, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        cv.drawColor(0xFFE9EDF2);
        Paint p = new Paint();
        p.setColor(0xFFC9D0DA);
        cv.drawRect(0, 0, s, s, p);
        cv.drawRect(s, s, 2 * s, 2 * s, p);
        BitmapDrawable d = new BitmapDrawable(c.getResources(), b);
        d.setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        return d;
    }

    /** Pintura de damero para dibujar en un Canvas. */
    public static Paint pinturaDamero(Context c) {
        Drawable d = damero(c);
        Paint p = new Paint();
        p.setShader(new BitmapShader(((BitmapDrawable) d).getBitmap(),
                Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        return p;
    }

    /** Paleta de colores para texto, contornos y cajas (blanco y negro primero). */
    public static final int[] PALETA = {0xFFFFFFFF, 0xFF000000, 0xFFFF3B30, 0xFFFF8A3D, 0xFFFFCC00,
            0xFF34C759, 0xFF2EC4B6, 0xFF2D7FF9, 0xFF8E5CF7, 0xFFFF5FA2, 0xFF8B5A2B, 0xFF7A7A80};
    public static final String[] NOMBRES_PALETA = {"Blanco", "Negro", "Rojo", "Naranja", "Amarillo",
            "Verde", "Turquesa", "Azul", "Morado", "Rosa", "Marrón", "Gris"};

    /** Fila desplazable de muestras de color; marca la elegida. */
    public static final class Muestras {
        public final android.widget.HorizontalScrollView vista;
        private final LinearLayout fila;
        private final int[] colores;
        private final Context c;

        public Muestras(Context c, int[] colores, String[] nombres, java.util.function.IntConsumer alElegir) {
            this.c = c;
            this.colores = colores;
            vista = new android.widget.HorizontalScrollView(c);
            vista.setHorizontalScrollBarEnabled(false);
            vista.setHorizontalFadingEdgeEnabled(true);
            vista.setFadingEdgeLength(dp(c, 32));
            fila = new LinearLayout(c);
            fila.setOrientation(LinearLayout.HORIZONTAL);
            fila.setPadding(0, dp(c, 6), 0, dp(c, 6));
            for (int i = 0; i < colores.length; i++) {
                final int color = colores[i];
                View m = new View(c);
                m.setContentDescription(nombres != null && i < nombres.length ? nombres[i] : "Color");
                m.setOnClickListener(v -> alElegir.accept(color));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, 40), dp(c, 40));
                lp.rightMargin = dp(c, 8);
                fila.addView(m, lp);
            }
            vista.addView(fila);
            marcar(0x00000001);
        }

        public void marcar(int elegido) {
            for (int i = 0; i < colores.length; i++) {
                GradientDrawable g = new GradientDrawable();
                g.setShape(GradientDrawable.OVAL);
                g.setColor(colores[i]);
                boolean si = colores[i] == elegido;
                boolean parecido = Math.abs(Color.red(colores[i]) - Color.red(TURQUESA)) < 40
                        && Math.abs(Color.green(colores[i]) - Color.green(TURQUESA)) < 40
                        && Math.abs(Color.blue(colores[i]) - Color.blue(TURQUESA)) < 40;
                g.setStroke(dp(c, si ? 3.5f : 1.5f), si ? (parecido ? CREMA : TURQUESA) : 0x66FFFFFF);
                View m = fila.getChildAt(i);
                m.setBackground(g);
                m.setSelected(si);
            }
        }
    }

    /** Fila de fichas a partes iguales; devuelve las fichas creadas. */
    public static TextView[] filaFichas(Context c, LinearLayout padre, String[] textos,
                                        java.util.function.IntConsumer alElegir) {
        LinearLayout f = new LinearLayout(c);
        f.setOrientation(LinearLayout.HORIZONTAL);
        f.setBaselineAligned(false);
        f.setPadding(0, dp(c, 8), 0, 0);
        TextView[] out = new TextView[textos.length];
        for (int i = 0; i < textos.length; i++) {
            final int k = i;
            out[i] = ficha(c, textos[i], () -> alElegir.accept(k));
            out[i].setSingleLine(true);
            out[i].setPadding(dp(c, 4), 0, dp(c, 4), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(c, 46), 1f);
            if (i < textos.length - 1) lp.rightMargin = dp(c, 8);
            f.addView(out[i], lp);
        }
        padre.addView(f, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return out;
    }

    /** Etiqueta de sección pequeña. */
    public static TextView seccion(Context c, String s) {
        TextView t = texto(c, s, 13f, SUAVE);
        t.setTypeface(medio());
        t.setPadding(0, dp(c, 12), 0, dp(c, 2));
        return t;
    }

    public static void habilitar(View v, boolean si) {
        v.setEnabled(si);
        v.setAlpha(si ? 1f : 0.35f);
    }
}
