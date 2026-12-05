package io.github.dantendan.calco;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.content.res.AssetManager;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Stickers de WhatsApp: genera WebP de 512×512 recortados al dibujo y guarda
 * hasta {@link #MAX_PAQUETES} paquetes, que StickerContentProvider sirve.
 *
 * Disco (en files/stickers):
 *   paquetes.json          índice con el orden de los paquetes
 *   &lt;id&gt;/pack.json       nombre, versión y stickers propios del paquete
 *   &lt;id&gt;/s_*.webp        stickers propios
 *   &lt;id&gt;/base_*.webp     rellenos de Punto (solo se sirven si hay menos de 3 propios)
 *   &lt;id&gt;/tray.png        icono de bandeja de 96×96
 *
 * Toda lectura y escritura va bajo el monitor de StickerManager.class y cada
 * fichero se escribe a un .tmp y se renombra encima (atómico).
 */
public final class StickerManager {

    public static final String AUTHORITY_SUFFIX = ".stickercontentprovider";
    /** Identificador del paquete de las versiones 1.0–1.3 (se conserva al migrar). */
    public static final String ID_ANTIGUO = "calco";

    public static final int MAX_PAQUETES = 10;
    public static final int MAX_STICKERS = 30;
    public static final int MIN_STICKERS = 3;

    private static final int SIZE = 512;
    private static final int TRAY_SIZE = 96;
    private static final int MAX_STICKER_BYTES = 100 * 1024;
    /** Tope de WhatsApp para un sticker animado. */
    public static final int MAX_ANIMADO_BYTES = 500 * 1024;
    private static final int MAX_TRAY_BYTES = 50 * 1024;
    /** Contorno blanco del sticker a 512 px, como recomienda WhatsApp. */
    private static final float CONTORNO_STICKER = 8f;

    private static final Pattern ID = Pattern.compile("[a-z0-9_]{1,32}");
    private static final Pattern FICHERO = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,63}\\.(webp|png)");

    private static final String[] RELLENOS = {"base_punto_emocion.webp", "base_punto_picaro.webp"};
    private static final String[] RELLENO_EMOJI = {"🤩", "😉"};
    private static final String[] RELLENO_TEXTO = {"Punto emocionado", "Punto pícaro"};
    private static final int[] RELLENO_RAW = {R.raw.relleno_emocion, R.raw.relleno_picaro};
    private static final String TRAY = "tray.png";

    private static final String TAG = "CalcoStickers";

    /** Paquetes de las mascotas de Partida 1: Guardada, dentro de la APK (assets/stickers/<id>/). */
    public static final String[] MASCOTAS = {"m_punto", "m_kitsu", "m_raku", "m_gbo", "m_animados"};
    public static final String MARCA = "Partida 1: Guardada";
    private static final String ASSETS = "stickers";
    /** Caché de los paquetes de mascotas (inmutables: se leen una vez de la APK). */
    private static List<Paquete> mascotasCache;

    private StickerManager() {
    }

    /** Un sticker tal y como se sirve a WhatsApp. */
    public static final class Sticker {
        public final String fichero;
        public final String[] emojis;
        public final String texto;
        public final boolean relleno;

        Sticker(String fichero, String[] emojis, String texto, boolean relleno) {
            this.fichero = fichero;
            this.emojis = emojis;
            this.texto = texto;
            this.relleno = relleno;
        }
    }

    /** Resumen de un paquete. */
    public static final class Paquete {
        public final String id;
        public final String nombre;
        public final int version;
        /** Stickers propios (sin rellenos), del más nuevo al más viejo. */
        public final List<Sticker> propios;
        /** Autor («» si no se ha indicado). */
        public final String autor;
        /** Fecha de creación en ms (0 si no se sabe). */
        public final long creado;
        /** Paquete de mascota incluido en la app: no se puede cambiar ni borrar. */
        public final boolean soloLectura;
        /** Llegó en un archivo compartido: se conserva el autor original. */
        public final boolean importado;
        /** Paquete de stickers animados (WhatsApp no mezcla animados y estáticos). */
        public final boolean animado;

        Paquete(String id, String nombre, int version, List<Sticker> propios, String autor, long creado,
                boolean soloLectura, boolean importado, boolean animado) {
            this.animado = animado;
            this.id = id;
            this.nombre = nombre;
            this.version = version;
            this.propios = propios;
            this.autor = autor;
            this.creado = creado;
            this.soloLectura = soloLectura;
            this.importado = importado;
        }

        /**
         * Editor que WhatsApp muestra bajo el nombre del paquete. Solo para
         * WhatsApp en este móvil: al compartir se exporta {@link #autor} tal cual.
         */
        public String editor() {
            if (!autor.isEmpty()) return autor;
            return importado ? "Autor desconocido" : MARCA;
        }

        /** WhatsApp solo acepta paquetes con algún sticker propio (los rellenos completan hasta 3). */
        public boolean publicable() {
            return !propios.isEmpty();
        }

        public boolean lleno() {
            return propios.size() >= MAX_STICKERS;
        }

        /** Lo que se sirve: los propios y, si son menos de 3, rellenos de Punto. */
        public List<Sticker> servidos() {
            List<Sticker> out = new ArrayList<>(propios);
            for (int k = 0; k < RELLENOS.length && out.size() < MIN_STICKERS; k++) {
                out.add(new Sticker(RELLENOS[k], new String[]{RELLENO_EMOJI[k]}, RELLENO_TEXTO[k], true));
            }
            return out;
        }
    }

    public static String authority(Context context) {
        return context.getPackageName() + AUTHORITY_SUFFIX;
    }

    public static boolean idValido(String id) {
        return id != null && ID.matcher(id).matches();
    }

    public static boolean ficheroValido(String f) {
        return f != null && FICHERO.matcher(f).matches();
    }

    private static File raiz(Context c) {
        File dir = new File(c.getFilesDir(), "stickers");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    /** Carpeta de un paquete (sin comprobar que exista). */
    public static File carpeta(Context c, String id) {
        return new File(raiz(c), id);
    }

    // ------------------------------------------------------------------
    // Consultas
    // ------------------------------------------------------------------

    /** Todos los paquetes, en orden. */
    public static List<Paquete> paquetes(Context c) {
        synchronized (StickerManager.class) {
            migrar(c);
            List<Paquete> out = new ArrayList<>();
            for (String id : indice(c)) {
                Paquete p = leer(c, id);
                if (p != null) out.add(p);
            }
            return out;
        }
    }

    public static Paquete paquete(Context c, String id) {
        if (!idValido(id)) return null;
        if (esMascota(id)) {
            for (Paquete p : mascotas(c)) if (p.id.equals(id)) return p;
            return null;
        }
        synchronized (StickerManager.class) {
            migrar(c);
            if (!indice(c).contains(id)) return null;
            return leer(c, id);
        }
    }

    public static boolean esMascota(String id) {
        if (id == null) return false;
        for (String m : MASCOTAS) if (m.equals(id)) return true;
        return false;
    }

    /** Los paquetes de las mascotas, en orden. Vacío si la APK no los trae. */
    public static List<Paquete> mascotas(Context c) {
        synchronized (StickerManager.class) {
            if (mascotasCache == null) {
                List<Paquete> out = new ArrayList<>();
                AssetManager am = c.getApplicationContext().getAssets();
                for (String id : MASCOTAS) {
                    try (InputStream in = am.open(ASSETS + "/" + id + "/pack.json")) {
                        JSONObject o = new JSONObject(new String(leerTodo(in, 256 * 1024), StandardCharsets.UTF_8));
                        Paquete p = desdeJson(id, o, true, f -> true);
                        if (p != null && !p.propios.isEmpty()) out.add(p);
                    } catch (Exception e) {
                        Log.w(TAG, "paquete de mascota ilegible: " + id, e);
                    }
                }
                mascotasCache = Collections.unmodifiableList(out);
            }
            return mascotasCache;
        }
    }

    /** Todo lo que se ofrece a WhatsApp: los paquetes del usuario y los de las mascotas. */
    public static List<Paquete> todos(Context c) {
        List<Paquete> out = new ArrayList<>(paquetes(c));
        out.addAll(mascotas(c));
        return out;
    }

    /**
     * Abre un sticker o el icono de un paquete (de la APK o del disco). Null si
     * el nombre no es uno de los ficheros que sirve el paquete.
     */
    public static InputStream abrir(Context c, String id, String nombre) throws IOException {
        if (!ficheroValido(nombre)) return null;
        if (esMascota(id)) {
            Paquete p = paquete(c, id);
            if (p == null) return null;
            boolean listado = TRAY.equals(nombre);
            for (Sticker s : p.propios) if (s.fichero.equals(nombre)) listado = true;
            return listado ? c.getApplicationContext().getAssets().open(ASSETS + "/" + id + "/" + nombre) : null;
        }
        File f = ficheroServible(c, id, nombre);
        if (f == null) {
            // Los paquetes que aún no se pueden publicar también tienen miniaturas.
            if (!idValido(id) || TRAY.equals(nombre)) return null;
            f = new File(carpeta(c, id), nombre);
            if (!f.isFile()) return null;
        }
        return new java.io.FileInputStream(f);
    }

    /** Ruta del fichero dentro de los assets (para AssetManager.openFd) o null si no es de una mascota. */
    public static String rutaAsset(Context c, String id, String nombre) {
        if (!esMascota(id) || !ficheroValido(nombre)) return null;
        Paquete p = paquete(c, id);
        if (p == null) return null;
        boolean listado = TRAY.equals(nombre);
        for (Sticker s : p.propios) if (s.fichero.equals(nombre)) listado = true;
        return listado ? ASSETS + "/" + id + "/" + nombre : null;
    }

    /**
     * Fichero de un paquete que se puede servir (sticker listado o icono), con
     * la ruta canónica comprobada dentro de su carpeta. Null si no vale.
     */
    public static File ficheroServible(Context c, String id, String nombre) {
        if (!idValido(id) || !ficheroValido(nombre)) return null;
        synchronized (StickerManager.class) {
            Paquete p = paquete(c, id);
            if (p == null || !p.publicable()) return null;
            boolean listado = TRAY.equals(nombre);
            for (Sticker s : p.servidos()) if (s.fichero.equals(nombre)) listado = true;
            if (!listado) return null;
            // Sin escrituras aquí: el icono y los rellenos se generan al crear o cambiar el paquete.
            File dir = carpeta(c, id);
            File f = new File(dir, nombre);
            try {
                String base = dir.getCanonicalPath() + File.separator;
                if (!f.getCanonicalPath().startsWith(base) || !f.isFile()) return null;
            } catch (IOException e) {
                return null;
            }
            return f;
        }
    }

    public static String icono() {
        return TRAY;
    }

    // ------------------------------------------------------------------
    // Cambios
    // ------------------------------------------------------------------

    /** Crea un paquete vacío de stickers estáticos. Devuelve su id o null si ya hay 10. */
    public static String crear(Context c, String nombre) throws IOException {
        return crear(c, nombre, false);
    }

    /** Crea un paquete vacío, de stickers animados o estáticos. Devuelve su id o null si ya hay 10. */
    public static String crear(Context c, String nombre, boolean animado) throws IOException {
        synchronized (StickerManager.class) {
            migrar(c);
            List<String> ids = indice(c);
            if (ids.size() >= MAX_PAQUETES) return null;
            String id;
            int n = 0;
            do {
                id = "p" + Long.toString(System.currentTimeMillis(), 36) + (n == 0 ? "" : "_" + n);
                n++;
            } while (ids.contains(id) || carpeta(c, id).exists());
            File dir = carpeta(c, id);
            if (!dir.mkdirs() && !dir.isDirectory()) throw new IOException("no se pudo crear el paquete");
            JSONObject pack = new JSONObject();
            try {
                pack.put("nombre", limpiarNombre(nombre));
                pack.put("version", 1);
                pack.put("creado", OffsetDateTime.now().toString());
                if (animado) pack.put("animado", true);
                pack.put("stickers", new JSONArray());
            } catch (Exception e) {
                throw new IOException(e);
            }
            escribir(new File(dir, "pack.json"), pack.toString().getBytes(StandardCharsets.UTF_8));
            ids.add(id);
            guardarIndice(c, ids);
            return id;
        }
    }

    public static boolean renombrar(Context c, String id, String nombre) {
        synchronized (StickerManager.class) {
            JSONObject pack = cargarPack(c, id);
            if (pack == null) return false;
            try {
                pack.put("nombre", limpiarNombre(nombre));
                subirVersion(pack);
                escribir(new File(carpeta(c, id), "pack.json"), pack.toString().getBytes(StandardCharsets.UTF_8));
                return true;
            } catch (Exception e) {
                return false;
            }
        }
    }

    /** Borra un paquete entero (primero sale del índice: nunca se sirve a medias). */
    public static boolean borrarPaquete(Context c, String id) {
        if (!idValido(id)) return false;
        synchronized (StickerManager.class) {
            List<String> ids = indice(c);
            if (!ids.remove(id)) return false;
            try {
                guardarIndice(c, ids);
            } catch (IOException e) {
                return false;
            }
            File dir = carpeta(c, id);
            //noinspection ResultOfMethodCallIgnored
            new File(dir, "pack.json").delete();
            File[] fs = dir.listFiles();
            if (fs != null) for (File f : fs) //noinspection ResultOfMethodCallIgnored
                f.delete();
            //noinspection ResultOfMethodCallIgnored
            dir.delete();
            return true;
        }
    }

    public static boolean borrarSticker(Context c, String id, String fichero) {
        if (!ficheroValido(fichero) || fichero.startsWith("base_")) return false;
        synchronized (StickerManager.class) {
            JSONObject pack = cargarPack(c, id);
            if (pack == null) return false;
            JSONArray lista = pack.optJSONArray("stickers");
            JSONArray nueva = new JSONArray();
            boolean quitado = false;
            if (lista != null) {
                for (int i = 0; i < lista.length(); i++) {
                    JSONObject o = lista.optJSONObject(i);
                    if (o == null) continue;
                    if (fichero.equals(o.optString("file"))) {
                        quitado = true;
                        continue;
                    }
                    nueva.put(o);
                }
            }
            if (!quitado) return false;
            try {
                pack.put("stickers", nueva);
                subirVersion(pack);
                escribir(new File(carpeta(c, id), "pack.json"), pack.toString().getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                return false;
            }
            //noinspection ResultOfMethodCallIgnored
            new File(carpeta(c, id), fichero).delete();
            Paquete p = leer(c, id);
            if (p != null) hacerIcono(c, p);
            return true;
        }
    }

    /**
     * Crea el sticker del compuesto y lo añade al principio del paquete.
     * Lanza una excepción con un mensaje legible si no se puede.
     */
    public static void anadir(Context c, String id, Bitmap compuesto, String[] emojis, boolean contorno)
            throws Exception {
        anadir(c, id, compuesto, emojis, contorno, Animacion.NINGUNA);
    }

    /** Igual, con una animación ({@link Animacion}); el paquete debe ser del mismo tipo. */
    public static void anadir(Context c, String id, Bitmap compuesto, String[] emojis, boolean contorno,
                              int animacion) throws Exception {
        if (compuesto == null) throw new IOException("sin imagen");
        if (emojis == null || emojis.length < 1 || emojis.length > 3) throw new IOException("elige de 1 a 3 emojis");
        int[] bounds = alphaBounds(compuesto);
        if (bounds == null) throw new IOException("el dibujo está vacío");
        boolean animado = animacion != Animacion.NINGUNA;
        // El tipo se comprueba antes de generar (un sticker animado cuesta varios segundos).
        synchronized (StickerManager.class) {
            JSONObject previo = cargarPack(c, id);
            if (previo != null && previo.optBoolean("animado", false) != animado) {
                throw new IOException(animado ? "ese paquete es de stickers sin animación: elige uno animado"
                        : "ese paquete es de stickers animados: elige uno sin animación");
            }
        }
        byte[] webp = animado ? renderAnimado(compuesto, bounds, contorno, animacion)
                : renderSticker(compuesto, bounds, contorno);
        if (webp == null) throw new IOException("no se pudo comprimir el sticker");
        anadirWebp(c, id, webp, emojis, animado);
    }

    /** Añade un sticker ya codificado (512×512, del tipo del paquete) al principio del paquete. */
    public static void anadirWebp(Context c, String id, byte[] webp, String[] emojis, boolean animado)
            throws Exception {
        if (webp == null || webp.length > (animado ? MAX_ANIMADO_BYTES : MAX_STICKER_BYTES)) {
            throw new IOException("el sticker no cabe en el límite de WhatsApp");
        }
        if (emojis == null || emojis.length < 1 || emojis.length > 3) throw new IOException("elige de 1 a 3 emojis");
        if (animado) prepararRellenosAnimados(c);

        synchronized (StickerManager.class) {
            JSONObject pack = cargarPack(c, id);
            if (pack == null) throw new IOException("ese paquete ya no existe");
            if (pack.optBoolean("animado", false) != animado) {
                throw new IOException(animado ? "ese paquete es de stickers sin animación: elige uno animado"
                        : "ese paquete es de stickers animados: elige uno sin animación");
            }
            JSONArray lista = pack.optJSONArray("stickers");
            if (lista == null) lista = new JSONArray();
            if (lista.length() >= MAX_STICKERS) {
                throw new IOException("el paquete está lleno (" + MAX_STICKERS + "): elige o crea otro");
            }
            File dir = carpeta(c, id);
            String base = "s_" + System.currentTimeMillis();
            String fichero = base + ".webp";
            for (int n = 1; new File(dir, fichero).exists(); n++) fichero = base + "_" + n + ".webp";
            escribir(new File(dir, fichero), webp);

            JSONObject entrada = new JSONObject();
            entrada.put("file", fichero);
            JSONArray em = new JSONArray();
            for (String e : emojis) em.put(e);
            entrada.put("emojis", em);
            entrada.put("text", "Sticker de Calco Studio");
            JSONArray nueva = new JSONArray();
            nueva.put(entrada);
            for (int i = 0; i < lista.length(); i++) nueva.put(lista.get(i));
            pack.put("stickers", nueva);
            subirVersion(pack);
            escribir(new File(dir, "pack.json"), pack.toString().getBytes(StandardCharsets.UTF_8));
            Paquete p = leer(c, id);
            if (p != null) hacerIcono(c, p);
        }
    }

    // ------------------------------------------------------------------
    // WhatsApp
    // ------------------------------------------------------------------

    public static boolean whatsappInstalado(Context context) {
        for (String pkg : new String[]{"com.whatsapp", "com.whatsapp.w4b"}) {
            try {
                context.getPackageManager().getPackageInfo(pkg, 0);
                return true;
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    /** Pide a WhatsApp que añada (o actualice) un paquete. False si no está instalado. */
    public static boolean abrirWhatsApp(Activity activity, Paquete p) {
        Intent intent = new Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK");
        intent.putExtra("sticker_pack_id", p.id);
        intent.putExtra("sticker_pack_authority", authority(activity));
        intent.putExtra("sticker_pack_name", p.nombre);
        try {
            activity.startActivityForResult(intent, 200);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------
    // Disco
    // ------------------------------------------------------------------

    private static List<String> indice(Context c) {
        List<String> out = new ArrayList<>();
        File f = new File(raiz(c), "paquetes.json");
        if (f.exists()) {
            try {
                JSONObject o = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
                JSONArray a = o.getJSONArray("orden");
                for (int i = 0; i < a.length(); i++) {
                    String id = a.optString(i);
                    if (idValido(id) && !out.contains(id) && new File(carpeta(c, id), "pack.json").isFile()) {
                        out.add(id);
                    }
                }
                return out;
            } catch (Exception e) {
                // Índice dañado: se aparta (no se pisa) y se reconstruye con las carpetas que hay.
                File roto = new File(raiz(c), "paquetes.json.corrupto");
                //noinspection ResultOfMethodCallIgnored
                roto.delete();
                boolean apartado = f.renameTo(roto);
                Log.w(TAG, "paquetes.json no se puede leer; se reconstruye"
                        + (apartado ? " (copia en paquetes.json.corrupto)" : ""), e);
            }
        }
        out = escanear(c);
        if (!out.isEmpty()) {
            try {
                guardarIndice(c, out);
            } catch (IOException e) {
                Log.w(TAG, "no se pudo guardar el índice reconstruido", e);
            }
        }
        return out;
    }

    /** Paquetes que hay en disco (carpetas con un pack.json legible), «calco» primero y luego por antigüedad. */
    private static List<String> escanear(Context c) {
        List<File> dirs = new ArrayList<>();
        File[] fs = raiz(c).listFiles();
        if (fs != null) {
            for (File d : fs) {
                if (!d.isDirectory() || !idValido(d.getName())) continue;
                File pj = new File(d, "pack.json");
                if (!pj.isFile()) continue;
                try {
                    new JSONObject(new String(Files.readAllBytes(pj.toPath()), StandardCharsets.UTF_8));
                    dirs.add(d);
                } catch (Exception ignored) {
                }
            }
        }
        Collections.sort(dirs, (x, y) -> {
            if (x.getName().equals(ID_ANTIGUO)) return -1;
            if (y.getName().equals(ID_ANTIGUO)) return 1;
            return Long.compare(x.lastModified(), y.lastModified());
        });
        List<String> out = new ArrayList<>();
        for (File d : dirs) if (out.size() < MAX_PAQUETES) out.add(d.getName());
        return out;
    }

    private static void guardarIndice(Context c, List<String> ids) throws IOException {
        JSONArray a = new JSONArray();
        for (String id : ids) a.put(id);
        JSONObject o = new JSONObject();
        try {
            o.put("orden", a);
        } catch (Exception e) {
            throw new IOException(e);
        }
        escribir(new File(raiz(c), "paquetes.json"), o.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static JSONObject cargarPack(Context c, String id) {
        if (!idValido(id)) return null;
        migrar(c);
        if (!indice(c).contains(id)) return null;
        File f = new File(carpeta(c, id), "pack.json");
        try {
            return new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }

    private static Paquete leer(Context c, String id) {
        File dir = carpeta(c, id);
        File f = new File(dir, "pack.json");
        try {
            JSONObject o = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            return desdeJson(id, o, false, fichero -> new File(dir, fichero).isFile());
        } catch (Exception e) {
            return null;
        }
    }

    private static Paquete desdeJson(String id, JSONObject o, boolean soloLectura,
                                     java.util.function.Predicate<String> existe) {
        List<Sticker> propios = new ArrayList<>();
        JSONArray lista = o.optJSONArray("stickers");
        if (lista != null) {
            for (int i = 0; i < lista.length(); i++) {
                JSONObject e = lista.optJSONObject(i);
                if (e == null) continue;
                String fichero = e.optString("file", "");
                if (!ficheroValido(fichero) || fichero.startsWith("base_")) continue;
                if (!existe.test(fichero)) continue;
                propios.add(new Sticker(fichero, emojisDe(e.optJSONArray("emojis")),
                        e.optString("text", "Sticker de Calco Studio"), false));
            }
        }
        long creado = fecha(o.opt("creado"));
        // Un importado sin fecha se queda sin ella (su id es de cuando se importó, no de cuando se creó).
        if (creado == 0 && !o.optBoolean("importado", false)) creado = creadoDeducido(id, propios);
        return new Paquete(id, o.optString("nombre", "Calco"), o.optInt("version", 1), propios,
                limpiarAutor(o.optString("autor", "")), creado, soloLectura, o.optBoolean("importado", false),
                o.optBoolean("animado", false));
    }

    /** De 1 a 3 emojis cortos; si no hay ninguno válido, 🎨. */
    static String[] emojisDe(JSONArray em) {
        List<String> emojis = new ArrayList<>();
        if (em != null) for (int k = 0; k < em.length() && emojis.size() < 3; k++) {
            String s = em.optString(k, "").trim();
            if (!s.isEmpty() && s.codePointCount(0, s.length()) <= 10 && !CONTROL_EMOJI.matcher(s).find()) {
                emojis.add(s);
            }
        }
        if (emojis.isEmpty()) emojis.add("🎨");
        return emojis.toArray(new String[0]);
    }

    /** Fecha ISO-8601 (con o sin zona) o milisegundos; 0 si no vale o es absurda. */
    static long fecha(Object v) {
        long ms = 0;
        try {
            if (v instanceof Number) ms = ((Number) v).longValue();
            else if (v instanceof String && !((String) v).isEmpty()) {
                String t = (String) v;
                try {
                    ms = OffsetDateTime.parse(t).toInstant().toEpochMilli();
                } catch (Exception e) {
                    ms = Instant.parse(t).toEpochMilli();
                }
            }
        } catch (Exception ignored) {
            ms = 0;
        }
        long minimo = 1577836800000L; // 1-ene-2020
        if (ms < minimo || ms > System.currentTimeMillis() + 86400000L) return 0;
        return ms;
    }

    /** Paquetes de antes de la 1.7: la fecha sale del id («p» + ms en base 36) o del sticker más viejo. */
    private static long creadoDeducido(String id, List<Sticker> propios) {
        if (id.startsWith("p") && id.length() > 1) {
            String n = id.substring(1);
            int g = n.indexOf('_');
            if (g > 0) n = n.substring(0, g);
            try {
                long ms = fecha(Long.parseLong(n, 36));
                if (ms > 0) return ms;
            } catch (NumberFormatException ignored) {
            }
        }
        long min = 0;
        for (Sticker s : propios) {
            java.util.regex.Matcher m = Pattern.compile("s_(\\d{12,14})").matcher(s.fichero);
            if (m.find()) {
                long ms = fecha(Long.parseLong(m.group(1)));
                if (ms > 0 && (min == 0 || ms < min)) min = ms;
            }
        }
        return min;
    }

    /**
     * Controles que no deben llegar a un nombre, autor o texto: los de ASCII y C1,
     * los de dirección (bidi) y los separadores de línea. Se conservan ZWJ y los
     * selectores de variante, que forman parte de los emojis compuestos.
     */
    private static final Pattern CONTROL = Pattern.compile(
            "[\\p{Cc}\\u2028\\u2029\\u200E\\u200F\\u061C\\u202A-\\u202E\\u2066-\\u2069]");
    private static final Pattern CONTROL_EMOJI = Pattern.compile(
            "[\\p{Cc},\\u2028\\u2029\\u200E\\u200F\\u061C\\u202A-\\u202E\\u2066-\\u2069]");

    static String limpiarAutor(String n) {
        String s = n == null ? "" : CONTROL.matcher(n).replaceAll(" ").trim().replaceAll("\\s+", " ");
        if (s.codePointCount(0, s.length()) > 60) s = s.substring(0, s.offsetByCodePoints(0, 60)).trim();
        return s;
    }

    public static byte[] leerBytes(InputStream in, int max) throws IOException {
        return leerTodo(in, max);
    }

    static byte[] leerTodo(InputStream in, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            if (out.size() + n > max) throw new IOException("demasiado grande");
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    /** Guarda el autor de un paquete propio (sube la versión para que WhatsApp lo refresque). */
    public static boolean fijarAutor(Context c, String id, String autor) {
        synchronized (StickerManager.class) {
            JSONObject pack = cargarPack(c, id);
            if (pack == null) return false;
            String nuevo = limpiarAutor(autor);
            try {
                if (nuevo.equals(pack.optString("autor", ""))) return true;
                pack.put("autor", nuevo);
                if (fecha(pack.opt("creado")) == 0) {
                    Paquete p = leer(c, id);
                    long ms = p != null && p.creado > 0 ? p.creado : System.currentTimeMillis();
                    pack.put("creado", Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())
                            .toOffsetDateTime().toString());
                }
                subirVersion(pack);
                escribir(new File(carpeta(c, id), "pack.json"), pack.toString().getBytes(StandardCharsets.UTF_8));
                return true;
            } catch (Exception e) {
                return false;
            }
        }
    }

    /** Un sticker leído de un archivo compartido, ya validado. */
    public static final class Entrante {
        final byte[] webp;
        final String[] emojis;
        final String texto;

        public Entrante(byte[] webp, String[] emojis, String texto) {
            this.webp = webp;
            this.emojis = emojis;
            this.texto = texto;
        }
    }

    /**
     * Crea un paquete nuevo con stickers importados. Se escribe en una carpeta
     * temporal que solo se renombra al final, así un fallo no deja un paquete a
     * medias. Devuelve el id; lanza una excepción con un mensaje legible si no cabe.
     */
    public static String guardarImportado(Context c, String nombre, String autor, long creado,
                                          List<Entrante> stickers, byte[] tray, boolean animado)
            throws IOException {
        if (stickers.isEmpty()) throw new IOException("el paquete no tiene stickers válidos");
        if (animado && stickers.size() < MIN_STICKERS) prepararRellenosAnimados(c);
        synchronized (StickerManager.class) {
            migrar(c);
            File raiz = raiz(c);
            File[] restos = raiz.listFiles();
            if (restos != null) for (File r : restos) if (r.getName().startsWith(".tmp_")) borrarCarpeta(r);
            List<String> ids = indice(c);
            if (ids.size() >= MAX_PAQUETES) {
                throw new IOException("ya tienes " + MAX_PAQUETES + " paquetes: borra uno para importar este");
            }
            String id;
            int n = 0;
            do {
                id = "p" + Long.toString(System.currentTimeMillis(), 36) + (n == 0 ? "" : "_" + n);
                n++;
            } while (ids.contains(id) || carpeta(c, id).exists());
            File tmp = new File(raiz, ".tmp_" + id);
            borrarCarpeta(tmp);
            if (!tmp.mkdirs()) throw new IOException("no se pudo crear el paquete");
            try {
                JSONArray lista = new JSONArray();
                long t = System.currentTimeMillis();
                int total = Math.min(stickers.size(), MAX_STICKERS);
                // En el mismo orden que el archivo: quien lo recibe lo ve igual que quien lo envió.
                for (int i = 0; i < total; i++) {
                    Entrante e = stickers.get(i);
                    String fichero = "s_" + t + "_" + (i + 1) + ".webp";
                    escribir(new File(tmp, fichero), e.webp);
                    JSONObject o = new JSONObject();
                    o.put("file", fichero);
                    JSONArray em = new JSONArray();
                    for (String x : e.emojis) em.put(x);
                    o.put("emojis", em);
                    o.put("text", e.texto);
                    lista.put(o);
                }
                if (tray != null) escribir(new File(tmp, TRAY), tray);
                JSONObject pack = new JSONObject();
                pack.put("nombre", limpiarNombre(nombre));
                pack.put("version", 1);
                pack.put("autor", limpiarAutor(autor));
                if (creado > 0) {
                    pack.put("creado", Instant.ofEpochMilli(creado).atZone(java.time.ZoneId.systemDefault())
                            .toOffsetDateTime().toString());
                }
                pack.put("importado", true);
                if (animado) pack.put("animado", true);
                pack.put("stickers", lista);
                escribir(new File(tmp, "pack.json"), pack.toString().getBytes(StandardCharsets.UTF_8));
                File dir = carpeta(c, id);
                if (!tmp.renameTo(dir)) throw new IOException("no se pudo guardar el paquete");
                ids.add(id);
                guardarIndice(c, ids);
                Paquete p = leer(c, id);
                if (p != null && (tray == null || p.propios.size() < MIN_STICKERS)) hacerIcono(c, p);
                return id;
            } catch (IOException e) {
                borrarCarpeta(tmp);
                throw e;
            } catch (Exception e) {
                borrarCarpeta(tmp);
                throw new IOException("no se pudo guardar el paquete", e);
            }
        }
    }

    private static void borrarCarpeta(File d) {
        File[] fs = d.listFiles();
        if (fs != null) for (File f : fs) //noinspection ResultOfMethodCallIgnored
            f.delete();
        //noinspection ResultOfMethodCallIgnored
        d.delete();
    }

    private static void subirVersion(JSONObject pack) throws Exception {
        pack.put("version", pack.optInt("version", 1) + 1);
    }

    private static String limpiarNombre(String n) {
        String s = n == null ? "" : CONTROL.matcher(n).replaceAll(" ").trim().replaceAll("\\s+", " ");
        if (s.isEmpty()) s = "Mis stickers";
        // Se corta por puntos de código para no partir un emoji por la mitad.
        if (s.codePointCount(0, s.length()) > 60) s = s.substring(0, s.offsetByCodePoints(0, 60)).trim();
        return s;
    }

    /**
     * Migra el paquete único de 1.0–1.3 (files/stickers/pack.json y sus webp)
     * a files/stickers/calco/, conservando su identificador para que WhatsApp
     * lo reconozca. Idempotente: si se corta a medias, se termina la próxima vez.
     */
    private static void migrar(Context c) {
        File raiz = raiz(c);
        File viejo = new File(raiz, "pack.json");
        if (!viejo.isFile()) return;
        try {
            File dir = carpeta(c, ID_ANTIGUO);
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            JSONObject antiguo = new JSONObject(new String(Files.readAllBytes(viejo.toPath()), StandardCharsets.UTF_8));
            JSONArray lista = antiguo.optJSONArray("stickers");
            JSONArray nueva = new JSONArray();
            if (lista != null) {
                for (int i = 0; i < lista.length(); i++) {
                    JSONObject o = lista.optJSONObject(i);
                    if (o == null) continue;
                    String f = o.optString("file", "");
                    if (!ficheroValido(f) || f.startsWith("base_")) continue;
                    File origen = new File(raiz, f);
                    File destino = new File(dir, f);
                    if (origen.isFile() && !destino.isFile() && !origen.renameTo(destino)) {
                        // Si no se puede mover, se copia (y el original se borra al final).
                        escribir(destino, Files.readAllBytes(origen.toPath()));
                    }
                    if (origen.isFile() && !destino.isFile()) {
                        Log.w(TAG, "migración incompleta: falta " + f + "; se reintentará");
                        return;
                    }
                    if (destino.isFile()) nueva.put(o);
                }
            }
            JSONObject pack = new JSONObject();
            pack.put("nombre", "Calco");
            pack.put("version", antiguo.optInt("version", 1) + 1);
            pack.put("stickers", nueva);
            escribir(new File(dir, "pack.json"), pack.toString().getBytes(StandardCharsets.UTF_8));
            List<String> ids = indice(c);
            if (!ids.contains(ID_ANTIGUO)) ids.add(0, ID_ANTIGUO);
            guardarIndice(c, ids);
            // Lo último: borrar el paquete viejo (a partir de aquí la migración está hecha).
            //noinspection ResultOfMethodCallIgnored
            viejo.delete();
            File[] fs = raiz.listFiles();
            if (fs != null) {
                for (File f : fs) {
                    if (f.isFile() && (f.getName().endsWith(".webp") || f.getName().endsWith(".tmp"))) {
                        //noinspection ResultOfMethodCallIgnored
                        f.delete();
                    }
                }
            }
            Paquete p = leer(c, ID_ANTIGUO);
            if (p != null) hacerIcono(c, p);
        } catch (Exception ignored) {
        }
    }

    private static void asegurarRellenos(Context c, String id, boolean animado) {
        File dir = carpeta(c, id);
        for (int k = 0; k < RELLENOS.length; k++) {
            File f = new File(dir, RELLENOS[k]);
            if (f.isFile() && f.length() > 0) continue;
            // En un paquete animado los rellenos de Punto también se mueven (preparados fuera del candado).
            File cache = new File(new File(c.getFilesDir(), "rellenos_animados"), RELLENOS[k]);
            if (animado && !cache.isFile()) continue;
            try (InputStream in = animado ? new java.io.FileInputStream(cache)
                    : c.getResources().openRawResource(RELLENO_RAW[k])) {
                escribir(f, leerTodo(in, MAX_ANIMADO_BYTES));
            } catch (Exception | OutOfMemoryError ignored) {
            }
        }
    }

    /**
     * Rellenos animados de Punto, generados una vez y guardados en la caché
     * fuera del candado global (cuestan segundos). Dentro solo se copian.
     */
    static void prepararRellenosAnimados(Context c) {
        synchronized (RELLENOS_ANIMADOS) {
            File dir = new File(c.getFilesDir(), "rellenos_animados");
            for (int k = 0; k < RELLENOS.length; k++) {
                File f = new File(dir, RELLENOS[k]);
                if (f.isFile() && f.length() > 0) continue;
                try (InputStream in = c.getResources().openRawResource(RELLENO_RAW[k])) {
                    byte[] datos = leerTodo(in, 1 << 20);
                    Bitmap b = BitmapFactory.decodeByteArray(datos, 0, datos.length);
                    if (b == null) continue;
                    int[] caja = alphaBounds(b);
                    byte[] anim = caja == null ? null
                            : renderAnimado(b, caja, false, k == 0 ? Animacion.SALTO : Animacion.BALANCEO);
                    b.recycle();
                    if (anim == null) continue;
                    if (!dir.isDirectory() && !dir.mkdirs()) return;
                    escribir(f, anim);
                } catch (Exception | OutOfMemoryError ignored) {
                }
            }
        }
    }

    private static final Object RELLENOS_ANIMADOS = new Object();

    /** Sticker animado: el dibujo algo más pequeño (para moverse) y los fotogramas en WebP animado ≤500 KB. */
    private static byte[] renderAnimado(Bitmap src, int[] bounds, boolean contorno, int animacion) {
        for (float area : new float[]{Animacion.AREA, Animacion.AREA - 50f}) {
            Bitmap base = componer(src, bounds, area, contorno);
            List<Bitmap> fs = null;
            try {
                fs = Animacion.dibujar(base, animacion);
                byte[] webp = WebpAnimado.codificar(fs, Animacion.duraciones(animacion), MAX_ANIMADO_BYTES);
                if (webp != null) return webp;
            } finally {
                base.recycle();
                if (fs != null) for (Bitmap f : fs) f.recycle();
            }
        }
        return null;
    }

    /** Icono de bandeja 96×96 PNG (≤50 KB) del sticker más reciente. */
    private static void hacerIcono(Context c, Paquete p) {
        if (p.propios.size() < MIN_STICKERS) asegurarRellenos(c, p.id, p.animado);
        File dir = carpeta(c, p.id);
        try {
            Bitmap src = null;
            if (!p.propios.isEmpty()) {
                src = BitmapFactory.decodeFile(new File(dir, p.propios.get(0).fichero).getAbsolutePath());
            }
            if (src == null) src = BitmapFactory.decodeResource(c.getResources(), RELLENO_RAW[0]);
            if (src == null) return;
            Bitmap tray = Bitmap.createBitmap(TRAY_SIZE, TRAY_SIZE, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(tray);
            Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            float scale = Math.min((TRAY_SIZE - 4f) / src.getWidth(), (TRAY_SIZE - 4f) / src.getHeight());
            float dw = src.getWidth() * scale;
            float dh = src.getHeight() * scale;
            cv.drawBitmap(src, null, new RectF((TRAY_SIZE - dw) / 2f, (TRAY_SIZE - dh) / 2f,
                    (TRAY_SIZE + dw) / 2f, (TRAY_SIZE + dh) / 2f), pt);
            src.recycle();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            tray.compress(Bitmap.CompressFormat.PNG, 100, out);
            tray.recycle();
            if (out.size() <= MAX_TRAY_BYTES) escribir(new File(dir, TRAY), out.toByteArray());
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------
    // Imágenes
    // ------------------------------------------------------------------

    /** Vista previa del sticker (512×512, recortado al dibujo) o null si está vacío. */
    public static Bitmap vistaPrevia(Bitmap compuesto, boolean contorno) {
        int[] bounds = compuesto == null ? null : alphaBounds(compuesto);
        if (bounds == null) return null;
        try {
            return componer(compuesto, bounds, contorno ? 470f : 486f, contorno);
        } catch (OutOfMemoryError e) {
            // Sin memoria para el contorno: al menos la vista previa sin él.
            try {
                return contorno ? componer(compuesto, bounds, 486f, false) : null;
            } catch (OutOfMemoryError e2) {
                return null;
            }
        }
    }

    private static Bitmap componer(Bitmap src, int[] bounds, float contenido, boolean contorno) {
        Bitmap sticker = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        dibujarRecorte(new Canvas(sticker), src, bounds, contenido);
        if (!contorno) return sticker;
        try {
            return ImageEngine.efectos(sticker, CONTORNO_STICKER, 0xFFFFFFFF, 0, 0f, 0f, 0, null);
        } finally {
            sticker.recycle();
        }
    }

    static int[] alphaBounds(Bitmap bitmap) {
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        // Fila a fila: no hace falta copiar la imagen entera.
        int[] px = new int[w];
        int minX = w;
        int minY = h;
        int maxX = -1;
        int maxY = -1;
        for (int y = 0; y < h; y++) {
            bitmap.getPixels(px, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) {
                if ((px[x] >>> 24) > 8) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < 0) return null;
        return new int[]{minX, minY, maxX - minX + 1, maxY - minY + 1};
    }

    private static byte[] renderSticker(Bitmap src, int[] bounds, boolean contorno) {
        // Si el dibujo es muy grande para 100 KB, se prueba un área algo menor.
        float[] areas = contorno ? new float[]{470f, 430f, 390f, 350f} : new float[]{486f, 446f, 406f, 366f};
        for (float area : areas) {
            Bitmap sticker = componer(src, bounds, area, contorno);
            try {
                byte[] webp = comprimirWebp(sticker);
                if (webp != null) return webp;
            } finally {
                sticker.recycle();
            }
        }
        return null;
    }

    static byte[] codificarSticker(Bitmap sticker) throws IOException {
        byte[] webp = comprimirWebp(sticker);
        if (webp != null) return webp;
        int[] caja = alphaBounds(sticker);
        if (caja != null) webp = renderSticker(sticker, caja, false);
        if (webp == null) throw new IOException("No se pudo reducir el sticker a 100 KB");
        return webp;
    }

    private static byte[] comprimirWebp(Bitmap sticker) {
        for (int calidad : new int[]{92, 85, 78, 70, 60, 50}) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (sticker.compress(Bitmap.CompressFormat.WEBP, calidad, out) && out.size() <= MAX_STICKER_BYTES) {
                return out.toByteArray();
            }
        }
        return null;
    }

    private static void dibujarRecorte(Canvas canvas, Bitmap src, int[] bounds, float content) {
        Rect srcRect = new Rect(bounds[0], bounds[1], bounds[0] + bounds[2], bounds[1] + bounds[3]);
        float scale = Math.min(content / bounds[2], content / bounds[3]);
        float dw = bounds[2] * scale;
        float dh = bounds[3] * scale;
        RectF dst = new RectF((SIZE - dw) / 2f, (SIZE - dh) / 2f, (SIZE + dw) / 2f, (SIZE + dh) / 2f);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        canvas.drawBitmap(src, srcRect, dst, paint);
    }

    /** Escritura atómica: a un .tmp y después se renombra encima del destino. */
    private static void escribir(File file, byte[] data) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        File tmp = new File(parent, file.getName() + ".tmp");
        boolean hecho = false;
        try {
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(data);
                out.getFD().sync();
            }
            if (!tmp.renameTo(file)) throw new IOException("no se pudo guardar " + file.getName());
            hecho = true;
        } finally {
            if (!hecho) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
    }
}
