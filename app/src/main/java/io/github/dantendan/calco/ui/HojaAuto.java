package io.github.dantendan.calco.ui;

import android.graphics.Bitmap;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import io.github.dantendan.calco.AutoCollage;
import io.github.dantendan.calco.Collage;
import io.github.dantendan.calco.Fotos;
import io.github.dantendan.calco.Layer;
import io.github.dantendan.calco.R;

/**
 * Carrusel del modo automático: las mejores propuestas para las fotos del
 * collage (miniaturas reales), «Ver todas», Sorpréndeme y ajustes. Tocar una
 * propuesta la aplica al instante conservando fotos y lo que se haya tocado.
 */
public final class HojaAuto extends Hoja {

    private final LinearLayout carrusel;
    private final HorizontalScrollView scroll;
    private final TextView verTodas;
    private final LinearLayout siguiente;
    private final List<View> tarjetas = new ArrayList<>();
    private List<AutoCollage.Propuesta> propuestas = new ArrayList<>();
    private Object firma;
    private boolean todas;
    private int generacion;

    public HojaAuto(Anfitrion anfitrion) {
        super(anfitrion, "Collage automático ✨", R.drawable.ic_auto);
        scroll = new HorizontalScrollView(c);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setHorizontalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(dp(32));
        carrusel = new LinearLayout(c);
        carrusel.setOrientation(LinearLayout.HORIZONTAL);
        carrusel.setPadding(0, dp(4), 0, dp(4));
        scroll.addView(carrusel);
        contenido.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout f = fila();
        f.addView(Tema.botonPrincipal(c, R.drawable.ic_dado, "Sorpréndeme", a::sorprender), peso(1f, dp(8)));
        f.addView(Tema.botonSecundario(c, R.drawable.ic_ajustes, "Ajustes",
                () -> a.abrirHoja(new HojaCollage(a))), peso(1f, 0));
        siguiente = fila();

        // «Ver todas» y la ayuda: con la hoja desplegada.
        int desde = contenido.getChildCount();
        verTodas = Tema.texto(c, "Ver todas las plantillas ▸", 14f, Tema.TURQUESA);
        verTodas.setTypeface(Tema.medio());
        verTodas.setMinHeight(dp(44));
        verTodas.setGravity(Gravity.CENTER_VERTICAL);
        verTodas.setBackground(Tema.onda(c, 0, dp(10)));
        verTodas.setOnClickListener(v -> {
            todas = !todas;
            firma = null;
            sincronizar();
            scroll.scrollTo(0, 0);
        });
        contenido.addView(verTodas);
        ayuda("Toca una propuesta para probarla: se conservan tus fotos y lo que hayas cambiado. "
                + "Toca dos veces una foto para encuadrarla, arrástrala a otro hueco para intercambiarlas "
                + "o arrastra la línea entre fotos para cambiar su tamaño.");
        desplegable("auto", desde, null);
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
    public void sincronizar() {
        Layer l = ed().collageSeleccionado();
        if (l == null) return;
        Collage k = l.collage;
        verTodas.setText(todas ? "Ver solo las mejores ▾" : "Ver todas las plantillas ▸");
        // Se recalcula si cambian las fotos o lo que conserva cada propuesta.
        int t = k.tocado;
        Object nueva = java.util.Arrays.asList(k.fotos, k.ajustes, t & ~Collage.TOCADO_ORDEN,
                (t & Collage.TOCADO_GROSOR) != 0 ? k.grosor : -1f,
                (t & Collage.TOCADO_RADIO) != 0 ? k.radio : -1f,
                (t & Collage.TOCADO_COLOR) != 0 ? (k.colorAuto ? 1 : k.color) : 0,
                (t & Collage.TOCADO_PROPORCION) != 0 ? k.proporcion : -1, todas);
        if (!nueva.equals(firma)) {
            firma = nueva;
            int libres = ed().capasLibres();
            for (Layer o : ed().documento().layers) {
                if (o.deCollage == l.id && o.esTexto() && o.textoInicial != null
                        && o.textoInicial.equals(o.texto.texto)) {
                    libres++;
                }
            }
            propuestas = todas ? AutoCollage.todas(k, libres) : AutoCollage.proponer(null, k, 5, libres);
            construir();
        }
        marcar(k);
        siguiente.removeAllViews();
        int pend = a.fotosPendientes();
        if (pend > 0) {
            siguiente.addView(Tema.botonSecundario(c, R.drawable.ic_collage,
                    "Siguiente collage (" + pend + (pend == 1 ? " foto)" : " fotos)"), a::siguienteCollage),
                    peso(1f, 0));
        }
        siguiente.setVisibility(pend > 0 ? View.VISIBLE : View.GONE);
    }

    private void construir() {
        carrusel.removeAllViews();
        tarjetas.clear();
        final int gen = ++generacion;
        int lado = dp(96);
        for (int i = 0; i < propuestas.size(); i++) {
            final int k = i;
            AutoCollage.Propuesta p = propuestas.get(i);
            LinearLayout t = new LinearLayout(c);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setGravity(Gravity.CENTER_HORIZONTAL);
            t.setPadding(dp(6), dp(6), dp(6), dp(6));
            t.setContentDescription("Propuesta " + (i + 1) + ": " + p.nombre());
            t.setOnClickListener(v -> aplicar(k));
            FrameLayout marco = new FrameLayout(c);
            marco.setBackgroundColor(Tema.NOCHE);
            marco.setClipToOutline(true);
            marco.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(View view, android.graphics.Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(10));
                }
            });
            ImageView iv = new ImageView(c);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setAdjustViewBounds(true);
            iv.setMaxWidth(lado);
            iv.setMaxHeight(lado);
            // El damero solo detrás de la miniatura: así se ve qué parte es transparente.
            iv.setBackground(Tema.damero(c));
            marco.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            t.addView(marco, new LinearLayout.LayoutParams(lado, lado));
            TextView n = Tema.texto(c, p.nombre(), 12f, Tema.TEXTO);
            n.setSingleLine(true);
            n.setEllipsize(android.text.TextUtils.TruncateAt.END);
            n.setGravity(Gravity.CENTER);
            n.setPadding(0, dp(5), 0, 0);
            t.addView(n, new LinearLayout.LayoutParams(lado, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(6);
            carrusel.addView(t, lp);
            tarjetas.add(t);
            // Miniatura real del resultado, en el hilo de fotos.
            Collage col = p.collage;
            int px = lado * 2;
            Fotos.enFondo(() -> col.miniatura(px, false), b -> {
                if (gen == generacion && b != null) iv.setImageBitmap(b);
            }, null);
        }
    }

    private void marcar(Collage k) {
        for (int i = 0; i < tarjetas.size() && i < propuestas.size(); i++) {
            boolean si = propuestas.get(i).base.plantilla == k.plantilla;
            View t = tarjetas.get(i);
            t.setBackground(si ? Tema.redondo(0x332EC4B6, dp(14), Tema.TURQUESA, dp(2))
                    : Tema.onda(c, 0, dp(14)));
            t.setSelected(si);
        }
    }

    private void aplicar(int i) {
        Layer l = ed().collageSeleccionado();
        if (l == null || i >= propuestas.size()) return;
        AutoCollage.Propuesta p = propuestas.get(i);
        if (p.base.plantilla == l.collage.plantilla && p.base.proporcion == l.collage.proporcion) return;
        ed().aplicarPlantilla(l, l.collage.conPlantilla(p.base), "Plantilla: " + p.nombre());
        a.asegurar(l.collage);
    }
}
