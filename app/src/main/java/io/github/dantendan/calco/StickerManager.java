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

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Genera stickers WebP 512×512 recortados al dibujo y mantiene el paquete
 * de stickers que WhatsApp importa mediante StickerContentProvider.
 */
public final class StickerManager {

    public static final String PACK_ID = "calco";
    public static final String PACK_NAME = "Calco";
    public static final String AUTHORITY_SUFFIX = ".stickercontentprovider";

    private static final int SIZE = 512;
    private static final int TRAY_SIZE = 96;
    private static final int MAX_STICKER_BYTES = 100 * 1024;
    private static final int MAX_STICKERS = 30;

    /** Rellenos (Punto) para llegar al mínimo de 3 stickers que pide WhatsApp. */
    private static final String[] RELLENOS = {"base_punto_emocion.webp", "base_punto_picaro.webp"};
    private static final String[] RELLENO_EMOJI = {"🤩", "😉"};
    private static final String[] RELLENO_TEXTO = {"Punto emocionado", "Punto pícaro"};
    private static final int[] RELLENO_RAW = {R.raw.relleno_emocion, R.raw.relleno_picaro};
    /** Rellenos dibujados por código de versiones anteriores. */
    private static final String[] RELLENOS_VIEJOS = {"base_pencil.webp", "base_calco.webp"};

    private StickerManager() {
    }

    public static File stickerDir(Context context) {
        File dir = new File(context.getFilesDir(), "stickers");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static File stickerFile(Context context, String name) {
        return new File(stickerDir(context), name);
    }

    public static String authority(Context context) {
        return context.getPackageName() + AUTHORITY_SUFFIX;
    }

    /**
     * Recorta la parte con dibujo del compuesto, crea el sticker, lo añade al
     * paquete y devuelve true si se generó correctamente.
     */
    public static boolean addSticker(Context context, Bitmap composite) throws Exception {
        if (composite == null) throw new IOException("sin imagen");
        int[] bounds = alphaBounds(composite);
        if (bounds == null) throw new IOException("el dibujo está vacío");

        byte[] webp = renderSticker(composite, bounds);
        if (webp == null) throw new IOException("no se pudo comprimir el sticker");

        File dir = stickerDir(context);
        // Mismo monitor que la lectura del proveedor (buildPackJson): nunca se
        // lee un paquete a medio escribir.
        synchronized (StickerManager.class) {
            migrar(context, dir);
            String base = "s_" + System.currentTimeMillis();
            String file = base + ".webp";
            for (int n = 1; new File(dir, file).exists(); n++) file = base + "_" + n + ".webp";
            writeFile(new File(dir, file), webp);
            makeTray(dir, new File(dir, file));
            addToPack(dir, file);

            JSONObject pack = loadPack(dir);
            pack.put("version", pack.optInt("version", 1) + 1);
            savePack(dir, pack);
        }
        return true;
    }

    /** Vista previa del sticker (512×512, recortado al dibujo) o null si está vacío. */
    public static Bitmap vistaPrevia(Bitmap composite) {
        int[] bounds = composite == null ? null : alphaBounds(composite);
        if (bounds == null) return null;
        Bitmap sticker = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        dibujarRecorte(new Canvas(sticker), composite, bounds, 486f);
        return sticker;
    }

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

    public static boolean openWhatsApp(Activity activity) {
        Intent intent = new Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK");
        intent.putExtra("sticker_pack_id", PACK_ID);
        intent.putExtra("sticker_pack_authority", authority(activity));
        intent.putExtra("sticker_pack_name", PACK_NAME);
        try {
            activity.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    public static String metadataJson(Context context) {
        try {
            JSONObject root = new JSONObject();
            root.put("android_play_store_link", "");
            root.put("ios_app_download_link", "");
            JSONObject pack = buildPackJson(context);
            root.put("image_data_version", pack.optString("image_data_version", "1"));
            root.put("sticker_packs", new JSONArray().put(pack));
            return root.toString();
        } catch (Exception e) {
            return "{\"sticker_packs\":[]}";
        }
    }

    public static String packJson(Context context) {
        try {
            return buildPackJson(context).toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    // ------------------------------------------------------------------

    private static synchronized JSONObject buildPackJson(Context context) throws Exception {
        migrar(context, stickerDir(context));
        JSONObject pack = new JSONObject();
        pack.put("identifier", PACK_ID);
        pack.put("name", PACK_NAME);
        pack.put("publisher", "Partida Guardada");
        pack.put("tray_image_file", "tray.webp");
        pack.put("publisher_email", "partida1guardada@gmail.com");
        pack.put("publisher_website", "https://dantendan.github.io/calco-studio/");
        pack.put("privacy_policy_website", "https://dantendan.github.io/calco-studio/");
        pack.put("license_agreement_website", "https://dantendan.github.io/calco-studio/");
        pack.put("animated_sticker_pack", false);

        JSONObject saved = loadPack(stickerDir(context));
        pack.put("image_data_version", String.valueOf(saved.optInt("version", 1)));

        JSONArray list = saved.optJSONArray("stickers");
        int userCount = 0;
        if (list != null) {
            for (int i = 0; i < list.length(); i++) {
                JSONObject entry = list.optJSONObject(i);
                if (entry != null && !entry.optString("file", "").startsWith("base_")) {
                    userCount++;
                }
            }
        }

        JSONArray stickers = new JSONArray();
        if (list != null) {
            for (int i = 0; i < list.length(); i++) {
                JSONObject entry = list.optJSONObject(i);
                if (entry == null) continue;
                String file = entry.optString("file", "");
                if (file.isEmpty()) continue;
                // Con 3 dibujos propios ya no hacen falta los rellenos.
                if (userCount >= 3 && file.startsWith("base_")) continue;
                JSONObject s = new JSONObject();
                s.put("image_file", file);
                s.put("emojis", entry.optJSONArray("emojis") != null
                        ? entry.optJSONArray("emojis") : new JSONArray().put("🎨"));
                s.put("accessibility_text", entry.optString("text", "Dibujo de Calco"));
                stickers.put(s);
            }
        }
        pack.put("stickers", stickers);
        return pack;
    }

    private static void addToPack(File dir, String newFile) throws Exception {
        JSONObject pack = loadPack(dir);
        JSONArray old = pack.optJSONArray("stickers");
        JSONArray now = new JSONArray();

        JSONObject entry = new JSONObject();
        entry.put("file", newFile);
        entry.put("emojis", new JSONArray().put("✏️").put("🎨"));
        entry.put("text", "Dibujo de Calco");
        now.put(entry);

        if (old != null) {
            for (int i = 0; i < old.length(); i++) {
                JSONObject o = old.optJSONObject(i);
                if (o == null) continue;
                String f = o.optString("file", "");
                if (f.isEmpty() || f.equals(newFile)) continue;
                now.put(o);
            }
        }

        // Los dos rellenos garantizan el mínimo de 3 stickers de WhatsApp.
        now = ensureFillerEntries(now);

        // Límite de 30: quitamos primero los stickers del usuario más antiguos.
        while (now.length() > MAX_STICKERS) {
            int remove = -1;
            for (int i = now.length() - 1; i >= 0; i--) {
                String f = now.optJSONObject(i) == null ? "" : now.optJSONObject(i).optString("file", "");
                if (!f.startsWith("base_")) {
                    remove = i;
                    break;
                }
            }
            if (remove < 0) break;
            now.remove(remove);
        }

        pack.put("stickers", now);
        if (pack.optInt("version", 0) <= 0) pack.put("version", 1);
        savePack(dir, pack);
    }

    /** Quita los rellenos viejos y garantiza los de Punto (sin duplicados). */
    private static JSONArray ensureFillerEntries(JSONArray now) throws Exception {
        JSONArray out = new JSONArray();
        boolean[] tiene = new boolean[RELLENOS.length];
        for (int i = 0; i < now.length(); i++) {
            JSONObject o = now.optJSONObject(i);
            if (o == null) continue;
            String f = o.optString("file", "");
            if (esViejo(f)) continue;
            for (int k = 0; k < RELLENOS.length; k++) if (f.equals(RELLENOS[k])) tiene[k] = true;
            out.put(o);
        }
        for (int k = 0; k < RELLENOS.length; k++) {
            if (tiene[k]) continue;
            JSONObject o = new JSONObject();
            o.put("file", RELLENOS[k]);
            o.put("emojis", new JSONArray().put(RELLENO_EMOJI[k]));
            o.put("text", RELLENO_TEXTO[k]);
            out.put(o);
        }
        return out;
    }

    private static boolean esViejo(String f) {
        for (String v : RELLENOS_VIEJOS) if (v.equals(f)) return true;
        return false;
    }

    /**
     * Copia los rellenos de Punto, borra los de versiones anteriores y, si el
     * paquete aún los nombraba, lo reescribe con una versión nueva para que
     * WhatsApp lo recargue.
     */
    private static synchronized void migrar(Context context, File dir) {
        try {
            for (int k = 0; k < RELLENOS.length; k++) {
                File f = new File(dir, RELLENOS[k]);
                if (f.exists() && f.length() > 0) continue;
                try (InputStream in = context.getResources().openRawResource(RELLENO_RAW[k])) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    writeFile(f, out.toByteArray());
                }
            }
            boolean habiaViejos = false;
            for (String v : RELLENOS_VIEJOS) {
                File f = new File(dir, v);
                if (f.exists()) {
                    habiaViejos = true;
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
            JSONObject pack = loadPack(dir);
            JSONArray list = pack.optJSONArray("stickers");
            boolean nombraViejos = false;
            if (list != null) {
                for (int i = 0; i < list.length(); i++) {
                    JSONObject o = list.optJSONObject(i);
                    if (o != null && esViejo(o.optString("file", ""))) nombraViejos = true;
                }
            }
            if (nombraViejos || (habiaViejos && list != null)) {
                pack.put("stickers", ensureFillerEntries(list == null ? new JSONArray() : list));
                pack.put("version", pack.optInt("version", 1) + 1);
                savePack(dir, pack);
            }
        } catch (Exception ignored) {
        }
    }

    private static JSONObject loadPack(File dir) {
        File f = new File(dir, "pack.json");
        try {
            if (f.exists()) {
                byte[] data = Files.readAllBytes(f.toPath());
                return new JSONObject(new String(data, StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        }
        JSONObject pack = new JSONObject();
        try {
            pack.put("version", 1);
            pack.put("stickers", new JSONArray());
        } catch (Exception ignored) {
        }
        return pack;
    }

    private static void savePack(File dir, JSONObject pack) throws IOException {
        writeFile(new File(dir, "pack.json"), pack.toString().getBytes(StandardCharsets.UTF_8));
    }

    // ------------------------------------------------------------------
    // Generación de imágenes
    // ------------------------------------------------------------------

    private static int[] alphaBounds(Bitmap bitmap) {
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        int[] px = new int[w * h];
        bitmap.getPixels(px, 0, w, 0, 0, w, h);
        int minX = w;
        int minY = h;
        int maxX = -1;
        int maxY = -1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                if ((px[row + x] >>> 24) > 8) {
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

    private static byte[] renderSticker(Bitmap src, int[] bounds) {
        // Si el dibujo es muy grande para 100 KB, probamos un área algo menor.
        for (float content : new float[]{486f, 446f, 406f, 366f}) {
            Bitmap sticker = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
            dibujarRecorte(new Canvas(sticker), src, bounds, content);

            for (int quality : new int[]{92, 85, 78, 70, 60, 50}) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                sticker.compress(Bitmap.CompressFormat.WEBP, quality, out);
                if (out.size() <= MAX_STICKER_BYTES) {
                    sticker.recycle();
                    return out.toByteArray();
                }
            }
            sticker.recycle();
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

    private static byte[] encode(Bitmap bitmap, int quality) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.WEBP, quality, out);
        bitmap.recycle();
        return out.toByteArray();
    }

    private static void makeTray(File dir, File sticker) {
        try {
            Bitmap src = BitmapFactory.decodeFile(sticker.getAbsolutePath());
            if (src == null) return;
            Bitmap tray = Bitmap.createBitmap(TRAY_SIZE, TRAY_SIZE, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(tray);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            float scale = Math.min((TRAY_SIZE - 8f) / src.getWidth(), (TRAY_SIZE - 8f) / src.getHeight());
            float dw = src.getWidth() * scale;
            float dh = src.getHeight() * scale;
            RectF dst = new RectF(
                    (TRAY_SIZE - dw) / 2f, (TRAY_SIZE - dh) / 2f,
                    (TRAY_SIZE + dw) / 2f, (TRAY_SIZE + dh) / 2f);
            c.drawBitmap(src, null, dst, p);
            src.recycle();
            writeFile(new File(dir, "tray.webp"), encode(tray, 90));
        } catch (Exception ignored) {
        }
    }

    /** Escritura atómica: a un .tmp y después se renombra encima del destino. */
    private static void writeFile(File file, byte[] data) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        File tmp = new File(parent, file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(data);
            out.getFD().sync();
        }
        if (!tmp.renameTo(file)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("no se pudo guardar " + file.getName());
        }
    }
}
