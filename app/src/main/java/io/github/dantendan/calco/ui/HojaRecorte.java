package io.github.dantendan.calco.ui;

import android.widget.LinearLayout;
import android.widget.Switch;

import io.github.dantendan.calco.Layer;
import io.github.dantendan.calco.R;

/** Recortar: quitar el fondo automático, tolerancia, suavizado y varita. */
public final class HojaRecorte extends Hoja {

    private final Switch auto;
    private final Tema.Deslizador tolerancia;
    private final Tema.Deslizador suavizado;
    private final LinearLayout borrarRetoques;
    private boolean sincronizando;

    public HojaRecorte(Anfitrion anfitrion) {
        super(anfitrion, "Recortar", R.drawable.ic_recortar);
        auto = Tema.interruptor(c, "Quitar el fondo automáticamente");
        auto.setOnCheckedChangeListener((b, si) -> {
            if (!sincronizando) ed().setQuitarFondo(si);
        });
        contenido.addView(auto);

        tolerancia = new Tema.Deslizador(c, "Tolerancia", 0, 100, null,
                v -> ed().setTolerancia(v), () -> ed().confirmar("Tolerancia"));
        contenido.addView(tolerancia.vista);
        suavizado = new Tema.Deslizador(c, "Suavizado de bordes", 0, 4, null,
                v -> ed().setSuavizado(v), () -> ed().confirmar("Suavizado"));
        contenido.addView(suavizado.vista);

        LinearLayout f = fila();
        f.addView(Tema.botonPrincipal(c, R.drawable.ic_varita, "Varita", () -> a.activarVarita(true)),
                peso(1f, dp(10)));
        borrarRetoques = Tema.botonSecundario(c, R.drawable.ic_borrar, "Borrar retoques",
                () -> ed().borrarRetoques());
        f.addView(borrarRetoques, peso(1.25f, 0));
        ayuda("La varita borra la zona del color que toques. Más tolerancia, zonas más grandes.");
    }

    @Override
    public boolean requiereCapa() {
        return true;
    }

    @Override
    public void sincronizar() {
        Layer l = ed().seleccionada();
        if (l == null) return;
        sincronizando = true;
        auto.setChecked(l.removeBg);
        sincronizando = false;
        tolerancia.poner(Math.round(l.tolerance));
        suavizado.poner(l.feather);
        Tema.habilitar(borrarRetoques, l.manual != null);
    }
}
