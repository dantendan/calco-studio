package io.github.dantendan.calco.ui;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.dantendan.calco.Editor;
import io.github.dantendan.calco.Layer;
import io.github.dantendan.calco.R;
import io.github.dantendan.calco.TracingView;

/**
 * Quitar el fondo: nivel automático (No · Suave · Normal · Fuerte) con ajuste
 * fino plegado, y recorte a mano con varita, lazo y pincel.
 */
public final class HojaRecorte extends Hoja {

    private final TextView titulo;
    private final TextView[] niveles;
    private final TextView ajusteFino;
    private final LinearLayout fino;
    private final Tema.Deslizador tolerancia;
    private final Tema.Deslizador suavizado;
    private final LinearLayout borrarRetoques;

    private static final String[] EXPLICA = {
            "No: la imagen se queda con todo su fondo.",
            "Suave: solo papel o fondo casi liso; respeta las zonas claras del dibujo.",
            "Normal: el fondo y los bordes del papel. Va bien con la mayoría de dibujos.",
            "Fuerte: también sombras y manchas; puede comerse zonas claras, retócalo con Pincel › Restaurar."
    };
    private static final String EXPLICA_PERSONALIZADO = "Personalizado: tolerancia y suavizado a tu gusto.";

    private final TextView explicacion;

    public HojaRecorte(Anfitrion anfitrion) {
        super(anfitrion, "Quitar fondo", R.drawable.ic_recortar);
        titulo = Tema.seccion(c, "Fondo automático");
        titulo.setPadding(0, dp(2), 0, dp(2));
        contenido.addView(titulo);
        niveles = Tema.filaFichas(c, contenido, Editor.NIVELES, n -> ed().setNivelFondo(n));
        for (TextView t : niveles) {
            t.setTextSize(15f);
            t.getLayoutParams().height = dp(52);
        }
        explicacion = Tema.texto(c, "", 13f, Tema.SUAVE);
        explicacion.setPadding(dp(2), dp(8), dp(2), dp(2));
        contenido.addView(explicacion);

        // Fondo de vista previa: solo cambia lo que se ve detrás del lienzo mientras se recorta.
        LinearLayout ver = fila();
        TextView et = Tema.texto(c, "Ver sobre:", 13.5f, Tema.SUAVE);
        et.setPadding(0, 0, dp(10), 0);
        ver.addView(et);
        for (int i = 0; i < FONDOS_VISTA.length; i++) {
            final int k = i;
            muestrasVista[i] = new MuestraFondo(c, i);
            muestrasVista[i].setContentDescription("Ver sobre " + NOMBRES_VISTA[i].toLowerCase());
            muestrasVista[i].setOnClickListener(v -> {
                ponerFondoVista(c, k);
                a.lienzo().setFondoVista(k);
                marcarVista();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(36), dp(36));
            lp.rightMargin = dp(8);
            ver.addView(muestrasVista[i], lp);
        }
        marcarVista();

        ajusteFino = Tema.texto(c, "Ajuste fino ▸", 14f, Tema.TURQUESA);
        ajusteFino.setTypeface(Tema.medio());
        ajusteFino.setMinHeight(dp(44));
        ajusteFino.setGravity(android.view.Gravity.CENTER_VERTICAL);
        ajusteFino.setBackground(Tema.onda(c, 0, dp(10)));
        ajusteFino.setOnClickListener(v -> plegar(fino().getVisibility() != View.VISIBLE));
        contenido.addView(ajusteFino);
        fino = new LinearLayout(c);
        fino.setOrientation(LinearLayout.VERTICAL);
        tolerancia = new Tema.Deslizador(c, "Tolerancia", 0, 100, null,
                v -> ed().setTolerancia(v), () -> ed().confirmar("Tolerancia"));
        fino.addView(tolerancia.vista);
        suavizado = new Tema.Deslizador(c, "Suavizado de bordes", 0, 4, null,
                v -> ed().setSuavizado(v), () -> ed().confirmar("Suavizado"));
        fino.addView(suavizado.vista);
        fino.setVisibility(View.GONE);
        contenido.addView(fino);

        contenido.addView(Tema.seccion(c, "A mano"));
        LinearLayout f = fila();
        f.setPadding(0, 0, 0, 0);
        f.addView(Tema.botonHerramienta(c, R.drawable.ic_varita, "Varita",
                () -> a.herramienta(TracingView.VARITA)), peso(1f, 0));
        f.addView(Tema.botonHerramienta(c, R.drawable.ic_lazo, "Lazo",
                () -> a.herramienta(TracingView.LAZO)), peso(1f, 0));
        f.addView(Tema.botonHerramienta(c, R.drawable.ic_pincel, "Pincel",
                () -> a.herramienta(TracingView.PINCEL)), peso(1f, 0));
        borrarRetoques = Tema.botonHerramienta(c, R.drawable.ic_borrar, "Sin retoques",
                () -> ed().borrarRetoques());
        f.addView(borrarRetoques, peso(1f, 0));
        ayuda("Varita: toca un color para borrarlo. Lazo: rodea una zona. Pincel: borra o restaura pintando.");
    }

    // ------------------------------------------------------------------
    // Fondo de vista previa (no toca el documento ni el historial)
    // ------------------------------------------------------------------

    public static final String[] NOMBRES_VISTA = {"Cuadros", "Blanco", "Negro", "Rosa", "Verde"};
    /** Colores de vista previa; 0 = damero de transparencia. */
    public static final int[] FONDOS_VISTA = {0, 0xFFFFFFFF, 0xFF000000, 0xFFFF2D95, 0xFF00D26A};

    private final MuestraFondo[] muestrasVista = new MuestraFondo[FONDOS_VISTA.length];

    /** Última elección (por defecto, cuadros). */
    public static int fondoVista(android.content.Context c) {
        int v = c.getSharedPreferences("calco", 0).getInt("fondoVista", 0);
        return v < 0 || v >= FONDOS_VISTA.length ? 0 : v;
    }

    static void ponerFondoVista(android.content.Context c, int v) {
        c.getSharedPreferences("calco", 0).edit().putInt("fondoVista", v).apply();
    }

    private void marcarVista() {
        int sel = fondoVista(c);
        for (int i = 0; i < muestrasVista.length; i++) {
            muestrasVista[i].setSelected(i == sel);
            muestrasVista[i].invalidate();
        }
    }

    /** Ficha redonda pequeña con el fondo (damero o color). */
    private static final class MuestraFondo extends View {
        private final int tipo;
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint damero;

        MuestraFondo(android.content.Context c, int tipo) {
            super(c);
            this.tipo = tipo;
            damero = tipo == 0 ? Tema.pinturaDamero(c) : null;
            if (damero != null) damero.setAntiAlias(true);
            setBackground(Tema.onda(c, 0, Tema.dp(c, 18)));
        }

        @Override
        protected void onDraw(android.graphics.Canvas cv) {
            float d = getResources().getDisplayMetrics().density;
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float r = Math.min(cx, cy) - 4f * d;
            if (tipo == 0) {
                cv.drawCircle(cx, cy, r, damero);
            } else {
                p.setStyle(android.graphics.Paint.Style.FILL);
                p.setColor(FONDOS_VISTA[tipo]);
                cv.drawCircle(cx, cy, r, p);
            }
            p.setStyle(android.graphics.Paint.Style.STROKE);
            if (isSelected()) {
                p.setStrokeWidth(3f * d);
                p.setColor(Tema.TURQUESA);
                cv.drawCircle(cx, cy, r + 1.5f * d, p);
            } else {
                p.setStrokeWidth(1.2f * d);
                p.setColor(0x66FFFFFF);
                cv.drawCircle(cx, cy, r, p);
            }
        }
    }

    private LinearLayout fino() {
        return fino;
    }

    private void plegar(boolean abrir) {
        fino.setVisibility(abrir ? View.VISIBLE : View.GONE);
        ajusteFino.setText(abrir ? "Ajuste fino ▾" : "Ajuste fino ▸");
    }

    @Override
    public boolean requiereCapa() {
        return true;
    }

    @Override
    public void sincronizar() {
        Layer l = ed().seleccionada();
        if (l == null) return;
        int nivel = Editor.nivelFondo(l);
        for (int i = 0; i < niveles.length; i++) Tema.marcarFicha(c, niveles[i], nivel == i);
        titulo.setText(nivel < 0 ? "Fondo automático · Personalizado" : "Fondo automático");
        explicacion.setText(nivel < 0 ? EXPLICA_PERSONALIZADO : EXPLICA[nivel]);
        tolerancia.poner(Math.round(l.tolerance));
        suavizado.poner(l.feather);
        Tema.habilitar(ajusteFino, l.removeBg);
        if (!l.removeBg && fino.getVisibility() == View.VISIBLE) plegar(false);
        Tema.habilitar(borrarRetoques, l.manual != null);
    }
}
