package io.github.dantendan.calco.ui;

import android.widget.LinearLayout;

import io.github.dantendan.calco.Collage;
import io.github.dantendan.calco.Layer;
import io.github.dantendan.calco.R;

/** Un hueco del collage: encuadrar con los dedos, cambiar o quitar la foto. */
public final class HojaHueco extends Hoja {

    private final int hueco;
    private final LinearLayout quitar;
    private final LinearLayout inicial;

    public HojaHueco(Anfitrion anfitrion, int hueco) {
        super(anfitrion, "Foto del hueco", R.drawable.ic_cambiar_foto);
        this.hueco = hueco;
        LinearLayout f = fila();
        f.setPadding(0, 0, 0, 0);
        f.addView(Tema.botonHerramienta(c, R.drawable.ic_cambiar_foto, "Cambiar foto",
                () -> a.cambiarFotoHueco(hueco)), peso(1f, 0));
        quitar = Tema.botonHerramienta(c, R.drawable.ic_borrar, "Quitar", () -> {
            Layer l = ed().collageSeleccionado();
            if (l == null || l.collage.fotoEn(hueco) == null) return;
            ed().setCollage(l, l.collage.sinFoto(hueco), "Quitar foto");
            a.aviso("Foto quitada del collage", "DESHACER", a::deshacer);
        });
        f.addView(quitar, peso(1f, 0));
        inicial = Tema.botonHerramienta(c, R.drawable.ic_encajar, "Encuadre inicial", () -> {
            Layer l = ed().collageSeleccionado();
            if (l == null) return;
            ed().setCollage(l, l.collage.conAjuste(hueco, Collage.Ajuste.NINGUNO), "Encuadre inicial");
        });
        f.addView(inicial, peso(1f, 0));
        f.addView(Tema.botonHerramienta(c, R.drawable.ic_listo, "Listo", a::salirHueco), peso(1f, 0));
        ayuda("Arrastra la foto para moverla dentro del hueco y pellizca con dos dedos para acercarla.");
    }

    @Override
    public boolean requiereCapa() {
        return true;
    }

    @Override
    public boolean requiereCollage() {
        return true;
    }

    @Override
    public void alCerrar() {
        a.lienzo().setHuecoEditado(null, -1);
    }

    @Override
    public void sincronizar() {
        Layer l = ed().collageSeleccionado();
        if (l == null) return;
        boolean hay = hueco < l.collage.numHuecos() && l.collage.fotoEn(hueco) != null;
        Tema.habilitar(quitar, hay);
        Tema.habilitar(inicial, hay && l.collage.ajusteEn(hueco).tocado());
    }
}
