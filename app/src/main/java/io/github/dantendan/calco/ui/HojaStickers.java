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

import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;

import java.io.File;
import java.io.InputStream;
import java.text.DateFormat;
import java.util.Date;
import java.util.ArrayList;
import java.util.List;

import io.github.dantendan.calco.CompartirProvider;
import io.github.dantendan.calco.MainActivity;
import io.github.dantendan.calco.PaqueteArchivo;
import io.github.dantendan.calco.R;
import io.github.dantendan.calco.StickerManager;

/**
 * Mis stickers: los paquetes propios y los de las mascotas (añadir a WhatsApp,
 * compartir como .calcostickers, crear e importar) y, al abrir uno, sus
 * stickers en rejilla con autor y fecha; en los propios se pueden borrar,
 * renombrar o borrar el paquete entero.
 */
public final class HojaStickers extends Hoja {

    private final LinearLayout cuerpo;
    private final List<Bitmap> miniaturas = new ArrayList<>();
    private final List<android.graphics.drawable.AnimatedImageDrawable> animadas = new ArrayList<>();
    /** Celdas animadas por cargar: {ImageView, fichero}. */
    private final List<Object[]> pendientes = new ArrayList<>();
    /** Cambia al rehacer la hoja: las cargas de una versión vieja se descartan. */
    private volatile int generacion;
    private final String paqueteId;

    public HojaStickers(Anfitrion anfitrion) {
        this(anfitrion, null);
    }

    /** Abre directamente un paquete (por ejemplo, el que se acaba de importar). */
    public static HojaStickers paquete(Anfitrion anfitrion, String paqueteId) {
        return new HojaStickers(anfitrion, paqueteId);
    }

    private HojaStickers(Anfitrion anfitrion, String paqueteId) {
        super(anfitrion, "Mis stickers", R.drawable.ic_sticker);
        this.paqueteId = paqueteId;
        cuerpo = new LinearLayout(c);
        cuerpo.setOrientation(LinearLayout.VERTICAL);
        contenido.addView(cuerpo, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** True si es la lista de paquetes (no el detalle de uno). */
    public boolean esLista() {
        return paqueteId == null;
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
        cuerpo.addView(Tema.seccion(c, "Tus paquetes"));
        if (ps.isEmpty()) {
            TextView t = Tema.texto(c, "Aún no tienes stickers. Crea uno eligiendo Sticker en Exportar "
                    + "o importa un paquete que te hayan pasado.", 14f, Tema.SUAVE);
            t.setPadding(dp(4), dp(6), dp(4), dp(10));
            cuerpo.addView(t);
        }
        for (StickerManager.Paquete p : ps) cuerpo.addView(filaPaquete(p));
        LinearLayout f = new LinearLayout(c);
        f.setOrientation(LinearLayout.HORIZONTAL);
        f.setPadding(0, dp(8), 0, 0);
        boolean caben = ps.size() < StickerManager.MAX_PAQUETES;
        LinearLayout nuevo = Tema.botonSecundario(c, R.drawable.ic_mas, "Nuevo paquete", () -> nuevo(ps.size()));
        Tema.habilitar(nuevo, caben);
        f.addView(nuevo);
        View hueco = new View(c);
        f.addView(hueco, new LinearLayout.LayoutParams(dp(8), 1));
        LinearLayout importar = Tema.botonSecundario(c, R.drawable.ic_importar, "Importar", () -> {
            if (StickerManager.paquetes(c).size() >= StickerManager.MAX_PAQUETES) {
                a.aviso("Ya tienes " + StickerManager.MAX_PAQUETES + " paquetes: borra uno para importar", null, null);
            } else {
                a.importarPaquete();
            }
        });
        importar.setContentDescription("Importar un paquete de stickers (.calcostickers)");
        Tema.habilitar(importar, caben);
        f.addView(importar);
        cuerpo.addView(f);
        TextView ay = Tema.texto(c, "Hasta " + StickerManager.MAX_PAQUETES + " paquetes de "
                + StickerManager.MAX_STICKERS + " stickers. WhatsApp pide al menos 3: mientras falten, "
                + "Punto completa el paquete.", 12.5f, Tema.SUAVE);
        ay.setPadding(0, dp(8), 0, 0);
        cuerpo.addView(ay);

        List<StickerManager.Paquete> ms = StickerManager.mascotas(c);
        if (!ms.isEmpty()) {
            TextView sec = Tema.seccion(c, "Mascotas de " + StickerManager.MARCA);
            sec.setPadding(0, dp(18), 0, dp(4));
            cuerpo.addView(sec);
            for (StickerManager.Paquete p : ms) cuerpo.addView(filaPaquete(p));
        }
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
        Bitmap b = p.propios.isEmpty() ? null
                : cargar(p.id, p.propios.get(0).fichero, dp(44));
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
        String sub = p.soloLectura ? p.propios.size() + " stickers"
                : p.propios.size() + "/" + StickerManager.MAX_STICKERS + " stickers"
                + (p.publicable() && p.propios.size() < 3 ? " · con Punto de relleno" : "");
        if (p.animado) sub += " · animados";
        if (p.importado && !p.autor.isEmpty()) sub += " · de " + p.autor;
        TextView st = Tema.texto(c, sub, 12.5f, Tema.SUAVE);
        st.setSingleLine(true);
        st.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tx.addView(st);
        r.addView(tx, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ImageView wa = Tema.botonIcono(c, R.drawable.ic_sticker, "Añadir «" + p.nombre + "» a WhatsApp",
                () -> whatsapp(p));
        Tema.habilitar(wa, p.publicable());
        r.addView(wa);
        ImageView comp = Tema.botonIcono(c, R.drawable.ic_compartir, "Compartir «" + p.nombre + "»",
                () -> compartir(p));
        Tema.habilitar(comp, !p.propios.isEmpty());
        r.addView(comp);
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

        // Autor y fecha de creación.
        StringBuilder sb = new StringBuilder();
        sb.append(p.autor.isEmpty() ? (p.soloLectura ? StickerManager.MARCA : "Sin autor") : "De " + p.autor);
        if (p.creado > 0) {
            sb.append(" · creado el ").append(DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(p.creado)));
        }
        TextView autor = Tema.texto(c, sb.toString(), 13.5f, Tema.TEXTO);
        autor.setPadding(0, dp(12), 0, 0);
        cuerpo.addView(autor);

        LinearLayout acc = new LinearLayout(c);
        acc.setOrientation(LinearLayout.HORIZONTAL);
        acc.setGravity(Gravity.CENTER_VERTICAL);
        acc.setPadding(0, dp(6), 0, 0);
        LinearLayout comp = Tema.botonSecundario(c, R.drawable.ic_compartir, "Compartir", () -> compartir(p));
        Tema.habilitar(comp, !p.propios.isEmpty());
        acc.addView(comp);
        if (!p.soloLectura) {
            View h2 = new View(c);
            acc.addView(h2, new LinearLayout.LayoutParams(0, 1, 1f));
            acc.addView(Tema.botonIcono(c, R.drawable.ic_editar, "Renombrar «" + p.nombre + "»", () -> renombrar(p)));
            acc.addView(Tema.botonIcono(c, R.drawable.ic_borrar, "Borrar «" + p.nombre + "»", () -> borrar(p)));
        }
        cuerpo.addView(acc);

        TextView info = Tema.texto(c, p.soloLectura
                ? p.propios.size() + " stickers de las mascotas de " + StickerManager.MARCA + "."
                : p.propios.size() + "/" + StickerManager.MAX_STICKERS + " stickers. Toca uno para borrarlo.",
                13f, Tema.SUAVE);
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
            // Las animadas se decodifican en segundo plano (hasta 30 de 500 KB) y aparecen al estar listas.
            boolean anim = p.animado && !s.relleno && android.os.Build.VERSION.SDK_INT >= 28;
            if (anim) pendientes.add(new Object[]{iv, s.fichero});
            Bitmap b = anim || s.relleno ? null : cargar(p.id, s.fichero, dp(72));
            if (anim) iv.setImageDrawable(null);
            else if (b != null) iv.setImageBitmap(b);
            else iv.setImageResource(s.fichero.contains("picaro") ? R.drawable.punto_picaro : R.drawable.punto_emocion);
            if (s.relleno) iv.setAlpha(0.45f);
            // La imagen arriba y los emojis en su propia línea debajo, sin tapar el texto del sticker.
            FrameLayout.LayoutParams ivp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            ivp.bottomMargin = dp(17);
            celda.addView(iv, ivp);
            TextView em = Tema.texto(c, String.join("", s.emojis), 11f, Tema.TEXTO);
            em.setSingleLine(true);
            celda.addView(em, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
            if (s.relleno) {
                celda.setContentDescription("Relleno de Punto (se quita solo al llegar a 3 stickers)");
            } else if (p.soloLectura) {
                celda.setContentDescription(s.texto);
            } else {
                celda.setContentDescription("Sticker " + String.join(" ", s.emojis) + ". Toca para borrarlo");
                celda.setOnClickListener(v -> borrarSticker(p, s));
            }
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.height = dp(98);
            lp.setMargins(dp(3), dp(3), dp(3), dp(3));
            g.addView(celda, lp);
        }
        cuerpo.addView(g);
        cargarAnimadas(p.id);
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
                    if (StickerManager.borrarPaquete(c, p.id)) {
                        a.aviso("Paquete borrado", null, null);
                        // Si se borró desde su detalle, se vuelve a la lista.
                        if (paqueteId != null) {
                            a.cerrarHoja();
                            return;
                        }
                    }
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
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = Math.max(1, 512 / Math.max(1, lado * 2));
        Bitmap b = null;
        try (InputStream in = StickerManager.abrir(c, id, fichero)) {
            if (in != null) b = BitmapFactory.decodeStream(in, null, o);
        } catch (Exception ignored) {
        }
        if (b != null) miniaturas.add(b);
        return b;
    }

    /** Decodifica en un hilo las miniaturas animadas pendientes (Android 9+) y las pone al estar listas. */
    private void cargarAnimadas(String id) {
        if (pendientes.isEmpty() || android.os.Build.VERSION.SDK_INT < 28) return;
        final List<Object[]> lista = new ArrayList<>(pendientes);
        pendientes.clear();
        final int gen = generacion;
        final int lado = dp(72);
        final android.app.Activity act = a.actividad();
        new Thread(() -> {
            for (Object[] o : lista) {
                if (gen != generacion) return;
                android.graphics.drawable.Drawable d = animada(id, (String) o[1], lado);
                act.runOnUiThread(() -> {
                    if (gen != generacion) return;
                    if (d == null) {
                        // Si no se puede animar, al menos el primer fotograma (o Punto).
                        Bitmap b = cargar(id, (String) o[1], lado);
                        if (b != null) ((ImageView) o[0]).setImageBitmap(b);
                        else ((ImageView) o[0]).setImageResource(R.drawable.punto_emocion);
                        return;
                    }
                    ((ImageView) o[0]).setImageDrawable(d);
                    if (d instanceof android.graphics.drawable.AnimatedImageDrawable) {
                        ((android.graphics.drawable.AnimatedImageDrawable) d).start();
                        animadas.add((android.graphics.drawable.AnimatedImageDrawable) d);
                    }
                });
            }
        }, "miniaturas-animadas").start();
    }

    /** Miniatura animada a tamaño reducido (Android 9+, fuera del hilo principal); null si no se puede. */
    private android.graphics.drawable.Drawable animada(String id, String fichero, int lado) {
        if (android.os.Build.VERSION.SDK_INT < 28) return null;
        try (InputStream in = StickerManager.abrir(c, id, fichero)) {
            if (in == null) return null;
            byte[] datos = io.github.dantendan.calco.StickerManager.leerBytes(in, StickerManager.MAX_ANIMADO_BYTES);
            android.graphics.ImageDecoder.Source src =
                    android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(datos));
            return android.graphics.ImageDecoder.decodeDrawable(src,
                    (dec, info, s2) -> dec.setTargetSize(lado, lado));
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
    }

    /** Compartir como .calcostickers. Los paquetes propios piden antes el nombre del autor. */
    private void compartir(StickerManager.Paquete p) {
        if (p.propios.isEmpty()) {
            a.aviso("Añade al menos un sticker a este paquete", null, null);
            return;
        }
        if (p.soloLectura || p.importado) {
            enviar(p.id);
            return;
        }
        String guardado = c.getSharedPreferences("calco", 0).getString("autor", "");
        Dialogos.pedirTexto(c, "¿Quién es el autor?", p.autor.isEmpty() ? guardado : p.autor, "Compartir", autor -> {
            String limpio = autor.trim();
            if (!limpio.isEmpty()) c.getSharedPreferences("calco", 0).edit().putString("autor", limpio).apply();
            StickerManager.fijarAutor(c, p.id, limpio);
            enviar(p.id);
        });
    }

    private void enviar(String id) {
        android.app.Activity act = a.actividad();
        String version;
        try {
            version = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            version = "";
        }
        final String v = version;
        a.aviso("Preparando el paquete…", null, null);
        new Thread(() -> {
            String error = null;
            File f = null;
            StickerManager.Paquete p = StickerManager.paquete(act, id);
            try {
                if (p == null) throw new java.io.IOException("ese paquete ya no existe");
                f = PaqueteArchivo.exportar(act, p, v);
            } catch (Exception e) {
                error = e.getMessage() == null ? "no se pudo preparar el archivo" : e.getMessage();
            }
            final String err = error;
            final File archivo = f;
            act.runOnUiThread(() -> {
                if (act.isFinishing() || act.isDestroyed()) return;
                if (err != null || archivo == null || p == null) {
                    a.aviso("No se pudo compartir: " + err, null, null);
                    return;
                }
                Uri uri = CompartirProvider.uri(act, archivo.getName());
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType(PaqueteArchivo.MIME);
                send.putExtra(Intent.EXTRA_STREAM, uri);
                send.putExtra(Intent.EXTRA_SUBJECT, "Paquete de stickers «" + p.nombre + "»");
                send.putExtra(Intent.EXTRA_TEXT, "Paquete de stickers «" + p.nombre + "»"
                        + (p.autor.isEmpty() ? "" : " de " + p.autor)
                        + ". Ábrelo con Calco Studio: https://dantendan.github.io/calco-studio/");
                send.setClipData(ClipData.newUri(act.getContentResolver(), archivo.getName(), uri));
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                Intent chooser = Intent.createChooser(send, "Compartir paquete");
                chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,
                        new ComponentName[]{new ComponentName(act, MainActivity.class)});
                try {
                    act.startActivity(chooser);
                } catch (Exception e) {
                    a.aviso("No hay ninguna app para compartir", null, null);
                }
            });
        }, "CalcoCompartirPaquete").start();
    }

    private void liberarMiniaturas() {
        // Las vistas viejas se quitan antes de reciclar sus bitmaps.
        generacion++;
        pendientes.clear();
        cuerpo.removeAllViews();
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            for (android.graphics.drawable.AnimatedImageDrawable d : animadas) d.stop();
        }
        animadas.clear();
        for (Bitmap b : miniaturas) b.recycle();
        miniaturas.clear();
    }

    @Override
    public void alCerrar() {
        liberarMiniaturas();
    }
}
