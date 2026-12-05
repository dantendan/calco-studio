package io.github.dantendan.calco;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.text.TextUtils;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.List;

/**
 * ContentProvider que WhatsApp consulta para importar los paquetes de
 * stickers, con el contrato del ejemplo oficial de WhatsApp:
 *
 *   metadata                     una fila por paquete publicable
 *   metadata/&lt;id&gt;               la fila de un paquete
 *   stickers/&lt;id&gt;               una fila por sticker (fichero, emojis, texto)
 *   stickers_asset/&lt;id&gt;/&lt;fich&gt;  el webp de un sticker o el icono tray.png
 *
 * Solo lectura. Identificadores y nombres de fichero se validan con listas
 * cerradas y los ficheros se comprueban por su ruta canónica.
 */
public class StickerContentProvider extends ContentProvider {

    static final String METADATA = "metadata";
    static final String STICKERS = "stickers";
    static final String STICKERS_ASSET = "stickers_asset";

    private static final String[] COLUMNAS_PAQUETE = {
            "sticker_pack_identifier", "sticker_pack_name", "sticker_pack_publisher",
            "sticker_pack_icon", "android_play_store_link", "ios_app_download_link",
            "sticker_pack_publisher_email", "sticker_pack_publisher_website",
            "sticker_pack_privacy_policy_website", "sticker_pack_license_agreement_website",
            "image_data_version", "whatsapp_will_not_cache_stickers", "animated_sticker_pack"
    };
    private static final String[] COLUMNAS_STICKER = {
            "sticker_file_name", "sticker_emoji", "sticker_accessibility_text"
    };

    private static final String WEB = "https://dantendan.github.io/calco-studio/";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        Context context = getContext();
        if (context == null) return null;
        List<String> seg = uri.getPathSegments();
        if (seg.size() == 1 && METADATA.equals(seg.get(0))) {
            MatrixCursor c = new MatrixCursor(COLUMNAS_PAQUETE);
            for (StickerManager.Paquete p : StickerManager.todos(context)) {
                if (p.publicable()) fila(c, p);
            }
            return c;
        }
        if (seg.size() == 2 && METADATA.equals(seg.get(0))) {
            StickerManager.Paquete p = StickerManager.paquete(context, seg.get(1));
            MatrixCursor c = new MatrixCursor(COLUMNAS_PAQUETE);
            if (p != null && p.publicable()) fila(c, p);
            return c;
        }
        if (seg.size() == 2 && STICKERS.equals(seg.get(0))) {
            StickerManager.Paquete p = StickerManager.paquete(context, seg.get(1));
            MatrixCursor c = new MatrixCursor(COLUMNAS_STICKER);
            if (p != null && p.publicable()) {
                for (StickerManager.Sticker s : p.servidos()) {
                    c.addRow(new Object[]{s.fichero, TextUtils.join(",", s.emojis), s.texto});
                }
            }
            return c;
        }
        return null;
    }

    private static void fila(MatrixCursor c, StickerManager.Paquete p) {
        c.addRow(new Object[]{
                p.id, p.nombre, p.editor(), StickerManager.icono(), "", "",
                "partida1guardada@gmail.com", WEB, WEB, WEB,
                // +1 desde la 1.5: la marca cambió de nombre y WhatsApp debe refrescar el paquete.
                String.valueOf(p.version + 1), 0, p.animado ? 1 : 0
        });
    }

    @Override
    public String getType(Uri uri) {
        Context context = getContext();
        String auth = context == null ? "" : StickerManager.authority(context);
        List<String> seg = uri.getPathSegments();
        if (seg.isEmpty()) return null;
        switch (seg.get(0)) {
            case METADATA:
                return (seg.size() == 1 ? "vnd.android.cursor.dir/vnd." : "vnd.android.cursor.item/vnd.")
                        + auth + "." + METADATA;
            case STICKERS:
                return "vnd.android.cursor.dir/vnd." + auth + "." + STICKERS;
            case STICKERS_ASSET:
                return seg.get(seg.size() - 1).endsWith(".png") ? "image/png" : "image/webp";
            default:
                return null;
        }
    }

    @Override
    public AssetFileDescriptor openAssetFile(Uri uri, String mode) throws FileNotFoundException {
        String asset = rutaMascota(uri, mode);
        if (asset != null) {
            try {
                // Los webp y png van sin comprimir en la APK (noCompress), así que openFd funciona.
                return getContext().getAssets().openFd(asset);
            } catch (IOException e) {
                throw new FileNotFoundException(uri.toString());
            }
        }
        File file = resolver(uri, mode);
        ParcelFileDescriptor pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        return new AssetFileDescriptor(pfd, 0, file.length());
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        String asset = rutaMascota(uri, mode);
        if (asset != null) {
            // openFile debe dar el fichero solo (no la APK entera): se copia por una tubería.
            java.io.InputStream in;
            try {
                in = getContext().getAssets().open(asset);
            } catch (IOException e) {
                throw new FileNotFoundException(uri.toString());
            }
            ParcelFileDescriptor[] tubo;
            try {
                tubo = ParcelFileDescriptor.createReliablePipe();
            } catch (IOException e) {
                try {
                    in.close();
                } catch (IOException ignored) {
                }
                throw new FileNotFoundException(uri.toString());
            }
            Thread t = new Thread(() -> {
                // Si la lectura falla, el lector recibe el error (no un webp cortado que parezca bueno).
                try (java.io.InputStream i = in) {
                    java.io.OutputStream o = new java.io.FileOutputStream(tubo[1].getFileDescriptor());
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = i.read(buf)) > 0) o.write(buf, 0, n);
                    tubo[1].close();
                } catch (IOException e) {
                    try {
                        tubo[1].closeWithError("no se pudo leer el sticker");
                    } catch (IOException ignored) {
                    }
                }
            }, "CalcoMascota");
            t.setDaemon(true);
            t.start();
            return tubo[0];
        }
        return ParcelFileDescriptor.open(resolver(uri, mode), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    /** Ruta en assets si la URI pide un fichero de un paquete de mascota; null en otro caso. */
    private String rutaMascota(Uri uri, String mode) throws FileNotFoundException {
        Context context = getContext();
        if (context == null) throw new FileNotFoundException("sin contexto");
        if (mode != null && !"r".equals(mode)) throw new FileNotFoundException("solo lectura");
        List<String> seg = uri.getPathSegments();
        if (seg.size() != 3 || !STICKERS_ASSET.equals(seg.get(0)) || !StickerManager.esMascota(seg.get(1))) {
            return null;
        }
        String r = StickerManager.rutaAsset(context, seg.get(1), seg.get(2));
        if (r == null) throw new FileNotFoundException(uri.toString());
        return r;
    }

    private File resolver(Uri uri, String mode) throws FileNotFoundException {
        Context context = getContext();
        if (context == null) throw new FileNotFoundException("sin contexto");
        if (mode != null && !"r".equals(mode)) throw new FileNotFoundException("solo lectura");
        List<String> seg = uri.getPathSegments();
        if (seg.size() != 3 || !STICKERS_ASSET.equals(seg.get(0))) {
            throw new FileNotFoundException(uri.toString());
        }
        File f = StickerManager.ficheroServible(context, seg.get(1), seg.get(2));
        if (f == null) throw new FileNotFoundException(uri.toString());
        return f;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
