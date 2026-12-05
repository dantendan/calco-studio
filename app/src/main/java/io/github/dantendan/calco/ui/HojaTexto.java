package io.github.dantendan.calco.ui;

import android.content.res.ColorStateList;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import io.github.dantendan.calco.Layer;
import io.github.dantendan.calco.R;
import io.github.dantendan.calco.Texto;

/**
 * Texto de la capa seleccionada: campo para escribir (con el teclado del
 * sistema) y pestañas de estilo con vista previa en vivo. Escribir es un paso
 * de deshacer al cerrar la hoja; cada cambio de estilo, otro paso.
 */
public final class HojaTexto extends Hoja {

    private static final String[] PESTANAS = {"Fuente", "Color", "Contorno", "Caja"};

    private final boolean nueva;
    private final EditText campo;
    private final TextView[] pestanas;
    private final LinearLayout[] paneles = new LinearLayout[4];
    private final TextView[] fuentes = new TextView[4];
    private final ImageView[] alinear = new ImageView[3];
    private final TextView mayus;
    private final Switch sombra;
    private final Tema.Muestras color;
    private final Tema.Muestras contornoColor;
    private final Tema.Deslizador grosor;
    private final Switch caja;
    private final Tema.Muestras cajaColor;
    private final Tema.Deslizador esquinas;
    private boolean sincronizando;
    private boolean confirmadoAlgo;
    private int pestana;

    public HojaTexto(Anfitrion anfitrion, boolean nueva) {
        super(anfitrion, nueva ? "Texto nuevo" : "Texto", R.drawable.ic_texto);
        this.nueva = nueva;

        campo = new EditText(c);
        campo.setTextColor(Tema.TEXTO);
        campo.setHintTextColor(Tema.SUAVE);
        campo.setHint("Escribe aquí");
        campo.setTextSize(18f);
        campo.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        campo.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        campo.setMaxLines(3);
        campo.setBackground(Tema.redondo(Tema.PANEL2, dp(14), Tema.LINEA, dp(1)));
        campo.setPadding(dp(14), dp(10), dp(14), dp(10));
        campo.setContentDescription("Texto de la capa");
        campo.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int co, int af) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int be, int co) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (sincronizando) return;
                Texto.Estilo e = estilo();
                if (e != null) ed().setEstiloTexto(e.conTexto(s.toString()));
            }
        });
        campo.setOnFocusChangeListener((v, f) -> {
            if (f) mostrarPestana(-1);
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(2);
        contenido.addView(campo, clp);

        pestanas = Tema.filaFichas(c, contenido, PESTANAS, this::mostrarPestana);

        // Fuente, alineación, MAYÚSCULAS y sombra.
        paneles[0] = panel();
        LinearLayout ff = new LinearLayout(c);
        ff.setOrientation(LinearLayout.HORIZONTAL);
        ff.setBaselineAligned(false);
        for (int i = 0; i < 4; i++) {
            final int f = i;
            fuentes[i] = Tema.ficha(c, "Aa " + Texto.NOMBRES_FUENTE[i], () -> cambiar(estilo().conFuente(f)));
            fuentes[i].setTypeface(Texto.fuente(c, i));
            fuentes[i].setSingleLine(true);
            fuentes[i].setTextSize(13f);
            fuentes[i].setPadding(dp(2), 0, dp(2), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(46), 1f);
            if (i < 3) lp.rightMargin = dp(6);
            ff.addView(fuentes[i], lp);
        }
        paneles[0].addView(ff);
        LinearLayout fa = new LinearLayout(c);
        fa.setOrientation(LinearLayout.HORIZONTAL);
        fa.setGravity(Gravity.CENTER_VERTICAL);
        fa.setPadding(0, dp(8), 0, 0);
        int[] iconos = {R.drawable.ic_alinear_izq, R.drawable.ic_alinear_centro, R.drawable.ic_alinear_der};
        String[] desc = {"Alinear a la izquierda", "Centrar", "Alinear a la derecha"};
        for (int i = 0; i < 3; i++) {
            final int al = i;
            alinear[i] = Tema.botonIcono(c, iconos[i], desc[i], () -> cambiar(estilo().conAlinear(al)));
            fa.addView(alinear[i]);
        }
        mayus = Tema.ficha(c, "MAYÚSCULAS", () -> cambiar(estilo().conMayusculas(!estilo().mayusculas)));
        mayus.setTextSize(12.5f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        mlp.leftMargin = dp(8);
        fa.addView(mayus, mlp);
        paneles[0].addView(fa);
        sombra = Tema.interruptor(c, "Sombra suave");
        sombra.setOnCheckedChangeListener((b, si) -> {
            if (!sincronizando) cambiar(estilo().conSombra(si));
        });
        paneles[0].addView(sombra);

        // Color de relleno.
        paneles[1] = panel();
        color = new Tema.Muestras(c, Tema.PALETA, Tema.NOMBRES_PALETA, col -> cambiar(estilo().conColor(col)));
        paneles[1].addView(color.vista);

        // Contorno.
        paneles[2] = panel();
        contornoColor = new Tema.Muestras(c, Tema.PALETA, Tema.NOMBRES_PALETA, col -> {
            Texto.Estilo e = estilo();
            cambiar(e.conContorno(col, e.contorno > 0 ? e.contorno : 0.08f));
        });
        paneles[2].addView(contornoColor.vista);
        grosor = new Tema.Deslizador(c, "Grosor del contorno", 0, 25, null, v -> {
            Texto.Estilo e = estilo();
            if (e != null) ed().setEstiloTexto(e.conContorno(e.contornoColor, v / 100f));
        }, () -> confirmar("Contorno del texto"));
        paneles[2].addView(grosor.vista);

        // Caja de fondo.
        paneles[3] = panel();
        caja = Tema.interruptor(c, "Caja de fondo");
        caja.setOnCheckedChangeListener((b, si) -> {
            if (sincronizando) return;
            Texto.Estilo e = estilo();
            cambiar(e.conCaja(si, e.cajaColor, e.cajaRadio));
        });
        paneles[3].addView(caja);
        cajaColor = new Tema.Muestras(c, Tema.PALETA, Tema.NOMBRES_PALETA, col -> {
            Texto.Estilo e = estilo();
            cambiar(e.conCaja(true, col, e.cajaRadio));
        });
        paneles[3].addView(cajaColor.vista);
        esquinas = new Tema.Deslizador(c, "Esquinas redondeadas", 0, 100, " %", v -> {
            Texto.Estilo e = estilo();
            if (e != null) ed().setEstiloTexto(e.conCaja(e.caja, e.cajaColor, v / 100f));
        }, () -> confirmar("Caja del texto"));
        paneles[3].addView(esquinas.vista);

        mostrarPestana(-1);
        sincronizar();
        Texto.Estilo e = estilo();
        if (e != null) {
            String t = e.texto;
            boolean ejemplo = t.equals("Texto") || t.startsWith("TEXTO DE ");
            if (ejemplo) campo.selectAll();
            else campo.setSelection(campo.getText().length());
        }
        campo.post(() -> {
            campo.requestFocus();
            InputMethodManager imm = (InputMethodManager) c.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(campo, InputMethodManager.SHOW_IMPLICIT);
        });
    }

    private LinearLayout panel() {
        LinearLayout p = new LinearLayout(c);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(0, dp(6), 0, 0);
        contenido.addView(p, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return p;
    }

    /** Muestra una pestaña de estilo (-1: ninguna, para dejar sitio al teclado). */
    private void mostrarPestana(int i) {
        if (i >= 0 && i == pestana && paneles[i].getVisibility() == View.VISIBLE) i = -1;
        pestana = i;
        for (int k = 0; k < 4; k++) {
            paneles[k].setVisibility(k == i ? View.VISIBLE : View.GONE);
            Tema.marcarFicha(c, pestanas[k], k == i);
        }
        if (i >= 0) a.ocultarTeclado();
    }

    private Texto.Estilo estilo() {
        Layer l = ed().seleccionada();
        return l == null ? null : l.texto;
    }

    /** Cambio de estilo: vista previa y un paso de deshacer. */
    private void cambiar(Texto.Estilo e) {
        if (e == null) return;
        ed().setEstiloTexto(e);
        confirmar("Estilo del texto");
    }

    private void confirmar(String etiqueta) {
        if (ed().confirmar(nueva && !confirmadoAlgo ? "Añadir texto" : etiqueta)) confirmadoAlgo = true;
    }

    @Override
    public boolean requiereCapa() {
        return true;
    }

    @Override
    public void sincronizar() {
        Texto.Estilo e = estilo();
        if (e == null) return;
        sincronizando = true;
        if (!e.texto.equals(campo.getText().toString())) {
            campo.setText(e.texto);
            campo.setSelection(campo.getText().length());
        }
        for (int i = 0; i < 4; i++) Tema.marcarFicha(c, fuentes[i], e.fuente == i);
        for (int i = 0; i < 3; i++) {
            alinear[i].setImageTintList(ColorStateList.valueOf(e.alinear == i ? Tema.TURQUESA : Tema.TEXTO));
        }
        Tema.marcarFicha(c, mayus, e.mayusculas);
        sombra.setChecked(e.sombra);
        color.marcar(e.color);
        contornoColor.marcar(e.contorno > 0 ? e.contornoColor : 1);
        grosor.poner(Math.round(e.contorno * 100f));
        caja.setChecked(e.caja);
        cajaColor.marcar(e.caja ? e.cajaColor : 1);
        esquinas.poner(Math.round(e.cajaRadio * 100f));
        sincronizando = false;
    }

    @Override
    public void alCerrar() {
        Layer l = ed().seleccionada();
        if (l == null || !l.esTexto()) return;
        if (l.texto.texto.trim().isEmpty()) {
            // Un texto vacío no sirve de nada: se quita.
            ed().borrarSeleccionada();
            return;
        }
        confirmar(nueva ? "Añadir texto" : "Editar texto");
    }
}
