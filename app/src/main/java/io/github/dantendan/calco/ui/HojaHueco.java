package io.github.dantendan.calco.ui;

import android.widget.LinearLayout;

import io.github.dantendan.calco.Collage;
import io.github.dantendan.calco.Layer;
import io.github.dantendan.calco.R;

/** Un hueco del collage: encuadrar con los dedos, cambiar o quitar la foto. */
public final class HojaHueco extends Hoja {

    private final Layer capa;
    private final Collage.Plantilla plantilla;
    private final int hueco;
    private final LinearLayout quitar;
    private final LinearLayout inicial;

    public HojaHueco(Anfitrion anfitrion, Layer capa, int hueco) {
        super(anfitrion, "Foto del hueco", R.drawable.ic_cambiar_foto);
        this.capa = capa;
        this.plantilla = capa.collage.plantilla;
        this.hueco = hueco;
        LinearLayout f = fila();
        f.setPadding(0, 0, 0, 0);
        f.addView(Tema.botonHerramienta(c, R.drawable.ic_cambiar_foto, "Cambiar foto", () -> {
            if (disponible()) a.cambiarFotoHueco(hueco);
        }), peso(1f, 0));
        quitar = Tema.botonHerramienta(c, R.drawable.ic_borrar, "Quitar", () -> {
            if (!disponible() || capa.collage.fotoEn(hueco) == null) return;
            ed().setCollage(capa, capa.collage.sinFoto(hueco), "Quitar foto");
            a.aviso("Foto quitada del collage", "DESHACER", a::deshacer);
        });
        f.addView(quitar, peso(1f, 0));
        inicial = Tema.botonHerramienta(c, R.drawable.ic_encajar, "Encuadre inicial", () -> {
            if (!disponible()) return;
            ed().setCollage(capa, capa.collage.conAjuste(hueco, Collage.Ajuste.NINGUNO), "Encuadre inicial");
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
    public boolean disponible() {
        // El historial puede seleccionar otro collage con la misma plantilla.
        return ed().collageSeleccionado() == capa && capa.collage.plantilla == plantilla
                && hueco >= 0 && hueco < capa.collage.numHuecos();
    }

    @Override
    protected void alMostrar() {
        a.lienzo().setHuecoEditado(capa, hueco);
    }

    @Override
    protected void alOcultar() {
        a.lienzo().setHuecoEditado(null, -1);
    }

    @Override
    public void sincronizar() {
        if (!disponible()) return;
        boolean hay = capa.collage.fotoEn(hueco) != null;
        Tema.habilitar(quitar, hay);
        Tema.habilitar(inicial, hay && capa.collage.ajusteEn(hueco).tocado());
    }
}
