package io.github.dantendan.calco;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.List;

/**
 * Sirve, solo de lectura y solo a quien reciba permiso explícito, las imágenes
 * que el usuario comparte desde la hoja de Exportar. No está exportado: los
 * demás solo pueden leer las URI concedidas con FLAG_GRANT_READ_URI_PERMISSION.
 * Únicamente entrega archivos de la carpeta de caché «compartir».
 */
public class CompartirProvider extends ContentProvider {

    public static final String AUTHORITY_SUFFIX = ".compartir";
    private static final String CARPETA = "compartir";

    public static File carpeta(Context context) {
        File dir = new File(context.getCacheDir(), CARPETA);
        if (!dir.exists()) //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        return dir;
    }

    public static Uri uri(Context context, String nombre) {
        return new Uri.Builder().scheme("content")
                .authority(context.getPackageName() + AUTHORITY_SUFFIX)
                .appendPath(nombre).build();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    private File resolver(Uri uri) throws FileNotFoundException {
        Context context = getContext();
        if (context == null) throw new FileNotFoundException("sin contexto");
        List<String> segs = uri.getPathSegments();
        if (segs.size() != 1) throw new FileNotFoundException(uri.toString());
        String nombre = segs.get(0);
        if (!nombre.matches("[A-Za-z0-9][A-Za-z0-9._-]*")) throw new FileNotFoundException(uri.toString());
        File dir = carpeta(context);
        File file = new File(dir, nombre);
        try {
            String base = dir.getCanonicalPath() + File.separator;
            if (!file.getCanonicalPath().startsWith(base) || !file.isFile()) {
                throw new FileNotFoundException(uri.toString());
            }
        } catch (IOException e) {
            throw new FileNotFoundException(uri.toString());
        }
        return file;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                        String sortOrder) {
        File file;
        try {
            file = resolver(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        String[] cols = projection == null
                ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor cursor = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i] = file.getName();
            else if (OpenableColumns.SIZE.equals(cols[i])) row[i] = file.length();
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        String p = uri.getLastPathSegment();
        if (p == null) return null;
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".jpg")) return "image/jpeg";
        if (p.endsWith(".webp")) return "image/webp";
        if (p.endsWith(".gif")) return "image/gif";
        if (p.endsWith(PaqueteArchivo.EXTENSION)) return PaqueteArchivo.MIME;
        return null;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode != null && !"r".equals(mode)) throw new FileNotFoundException("solo lectura");
        return ParcelFileDescriptor.open(resolver(uri), ParcelFileDescriptor.MODE_READ_ONLY);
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
