package io.github.dantendan.calco.ui;

import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.WeakHashMap;

import io.github.dantendan.calco.Document;
import io.github.dantendan.calco.Editor;
import io.github.dantendan.calco.Layer;
import io.github.dantendan.calco.R;

/**
 * Panel de capas: miniatura, nombre, ojo y asa para reordenar arrastrando
 * (implementación propia, sin RecyclerView). La de arriba de la lista es la
 * que se dibuja encima.
 */
public final class PanelCapas extends Hoja {

    private final LinearLayout lista;
    private final LinearLayout acciones;
    private final LinearLayout btnDuplicar;
    private final LinearLayout btnColapsar;
    private final LinearLayout btnAnadir;
    private final LinearLayout btnVaciar;
    private final LinearLayout btnStickers;
    private final WeakHashMap<Bitmap, Bitmap> miniaturas = new WeakHashMap<>();

    // Arrastre.
    private boolean arrastrando;
    private int desdeFila;
    private int haciaFila;
    private float inicioY;
    private int altoFila;

    public PanelCapas(Anfitrion anfitrion) {
        super(anfitrion, "Capas", R.drawable.ic_capas);
        lista = new LinearLayout(c);
        lista.setOrientation(LinearLayout.VERTICAL);
        contenido.addView(lista, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        acciones = new LinearLayout(c);
        acciones.setOrientation(LinearLayout.HORIZONTAL);
        acciones.setGravity(Gravity.CENTER);
        acciones.setPadding(0, dp(8), 0, 0);
        btnAnadir = Tema.botonHerramienta(c, R.drawable.ic_anadir_imagen, "Añadir", a::abrirImagen);
        btnDuplicar = Tema.botonHerramienta(c, R.drawable.ic_duplicar, "Duplicar", () -> {
            if (!ed().duplicarSeleccionada() && ed().lleno()) {
                a.aviso("Máximo " + Editor.MAX_CAPAS + " capas", null, null);
            }
        });
        btnColapsar = Tema.botonHerramienta(c, R.drawable.ic_colapsar, "Colapsar", () -> {
            ed().fusionar(si -> {
                if (si) a.aviso("Capas colapsadas en una", "DESHACER", a::deshacer);
                else a.aviso("No se pudieron colapsar las capas", null, null);
            });
        });
        btnVaciar = Tema.botonHerramienta(c, R.drawable.ic_lienzo_nuevo, "Vaciar", () -> {
            ed().vaciar();
            a.cerrarHoja();
            a.aviso("Lienzo vaciado", "DESHACER", a::deshacer);
        });
        acciones.addView(btnAnadir, peso(1f, 0));
        acciones.addView(btnDuplicar, peso(1f, 0));
        acciones.addView(btnColapsar, peso(1f, 0));
        acciones.addView(btnVaciar, peso(1f, 0));
        btnStickers = Tema.botonHerramienta(c, R.drawable.ic_sticker, "Stickers", a::mostrarStickers);
        acciones.addView(btnStickers, peso(1f, 0));
        contenido.addView(acciones, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    @Override
    public void sincronizar() {
        if (arrastrando) return;
        Document d = ed().documento();
        lista.removeAllViews();
        List<Layer> capas = d.layers;
        int n = capas.size();
        if (n == 0) {
            TextView t = Tema.texto(c, "No hay capas. Añade una imagen.", 14f, Tema.SUAVE);
            t.setPadding(dp(4), dp(12), dp(4), dp(12));
            lista.addView(t);
        }
        for (int fila = 0; fila < n; fila++) {
            int indice = n - 1 - fila;
            lista.addView(crearFila(capas.get(indice), indice, fila, indice == d.active));
        }
        Tema.habilitar(btnAnadir, !ed().lleno());
        Tema.habilitar(btnDuplicar, ed().seleccionada() != null && !ed().lleno());
        Tema.habilitar(btnColapsar, ed().visibles() > 1);
        Tema.habilitar(btnVaciar, n > 0);
        setTitulo("Capas · " + n + "/" + Editor.MAX_CAPAS);
    }

    private View crearFila(Layer l, int indice, int fila, boolean activa) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, 0, dp(2), 0);
        r.setBackground(activa
                ? Tema.redondo(Tema.PANEL2, dp(16), Tema.TURQUESA, dp(2))
                : Tema.onda(c, 0, dp(16)));
        r.setContentDescription(l.name + (activa ? ", seleccionada" : ""));
        r.setOnClickListener(v -> ed().seleccionar(indice));

        ImageView asa = Tema.icono(c, R.drawable.ic_asa, Tema.SUAVE, 24);
        asa.setScaleType(ImageView.ScaleType.CENTER);
        asa.setContentDescription("Arrastra para cambiar el orden");
        asa.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(60)));
        asa.setOnTouchListener((v, e) -> arrastre(e, fila));
        r.addView(asa);

        ImageView mini = new ImageView(c);
        mini.setScaleType(ImageView.ScaleType.FIT_CENTER);
        mini.setBackground(Tema.damero(c));
        mini.setClipToOutline(true);
        mini.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(8));
            }
        });
        Bitmap m = l.esCollage() ? miniaturaCollage(l.collage) : miniatura(l.display);
        if (l.esEmoji()) mini.setImageResource(l.emoji.recurso);
        else if (m != null) mini.setImageBitmap(m);
        if (!l.visible) mini.setAlpha(0.4f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(46), dp(46));
        mlp.rightMargin = dp(12);
        r.addView(mini, mlp);

        LinearLayout textos = new LinearLayout(c);
        textos.setOrientation(LinearLayout.VERTICAL);
        TextView nombre = Tema.texto(c, l.name, 15f, activa ? 0xFFBFF5EF : Tema.TEXTO);
        nombre.setTypeface(Tema.medio());
        nombre.setSingleLine(true);
        nombre.setEllipsize(android.text.TextUtils.TruncateAt.END);
        textos.addView(nombre);
        String sub = subtitulo(l);
        if (!sub.isEmpty()) textos.addView(Tema.texto(c, sub, 12.5f, Tema.SUAVE));
        r.addView(textos, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView ojo = Tema.botonIcono(c, l.visible ? R.drawable.ic_ojo : R.drawable.ic_ojo_tachado,
                l.visible ? "Ocultar capa" : "Mostrar capa", () -> ed().alternarVisible(indice));
        ojo.setImageTintList(ColorStateList.valueOf(l.visible ? Tema.TEXTO : Tema.SUAVE));
        r.addView(ojo);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(62));
        lp.bottomMargin = dp(4);
        r.setLayoutParams(lp);
        return r;
    }

    /** Estado de la capa en pocas palabras. */
    private static String subtitulo(Layer l) {
        if (!l.visible) return "Oculta";
        String s;
        if (l.esTexto()) {
            String t = l.texto.texto.replace('\n', ' ').trim();
            if (t.length() > 24) t = t.substring(0, 23) + "…";
            s = l.name != null && l.name.startsWith("Emoji") ? "Emoji" : "Texto · «" + t + "»";
        } else if (l.esEmoji()) {
            s = l.contorno > 0 ? "Emoji · Contorno" : "Emoji";
            if (l.sombra > 0) s += " · Sombra";
        } else if (l.esCollage()) {
            int n = l.collage.fotos.length;
            s = "Collage · " + l.collage.plantilla.nombre + " · " + n + (n == 1 ? " foto" : " fotos");
        } else if (io.github.dantendan.calco.Editor.esFranja(l)) {
            s = "Franja de color";
        } else if (l.flat) {
            s = "Capas colapsadas";
        } else {
            int nivel = Editor.nivelFondo(l);
            if (!l.removeBg) s = l.manual != null ? "Recortada a mano" : "Con fondo";
            else s = "Fondo quitado · " + (nivel > 0 ? Editor.NIVELES[nivel] : "Personalizado");
            if (l.removeBg && l.manual != null) s += " + a mano";
            if (l.lineArt) s += " · Sólo líneas";
            if (l.contorno > 0) s += " · Contorno";
        }
        if (l.opacity < 255) s += " · " + Math.round(l.opacity * 100f / 255f) + " %";
        return s;
    }

    private final WeakHashMap<io.github.dantendan.calco.Collage, Bitmap> minisCollage =
            new WeakHashMap<>();

    private Bitmap miniaturaCollage(io.github.dantendan.calco.Collage k) {
        Bitmap m = minisCollage.get(k);
        if (m == null) {
            m = k.miniatura(dp(46) * 2, false);
            if (m != null) minisCollage.put(k, m);
        }
        return m;
    }

    private Bitmap miniatura(Bitmap b) {
        if (b == null || b.isRecycled()) return null;
        Bitmap m = miniaturas.get(b);
        if (m != null && !m.isRecycled()) return m;
        int lado = dp(46) * 2;
        float s = Math.min((float) lado / b.getWidth(), (float) lado / b.getHeight());
        m = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * s)),
                Math.max(1, Math.round(b.getHeight() * s)), true);
        miniaturas.put(b, m);
        return m;
    }

    /** Arrastre desde el asa: la fila sigue al dedo y las demás le hacen hueco. */
    private boolean arrastre(MotionEvent e, int fila) {
        View v = lista.getChildAt(fila);
        if (v == null) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                arrastrando = true;
                desdeFila = haciaFila = fila;
                inicioY = e.getRawY();
                altoFila = v.getHeight() + dp(4);
                lista.getParent().requestDisallowInterceptTouchEvent(true);
                v.setTranslationZ(dp(8));
                v.setAlpha(0.92f);
                v.setBackground(Tema.redondo(Tema.PANEL2, dp(16), Tema.NARANJA, dp(2)));
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (!arrastrando) return false;
                float dy = e.getRawY() - inicioY;
                int n = lista.getChildCount();
                float min = -desdeFila * altoFila;
                float max = (n - 1 - desdeFila) * altoFila;
                dy = Math.max(min, Math.min(max, dy));
                v.setTranslationY(dy);
                int nuevo = Math.max(0, Math.min(n - 1, desdeFila + Math.round(dy / altoFila)));
                if (nuevo != haciaFila) {
                    haciaFila = nuevo;
                    for (int i = 0; i < n; i++) {
                        if (i == desdeFila) continue;
                        float t = 0;
                        if (desdeFila < haciaFila && i > desdeFila && i <= haciaFila) t = -altoFila;
                        if (desdeFila > haciaFila && i < desdeFila && i >= haciaFila) t = altoFila;
                        lista.getChildAt(i).animate().translationY(t).setDuration(120).start();
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (!arrastrando) return false;
                arrastrando = false;
                lista.getParent().requestDisallowInterceptTouchEvent(false);
                int n = lista.getChildCount();
                for (int i = 0; i < n; i++) {
                    View h = lista.getChildAt(i);
                    h.animate().cancel();
                    h.setTranslationY(0);
                    h.setTranslationZ(0);
                    h.setAlpha(1f);
                }
                boolean cambia = e.getActionMasked() == MotionEvent.ACTION_UP && haciaFila != desdeFila;
                if (cambia) {
                    // Filas de arriba abajo; capas de abajo arriba.
                    ed().moverCapa(n - 1 - desdeFila, n - 1 - haciaFila);
                } else {
                    sincronizar();
                }
                return true;
            }
        }
        return false;
    }
}
