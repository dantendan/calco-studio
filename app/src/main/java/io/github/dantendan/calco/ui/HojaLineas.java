package io.github.dantendan.calco.ui;

import android.widget.Switch;

import io.github.dantendan.calco.Layer;
import io.github.dantendan.calco.R;

/** Sólo líneas: convierte el dibujo en trazos de alto contraste. */
public final class HojaLineas extends Hoja {

    private final Switch lineas;
    private final Tema.Deslizador umbral;
    private boolean sincronizando;

    public HojaLineas(Anfitrion anfitrion) {
        super(anfitrion, "Líneas", R.drawable.ic_lineas);
        lineas = Tema.interruptor(c, "Sólo líneas (alto contraste)");
        lineas.setOnCheckedChangeListener((b, si) -> {
            if (!sincronizando) ed().setLineas(si);
        });
        contenido.addView(lineas);
        umbral = new Tema.Deslizador(c, "Umbral", 10, 240, null,
                v -> ed().setUmbral(v), () -> ed().confirmar("Umbral de línea"));
        contenido.addView(umbral.vista);
        ayuda("Con más umbral entran trazos más claros. Sobre fondo negro, las líneas se ven blancas.");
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
        lineas.setChecked(l.lineArt);
        sincronizando = false;
        umbral.poner(l.threshold);
        Tema.habilitar(umbral.vista, l.lineArt);
        umbral.barra.setEnabled(l.lineArt);
    }
}
