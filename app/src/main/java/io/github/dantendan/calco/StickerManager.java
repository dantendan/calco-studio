package io.github.dantendan.calco;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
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

        File dir = stickerDir(context);
        ensureFillers(dir);

        byte[] webp = renderSticker(composite, bounds);
        if (webp == null) throw new IOException("no se pudo comprimir el sticker");

        String file = "s_" + System.currentTimeMillis() + ".webp";
        writeFile(new File(dir, file), webp);
        makeTray(dir, new File(dir, file));
        addToPack(dir, file);

        JSONObject pack = loadPack(dir);
        pack.put("version", pack.optInt("version", 1) + 1);
        savePack(dir, pack);
        return true;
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

    private static JSONObject buildPackJson(Context context) throws Exception {
        JSONObject pack = new JSONObject();
        pack.put("identifier", PACK_ID);
        pack.put("name", PACK_NAME);
        pack.put("publisher", "Calco Studio");
        pack.put("tray_image_file", "tray.webp");
        pack.put("publisher_email", "");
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
                        ? entry.optJSONArray("emojis") : new JSONArray().put("✏️"));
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

    private static JSONArray ensureFillerEntries(JSONArray now) throws Exception {
        boolean pencil = false;
        boolean calco = false;
        for (int i = 0; i < now.length(); i++) {
            JSONObject o = now.optJSONObject(i);
            if (o == null) continue;
            String f = o.optString("file", "");
            if (f.equals("base_pencil.webp")) pencil = true;
            if (f.equals("base_calco.webp")) calco = true;
        }
        if (!pencil) now.put(filler("base_pencil.webp", "✏️"));
        if (!calco) now.put(filler("base_calco.webp", "🔒"));
        return now;
    }

    private static JSONObject filler(String file, String emoji) throws Exception {
        JSONObject o = new JSONObject();
        o.put("file", file);
        o.put("emojis", new JSONArray().put(emoji));
        o.put("text", "Calco");
        return o;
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
        Rect srcRect = new Rect(bounds[0], bounds[1], bounds[0] + bounds[2], bounds[1] + bounds[3]);

        // Si el dibujo es muy grande para 100 KB, probamos un área algo menor.
        for (float content : new float[]{486f, 446f, 406f, 366f}) {
            Bitmap sticker = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(sticker);
            float scale = Math.min(content / bounds[2], content / bounds[3]);
            float dw = bounds[2] * scale;
            float dh = bounds[3] * scale;
            RectF dst = new RectF(
                    (SIZE - dw) / 2f, (SIZE - dh) / 2f,
                    (SIZE + dw) / 2f, (SIZE + dh) / 2f);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
            canvas.drawBitmap(src, srcRect, dst, paint);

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

    private static void ensureFillers(File dir) throws IOException {
        File pencil = new File(dir, "base_pencil.webp");
        if (!pencil.exists()) {
            writeFile(pencil, encode(drawPencil(), 90));
        }
        File calco = new File(dir, "base_calco.webp");
        if (!calco.exists()) {
            writeFile(calco, encode(drawCalco(), 90));
        }
    }

    private static byte[] encode(Bitmap bitmap, int quality) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.WEBP, quality, out);
        bitmap.recycle();
        return out.toByteArray();
    }

    private static Bitmap drawPencil() {
        Bitmap b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        c.save();
        c.rotate(-34f, SIZE / 2f, SIZE / 2f);

        p.setColor(0xFFFFC857);
        c.drawRoundRect(new RectF(226, 84, 286, 376), 22, 22, p);
        p.setColor(0xFFE8A93C);
        c.drawRoundRect(new RectF(226, 84, 286, 124), 20, 20, p);

        p.setColor(0xFF1A1A1E);
        Path tip = new Path();
        tip.moveTo(226, 376);
        tip.lineTo(286, 376);
        tip.lineTo(256, 432);
        tip.close();
        c.drawPath(tip, p);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(7);
        p.setColor(0xFF1A1A1E);
        c.drawRoundRect(new RectF(226, 84, 286, 376), 22, 22, p);
        c.restore();
        return b;
    }

    private static Bitmap drawCalco() {
        Bitmap b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFFFC857);
        c.drawRoundRect(new RectF(46, 168, 466, 344), 54, 54, p);

        p.setColor(0xFF17170F);
        p.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        p.setTextSize(128f);
        p.setTextAlign(Paint.Align.CENTER);
        c.drawText("Calco", SIZE / 2f, 282f, p);

        p.setColor(0xFF17170F);
        p.setStrokeWidth(10f);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(150, 386, 362, 386, p);
        return b;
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

    private static void writeFile(File file, byte[] data) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(data);
        }
    }
}
