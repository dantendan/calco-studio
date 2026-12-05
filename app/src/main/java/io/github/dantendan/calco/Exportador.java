package io.github.dantendan.calco;

import android.app.Activity;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.function.Consumer;

/** Genera las imágenes exportadas y las guarda en la galería o las comparte. */
public final class Exportador {

    public static final int PNG = 0;
    public static final int PNG_TRANSPARENTE = 1;
    public static final int JPG = 2;
    public static final int STICKER = 3;

    public static final int REQ_PERMISO = 102;

    private final Activity act;
    private Bitmap pendiente;
    private String pendienteNombre;
    private String pendienteMime;
    private Consumer<String> pendienteAviso;

    public Exportador(Activity activity) {
        act = activity;
    }

    /** Imagen final del formato pedido (null si no hay nada visible). */
    public static Bitmap render(TracingView lienzo, int formato) {
        return render(lienzo, formato, true);
    }

    /** Igual, con el contorno blanco del sticker a elegir. */
    public static Bitmap render(TracingView lienzo, int formato, boolean contornoSticker) {
        try {
            return renderInterno(lienzo, formato, contornoSticker);
        } catch (OutOfMemoryError e) {
            // Sin memoria: quien llama lo trata como «no se pudo» en vez de cerrarse.
            return null;
        }
    }

    private static Bitmap renderInterno(TracingView lienzo, int formato, boolean contornoSticker) {
        switch (formato) {
            case PNG_TRANSPARENTE:
                return lienzo.renderComposite(false, true, true);
            case JPG:
            case PNG:
                return lienzo.renderComposite(true, true, true);
            case STICKER: {
                Bitmap composite = lienzo.renderComposite(false, true, false);
                if (composite == null) return null;
                try {
                    return StickerManager.vistaPrevia(composite, contornoSticker);
                } finally {
                    composite.recycle();
                }
            }
            default:
                return null;
        }
    }

    public static String mime(int formato) {
        return formato == JPG ? "image/jpeg" : "image/png";
    }

    public static String nombre(int formato) {
        String t = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        switch (formato) {
            case PNG_TRANSPARENTE:
                return "calco_" + t + "_transparente.png";
            case JPG:
                return "calco_" + t + ".jpg";
            case STICKER:
                return "calco_" + t + "_sticker.png";
            default:
                return "calco_" + t + ".png";
        }
    }

    // ------------------------------------------------------------------
    // Guardar en la galería
    // ------------------------------------------------------------------

    /** Guarda y recicla el bitmap; avisa con el texto del resultado. */
    public void guardar(Bitmap bitmap, String nombre, String mime, Consumer<String> aviso) {
        if (Build.VERSION.SDK_INT >= 29) {
            aviso.accept(guardarMediaStore(bitmap, nombre, mime));
        } else if (act.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            if (pendiente != null) {
                // Ya había otro guardado esperando el permiso: se sustituye, avisando.
                pendiente.recycle();
                if (pendienteAviso != null) pendienteAviso.accept("Se descartó el guardado anterior");
            }
            pendiente = bitmap;
            pendienteNombre = nombre;
            pendienteMime = mime;
            pendienteAviso = aviso;
            act.requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE},
                    REQ_PERMISO);
        } else {
            aviso.accept(guardarAntiguo(bitmap, nombre, mime));
        }
    }

    public void alResultadoPermiso(int[] grantResults) {
        Bitmap b = pendiente;
        Consumer<String> aviso = pendienteAviso;
        pendiente = null;
        pendienteAviso = null;
        if (b == null || aviso == null) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            aviso.accept(guardarAntiguo(b, pendienteNombre, pendienteMime));
        } else {
            b.recycle();
            aviso.accept("Sin permiso: no se guardó la imagen");
        }
    }

    public void liberar() {
        if (pendiente != null) {
            pendiente.recycle();
            pendiente = null;
        }
    }

    private String guardarMediaStore(Bitmap bitmap, String name, String mime) {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        values.put(MediaStore.Images.Media.MIME_TYPE, mime);
        values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Calco");
        Uri uri = null;
        try {
            uri = act.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new IOException("inserción nula");
            try (OutputStream os = act.getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new IOException("flujo nulo");
                comprimir(bitmap, mime, os);
            }
            return "Guardado en Imágenes › Calco";
        } catch (Exception e) {
            if (uri != null) {
                try {
                    act.getContentResolver().delete(uri, null, null);
                } catch (Exception ignored) {
                }
            }
            return "No se pudo guardar la imagen";
        } finally {
            bitmap.recycle();
        }
    }

    private String guardarAntiguo(Bitmap bitmap, String name, String mime) {
        File dir = new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_PICTURES), "Calco");
        try {
            if (!dir.exists() && !dir.mkdirs()) return "No se pudo crear la carpeta";
            File file = new File(dir, name);
            try (FileOutputStream fos = new FileOutputStream(file)) {
                comprimir(bitmap, mime, fos);
            }
            MediaScannerConnection.scanFile(act, new String[]{file.getAbsolutePath()},
                    new String[]{mime}, null);
            return "Guardado en Imágenes › Calco";
        } catch (Exception e) {
            return "No se pudo guardar la imagen";
        } finally {
            bitmap.recycle();
        }
    }

    private static void comprimir(Bitmap bitmap, String mime, OutputStream os) throws IOException {
        boolean jpg = mime.startsWith("image/jpeg");
        if (!bitmap.compress(jpg ? Bitmap.CompressFormat.JPEG : Bitmap.CompressFormat.PNG,
                jpg ? 95 : 100, os)) {
            throw new IOException("compresión fallida");
        }
    }

    // ------------------------------------------------------------------
    // Compartir
    // ------------------------------------------------------------------

    /**
     * La app que recibe puede seguir leyendo un archivo compartido hace poco:
     * se conservan los 3 más recientes y se borran los de más de una hora.
     */
    private static void limpiarCompartidos(File dir) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        Arrays.sort(fs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        long limite = System.currentTimeMillis() - 60L * 60L * 1000L;
        for (int i = 0; i < fs.length; i++) {
            if (i >= 3 || fs[i].lastModified() < limite) {
                //noinspection ResultOfMethodCallIgnored
                fs[i].delete();
            }
        }
    }

    /** Escribe la imagen en la caché y abre el selector del sistema. Recicla el bitmap. */
    public String compartir(Bitmap bitmap, String nombre, String mime) {
        File dir = CompartirProvider.carpeta(act);
        limpiarCompartidos(dir);
        File file = new File(dir, nombre);
        int dot = nombre.lastIndexOf('.');
        for (int n = 2; file.exists(); n++) {
            nombre = nombre.substring(0, dot) + "_" + n + nombre.substring(dot);
            file = new File(dir, nombre);
            if (n > 99) break;
        }
        try (FileOutputStream fos = new FileOutputStream(file)) {
            comprimir(bitmap, mime, fos);
        } catch (Exception e) {
            return "No se pudo preparar la imagen";
        } finally {
            bitmap.recycle();
        }
        Uri uri = CompartirProvider.uri(act, nombre);
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType(mime);
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.setClipData(ClipData.newUri(act.getContentResolver(), nombre, uri));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent chooser = Intent.createChooser(send, "Compartir imagen");
        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        // Calco también acepta imágenes compartidas: no tiene sentido ofrecerse a sí misma.
        chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,
                new ComponentName[]{new ComponentName(act, MainActivity.class)});
        try {
            act.startActivity(chooser);
            return null;
        } catch (Exception e) {
            return "No hay ninguna app para compartir";
        }
    }
}
