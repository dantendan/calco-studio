package io.github.dantendan.calco.ui;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.util.Locale;

import io.github.dantendan.calco.Document;
import io.github.dantendan.calco.MesaLuz;
import io.github.dantendan.calco.R;
import io.github.dantendan.calco.TracingView;

/**
 * Mesa de luz: brillo y temperatura de color del bloqueo, tamaño real en
 * centímetros (con regla de calibración) y calcar por partes en hojas.
 */
public final class HojaMesaLuz extends Hoja {

    private final Tema.Deslizador brillo;
    private final TextView[] temperaturas;
    private final Switch real;
    private final Tema.Deslizador ancho;
    private final TextView[] presets;
    private final LinearLayout calibrar;
    private final Tema.Deslizador ajusteRegla;
    private final TextView botonCalibrar;
    private final Switch partes;
    private final Switch tactil;
    private final TextView[] papeles;
    private final TextView infoPartes;
    private boolean sincronizando;
    private boolean regla;
    private boolean conPrevia;

    public HojaMesaLuz(Anfitrion anfitrion) {
        super(anfitrion, "Mesa de luz", R.drawable.ic_mesa_luz);
        MesaLuz m = a.mesa();
        brillo = new Tema.Deslizador(c, "Brillo al bloquear", 10, 100, " %", v -> {
            m.brillo = v;
            mostrarPrevia();
        }, () -> m.guardar());
        contenido.addView(brillo.vista);
        contenido.addView(Tema.seccion(c, "Temperatura de color"));
        temperaturas = Tema.filaFichas(c, contenido, MesaLuz.TEMPERATURAS, i -> {
            m.temperatura = i;
            m.guardar();
            mostrarPrevia();
            sincronizar();
        });
        LinearLayout f = fila();
        f.setPadding(0, dp(12), 0, 0);
        f.addView(Tema.botonPrincipal(c, R.drawable.ic_candado, "Bloquear y calcar", a::bloquear), peso(1f, 0));

        // Tamaño real, calibración y partes: con la hoja desplegada.
        int desde = contenido.getChildCount();
        contenido.addView(Tema.seccion(c, "Tamaño real"));
        real = Tema.interruptor(c, "Ver el dibujo a su tamaño real");
        real.setOnCheckedChangeListener((b, si) -> {
            if (sincronizando) return;
            m.tamanoReal = si;
            if (!si) m.partes = false;
            cambio();
        });
        contenido.addView(real);
        ancho = new Tema.Deslizador(c, "Ancho del dibujo", 3, 120, " cm", v -> {
            m.cm = v;
            m.tamanoReal = true;
            cambio();
        }, null);
        contenido.addView(ancho.vista);
        presets = Tema.filaFichas(c, contenido, MesaLuz.PRESETS, i -> {
            m.cm = ajustarAPapel(MesaLuz.MEDIDAS_PRESET[i]);
            m.tamanoReal = true;
            cambio();
        });
        botonCalibrar = Tema.texto(c, "Calibrar la regla", 14f, Tema.TURQUESA);
        botonCalibrar.setTypeface(Tema.medio());
        botonCalibrar.setMinHeight(dp(44));
        botonCalibrar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        botonCalibrar.setBackground(Tema.onda(c, 0, dp(10)));
        botonCalibrar.setOnClickListener(v -> {
            regla = !regla;
            a.lienzo().setRegla(regla);
            sincronizar();
        });
        contenido.addView(botonCalibrar);
        calibrar = new LinearLayout(c);
        calibrar.setOrientation(LinearLayout.VERTICAL);
        TextView explica = Tema.texto(c, "Pon una regla de verdad sobre la pantalla y ajusta hasta que las "
                + "marcas naranjas midan 5 cm.", 13f, Tema.SUAVE);
        calibrar.addView(explica);
        ajusteRegla = new Tema.Deslizador(c, "Ajuste de la regla", 700, 1300, null, v -> {
            m.calibracion = v / 1000f;
            a.aplicarMesa();
        }, () -> m.guardar());
        // Se muestra cuánto se corrige respecto a lo que dice el sistema: «0 %», «−2,4 %».
        ajusteRegla.ponerFormato(v -> {
            if (v == 1000) return "0 %";
            String n = String.format(Locale.getDefault(), "%.1f", Math.abs(v - 1000) / 10f);
            return (v < 1000 ? "−" : "+") + n + " %";
        });
        calibrar.addView(ajusteRegla.vista);
        LinearLayout finos = new LinearLayout(c);
        finos.setOrientation(LinearLayout.HORIZONTAL);
        finos.addView(Tema.botonSecundario(c, 0, "− Más corta", () -> afinar(-0.002f)), peso(1f, dp(8)));
        finos.addView(Tema.botonSecundario(c, 0, "+ Más larga", () -> afinar(0.002f)), peso(1f, 0));
        calibrar.addView(finos);
        contenido.addView(calibrar);

        contenido.addView(Tema.seccion(c, "Calcar por partes"));
        partes = Tema.interruptor(c, "Dividir en hojas (1 cm de solape)");
        partes.setOnCheckedChangeListener((b, si) -> {
            if (sincronizando) return;
            m.partes = si;
            if (si) m.tamanoReal = true;
            cambio();
        });
        contenido.addView(partes);
        papeles = Tema.filaFichas(c, contenido, MesaLuz.PAPELES, i -> {
            m.papel = i;
            m.partes = true;
            m.tamanoReal = true;
            cambio();
        });
        infoPartes = Tema.texto(c, "", 13f, Tema.SUAVE);
        infoPartes.setPadding(0, dp(6), 0, 0);
        contenido.addView(infoPartes);

        contenido.addView(Tema.seccion(c, "Salir del bloqueo"));
        tactil = Tema.interruptor(c, "También con dos dedos quietos 3 s");
        tactil.setOnCheckedChangeListener((b, si) -> {
            if (sincronizando) return;
            m.desbloqueoTactil = si;
            cambio();
        });
        contenido.addView(tactil);
        ayuda("Bloqueado: VOL+ y VOL− a la vez para salir. Los dos dedos vienen desactivados porque la mano "
                + "y el lápiz sobre el folio pueden activarlos sin querer. "
                + "Con partes, VOL+ pasa a la hoja siguiente y VOL− a la anterior.");
        desplegable("mesa", desde, null);
    }

    private void afinar(float d) {
        MesaLuz m = a.mesa();
        m.calibracion = Math.max(0.7f, Math.min(1.3f, m.calibracion + d));
        m.guardar();
        a.aplicarMesa();
        sincronizar();
    }

    /** Ancho en cm para que el dibujo quepa en el papel (girándolo si es apaisado). */
    private float ajustarAPapel(float[] papel) {
        Document d = ed().documento();
        float r = d.height > 0 ? (float) d.width / d.height : 1f;
        float pw = r >= 1f ? papel[1] : papel[0];
        float ph = r >= 1f ? papel[0] : papel[1];
        return Math.round(Math.min(pw, ph * r) * 10f) / 10f;
    }

    private void cambio() {
        a.mesa().guardar();
        a.aplicarMesa();
        sincronizar();
    }

    /** Al compactar, la regla de calibrar (que queda plegada) se quita. */
    @Override
    protected void alDesplegar(boolean si) {
        if (!si) cancelarTemporal();
    }

    @Override
    public boolean cancelarTemporal() {
        if (!regla) return false;
        regla = false;
        a.lienzo().setRegla(false);
        sincronizar();
        return true;
    }

    @Override
    protected void alMostrar() {
        if (conPrevia) a.previaMesa(true);
    }

    @Override
    protected void alOcultar() {
        if (conPrevia) a.previaMesa(false);
    }

    private void mostrarPrevia() {
        conPrevia = true;
        a.previaMesa(true);
    }

    @Override
    public void sincronizar() {
        MesaLuz m = a.mesa();
        TracingView t = a.lienzo();
        sincronizando = true;
        real.setChecked(m.tamanoReal);
        partes.setChecked(m.partes);
        tactil.setChecked(m.desbloqueoTactil);
        sincronizando = false;
        brillo.poner(m.brillo);
        for (int i = 0; i < temperaturas.length; i++) Tema.marcarFicha(c, temperaturas[i], m.temperatura == i);
        ancho.poner(Math.round(m.cm));
        for (int i = 0; i < presets.length; i++) {
            Tema.marcarFicha(c, presets[i], m.tamanoReal && Math.abs(m.cm - ajustarAPapel(MesaLuz.MEDIDAS_PRESET[i])) < 0.05f);
        }
        botonCalibrar.setText(regla ? "Ocultar la regla" : "Calibrar la regla");
        calibrar.setVisibility(regla ? View.VISIBLE : View.GONE);
        ajusteRegla.poner(Math.round(m.calibracion * 1000f));
        for (int i = 0; i < papeles.length; i++) Tema.marcarFicha(c, papeles[i], m.partes && m.papel == i);
        Document d = ed().documento();
        if (m.partes && m.tamanoReal) {
            int[] r = t.rejillaPartes();
            int n = r[0] * r[1];
            float alto = d.width > 0 ? m.cm * d.height / d.width : 0;
            infoPartes.setText(String.format(Locale.getDefault(),
                    "%s · %d %s (%d × %d). Dibujo de %.1f × %.1f cm.", MesaLuz.PAPELES[m.papel], n,
                    n == 1 ? "hoja" : "hojas", r[0], r[1], m.cm, alto));
        } else if (m.tamanoReal && d.width > 0) {
            infoPartes.setText(String.format(Locale.getDefault(), "Dibujo de %.1f × %.1f cm en pantalla.",
                    m.cm, m.cm * d.height / d.width));
        } else {
            infoPartes.setText("Activa el tamaño real para dividir el dibujo en hojas A5, A4 o del tamaño de la pantalla.");
        }
    }
}
