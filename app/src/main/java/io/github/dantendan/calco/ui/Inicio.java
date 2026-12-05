package io.github.dantendan.calco.ui;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import io.github.dantendan.calco.Fotos;
import io.github.dantendan.calco.R;

/**
 * Pantalla de inicio: Punto, cuatro modos (Calcar, Sticker, Meme, Collage),
 * «Mis stickers» y las últimas imágenes exportadas por la app.
 *
 * Punto flota unas pocas veces y se para: una animación infinita no deja que
 * la interfaz quede «quieta» (y herramientas como {@code uiautomator dump}
 * esperan a eso). Vuelve a flotar al tocarlo o al volver a la pantalla.
 */
public final class Inicio {

    public static final String[][] MODOS = {
            {"Calcar", "Mesa de luz con rejilla"},
            {"Sticker", "Quita el fondo y a WhatsApp"},
            {"Meme", "Texto arriba y abajo"},
            {"Collage", "Varias fotos en una"},
    };
    static final int[] ICONOS = {R.drawable.ic_inicio_calcar, R.drawable.ic_inicio_sticker,
            R.drawable.ic_inicio_meme, R.drawable.ic_inicio_collage};

    /** Modo de {@link Anfitrion} de cada tarjeta. */
    public static final int[] MODO_DE = {Anfitrion.MODO_CALCAR, Anfitrion.MODO_STICKER, Anfitrion.MODO_MEME,
            Anfitrion.MODO_COLLAGE};

    public final ScrollView vista;
    private final Anfitrion a;
    private final Context c;
    private final ImageView punto;
    private final LinearLayout seccionRecientes;
    private final LinearLayout recientes;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private ObjectAnimator flota;
    private int generacion;

    public Inicio(Anfitrion anfitrion) {
        a = anfitrion;
        c = a.actividad();
        vista = new ScrollView(c);
        vista.setFillViewport(true);
        vista.setVerticalScrollBarEnabled(false);
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(20));

        LinearLayout cab = new LinearLayout(c);
        cab.setOrientation(LinearLayout.HORIZONTAL);
        cab.setGravity(Gravity.CENTER_VERTICAL);
        punto = new ImageView(c);
        punto.setImageResource(R.drawable.punto_idle);
        punto.setAdjustViewBounds(true);
        punto.setContentDescription("Punto, la mascota de Calco Studio");
        punto.setOnClickListener(v -> animar());
        cab.addView(punto, new LinearLayout.LayoutParams(dp(104), dp(114)));
        LinearLayout titulos = new LinearLayout(c);
        titulos.setOrientation(LinearLayout.VERTICAL);
        titulos.setPadding(dp(10), 0, 0, 0);
        TextView title = Tema.texto(c, "Calco Studio", 32f, Tema.CREMA);
        title.setTypeface(Tema.fuenteTitulo(c));
        titulos.addView(title);
        TextView sub = Tema.texto(c, "¿Qué quieres hacer hoy?", 15f, Tema.SUAVE);
        titulos.addView(sub);
        cab.addView(titulos);
        box.addView(cab, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        for (int fila = 0; fila < 2; fila++) {
            LinearLayout f = new LinearLayout(c);
            f.setOrientation(LinearLayout.HORIZONTAL);
            f.setBaselineAligned(false);
            for (int col = 0; col < 2; col++) {
                int i = fila * 2 + col;
                View t = tarjeta(c, ICONOS[i], MODOS[i][0], MODOS[i][1], false, () -> a.elegirModo(MODO_DE[i]));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(124), 1f);
                if (col == 0) lp.rightMargin = dp(12);
                f.addView(t, lp);
            }
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            flp.topMargin = dp(12);
            box.addView(f, flp);
        }

        // Vídeo a GIF: tarjeta ancha debajo de los cuatro modos.
        LinearLayout gif = new LinearLayout(c);
        gif.setOrientation(LinearLayout.HORIZONTAL);
        gif.setGravity(Gravity.CENTER_VERTICAL);
        gif.setPadding(dp(14), dp(10), dp(14), dp(10));
        gif.setBackground(Tema.onda(c, Tema.PANEL, dp(20)));
        gif.setContentDescription("GIF: de vídeo a GIF o sticker animado");
        gif.setOnClickListener(v -> a.abrirVideo());
        ImageView dib = new ImageView(c);
        dib.setImageResource(R.drawable.ic_inicio_gif);
        dib.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        gif.addView(dib, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout textos = new LinearLayout(c);
        textos.setOrientation(LinearLayout.VERTICAL);
        textos.setPadding(dp(12), 0, 0, 0);
        TextView gt = Tema.texto(c, "GIF", 19f, Tema.CREMA);
        gt.setTypeface(Tema.fuenteTitulo(c));
        textos.addView(gt);
        TextView gs = Tema.texto(c, "De vídeo a GIF o sticker animado, con textos y emojis", 12.5f, Tema.SUAVE);
        gs.setMaxLines(2);
        textos.addView(gs);
        gif.addView(textos, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = dp(12);
        box.addView(gif, glp);

        LinearLayout botones = new LinearLayout(c);
        botones.setOrientation(LinearLayout.HORIZONTAL);
        botones.setGravity(Gravity.CENTER);
        botones.addView(Tema.botonSecundario(c, R.drawable.ic_anadir_imagen, "Abrir imagen", a::abrirImagen));
        View hueco = new View(c);
        botones.addView(hueco, new LinearLayout.LayoutParams(dp(10), 1));
        botones.addView(Tema.botonSecundario(c, R.drawable.ic_sticker, "Mis stickers", a::mostrarStickers));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(16);
        blp.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(botones, blp);

        seccionRecientes = new LinearLayout(c);
        seccionRecientes.setOrientation(LinearLayout.VERTICAL);
        TextView tr = Tema.seccion(c, "Recientes");
        tr.setPadding(dp(2), dp(18), 0, dp(6));
        seccionRecientes.addView(tr);
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setHorizontalFadingEdgeEnabled(true);
        hs.setFadingEdgeLength(dp(24));
        recientes = new LinearLayout(c);
        recientes.setOrientation(LinearLayout.HORIZONTAL);
        hs.addView(recientes);
        seccionRecientes.addView(hs);
        seccionRecientes.setVisibility(View.GONE);
        box.addView(seccionRecientes, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams pie = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pie.topMargin = dp(12);
        box.addView(HojaLicencias.enlace(a), pie);

        vista.addView(box, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        animar();
    }

    private int dp(float v) {
        return Tema.dp(c, v);
    }

    /** Tarjeta grande de un modo (también en la hoja de modos). */
    static LinearLayout tarjeta(Context c, int icono, String titulo, String sub, boolean marcada, Runnable r) {
        LinearLayout t = new LinearLayout(c);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER_VERTICAL);
        int p = Tema.dp(c, 14);
        t.setPadding(p, Tema.dp(c, 10), p, Tema.dp(c, 10));
        t.setBackground(marcada
                ? Tema.redondo(0x332EC4B6, Tema.dp(c, 20), Tema.TURQUESA, Tema.dp(c, 2))
                : Tema.onda(c, Tema.PANEL, Tema.dp(c, 20)));
        t.setContentDescription(titulo + ": " + sub);
        t.setOnClickListener(v -> r.run());
        ImageView dibujo = new ImageView(c);
        dibujo.setImageResource(icono);
        dibujo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int lado = Tema.dp(c, 48);
        t.addView(dibujo, new LinearLayout.LayoutParams(lado, lado));
        TextView ti = Tema.texto(c, titulo, 19f, Tema.CREMA);
        ti.setTypeface(Tema.fuenteTitulo(c));
        ti.setPadding(0, Tema.dp(c, 4), 0, 0);
        t.addView(ti);
        TextView s = Tema.texto(c, sub, 12.5f, Tema.SUAVE);
        s.setMaxLines(2);
        t.addView(s);
        return t;
    }

    /** Punto flota unos segundos y se para (no deja animaciones infinitas). */
    public void animar() {
        if (flota != null && flota.isRunning()) return;
        flota = ObjectAnimator.ofFloat(punto, "translationY", 0f, -dp(8));
        flota.setDuration(1400);
        flota.setRepeatMode(ValueAnimator.REVERSE);
        flota.setRepeatCount(3);
        flota.setInterpolator(new AccelerateDecelerateInterpolator());
        flota.start();
    }

    public void parar() {
        if (flota != null) flota.cancel();
        punto.setTranslationY(0);
    }

    /**
     * Últimas imágenes que exportó la app (sus propios archivos de
     * la carpeta Calco de Imágenes). En Android 10+ no hace falta permiso. En Android 8-9 se
     * usa el permiso de escritura que la app ya pide para guardar (incluye la
     * lectura); si aún no se ha concedido, no hay Recientes.
     */
    public void refrescarRecientes() {
        final int gen = ++generacion;
        final ContentResolver cr = c.getContentResolver();
        final boolean nuevo = Build.VERSION.SDK_INT >= 29;
        if (!nuevo && c.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            seccionRecientes.setVisibility(View.GONE);
            return;
        }
        new Thread(() -> {
            List<Uri> uris = new ArrayList<>();
            List<Bitmap> minis = new ArrayList<>();
            try {
                Uri base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
                String sel;
                String[] args;
                if (nuevo) {
                    sel = MediaStore.Images.Media.RELATIVE_PATH + " LIKE ?";
                    args = new String[]{"Pictures/Calco%"};
                } else {
                    sel = MediaStore.Images.Media.DATA + " LIKE ?";
                    args = new String[]{"%/Pictures/Calco/%"};
                }
                try (Cursor q = cr.query(base, new String[]{MediaStore.Images.Media._ID}, sel, args,
                        MediaStore.Images.Media.DATE_ADDED + " DESC")) {
                    while (q != null && q.moveToNext() && uris.size() < 12) {
                        uris.add(ContentUris.withAppendedId(base, q.getLong(0)));
                    }
                }
                int lado = dp(76) * 2;
                for (Uri u : uris) {
                    Bitmap b = null;
                    try {
                        if (nuevo) b = cr.loadThumbnail(u, new Size(lado, lado), null);
                        else b = Fotos.decodificar(cr, u, lado, null);
                    } catch (Throwable ignored) {
                    }
                    minis.add(b);
                }
            } catch (Throwable ignored) {
            }
            ui.post(() -> {
                if (gen != generacion) {
                    // Una consulta más nueva ya va a pintar: estas miniaturas sobran.
                    for (Bitmap b : minis) if (b != null) b.recycle();
                    return;
                }
                pintarRecientes(uris, minis);
            });
        }, "calco-recientes").start();
    }

    /** Miniaturas pintadas ahora (se reciclan al sustituirlas). */
    private final List<Bitmap> pintadas = new ArrayList<>();

    private void pintarRecientes(List<Uri> uris, List<Bitmap> minis) {
        recientes.removeAllViews();
        for (Bitmap b : pintadas) b.recycle();
        pintadas.clear();
        for (Bitmap b : minis) if (b != null) pintadas.add(b);
        int n = 0;
        for (int i = 0; i < uris.size(); i++) {
            Bitmap b = minis.get(i);
            if (b == null) continue;
            final Uri u = uris.get(i);
            ImageView iv = new ImageView(c);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setImageBitmap(b);
            iv.setBackground(Tema.damero(c));
            iv.setClipToOutline(true);
            iv.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(View view, android.graphics.Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(12));
                }
            });
            iv.setContentDescription("Abrir imagen reciente " + (n + 1));
            iv.setForeground(Tema.onda(c, 0, dp(12)));
            iv.setOnClickListener(v -> a.abrirUri(u));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(76), dp(76));
            lp.rightMargin = dp(8);
            recientes.addView(iv, lp);
            n++;
        }
        seccionRecientes.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
    }
}
