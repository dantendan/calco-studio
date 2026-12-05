package io.github.dantendan.calco.ui;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.dantendan.calco.Document;
import io.github.dantendan.calco.Exportador;
import io.github.dantendan.calco.R;
import io.github.dantendan.calco.StickerManager;

/**
 * Exportar: vista previa, formato (PNG · Transparente · JPG · Sticker) y las
 * acciones Guardar en galería, Compartir… y, con Sticker, Añadir a WhatsApp.
 */
public final class HojaExportar extends Hoja {

    private static final String[] FORMATOS = {"PNG", "Transparente", "JPG", "Sticker"};
    private static final String[] DESCRIPCION = {
            "PNG con el fondo del lienzo",
            "PNG sin fondo, con transparencia",
            "JPG con fondo, más ligero",
            "Sticker de 512×512 recortado al dibujo"
    };

    private final Exportador exportador;
    private final SharedPreferences prefs;
    private final ImageView vistaPrevia;
    private final FrameLayout marcoPrevia;
    private final TextView[] fichas = new TextView[4];
    private final TextView descripcion;
    private final LinearLayout filaWhatsApp;
    private final LinearLayout guardarPrincipal;
    private final LinearLayout guardarSecundario;
    private Bitmap previa;
    private int formato;

    public HojaExportar(Anfitrion anfitrion, Exportador exportador) {
        super(anfitrion, "Exportar", R.drawable.ic_exportar);
        this.exportador = exportador;
        prefs = c.getSharedPreferences("calco", 0);
        formato = Math.max(0, Math.min(3, prefs.getInt("formato", Exportador.PNG)));

        LinearLayout arriba = new LinearLayout(c);
        arriba.setOrientation(LinearLayout.HORIZONTAL);
        arriba.setPadding(0, dp(4), 0, 0);

        marcoPrevia = new FrameLayout(c);
        marcoPrevia.setClipToOutline(true);
        marcoPrevia.setBackground(Tema.redondo(Tema.NOCHE, dp(14)));
        vistaPrevia = new ImageView(c);
        vistaPrevia.setScaleType(ImageView.ScaleType.FIT_CENTER);
        vistaPrevia.setContentDescription("Vista previa");
        marcoPrevia.addView(vistaPrevia, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(104), dp(104));
        plp.rightMargin = dp(10);
        arriba.addView(marcoPrevia, plp);

        LinearLayout rejilla = new LinearLayout(c);
        rejilla.setOrientation(LinearLayout.VERTICAL);
        for (int filaN = 0; filaN < 2; filaN++) {
            LinearLayout f = new LinearLayout(c);
            f.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < 2; col++) {
                final int i = filaN * 2 + col;
                fichas[i] = Tema.ficha(c, FORMATOS[i], () -> elegir(i));
                fichas[i].setSingleLine(true);
                fichas[i].setTextSize(13f);
                fichas[i].setPadding(dp(4), 0, dp(4), 0);
                LinearLayout.LayoutParams lp = peso(1f, col == 0 ? dp(8) : 0);
                lp.height = dp(46);
                f.addView(fichas[i], lp);
            }
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (filaN == 0) flp.bottomMargin = dp(8);
            rejilla.addView(f, flp);
        }
        arriba.addView(rejilla, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        contenido.addView(arriba);

        descripcion = Tema.texto(c, "", 13f, Tema.SUAVE);
        descripcion.setPadding(0, dp(10), 0, 0);
        contenido.addView(descripcion);

        filaWhatsApp = fila();
        filaWhatsApp.addView(Tema.botonPrincipal(c, R.drawable.ic_sticker, "Añadir a WhatsApp",
                this::anadirWhatsApp), peso(1f, 0));

        LinearLayout acciones = fila();
        guardarPrincipal = Tema.botonPrincipal(c, R.drawable.ic_guardar, "Guardar", this::guardar);
        guardarSecundario = Tema.botonSecundario(c, R.drawable.ic_guardar, "Guardar", this::guardar);
        acciones.addView(guardarPrincipal, peso(1f, dp(10)));
        acciones.addView(guardarSecundario, peso(1f, dp(10)));
        acciones.addView(Tema.botonSecundario(c, R.drawable.ic_compartir, "Compartir…", this::compartir),
                peso(1f, 0));
    }

    @Override
    public void sincronizar() {
        for (int i = 0; i < 4; i++) Tema.marcarFicha(c, fichas[i], i == formato);
        descripcion.setText(textoDescripcion());
        boolean sticker = formato == Exportador.STICKER;
        filaWhatsApp.setVisibility(sticker ? View.VISIBLE : View.GONE);
        // Con Sticker el botón principal es «Añadir a WhatsApp» y «Guardar» pasa a secundario.
        guardarPrincipal.setVisibility(sticker ? View.GONE : View.VISIBLE);
        guardarSecundario.setVisibility(sticker ? View.VISIBLE : View.GONE);
        actualizarPrevia();
    }

    private String textoDescripcion() {
        Document d = ed().documento();
        String s = DESCRIPCION[formato];
        if (formato != Exportador.STICKER && d.width > 0) s += " · " + d.width + "×" + d.height;
        return s;
    }

    private void elegir(int f) {
        formato = f;
        prefs.edit().putInt("formato", f).apply();
        if (f == Exportador.STICKER) {
            a.pista("sticker", "Los stickers se añaden al paquete «Calco» de WhatsApp");
        }
        sincronizar();
    }

    private void actualizarPrevia() {
        Bitmap full = Exportador.render(a.lienzo(), formato);
        Bitmap vieja = previa;
        previa = null;
        if (full != null) {
            int lado = dp(104) * 2;
            float s = Math.min(1f, Math.min((float) lado / full.getWidth(), (float) lado / full.getHeight()));
            if (s < 1f) {
                previa = Bitmap.createScaledBitmap(full, Math.max(1, Math.round(full.getWidth() * s)),
                        Math.max(1, Math.round(full.getHeight() * s)), true);
                full.recycle();
            } else {
                previa = full;
            }
        }
        vistaPrevia.setImageBitmap(previa);
        if (vieja != null) vieja.recycle();
        boolean transparente = formato == Exportador.PNG_TRANSPARENTE || formato == Exportador.STICKER;
        marcoPrevia.setBackground(transparente ? Tema.damero(c) : Tema.redondo(Tema.NOCHE, dp(14)));
        marcoPrevia.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(14));
            }
        });
    }

    private Bitmap generar() {
        Bitmap b = Exportador.render(a.lienzo(), formato);
        if (b == null) a.aviso(formato == Exportador.STICKER ? "El dibujo está vacío" : "No hay nada visible", null, null);
        return b;
    }

    private void guardar() {
        Bitmap b = generar();
        if (b == null) return;
        exportador.guardar(b, Exportador.nombre(formato), Exportador.mime(formato), t -> a.aviso(t, null, null));
    }

    private void compartir() {
        Bitmap b = generar();
        if (b == null) return;
        String error = exportador.compartir(b, Exportador.nombre(formato), Exportador.mime(formato));
        if (error != null) a.aviso(error, null, null);
    }

    private void anadirWhatsApp() {
        Bitmap composite = a.lienzo().renderComposite(false, true, false);
        if (composite == null) return;
        try {
            StickerManager.addSticker(c, composite);
            if (!StickerManager.openWhatsApp(a.actividad())) {
                a.aviso("Guardado en el paquete «Calco», pero WhatsApp no está instalado", null, null);
            }
        } catch (Exception e) {
            a.aviso("No se pudo crear el sticker: " + e.getMessage(), null, null);
        } finally {
            composite.recycle();
        }
    }

    @Override
    public void alCerrar() {
        vistaPrevia.setImageDrawable(null);
        if (previa != null) {
            previa.recycle();
            previa = null;
        }
    }
}
