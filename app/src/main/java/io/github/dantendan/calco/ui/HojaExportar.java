package io.github.dantendan.calco.ui;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.widget.Switch;

import java.util.ArrayList;
import java.util.List;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.dantendan.calco.Animacion;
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
    private final LinearLayout seccionSticker;
    private final Switch contorno;
    private final LinearLayout filaEmojis;
    private final TextView elegidos;
    private final TextView paquete;
    private final LinearLayout avisoFondo;
    private final List<String> emojis = new ArrayList<>();
    private String paqueteId;
    private LinearLayout botonWhatsApp;
    private boolean creando;
    /** Animación del sticker ({@link Animacion}); 0 = sin animación. */
    private int animacion;
    private final TextView[] fichasAnimacion = new TextView[Animacion.NOMBRES.length];
    private android.animation.ValueAnimator animPrevia;
    private int animPreviaTipo = Animacion.NINGUNA;
    private boolean pausada;
    private boolean cerrada;
    private final LinearLayout guardarPrincipal;
    private final LinearLayout guardarSecundario;
    private Bitmap previa;
    private int revisionPrevia;
    private boolean previaEnCurso;
    private boolean exportando;
    private int formato;

    public HojaExportar(Anfitrion anfitrion, Exportador exportador) {
        this(anfitrion, exportador, -1);
    }

    /** Con {@code formatoInicial} ≥ 0 se abre con ese formato (p. ej. el modo Sticker). */
    public HojaExportar(Anfitrion anfitrion, Exportador exportador, int formatoInicial) {
        super(anfitrion, "Exportar", R.drawable.ic_exportar);
        this.exportador = exportador;
        prefs = c.getSharedPreferences("calco", 0);
        formato = formatoInicial >= 0 ? Math.min(3, formatoInicial)
                : Math.max(0, Math.min(3, prefs.getInt("formato", Exportador.PNG)));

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

        // --- Sticker: fondo, contorno, emojis y paquete ---
        seccionSticker = new LinearLayout(c);
        seccionSticker.setOrientation(LinearLayout.VERTICAL);
        contenido.addView(seccionSticker);

        avisoFondo = new LinearLayout(c);
        avisoFondo.setOrientation(LinearLayout.HORIZONTAL);
        avisoFondo.setBaselineAligned(false);
        avisoFondo.setGravity(android.view.Gravity.CENTER_VERTICAL);
        avisoFondo.setPadding(dp(12), dp(6), dp(6), dp(6));
        avisoFondo.setBackground(Tema.redondo(0x22FF8A3D, dp(14), 0x66FF8A3D, dp(1)));
        avisoFondo.addView(Tema.icono(c, R.drawable.ic_aviso, Tema.NARANJA, 20));
        TextView af = Tema.texto(c, "La imagen conserva su fondo.", 13.5f, Tema.TEXTO);
        af.setPadding(dp(6), 0, 0, 0);
        avisoFondo.addView(af, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        avisoFondo.addView(Tema.botonSecundario(c, R.drawable.ic_recortar, "Quitar fondo",
                () -> ed().quitarFondoVisibles()));
        LinearLayout.LayoutParams aflp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aflp.topMargin = dp(10);
        seccionSticker.addView(avisoFondo, aflp);

        contorno = Tema.interruptor(c, "Contorno blanco");
        contorno.setChecked(prefs.getBoolean("stickerContorno", true));
        contorno.setOnCheckedChangeListener((b, si) -> {
            prefs.edit().putBoolean("stickerContorno", si).apply();
            actualizarPrevia();
        });
        seccionSticker.addView(contorno);

        // Animación: WhatsApp acepta stickers animados, pero en paquetes solo de animados.
        seccionSticker.addView(Tema.seccion(c, "Animación"));
        animacion = Math.max(0, Math.min(Animacion.NOMBRES.length - 1, prefs.getInt("stickerAnimacion", 0)));
        String[] et = {"No", "Latido", "Salto", "Balanceo", "Temblor", "Brillo"};
        TextView[] f1 = Tema.filaFichas(c, seccionSticker, new String[]{et[0], et[1], et[2]}, k -> elegirAnimacion(k));
        TextView[] f2 = Tema.filaFichas(c, seccionSticker, new String[]{et[3], et[4], et[5]}, k -> elegirAnimacion(k + 3));
        for (int i = 0; i < 3; i++) {
            fichasAnimacion[i] = f1[i];
            fichasAnimacion[i + 3] = f2[i];
        }
        for (int i = 0; i < fichasAnimacion.length; i++) {
            fichasAnimacion[i].setContentDescription("Animación: " + Animacion.NOMBRES[i]);
        }

        elegidos = Tema.seccion(c, "");
        seccionSticker.addView(elegidos);
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setHorizontalFadingEdgeEnabled(true);
        hs.setFadingEdgeLength(dp(32));
        filaEmojis = new LinearLayout(c);
        filaEmojis.setOrientation(LinearLayout.HORIZONTAL);
        hs.addView(filaEmojis);
        seccionSticker.addView(hs);
        for (String e : prefs.getString("stickerEmojis", "😀").split(" ")) {
            if (!e.isEmpty() && emojis.size() < 3) emojis.add(e);
        }

        seccionSticker.addView(Tema.seccion(c, "Paquete de stickers"));
        LinearLayout fp = new LinearLayout(c);
        fp.setOrientation(LinearLayout.HORIZONTAL);
        fp.setBaselineAligned(false);
        fp.setGravity(android.view.Gravity.CENTER_VERTICAL);
        paquete = Tema.ficha(c, "", this::elegirPaquete);
        paquete.setSingleLine(true);
        paquete.setEllipsize(android.text.TextUtils.TruncateAt.END);
        fp.addView(paquete, peso(1f, dp(8)));
        fp.addView(Tema.botonSecundario(c, R.drawable.ic_sticker, "Mis stickers", a::mostrarStickers));
        seccionSticker.addView(fp);
        paqueteId = prefs.getString("paquete", null);

        filaWhatsApp = fila();
        botonWhatsApp = Tema.botonPrincipal(c, R.drawable.ic_sticker, "Añadir a WhatsApp", this::anadirWhatsApp);
        filaWhatsApp.addView(botonWhatsApp, peso(1f, 0));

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
        seccionSticker.setVisibility(sticker ? View.VISIBLE : View.GONE);
        if (sticker) {
            avisoFondo.setVisibility(ed().hayFondoSinQuitar() ? View.VISIBLE : View.GONE);
            pintarEmojis();
            pintarPaquete();
            marcarAnimacion();
        }
        animarPrevia();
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
            a.pista("sticker14", "Elige 1 a 3 emojis y el paquete; WhatsApp pide al menos 3 stickers por paquete");
        }
        sincronizar();
    }

    private void actualizarPrevia() {
        revisionPrevia++;
        pedirPrevia();
        boolean transparente = formato == Exportador.PNG_TRANSPARENTE || formato == Exportador.STICKER;
        marcoPrevia.setBackground(transparente ? Tema.damero(c) : Tema.redondo(Tema.NOCHE, dp(14)));
        marcoPrevia.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(14));
            }
        });
    }

    private void pedirPrevia() {
        if (previaEnCurso || cerrada) return;
        previaEnCurso = true;
        int revision = revisionPrevia;
        boolean enCola = ed().exportar(formato, contorno.isChecked(), dp(208), bitmap -> {
            previaEnCurso = false;
            if (cerrada || revision != revisionPrevia) {
                if (bitmap != null) bitmap.recycle();
                pedirPrevia();
                return;
            }
            Bitmap vieja = previa;
            previa = bitmap;
            vistaPrevia.setImageBitmap(previa);
            if (vieja != null) vieja.recycle();
        });
        if (!enCola) previaEnCurso = false;
    }

    private void generar(boolean compartir) {
        if (exportando) {
            a.aviso("Exportando…", null, null);
            return;
        }
        exportando = true;
        boolean enCola = false;
        int elegido = formato;
        try {
            String nombre = Exportador.nombre(elegido);
            String mime = Exportador.mime(elegido);
            enCola = ed().exportar(elegido, contorno.isChecked(), Integer.MAX_VALUE, bitmap -> {
                if (bitmap == null) {
                    exportacionTerminada(elegido == Exportador.STICKER ? "No se pudo crear el sticker"
                            : "No se pudo exportar la imagen");
                    return;
                }
                boolean entregado = false;
                try {
                    if (compartir) exportador.compartir(bitmap, nombre, mime, this::exportacionTerminada);
                    else exportador.guardar(bitmap, nombre, mime, this::exportacionTerminada);
                    entregado = true;
                } finally {
                    if (!entregado) exportando = false;
                }
            });
            if (!enCola) exportacionTerminada("No se pudo exportar la imagen");
        } finally {
            if (!enCola) exportando = false;
        }
    }

    private void exportacionTerminada(String aviso) {
        exportando = false;
        if (aviso != null) a.aviso(aviso, null, null);
    }

    private void guardar() {
        generar(false);
    }

    private void compartir() {
        generar(true);
    }

    // ------------------------------------------------------------------
    // Sticker
    // ------------------------------------------------------------------

    private void pintarEmojis() {
        filaEmojis.removeAllViews();
        List<String> opciones = new ArrayList<>();
        for (String e : Emojis.SUGERIDOS) opciones.add(e);
        for (String e : emojis) if (!opciones.contains(e)) opciones.add(0, e);
        for (String e : opciones) {
            Emojis.Entrada entrada = Emojis.buscar(e);
            View t;
            boolean marcado = emojis.contains(e);
            if (entrada != null) {
                ImageView icono = new ImageView(c);
                icono.setImageResource(entrada.dibujo);
                icono.setScaleType(ImageView.ScaleType.FIT_CENTER);
                icono.setPadding(dp(9), dp(8), dp(9), dp(8));
                icono.setBackground(Tema.onda(c, marcado ? 0x332EC4B6 : Tema.PANEL2, dp(12)));
                icono.setContentDescription(entrada.nombre);
                icono.setSelected(marcado);
                icono.setOnClickListener(v -> alternarEmoji(e));
                t = icono;
            } else {
                TextView unicode = Tema.ficha(c, e, () -> alternarEmoji(e));
                unicode.setTextSize(20f);
                Tema.marcarFicha(c, unicode, marcado);
                t = unicode;
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(50), dp(46));
            lp.rightMargin = dp(6);
            filaEmojis.addView(t, lp);
        }
        TextView mas = Tema.ficha(c, "Más…", () -> Dialogos.elegirEmoji(c, e -> {
            if (!emojis.contains(e)) alternarEmoji(e);
        }));
        filaEmojis.addView(mas, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(46)));
        elegidos.setText("Emojis del sticker · " + emojis.size() + " de 3");
    }

    private void alternarEmoji(String e) {
        if (emojis.contains(e)) {
            emojis.remove(e);
        } else {
            if (emojis.size() >= 3) emojis.remove(0);
            emojis.add(e);
        }
        prefs.edit().putString("stickerEmojis", String.join(" ", emojis)).apply();
        pintarEmojis();
    }

    /** Paquetes donde cabe el sticker: animados con animación, estáticos sin ella. */
    private List<StickerManager.Paquete> compatibles() {
        List<StickerManager.Paquete> out = new ArrayList<>();
        for (StickerManager.Paquete p : StickerManager.paquetes(c)) {
            if (p.animado == (animacion != Animacion.NINGUNA)) out.add(p);
        }
        return out;
    }

    private String nombreNuevo() {
        return animacion != Animacion.NINGUNA ? "Mis stickers animados" : "Mis stickers";
    }

    private void elegirAnimacion(int k) {
        animacion = k;
        prefs.edit().putInt("stickerAnimacion", k).apply();
        marcarAnimacion();
        pintarPaquete();
        animarPrevia();
    }

    private void marcarAnimacion() {
        for (int i = 0; i < fichasAnimacion.length; i++) {
            if (fichasAnimacion[i] != null) Tema.marcarFicha(c, fichasAnimacion[i], i == animacion);
        }
    }

    /** Para la vista previa animada (hoja tapada por otra o app en segundo plano). */
    public void pararPrevia() {
        pausada = true;
        animarPrevia();
    }

    /** La vuelve a mover al volver a verse. */
    public void reanudarPrevia() {
        pausada = false;
        animarPrevia();
    }

    @Override
    protected void alOcultar() {
        pararPrevia();
    }

    @Override
    protected void alMostrar() {
        reanudarPrevia();
    }

    /** La vista previa se mueve como el sticker (el brillo se ve en el sticker final). */
    private void animarPrevia() {
        int deseado = formato == Exportador.STICKER && !cerrada && !pausada ? animacion : Animacion.NINGUNA;
        if (deseado == animPreviaTipo && (animPrevia != null || deseado == Animacion.NINGUNA)) return;
        animPreviaTipo = deseado;
        if (animPrevia != null) {
            animPrevia.cancel();
            animPrevia = null;
        }
        vistaPrevia.setScaleX(1f);
        vistaPrevia.setScaleY(1f);
        vistaPrevia.setTranslationX(0f);
        vistaPrevia.setTranslationY(0f);
        vistaPrevia.setRotation(0f);
        if (formato != Exportador.STICKER || animacion == Animacion.NINGUNA || animacion == Animacion.BRILLO
                || cerrada) return;
        final int tipo = animacion;
        int total = 0;
        for (int d : Animacion.duraciones(tipo)) total += d;
        animPrevia = android.animation.ValueAnimator.ofFloat(0f, 1f);
        animPrevia.setDuration(total);
        animPrevia.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        animPrevia.setInterpolator(new android.view.animation.LinearInterpolator());
        animPrevia.addUpdateListener(va -> {
            float t = (float) va.getAnimatedValue();
            float h = vistaPrevia.getHeight();
            float w = vistaPrevia.getWidth();
            vistaPrevia.setPivotX(w / 2f);
            vistaPrevia.setPivotY(h / 2f);
            switch (tipo) {
                case Animacion.LATIDO: {
                    float s = 1f + 0.07f * (float) Math.max(0, Math.sin(2 * Math.PI * t * 2)) * (t < 0.5f ? 1f : 0f);
                    vistaPrevia.setScaleX(s);
                    vistaPrevia.setScaleY(s);
                    break;
                }
                case Animacion.SALTO:
                    vistaPrevia.setTranslationY(-h * 0.09f * (float) Math.sin(Math.PI * t));
                    break;
                case Animacion.BALANCEO:
                    vistaPrevia.setPivotY(h * 0.88f);
                    vistaPrevia.setRotation((float) (9 * Math.sin(2 * Math.PI * t)));
                    break;
                case Animacion.TEMBLOR:
                    vistaPrevia.setTranslationX((float) Math.sin(t * 50) * dp(3));
                    vistaPrevia.setRotation((float) Math.cos(t * 37) * 2f);
                    break;
                default:
                    break;
            }
        });
        animPrevia.start();
    }

    private StickerManager.Paquete paqueteActual() {
        List<StickerManager.Paquete> ps = compatibles();
        for (StickerManager.Paquete p : ps) if (p.id.equals(paqueteId)) return p;
        return ps.isEmpty() ? null : ps.get(ps.size() - 1);
    }

    private void pintarPaquete() {
        StickerManager.Paquete p = paqueteActual();
        paquete.setText(p == null ? "Nuevo: «" + nombreNuevo() + "»"
                : "«" + p.nombre + "» · " + p.propios.size() + "/" + StickerManager.MAX_STICKERS + "");
        paquete.setContentDescription("Paquete de destino: " + (p == null ? "nuevo" : p.nombre));
    }

    private void elegirPaquete() {
        List<StickerManager.Paquete> ps = compatibles();
        String[] ops = new String[ps.size() + 1];
        for (int i = 0; i < ps.size(); i++) {
            ops[i] = ps.get(i).nombre + " (" + ps.get(i).propios.size() + "/" + StickerManager.MAX_STICKERS + ")";
        }
        ops[ps.size()] = animacion != Animacion.NINGUNA ? "Nuevo paquete animado…" : "Nuevo paquete…";
        Dialogos.elegir(c, animacion != Animacion.NINGUNA ? "Guardar en el paquete animado" : "Guardar en el paquete",
                ops, i -> {
            if (i < ps.size()) {
                usarPaquete(ps.get(i).id);
            } else {
                nuevoPaquete(StickerManager.paquetes(c).size());
            }
        });
    }

    private void nuevoPaquete(int n) {
        if (n >= StickerManager.MAX_PAQUETES) {
            a.aviso("Máximo " + StickerManager.MAX_PAQUETES + " paquetes. Borra alguno en «Mis stickers».", null, null);
            return;
        }
        final boolean animado = animacion != Animacion.NINGUNA;
        int iguales = compatibles().size();
        Dialogos.pedirTexto(c, animado ? "Nuevo paquete animado" : "Nuevo paquete",
                iguales == 0 ? nombreNuevo() : nombreNuevo() + " " + (iguales + 1), "Crear", nombre -> {
            try {
                String id = StickerManager.crear(c, nombre, animado);
                if (id != null) usarPaquete(id);
            } catch (Exception e) {
                a.aviso("No se pudo crear el paquete", null, null);
            }
        });
    }

    private void usarPaquete(String id) {
        paqueteId = id;
        prefs.edit().putString("paquete", id).apply();
        pintarPaquete();
    }

    private void anadirWhatsApp() {
        if (creando) return;
        if (emojis.isEmpty()) {
            a.aviso("Elige al menos un emoji para el sticker", null, null);
            return;
        }
        StickerManager.Paquete p = paqueteActual();
        final String idElegido = p != null ? p.id : null;
        final boolean conContorno = contorno.isChecked();
        final String[] ems = emojis.toArray(new String[0]);
        final int anim = animacion;
        ponerCreando(true);
        ed().componerSticker(composite -> {
            if (composite == null || a.actividad().isDestroyed()) {
                if (composite != null) composite.recycle();
                ponerCreando(false);
                a.aviso("No se pudo crear el sticker", null, null);
                return;
            }
            guardarEnPaquete(idElegido, conContorno, ems, composite, anim);
        });
    }

    private void guardarEnPaquete(String idElegido, boolean conContorno, String[] ems, Bitmap composite,
                                  int anim) {
        new Thread(() -> {
            String error = null;
            String id = idElegido;
            StickerManager.Paquete hecho = null;
            try {
                if (id == null) {
                    id = StickerManager.crear(c, anim != Animacion.NINGUNA ? "Mis stickers animados" : "Mis stickers",
                            anim != Animacion.NINGUNA);
                }
                if (id == null) {
                    error = "No se pudo crear el paquete";
                } else {
                    StickerManager.anadir(c, id, composite, ems, conContorno, anim);
                    hecho = StickerManager.paquete(c, id);
                }
            } catch (OutOfMemoryError e) {
                error = "No hay memoria para crear el sticker";
            } catch (Throwable e) {
                error = "No se pudo crear el sticker: " + e.getMessage();
            } finally {
                composite.recycle();
            }
            final String err = error;
            final String idFinal = id;
            final StickerManager.Paquete listo = hecho;
            a.actividad().runOnUiThread(() -> {
                ponerCreando(false);
                if (err != null) {
                    a.aviso(err, null, null);
                    return;
                }
                if (!cerrada) usarPaquete(idFinal);
                else prefs.edit().putString("paquete", idFinal).apply();
                android.app.Activity act = a.actividad();
                if (act.isFinishing() || act.isDestroyed()) return;
                if (listo == null || !StickerManager.abrirWhatsApp(a.actividad(), listo)) {
                    a.aviso("Guardado en «" + (listo == null ? "Mis stickers" : listo.nombre)
                            + "». WhatsApp no está instalado", null, null);
                }
            });
        }, "calco-sticker").start();
    }

    private void ponerCreando(boolean si) {
        creando = si;
        Tema.habilitar(botonWhatsApp, !si);
        for (int i = 0; i < botonWhatsApp.getChildCount(); i++) {
            View v = botonWhatsApp.getChildAt(i);
            if (v instanceof TextView) ((TextView) v).setText(si ? "Creando sticker…" : "Añadir a WhatsApp");
        }
    }

    @Override
    public void alCerrar() {
        cerrada = true;
        if (animPrevia != null) {
            animPrevia.cancel();
            animPrevia = null;
        }
        exportando = false;
        vistaPrevia.setImageDrawable(null);
        if (previa != null) {
            previa.recycle();
            previa = null;
        }
    }
}
