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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Genera las imágenes exportadas y las guarda en la galería o las comparte. */
public final class Exportador {

    public static final int PNG = 0;
    public static final int PNG_TRANSPARENTE = 1;
    public static final int JPG = 2;
    public static final int STICKER = 3;

    public static final int REQ_PERMISO = 102;

    private static final ExecutorService ARCHIVOS = Executors.newSingleThreadExecutor();
    private final Activity act;
    private boolean cerrado;
    private Bitmap pendiente;
    private String pendienteNombre;
    private String pendienteMime;
    private Consumer<String> pendienteAviso;

    public Exportador(Activity activity) {
        act = activity;
    }

    public static String mime(int formato) {
        return formato == JPG ? "image/jpeg" : formato == STICKER ? "image/webp" : "image/png";
    }

    public static String nombre(int formato) {
        String t = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        switch (formato) {
            case PNG_TRANSPARENTE:
                return "calco_" + t + "_transparente.png";
            case JPG:
                return "calco_" + t + ".jpg";
            case STICKER:
                return "calco_" + t + "_sticker.webp";
            default:
                return "calco_" + t + ".png";
        }
    }

    // ------------------------------------------------------------------
    // Guardar en la galería
    // ------------------------------------------------------------------

    /** Guarda y recicla el bitmap; avisa con el texto del resultado. */
    public void guardar(Bitmap bitmap, String nombre, String mime, Consumer<String> aviso) {
        if (cerrado) {
            bitmap.recycle();
            aviso.accept(null);
            return;
        }
        if (Build.VERSION.SDK_INT >= 29) {
            guardarEnFondo(bitmap, nombre, mime, aviso);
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
            guardarEnFondo(bitmap, nombre, mime, aviso);
        }
    }

    public void alResultadoPermiso(int[] grantResults) {
        Bitmap b = pendiente;
        Consumer<String> aviso = pendienteAviso;
        pendiente = null;
        pendienteAviso = null;
        if (b == null || aviso == null) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            guardarEnFondo(b, pendienteNombre, pendienteMime, aviso);
        } else {
            b.recycle();
            aviso.accept("Sin permiso: no se guardó la imagen");
        }
    }

    public void liberar() {
        cerrado = true;
        if (pendiente != null) {
            pendiente.recycle();
            pendiente = null;
        }
    }

    private void guardarEnFondo(Bitmap b, String nombre, String mime, Consumer<String> aviso) {
        ARCHIVOS.execute(() -> {
            String resultado = Build.VERSION.SDK_INT >= 29
                    ? guardarMediaStore(b, nombre, mime) : guardarAntiguo(b, nombre, mime);
            act.runOnUiThread(() -> aviso.accept(resultado));
        });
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
            return "Guardado en la carpeta Calco de Imágenes";
        } catch (Exception | OutOfMemoryError e) {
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
        File file = new File(dir, name);
        try {
            if (!dir.exists() && !dir.mkdirs()) return "No se pudo crear la carpeta";
            try (FileOutputStream fos = new FileOutputStream(file)) {
                comprimir(bitmap, mime, fos);
            }
            MediaScannerConnection.scanFile(act, new String[]{file.getAbsolutePath()},
                    new String[]{mime}, null);
            return "Guardado en la carpeta Calco de Imágenes";
        } catch (Exception | OutOfMemoryError e) {
            file.delete();
            return "No se pudo guardar la imagen";
        } finally {
            bitmap.recycle();
        }
    }

    private static void comprimir(Bitmap bitmap, String mime, OutputStream os) throws IOException {
        if (mime.equals("image/webp")) {
            os.write(StickerManager.codificarSticker(bitmap));
            return;
        }
        boolean jpg = mime.equals("image/jpeg");
        if (!bitmap.compress(jpg ? Bitmap.CompressFormat.JPEG : Bitmap.CompressFormat.PNG,
                jpg ? 95 : 100, os)) {
            throw new IOException("compresión fallida");
        }
    }

    /**
     * Copia a la galería (carpeta Calco de Imágenes) un archivo ya hecho, como
     * un GIF. En Android 8 y 9 pide el permiso de almacenamiento si falta.
     */
    public void guardarArchivo(File origen, String mime, Consumer<String> aviso) {
        if (cerrado) {
            aviso.accept(null);
            return;
        }
        if (Build.VERSION.SDK_INT < 29 && act.checkSelfPermission(
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            act.requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE},
                    REQ_PERMISO + 10);
            aviso.accept("Concede el permiso y vuelve a pulsar «Guardar»");
            return;
        }
        ARCHIVOS.execute(() -> {
            String r = copiarAGaleria(origen, mime);
            act.runOnUiThread(() -> aviso.accept(r));
        });
    }

    private String copiarAGaleria(File origen, String mime) {
        String nombre = origen.getName();
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, nombre);
            values.put(MediaStore.Images.Media.MIME_TYPE, mime);
            values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Calco");
            Uri uri = null;
            try {
                uri = act.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                if (uri == null) throw new IOException("inserción nula");
                try (OutputStream os = act.getContentResolver().openOutputStream(uri);
                     java.io.InputStream in = new java.io.FileInputStream(origen)) {
                    if (os == null) throw new IOException("flujo nulo");
                    copiar(in, os);
                }
                return "Guardado en la carpeta Calco de Imágenes";
            } catch (Exception e) {
                if (uri != null) {
                    try {
                        act.getContentResolver().delete(uri, null, null);
                    } catch (Exception ignored) {
                    }
                }
                return "No se pudo guardar";
            }
        }
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Calco");
        File file = new File(dir, nombre);
        try {
            if (!dir.exists() && !dir.mkdirs()) return "No se pudo crear la carpeta";
            try (FileOutputStream fos = new FileOutputStream(file);
                 java.io.InputStream in = new java.io.FileInputStream(origen)) {
                copiar(in, fos);
            }
            MediaScannerConnection.scanFile(act, new String[]{file.getAbsolutePath()}, new String[]{mime}, null);
            return "Guardado en la carpeta Calco de Imágenes";
        } catch (Exception e) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            return "No se pudo guardar";
        }
    }

    private static void copiar(java.io.InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[1 << 16];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }

    /** Comparte un archivo que ya está en la carpeta de compartir (p. ej. un GIF). */
    public void compartirArchivo(File archivo, String mime, Consumer<String> aviso) {
        if (cerrado) {
            aviso.accept(null);
            return;
        }
        aviso.accept(abrirCompartir(archivo.getName(), mime));
    }

    // ------------------------------------------------------------------
    // Compartir
    // ------------------------------------------------------------------

    /**
     * La app que recibe puede seguir leyendo un archivo compartido hace poco:
     * se conservan los 3 más recientes y se borran los de más de una hora.
     */
    static void limpiarCompartidos(File dir) {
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
    public void compartir(Bitmap bitmap, String nombre, String mime, Consumer<String> aviso) {
        if (cerrado) {
            bitmap.recycle();
            aviso.accept(null);
            return;
        }
        ARCHIVOS.execute(() -> {
            String preparado = prepararCompartir(bitmap, nombre, mime);
            act.runOnUiThread(() -> {
                if (cerrado) aviso.accept(null);
                else aviso.accept(preparado == null ? "No se pudo preparar la imagen" : abrirCompartir(preparado, mime));
            });
        });
    }

    private String prepararCompartir(Bitmap bitmap, String nombre, String mime) {
        File reservado = null;
        try {
            File dir = CompartirProvider.carpeta(act);
            limpiarCompartidos(dir);
            reservado = reservarCompartido(dir, nombre);
            try (FileOutputStream fos = new FileOutputStream(reservado)) {
                comprimir(bitmap, mime, fos);
            }
            return reservado.getName();
        } catch (Exception | OutOfMemoryError e) {
            if (reservado != null) reservado.delete();
            return null;
        } finally {
            bitmap.recycle();
        }
    }

    static File reservarCompartido(File dir, String nombre) throws IOException {
        int punto = nombre.lastIndexOf('.');
        String base = nombre.substring(0, punto);
        String extension = nombre.substring(punto);
        for (int n = 1; n <= 99; n++) {
            String candidato = n == 1 ? nombre : base + "_" + n + extension;
            File file = new File(dir, candidato);
            if (file.createNewFile()) return file;
        }
        return File.createTempFile(base + "_" + System.currentTimeMillis() + "_", extension, dir);
    }

    private String abrirCompartir(String nombre, String mime) {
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
