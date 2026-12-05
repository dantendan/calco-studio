package io.github.dantendan.calco.ui;

import android.widget.LinearLayout;
import android.widget.Switch;

import io.github.dantendan.calco.Document;
import io.github.dantendan.calco.R;

/** Color global del lienzo: saturación, contraste, brillo e invertir. */
public final class HojaColor extends Hoja {

    private final Tema.Deslizador saturacion;
    private final Tema.Deslizador contraste;
    private final Tema.Deslizador brillo;
    private final Switch invertir;
    private boolean sincronizando;

    public HojaColor(Anfitrion anfitrion) {
        super(anfitrion, "Color", R.drawable.ic_color);
        saturacion = new Tema.Deslizador(c, "Saturación", 0, 200, null,
                v -> cambiar(v, -1, Integer.MIN_VALUE), () -> ed().confirmar("Saturación"));
        contraste = new Tema.Deslizador(c, "Contraste", 50, 150, null,
                v -> cambiar(-1, v, Integer.MIN_VALUE), () -> ed().confirmar("Contraste"));
        brillo = new Tema.Deslizador(c, "Brillo", -50, 50, null,
                v -> cambiar(-1, -1, v), () -> ed().confirmar("Brillo"));
        contenido.addView(saturacion.vista);
        contenido.addView(contraste.vista);
        contenido.addView(brillo.vista);
        invertir = Tema.interruptor(c, "Invertir colores");
        invertir.setOnCheckedChangeListener((b, si) -> {
            if (sincronizando) return;
            Document d = ed().documento();
            ed().setColor(d.saturation, d.contrast, d.brightness, si);
            ed().confirmar("Invertir colores");
        });
        contenido.addView(invertir);
        LinearLayout f = fila();
        f.addView(Tema.botonSecundario(c, R.drawable.ic_deshacer, "Restablecer", () -> {
            ed().setColor(100, 100, 0, false);
            ed().confirmar("Restablecer color");
            sincronizar();
        }));
        ayuda("Afecta a todo el lienzo y a lo que exportes.");
    }

    private void cambiar(int sat, int con, int bri) {
        Document d = ed().documento();
        ed().setColor(sat >= 0 ? sat : d.saturation, con >= 0 ? con : d.contrast,
                bri != Integer.MIN_VALUE ? bri : d.brightness, d.invert);
    }

    @Override
    public void sincronizar() {
        Document d = ed().documento();
        saturacion.poner(d.saturation);
        contraste.poner(d.contrast);
        brillo.poner(d.brightness);
        sincronizando = true;
        invertir.setChecked(d.invert);
        sincronizando = false;
    }
}
