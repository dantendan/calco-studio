package io.github.dantendan.calco;

import android.content.Context;
import android.database.Cursor;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Archivo de paquete de stickers de Calco Studio (.calcostickers).
 *
 * Es un zip con:
 *   pack.json    {"formato": "calco-stickers", "version_formato": 1, "nombre", "autor",
 *                 "creado" (ISO-8601 con zona), "exportado", "app",
 *                 "stickers": [{"file", "emojis": [1-3], "text"}], "icono": "tray.png"}
 *   tray.png     icono del paquete, 96×96
 *   NN.webp      los stickers, 512×512, ≤100 KB
 *   title.txt y author.txt, para que también lo lean las apps de «.wastickers».
 *
 * Al importar se acepta también un .wastickers (title.txt, author.txt, webp).
 * El archivo llega de fuera: todo se lee con topes de tamaño, los nombres se
 * validan con una lista cerrada y el id del paquete nuevo lo genera la app.
 */
public final class PaqueteArchivo {

    public static final String EXTENSION = ".calcostickers";
    public static final String MIME = "application/vnd.calco-studio.stickers+zip";
    public static final String FORMATO = "calco-stickers";
    public static final int VERSION_FORMATO = 1;

    // 30 stickers animados de hasta 500 KB caben de sobra.
    private static final int MAX_ARCHIVO = 16 * 1024 * 1024;
    private static final int MAX_ENTRADAS = 80;
    private static final int MAX_WEBP = StickerManager.MAX_ANIMADO_BYTES;
    private static final int MAX_WEBP_ESTATICO = 100 * 1024;
    private static final int MAX_PNG = 50 * 1024;
    private static final int MAX_JSON = 64 * 1024;
    private static final int MAX_TXT = 1024;
    /** Tope de bytes descomprimidos, incluidas las entradas que se ignoran (zips «bomba»). */
    private static final long MAX_DESCOMPRIMIDO = 20L * 1024 * 1024;

    private PaqueteArchivo() {
    }

    // ------------------------------------------------------------------
    // Exportar
    // ------------------------------------------------------------------

    /**
     * Escribe el paquete en la carpeta de compartir y devuelve el fichero.
     * {@code autor} solo se usa si el paquete no tiene uno (los importados y las
     * mascotas conservan el suyo).
     */
    public static File exportar(Context c, StickerManager.Paquete p, String version) throws IOException {
        if (p.propios.isEmpty()) throw new IOException("el paquete está vacío");
        File dir = CompartirProvider.carpeta(c);
        Exportador.limpiarCompartidos(dir);
        // Nombre libre (otra app puede estar leyendo aún un archivo anterior con el mismo nombre).
        File destino = Exportador.reservarCompartido(dir, nombreArchivo(p.nombre));
        File tmp = new File(dir, destino.getName() + ".tmp");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(tmp))) {
            JSONObject o = new JSONObject();
            o.put("formato", FORMATO);
            o.put("version_formato", VERSION_FORMATO);
            o.put("nombre", p.nombre);
            // El autor tal cual (vacío si no se indicó): nunca se rellena con la marca.
            o.put("autor", p.autor);
            if (p.creado > 0) o.put("creado", iso(p.creado));
            o.put("exportado", OffsetDateTime.now().toString());
            o.put("app", "Calco Studio " + version);
            o.put("icono", "tray.png");
            if (p.animado) o.put("animado", true);
            JSONArray lista = new JSONArray();
            // En el orden en que se ven en la app; al importarlo se conserva.
            int total = p.propios.size();
            for (int k = 0, n = 1; k < total; k++, n++) {
                StickerManager.Sticker s = p.propios.get(k);
                String nombre = String.format(java.util.Locale.ROOT, "%02d.webp", n);
                byte[] datos = leer(c, p.id, s.fichero, MAX_WEBP);
                if (datos == null) continue;
                entrada(zip, nombre, datos);
                JSONObject e = new JSONObject();
                e.put("file", nombre);
                JSONArray em = new JSONArray();
                for (String x : s.emojis) em.put(x);
                e.put("emojis", em);
                e.put("text", s.texto);
                lista.put(e);
            }
            if (lista.length() == 0) throw new IOException("no se pudo leer ningún sticker");
            o.put("stickers", lista);
            byte[] tray = leer(c, p.id, StickerManager.icono(), MAX_PNG);
            if (tray != null) entrada(zip, "tray.png", tray);
            entrada(zip, "title.txt", p.nombre.getBytes(StandardCharsets.UTF_8));
            if (!p.autor.isEmpty()) entrada(zip, "author.txt", p.autor.getBytes(StandardCharsets.UTF_8));
            // El manifiesto va al final porque necesita la lista ya filtrada.
            entrada(zip, "pack.json", o.toString(1).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw e;
        } catch (Exception e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("no se pudo preparar el archivo", e);
        }
        //noinspection ResultOfMethodCallIgnored
        destino.delete();
        if (!tmp.renameTo(destino)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("no se pudo preparar el archivo");
        }
        return destino;
    }

    /** Nombre ASCII seguro para CompartirProvider: «Mis stickers» → Mis_stickers.calcostickers. */
    static String nombreArchivo(String nombre) {
        String s = Normalizer.normalize(nombre == null ? "" : nombre, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replaceAll("[^A-Za-z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
        if (s.length() > 40) s = s.substring(0, 40).replaceAll("_+$", "");
        if (s.isEmpty()) s = "Paquete";
        return s + EXTENSION;
    }

    private static String iso(long ms) {
        return Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toOffsetDateTime().toString();
    }

    private static byte[] leer(Context c, String id, String fichero, int max) {
        try (InputStream in = StickerManager.abrir(c, id, fichero)) {
            return in == null ? null : StickerManager.leerTodo(in, max);
        } catch (IOException e) {
            return null;
        }
    }

    private static void entrada(ZipOutputStream zip, String nombre, byte[] datos) throws IOException {
        zip.putNextEntry(new ZipEntry(nombre));
        zip.write(datos);
        zip.closeEntry();
    }

    // ------------------------------------------------------------------
    // Importar
    // ------------------------------------------------------------------

    /** Resultado de una importación. */
    public static final class Importado {
        public final String id;
        public final String nombre;
        public final String autor;
        public final int stickers;
        public final int descartados;

        Importado(String id, String nombre, String autor, int stickers, int descartados) {
            this.id = id;
            this.nombre = nombre;
            this.autor = autor;
            this.stickers = stickers;
            this.descartados = descartados;
        }
    }

    /** ¿Parece un paquete por su tipo o su nombre? (Para no tratarlo como imagen.) */
    public static boolean pareceArchivo(Context c, Uri uri, String tipoIntent) {
        String tipo = tipoIntent;
        if (tipo == null || tipo.isEmpty() || "*/*".equals(tipo)) {
            try {
                tipo = c.getContentResolver().getType(uri);
            } catch (Exception ignored) {
                tipo = null;
            }
        }
        if (tipo != null && tipo.startsWith("image/")) return false;
        if (tipo != null && (MIME.equals(tipo) || tipo.contains("zip") || tipo.contains("wastickers"))) return true;
        // Tipo genérico (octet-stream o ninguno): solo por la extensión del nombre; si no, se trata
        // como imagen, como antes. (Consulta ligera al proveedor: solo el nombre visible.)
        String n = nombreMostrado(c, uri).toLowerCase(java.util.Locale.ROOT);
        return n.endsWith(EXTENSION) || n.endsWith(".wastickers") || n.endsWith(".zip");
    }

    private static String nombreMostrado(Context c, Uri uri) {
        try (Cursor cur = c.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (cur != null && cur.moveToFirst() && !cur.isNull(0)) return cur.getString(0);
        } catch (Exception ignored) {
        }
        String last = uri.getLastPathSegment();
        return last == null ? "" : last;
    }

    /** Lee, valida y guarda el paquete. Lanza IOException con un mensaje para el usuario. */
    public static Importado importar(Context c, Uri uri) throws IOException {
        Map<String, byte[]> ficheros = new HashMap<>();
        try (InputStream raw = c.getContentResolver().openInputStream(uri)) {
            if (raw == null) throw new IOException("no se pudo abrir el archivo");
            BufferedInputStream in = new BufferedInputStream(new Tope(raw, MAX_ARCHIVO));
            in.mark(4);
            byte[] cab = new byte[4];
            int leidos = 0;
            while (leidos < 4) {
                int n = in.read(cab, leidos, 4 - leidos);
                if (n < 0) break;
                leidos += n;
            }
            if (leidos < 4 || cab[0] != 'P' || cab[1] != 'K' || cab[2] != 3 || cab[3] != 4) {
                throw new IOException("ese archivo no es un paquete de stickers");
            }
            in.reset();
            try (ZipInputStream zip = new ZipInputStream(in)) {
                ZipEntry e;
                int entradas = 0;
                long descomprimido = 0;
                byte[] buf = new byte[16384];
                while ((e = zip.getNextEntry()) != null) {
                    if (++entradas > MAX_ENTRADAS) throw new IOException("el archivo tiene demasiados ficheros");
                    String nombre = e.getName();
                    // Solo ficheros sueltos con nombres sencillos: nada de rutas («../», carpetas…).
                    int max = e.isDirectory() || nombre.contains("/") || nombre.contains("\\") ? 0 : limite(nombre);
                    if (max == 0) {
                        // Lo que se ignora también se descomprime al saltarlo: se cuenta con el mismo tope.
                        int n;
                        while ((n = zip.read(buf)) > 0) {
                            descomprimido += n;
                            if (descomprimido > MAX_DESCOMPRIMIDO) throw new IOException("demasiado grande");
                        }
                        continue;
                    }
                    if (ficheros.containsKey(nombre)) throw new IOException("el archivo está dañado");
                    byte[] datos = StickerManager.leerTodo(zip, max);
                    descomprimido += datos.length;
                    if (descomprimido > MAX_DESCOMPRIMIDO) throw new IOException("demasiado grande");
                    ficheros.put(nombre, datos);
                }
            }
        } catch (IOException e) {
            if (e.getMessage() != null && e.getMessage().equals("demasiado grande")) {
                throw new IOException("el archivo es demasiado grande para ser un paquete de stickers");
            }
            if (e instanceof java.util.zip.ZipException) throw new IOException("el archivo está dañado");
            throw e;
        } catch (SecurityException e) {
            throw new IOException("no se pudo abrir el archivo");
        }

        String nombre;
        String autor;
        long creado;
        boolean animado;
        List<StickerManager.Entrante> stickers = new ArrayList<>();
        int descartados = 0;
        byte[] manifiesto = ficheros.get("pack.json");
        if (manifiesto != null) {
            JSONObject o;
            try {
                o = new JSONObject(new String(manifiesto, StandardCharsets.UTF_8));
            } catch (Exception e) {
                throw new IOException("el archivo está dañado");
            }
            if (!FORMATO.equals(o.optString("formato"))) throw new IOException("ese archivo no es un paquete de Calco Studio");
            if (o.optInt("version_formato", 1) > VERSION_FORMATO) {
                throw new IOException("el paquete es de una versión más nueva de Calco Studio: actualiza la app");
            }
            nombre = o.optString("nombre", "");
            autor = o.optString("autor", "");
            animado = o.optBoolean("animado", false);
            creado = StickerManager.fecha(o.opt("creado"));
            JSONArray lista = o.optJSONArray("stickers");
            if (lista != null) {
                for (int i = 0; i < lista.length(); i++) {
                    JSONObject s = lista.optJSONObject(i);
                    if (s == null) continue;
                    byte[] w = ficheros.get(s.optString("file", ""));
                    if (stickers.size() >= StickerManager.MAX_STICKERS || !webpValido(w, animado)) {
                        descartados++;
                        continue;
                    }
                    String texto = StickerManager.limpiarAutor(s.optString("text", ""));
                    stickers.add(new StickerManager.Entrante(w, StickerManager.emojisDe(s.optJSONArray("emojis")),
                            texto.isEmpty() ? "Sticker de Calco Studio" : texto));
                }
            }
        } else {
            // .wastickers: title.txt, author.txt y los webp (sin emojis: se pone 🎨).
            nombre = texto(ficheros.get("title.txt"));
            autor = texto(ficheros.get("author.txt"));
            creado = 0;
            List<String> nombres = new ArrayList<>(ficheros.keySet());
            // Sin manifiesto: el tipo lo marca el primer sticker (WhatsApp no mezcla animados y estáticos).
            animado = false;
            // Orden natural (2.webp antes que 10.webp).
            java.util.Collections.sort(nombres, (x, y) -> x.length() != y.length()
                    ? Integer.compare(x.length(), y.length()) : x.compareTo(y));
            for (String n : nombres) {
                if (!n.toLowerCase(java.util.Locale.ROOT).endsWith(".webp")) continue;
                byte[] w = ficheros.get(n);
                if (stickers.isEmpty() && w != null) animado = WebpAnimado.esAnimado(w);
                if (stickers.size() >= StickerManager.MAX_STICKERS || !webpValido(w, animado)) {
                    descartados++;
                    continue;
                }
                stickers.add(new StickerManager.Entrante(w, new String[]{"🎨"}, "Sticker"));
            }
            if (stickers.isEmpty()) throw new IOException("ese archivo no es un paquete de stickers");
        }
        if (stickers.isEmpty()) throw new IOException("el paquete no tiene stickers válidos (512×512, ≤100 KB)");
        byte[] tray = ficheros.get("tray.png");
        if (!pngValido(tray)) tray = null;
        if (nombre.trim().isEmpty()) nombre = "Paquete importado";
        String id = StickerManager.guardarImportado(c, nombre, autor, creado, stickers, tray, animado);
        StickerManager.Paquete p = StickerManager.paquete(c, id);
        return new Importado(id, p != null ? p.nombre : nombre, p != null ? p.autor : autor,
                stickers.size(), descartados);
    }

    /** Tope por fichero según el nombre; 0 = se ignora. */
    private static int limite(String nombre) {
        String n = nombre.toLowerCase(java.util.Locale.ROOT);
        if (n.equals("pack.json")) return MAX_JSON;
        if (n.equals("title.txt") || n.equals("author.txt")) return MAX_TXT;
        if (!StickerManager.ficheroValido(nombre)) return 0;
        if (n.endsWith(".webp")) return MAX_WEBP;
        if (n.equals("tray.png")) return MAX_PNG;
        return 0;
    }

    private static String texto(byte[] b) {
        return b == null ? "" : new String(b, StandardCharsets.UTF_8).trim();
    }

    /**
     * WebP de 512×512 (lo que pide WhatsApp) del tipo del paquete: animado de
     * hasta 500 KB o estático de hasta 100 KB. Solo se leen las dimensiones.
     */
    private static boolean webpValido(byte[] b, boolean animado) {
        if (b == null || b.length < 16 || b.length > (animado ? MAX_WEBP : MAX_WEBP_ESTATICO)) return false;
        if (WebpAnimado.esAnimado(b) != animado) return false;
        if (b[0] != 'R' || b[1] != 'I' || b[2] != 'F' || b[3] != 'F'
                || b[8] != 'W' || b[9] != 'E' || b[10] != 'B' || b[11] != 'P') return false;
        if (animado) {
            // Lienzo de la cabecera VP8X (Android 8 no lee el tamaño de un WebP animado con BitmapFactory).
            if (b.length < 30) return false;
            int w = 1 + ((b[24] & 0xFF) | (b[25] & 0xFF) << 8 | (b[26] & 0xFF) << 16);
            int h = 1 + ((b[27] & 0xFF) | (b[28] & 0xFF) << 8 | (b[29] & 0xFF) << 16);
            return w == 512 && h == 512 && animacionValida(b);
        }
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(b, 0, b.length, o);
        return o.outWidth == 512 && o.outHeight == 512;
    }

    /** Recorre los trozos: al menos un fotograma, cada uno ≥8 ms y en total ≤10 s (lo que pide WhatsApp). */
    private static boolean animacionValida(byte[] b) {
        int p = 12;
        int fotogramas = 0;
        long total = 0;
        while (p + 8 <= b.length) {
            int n = (b[p + 4] & 0xFF) | (b[p + 5] & 0xFF) << 8 | (b[p + 6] & 0xFF) << 16 | (b[p + 7] & 0xFF) << 24;
            if (n < 0 || n > b.length - p - 8) return false;
            if (b[p] == 'A' && b[p + 1] == 'N' && b[p + 2] == 'M' && b[p + 3] == 'F') {
                if (n < 16) return false;
                int d = (b[p + 20] & 0xFF) | (b[p + 21] & 0xFF) << 8 | (b[p + 22] & 0xFF) << 16;
                if (d < 8) return false;
                total += d;
                fotogramas++;
            }
            p += 8 + n + (n & 1);
        }
        return fotogramas > 0 && total <= 10_000;
    }

    private static boolean pngValido(byte[] b) {
        if (b == null || b.length < 8 || b.length > MAX_PNG) return false;
        if ((b[0] & 0xFF) != 0x89 || b[1] != 'P' || b[2] != 'N' || b[3] != 'G') return false;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(b, 0, b.length, o);
        return o.outWidth == 96 && o.outHeight == 96;
    }

    /** Corta la lectura si el archivo pasa del tope (protege de zips enormes o infinitos). */
    private static final class Tope extends FilterInputStream {
        private long quedan;

        Tope(InputStream in, long max) {
            super(in);
            quedan = max;
        }

        @Override
        public int read() throws IOException {
            if (quedan <= 0) return finOTope();
            int b = super.read();
            if (b >= 0) quedan--;
            return b;
        }

        @Override
        public int read(byte[] buf, int off, int len) throws IOException {
            if (quedan <= 0) return finOTope();
            int n = super.read(buf, off, (int) Math.min(len, quedan));
            if (n > 0) quedan -= n;
            return n;
        }

        /** Con el tope agotado: fin si el archivo acaba justo ahí; si no, demasiado grande. */
        private int finOTope() throws IOException {
            if (super.read() < 0) return -1;
            throw new IOException("demasiado grande");
        }

        @Override
        public boolean markSupported() {
            return false;
        }
    }
}
