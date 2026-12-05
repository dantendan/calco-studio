package io.github.dantendan.calco.ui;

import android.content.Context;
import android.view.Gravity;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Consumer;

/** Pestañas y rejilla del catálogo, compartidas con el diálogo de WhatsApp. */
final class SelectorEmoji extends LinearLayout {
    private final TextView titulo;
    private final GridLayout rejilla;
    private final ImageView[] pestanas = new ImageView[Emojis.CATEGORIAS.length];
    private final Consumer<Emojis.Entrada> elegir;
    private final int columnas;

    SelectorEmoji(Context c, int columnas, Consumer<Emojis.Entrada> elegir) {
        super(c);
        this.columnas = columnas;
        this.elegir = elegir;
        setOrientation(VERTICAL);
        LinearLayout fila = new LinearLayout(c);
        for (int i = 0; i < pestanas.length; i++) {
            final int indice = i;
            Emojis.Categoria categoria = Emojis.CATEGORIAS[i];
            ImageView tab = Tema.botonIcono(c, categoria.icono, categoria.nombre, () -> mostrar(indice));
            tab.setTooltipText(categoria.nombre);
            pestanas[i] = tab;
            fila.addView(tab, new LayoutParams(0, Tema.dp(c, 44), 1f));
        }
        addView(fila);
        titulo = Tema.seccion(c, "");
        addView(titulo);
        rejilla = new GridLayout(c);
        rejilla.setColumnCount(columnas);
        addView(rejilla);
        mostrar(0);
    }

    private void mostrar(int indice) {
        Context c = getContext();
        Emojis.Categoria categoria = Emojis.CATEGORIAS[indice];
        for (int i = 0; i < pestanas.length; i++) {
            ImageView tab = pestanas[i];
            tab.setSelected(i == indice);
            tab.setImageTintList(android.content.res.ColorStateList.valueOf(
                    i == indice ? Tema.TURQUESA : Tema.SUAVE));
            tab.setBackground(Tema.onda(c, i == indice ? Tema.PANEL2 : 0, Tema.dp(c, 10)));
        }
        titulo.setText(categoria.nombre);
        rejilla.removeAllViews();
        for (int i = 0; i < categoria.entradas.length; i++) {
            Emojis.Entrada entrada = categoria.entradas[i];
            ImageView imagen = new ImageView(c);
            imagen.setImageResource(entrada.dibujo);
            imagen.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int p = Tema.dp(c, 8);
            imagen.setPadding(p, p, p, p);
            imagen.setBackground(Tema.onda(c, 0, Tema.dp(c, 10)));
            imagen.setContentDescription(entrada.nombre);
            imagen.setOnClickListener(v -> elegir.accept(entrada));
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                    GridLayout.spec(i / columnas), GridLayout.spec(i % columnas, 1f));
            lp.width = 0;
            lp.height = Tema.dp(c, 50);
            lp.setGravity(Gravity.FILL);
            rejilla.addView(imagen, lp);
        }
    }
}
