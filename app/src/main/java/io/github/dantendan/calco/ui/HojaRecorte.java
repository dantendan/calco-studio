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
