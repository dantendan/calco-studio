package io.github.dantendan.calco;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/**
 * ContentProvider que WhatsApp consulta para importar el paquete de stickers.
 * Debe estar exportado y con la autoridad "<applicationId>.stickercontentprovider".
 */
public class StickerContentProvider extends ContentProvider {

    private static final String METADATA = "metadata";
    private static final String STICKERS = "stickers";
    private static final String STICKERS_ASSET = "stickers_asset";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        Context context = getContext();
        if (context == null) return null;

        List<String> segments = uri.getPathSegments();
        String json = null;
        if (segments.size() == 1 && METADATA.equals(segments.get(0))) {
            json = StickerManager.metadataJson(context);
        } else if (segments.size() == 2 && METADATA.equals(segments.get(0))
                && StickerManager.PACK_ID.equals(segments.get(1))) {
            json = StickerManager.packJson(context);
        }
        if (json == null) return null;

        MatrixCursor cursor = new MatrixCursor(new String[]{"sticker_pack"});
        cursor.addRow(new Object[]{json});
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        List<String> segments = uri.getPathSegments();
        if (!segments.isEmpty() && METADATA.equals(segments.get(0))) {
            return "application/json";
        }
        if (!segments.isEmpty() && (STICKERS.equals(segments.get(0))
                || STICKERS_ASSET.equals(segments.get(0)))) {
            return "image/webp";
        }
        return null;
    }

    @Override
    public AssetFileDescriptor openAssetFile(Uri uri, String mode) throws FileNotFoundException {
        File file = resolveFile(uri);
        ParcelFileDescriptor pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        return new AssetFileDescriptor(pfd, 0, file.length());
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File file = resolveFile(uri);
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    private File resolveFile(Uri uri) throws FileNotFoundException {
        Context context = getContext();
        if (context == null) throw new FileNotFoundException("sin contexto");
        List<String> segments = uri.getPathSegments();
        if (segments.size() != 3) throw new FileNotFoundException(uri.toString());
        String kind = segments.get(0);
        String pack = segments.get(1);
        String name = segments.get(2);
        if (!(STICKERS.equals(kind) || STICKERS_ASSET.equals(kind))
                || !StickerManager.PACK_ID.equals(pack)
                || !name.matches("[A-Za-z0-9][A-Za-z0-9._-]*") || name.endsWith(".tmp")) {
            throw new FileNotFoundException(uri.toString());
        }
        File file = StickerManager.stickerFile(context, name);
        try {
            String dir = StickerManager.stickerDir(context).getCanonicalPath() + File.separator;
            if (!file.getCanonicalPath().startsWith(dir) || !file.isFile()) {
                throw new FileNotFoundException(uri.toString());
            }
        } catch (java.io.IOException e) {
            throw new FileNotFoundException(uri.toString());
        }
        return file;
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
