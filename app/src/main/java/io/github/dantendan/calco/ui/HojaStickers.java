package io.github.dantendan.calco.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import io.github.dantendan.calco.R;
import io.github.dantendan.calco.StickerManager;

/**
 * Mis stickers: lista de paquetes (crear, renombrar, borrar, añadir a
 * WhatsApp) y, al abrir uno, sus stickers en rejilla para borrar los que sobren.
 */
public final class HojaStickers extends Hoja {

    private final LinearLayout cuerpo;
    private final List<Bitmap> miniaturas = new ArrayList<>();
    private final String paqueteId;

    public HojaStickers(Anfitrion anfitrion) {
        this(anfitrion, null);
    }

    private HojaStickers(Anfitrion anfitrion, String paqueteId) {
        super(anfitrion, "Mis stickers", R.drawable.ic_sticker);
        this.paqueteId = paqueteId;
        cuerpo = new LinearLayout(c);
        cuerpo.setOrientation(LinearLayout.VERTICAL);
        contenido.addView(cuerpo, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    @Override
    public void sincronizar() {
        // El contenido solo cambia al entrar o al actuar sobre un paquete.
    }

    @Override
    protected void alMostrar() {
        pintar();
    }

    private void pintar() {
        liberarMiniaturas();
        if (paqueteId == null) {
            pintarLista();
        } else {
            StickerManager.Paquete paquete = StickerManager.paquete(c, paqueteId);
            if (paquete != null) pintarPaquete(paquete);
            else cuerpo.addView(Tema.texto(c, "El paquete ya no está disponible.", 14f, Tema.SUAVE));
        }
    }

    // ------------------------------------------------------------------
    // Lista de paquetes
    // ------------------------------------------------------------------

    private void pintarLista() {
        setTitulo("Mis stickers");
        List<StickerManager.Paquete> ps = StickerManager.paquetes(c);
        if (ps.isEmpty()) {
            TextView t = Tema.texto(c, "Aún no tienes stickers. Crea uno eligiendo Sticker en Exportar.", 14f, Tema.SUAVE);
            t.setPadding(dp(4), dp(10), dp(4), dp(10));
            cuerpo.addView(t);
        }
        for (StickerManager.Paquete p : ps) cuerpo.addView(filaPaquete(p));
        LinearLayout f = new LinearLayout(c);
        f.setOrientation(LinearLayout.HORIZONTAL);
        f.setPadding(0, dp(8), 0, 0);
        LinearLayout nuevo = Tema.botonSecundario(c, R.drawable.ic_mas, "Nuevo paquete", () -> nuevo(ps.size()));
        Tema.habilitar(nuevo, ps.size() < StickerManager.MAX_PAQUETES);
        f.addView(nuevo);
        cuerpo.addView(f);
        TextView ay = Tema.texto(c, "Hasta " + StickerManager.MAX_PAQUETES + " paquetes de "
                + StickerManager.MAX_STICKERS + " stickers. WhatsApp pide al menos 3: mientras falten, "
                + "Punto completa el paquete.", 12.5f, Tema.SUAVE);
        ay.setPadding(0, dp(8), 0, 0);
        cuerpo.addView(ay);
    }

    private View filaPaquete(StickerManager.Paquete p) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackground(Tema.onda(c, Tema.PANEL2, dp(16)));
        r.setPadding(dp(10), dp(6), dp(2), dp(6));
        r.setContentDescription("Paquete " + p.nombre + ", " + p.propios.size() + " stickers");
        r.setOnClickListener(v -> a.abrirHoja(new HojaStickers(a, p.id)));
        ImageView mini = new ImageView(c);
        mini.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Bitmap b = p.propios.isEmpty() ? null : cargar(p.id, p.propios.get(0).fichero, dp(44));
        if (b != null) mini.setImageBitmap(b);
        else mini.setImageResource(R.drawable.punto_idle);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(44), dp(44));
        mlp.rightMargin = dp(12);
        r.addView(mini, mlp);
        LinearLayout tx = new LinearLayout(c);
        tx.setOrientation(LinearLayout.VERTICAL);
        TextView n = Tema.texto(c, p.nombre, 15f, Tema.TEXTO);
        n.setTypeface(Tema.medio());
        n.setSingleLine(true);
        n.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tx.addView(n);
        tx.addView(Tema.texto(c, p.propios.size() + "/" + StickerManager.MAX_STICKERS + " stickers"
                + (p.publicable() && p.propios.size() < 3 ? " · con Punto de relleno" : ""), 12.5f, Tema.SUAVE));
        r.addView(tx, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ImageView wa = Tema.botonIcono(c, R.drawable.ic_sticker, "Añadir «" + p.nombre + "» a WhatsApp",
                () -> whatsapp(p));
        Tema.habilitar(wa, p.publicable());
        r.addView(wa);
        r.addView(Tema.botonIcono(c, R.drawable.ic_editar, "Renombrar «" + p.nombre + "»", () -> renombrar(p)));
        r.addView(Tema.botonIcono(c, R.drawable.ic_borrar, "Borrar «" + p.nombre + "»", () -> borrar(p)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        r.setLayoutParams(lp);
        return r;
    }

    // ------------------------------------------------------------------
    // Un paquete
    // ------------------------------------------------------------------

    private void pintarPaquete(StickerManager.Paquete p) {
        setTitulo(p.nombre);
        LinearLayout cab = new LinearLayout(c);
        cab.setOrientation(LinearLayout.HORIZONTAL);
        cab.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout volver = Tema.botonSecundario(c, 0, "‹ Paquetes", a::cerrarHoja);
        cab.addView(volver);
        View hueco = new View(c);
        cab.addView(hueco, new LinearLayout.LayoutParams(0, 1, 1f));
        LinearLayout wa = Tema.botonPrincipal(c, R.drawable.ic_sticker, "Añadir a WhatsApp", () -> whatsapp(p));
        Tema.habilitar(wa, p.publicable());
        cab.addView(wa);
        cuerpo.addView(cab);

        TextView info = Tema.texto(c, p.propios.size() + "/" + StickerManager.MAX_STICKERS
                + " stickers. Toca uno para borrarlo.", 13f, Tema.SUAVE);
        info.setPadding(0, dp(10), 0, dp(6));
        cuerpo.addView(info);

        GridLayout g = new GridLayout(c);
        int cols = c.getResources().getConfiguration().screenWidthDp >= 480 ? 6 : 4;
        g.setColumnCount(cols);
        for (StickerManager.Sticker s : p.servidos()) {
            FrameLayout celda = new FrameLayout(c);
            celda.setBackground(Tema.redondo(Tema.PANEL2, dp(14)));
            celda.setPadding(dp(6), dp(6), dp(6), dp(6));
            ImageView iv = new ImageView(c);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Bitmap b = s.relleno ? null : cargar(p.id, s.fichero, dp(72));
            if (b != null) iv.setImageBitmap(b);
            else iv.setImageResource(s.fichero.contains("picaro") ? R.drawable.punto_picaro : R.drawable.punto_emocion);
            if (s.relleno) iv.setAlpha(0.45f);
            celda.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            TextView em = Tema.texto(c, String.join("", s.emojis), 12f, Tema.TEXTO);
            celda.addView(em, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END));
            if (s.relleno) {
                celda.setContentDescription("Relleno de Punto (se quita solo al llegar a 3 stickers)");
            } else {
                celda.setContentDescription("Sticker " + String.join(" ", s.emojis) + ". Toca para borrarlo");
                celda.setOnClickListener(v -> borrarSticker(p, s));
            }
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.height = dp(84);
            lp.setMargins(dp(3), dp(3), dp(3), dp(3));
            g.addView(celda, lp);
        }
        cuerpo.addView(g);
    }

    // ------------------------------------------------------------------
    // Acciones
    // ------------------------------------------------------------------

    private void nuevo(int n) {
        Dialogos.pedirTexto(c, "Nuevo paquete", n == 0 ? "Mis stickers" : "Mis stickers " + (n + 1), "Crear", nombre -> {
            try {
                String id = StickerManager.crear(c, nombre);
                if (id == null) a.aviso("Máximo " + StickerManager.MAX_PAQUETES + " paquetes", null, null);
                else c.getSharedPreferences("calco", 0).edit().putString("paquete", id).apply();
            } catch (Exception e) {
                a.aviso("No se pudo crear el paquete", null, null);
            }
            pintar();
        });
    }

    private void renombrar(StickerManager.Paquete p) {
        Dialogos.pedirTexto(c, "Renombrar paquete", p.nombre, "Guardar", nombre -> {
            if (!StickerManager.renombrar(c, p.id, nombre)) a.aviso("No se pudo renombrar", null, null);
            pintar();
        });
    }

    private void borrar(StickerManager.Paquete p) {
        Dialogos.confirmar(c, "¿Borrar «" + p.nombre + "»?",
                "Se borran sus " + p.propios.size() + " stickers de Calco Studio. "
                        + "Si ya estaba en WhatsApp, quítalo también allí.", "Borrar", () -> {
                    if (StickerManager.borrarPaquete(c, p.id)) a.aviso("Paquete borrado", null, null);
                    pintar();
                });
    }

    private void borrarSticker(StickerManager.Paquete p, StickerManager.Sticker s) {
        Dialogos.confirmar(c, "¿Borrar este sticker?", "Se quita del paquete «" + p.nombre + "».", "Borrar", () -> {
            if (StickerManager.borrarSticker(c, p.id, s.fichero)) a.aviso("Sticker borrado", null, null);
            pintar();
        });
    }

    private void whatsapp(StickerManager.Paquete p) {
        if (!p.publicable()) {
            a.aviso("Añade al menos un sticker a este paquete", null, null);
            return;
        }
        if (!StickerManager.abrirWhatsApp(a.actividad(), p)) a.aviso("WhatsApp no está instalado", null, null);
    }

    private Bitmap cargar(String id, String fichero, int lado) {
        File f = new File(StickerManager.carpeta(c, id), fichero);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = Math.max(1, 512 / Math.max(1, lado * 2));
        Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        if (b != null) miniaturas.add(b);
        return b;
    }

    private void liberarMiniaturas() {
        // Las vistas viejas se quitan antes de reciclar sus bitmaps.
        cuerpo.removeAllViews();
        for (Bitmap b : miniaturas) b.recycle();
        miniaturas.clear();
    }

    @Override
    public void alCerrar() {
        liberarMiniaturas();
    }
}
