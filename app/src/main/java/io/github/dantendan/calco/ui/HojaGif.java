package io.github.dantendan.calco.ui;

import android.app.Activity;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import io.github.dantendan.calco.Exportador;
import io.github.dantendan.calco.ExportadorVideo;
import io.github.dantendan.calco.R;
import io.github.dantendan.calco.StickerManager;

/** Exportar un vídeo editado: GIF para compartir o sticker animado para WhatsApp. */
public final class HojaGif extends Hoja {

    private static final String[] EMOJIS = {"😂", "😍", "😮", "👍", "🎉", "😎"};

    private final Exportador exportador;
    private final SharedPreferences prefs;
    private final TextView estado;
    private final LinearLayout compartir;
    private final LinearLayout guardar;
    private final LinearLayout whatsapp;
    private final TextView paquete;
    private final TextView[] emojis;
    private int emoji;
    private String paqueteId;
    private boolean trabajando;
    private boolean cerrada;

    public HojaGif(Anfitrion anfitrion, Exportador exportador) {
        super(anfitrion, "GIF", R.drawable.ic_gif);
        this.exportador = exportador;
        prefs = c.getSharedPreferences("calco", 0);

        contenido.addView(Tema.seccion(c, "GIF para compartir"));
        TextView g = Tema.texto(c, "Hasta 6 segundos, lo que WhatsApp envía como GIF. "
                + "Lleva encima tus textos, emojis y stickers.", 13f, Tema.SUAVE);
        contenido.addView(g);
        LinearLayout fila = new LinearLayout(c);
        fila.setOrientation(LinearLayout.HORIZONTAL);
        fila.setPadding(0, dp(10), 0, 0);
        compartir = Tema.botonPrincipal(c, R.drawable.ic_compartir, "Compartir GIF", () -> hacerGif(true));
        guardar = Tema.botonSecundario(c, R.drawable.ic_guardar, "Guardar", () -> hacerGif(false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1.3f);
        lp.rightMargin = dp(10);
        fila.addView(compartir, lp);
        fila.addView(guardar, new LinearLayout.LayoutParams(0, dp(48), 1f));
        contenido.addView(fila);

        contenido.addView(Tema.seccion(c, "Sticker animado de WhatsApp"));
        contenido.addView(Tema.texto(c, "Hasta 10 segundos. La app ajusta la fluidez y la calidad "
                + "para que quepa en los 500 KB que admite WhatsApp.", 13f, Tema.SUAVE));
        emoji = Math.max(0, Math.min(EMOJIS.length - 1, prefs.getInt("gifEmoji", 0)));
        emojis = Tema.filaFichas(c, contenido, EMOJIS, k -> {
            emoji = k;
            prefs.edit().putInt("gifEmoji", k).apply();
            sincronizar();
        });
        for (int i = 0; i < emojis.length; i++) emojis[i].setContentDescription("Emoji del sticker " + EMOJIS[i]);
        paqueteId = prefs.getString("paqueteAnimado", null);
        paquete = Tema.ficha(c, "", this::elegirPaquete);
        paquete.setSingleLine(true);
        paquete.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46));
        plp.topMargin = dp(8);
        contenido.addView(paquete, plp);
        whatsapp = Tema.botonPrincipal(c, R.drawable.ic_sticker, "Añadir a WhatsApp", this::hacerSticker);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        wlp.topMargin = dp(10);
        contenido.addView(whatsapp, wlp);

        estado = Tema.texto(c, "", 13.5f, Tema.TURQUESA);
        estado.setPadding(0, dp(10), 0, 0);
        estado.setVisibility(View.GONE);
        contenido.addView(estado);
    }

    private List<StickerManager.Paquete> animados() {
        List<StickerManager.Paquete> out = new ArrayList<>();
        for (StickerManager.Paquete p : StickerManager.paquetes(c)) if (p.animado) out.add(p);
        return out;
    }

    private StickerManager.Paquete paqueteActual() {
        for (StickerManager.Paquete p : animados()) if (p.id.equals(paqueteId)) return p;
        return null;
    }

    private void elegirPaquete() {
        List<StickerManager.Paquete> ps = animados();
        String[] ops = new String[ps.size() + 1];
        for (int i = 0; i < ps.size(); i++) ops[i] = ps.get(i).nombre + " · " + ps.get(i).propios.size() + "/30";
        ops[ps.size()] = "Nuevo paquete animado…";
        Dialogos.elegir(c, "Guardar en el paquete animado", ops, i -> {
            if (i < ps.size()) {
                paqueteId = ps.get(i).id;
                prefs.edit().putString("paqueteAnimado", paqueteId).apply();
                sincronizar();
            } else {
                Dialogos.pedirTexto(c, "Nuevo paquete animado", "Mis GIF", "Crear", nombre -> {
                    try {
                        String id = StickerManager.crear(c, nombre, true);
                        if (id == null) {
                            a.aviso("Ya tienes " + StickerManager.MAX_PAQUETES + " paquetes", null, null);
                            return;
                        }
                        paqueteId = id;
                        prefs.edit().putString("paqueteAnimado", id).apply();
                        sincronizar();
                    } catch (Exception e) {
                        a.aviso("No se pudo crear el paquete", null, null);
                    }
                });
            }
        });
    }

    private void ocupado(boolean si, String texto) {
        trabajando = si;
        for (View b : new View[]{compartir, guardar, whatsapp}) {
            b.setEnabled(!si);
            b.setAlpha(si ? 0.5f : 1f);
        }
        estado.setVisibility(texto == null ? View.GONE : View.VISIBLE);
        if (texto != null) estado.setText(texto);
    }

    private void progreso(String que, int p) {
        Activity act = a.actividad();
        act.runOnUiThread(() -> {
            if (!cerrada && trabajando) estado.setText(que + " " + p + " %");
        });
    }

    private void hacerGif(boolean compartirlo) {
        if (trabajando) return;
        a.reproductor().parar();
        ocupado(true, "Creando el GIF…");
        boolean enCola = ExportadorVideo.gif(c, ed(), p -> progreso("Creando el GIF…", p), r -> {
            ocupado(false, null);
            if (r == null || r.valor == null) {
                a.aviso(r == null ? "No hay memoria para crear el GIF" : r.error, null, null);
                return;
            }
            File f = r.valor;
            if (compartirlo) {
                exportador.compartirArchivo(f, "image/gif", m -> {
                    if (m != null) a.aviso(m, null, null);
                });
            } else {
                exportador.guardarArchivo(f, "image/gif", m -> {
                    if (m != null) a.aviso(m, null, null);
                });
            }
        });
        if (!enCola) ocupado(false, null);
    }

    private void hacerSticker() {
        if (trabajando) return;
        a.reproductor().parar();
        ocupado(true, "Creando el sticker…");
        final String[] ems = {EMOJIS[emoji]};
        final StickerManager.Paquete elegido = paqueteActual();
        boolean enCola = ExportadorVideo.sticker(c, ed(), p -> progreso("Creando el sticker…", p), r -> {
            if (r == null || r.valor == null) {
                ocupado(false, null);
                a.aviso(r == null ? "No hay memoria para crear el sticker" : r.error, null, null);
                return;
            }
            byte[] webp = r.valor;
            new Thread(() -> {
                String error = null;
                StickerManager.Paquete hecho = null;
                try {
                    String id = elegido != null ? elegido.id : StickerManager.crear(c, "Mis GIF", true);
                    if (id == null) {
                        error = "Ya tienes " + StickerManager.MAX_PAQUETES + " paquetes: borra uno o elige otro";
                    } else {
                        StickerManager.anadirWebp(c, id, webp, ems, true);
                        hecho = StickerManager.paquete(c, id);
                    }
                } catch (Throwable e) {
                    error = "No se pudo guardar el sticker: " + e.getMessage();
                }
                final String err = error;
                final StickerManager.Paquete listo = hecho;
                Activity act = a.actividad();
                act.runOnUiThread(() -> {
                    ocupado(false, null);
                    if (err != null) {
                        a.aviso(err, null, null);
                        return;
                    }
                    if (listo != null) {
                        paqueteId = listo.id;
                        prefs.edit().putString("paqueteAnimado", listo.id).apply();
                    }
                    if (!cerrada) sincronizar();
                    if (act.isFinishing() || act.isDestroyed()) return;
                    if (listo == null || !StickerManager.abrirWhatsApp(act, listo)) {
                        a.aviso("Guardado en «" + (listo == null ? "Mis GIF" : listo.nombre)
                                + "». WhatsApp no está instalado", null, null);
                    }
                });
            }, "calco-sticker-video").start();
        });
        if (!enCola) ocupado(false, null);
    }

    @Override
    public void sincronizar() {
        for (int i = 0; i < emojis.length; i++) Tema.marcarFicha(c, emojis[i], i == emoji);
        StickerManager.Paquete p = paqueteActual();
        paquete.setText(p == null ? "Paquete: nuevo «Mis GIF»" : "Paquete: «" + p.nombre + "» · "
                + p.propios.size() + "/30");
        paquete.setContentDescription(paquete.getText());
    }

    @Override
    public void alCerrar() {
        cerrada = true;
    }
}
