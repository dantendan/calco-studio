package io.github.dantendan.calco.ui;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

import io.github.dantendan.calco.R;

/** Créditos y licencias incluidas como recursos de la aplicación. */
public final class HojaLicencias extends Hoja {
    private static final String TITULO = "Acerca de y licencias";

    public HojaLicencias(Anfitrion anfitrion) {
        super(anfitrion, TITULO, R.drawable.ic_licencias);

        String nombre = c.getString(R.string.app_name);
        try {
            String version = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
            if (version != null) nombre += " " + version;
        } catch (PackageManager.NameNotFoundException ignorada) {
            // Si no se puede consultar el paquete, se muestra el nombre.
        }
        contenido.addView(Tema.seccion(c, nombre));
        linea("Un proyecto de Partida 1: Guardada (@Partida1Guardada) · partida1guardada@gmail.com");
        linea("Punto, Kitsu, Raku y G-BO © Partida 1: Guardada");
        linea("Código MIT");

        contenido.addView(Tema.seccion(c, "Licencias de terceros"));
        licencia("Noto Emoji © Google", "Apache 2.0 · SVG convertidos a VectorDrawable/WebP",
                R.raw.licencia_noto_emoji);
        licencia("Lilita One", "SIL Open Font License 1.1", R.raw.licencia_lilita_one);
        licencia("Anton", "SIL Open Font License 1.1", R.raw.licencia_anton);
    }

    static LinearLayout enlace(Anfitrion a) {
        Context c = a.actividad();
        LinearLayout fila = new LinearLayout(c);
        fila.setGravity(Gravity.CENTER);
        fila.setMinimumHeight(Tema.dp(c, 44));
        int margen = Tema.dp(c, 10);
        fila.setPadding(margen, 0, margen, 0);
        fila.setBackground(Tema.onda(c, 0, margen));
        fila.addView(Tema.icono(c, R.drawable.ic_licencias, Tema.SUAVE, 18));
        TextView titulo = Tema.texto(c, TITULO, 13f, Tema.SUAVE);
        titulo.setPadding(Tema.dp(c, 8), 0, 0, 0);
        fila.addView(titulo);
        fila.setOnClickListener(v -> a.abrirHoja(new HojaLicencias(a)));
        return fila;
    }

    private void linea(String texto) {
        TextView vista = Tema.texto(c, texto, 14f, Tema.SUAVE);
        vista.setPadding(0, 0, 0, dp(3));
        contenido.addView(vista);
    }

    private void licencia(String nombre, String descripcion, int recurso) {
        LinearLayout ficha = new LinearLayout(c);
        ficha.setOrientation(LinearLayout.VERTICAL);
        ficha.setMinimumHeight(dp(48));
        ficha.setPadding(dp(12), dp(6), dp(12), dp(6));
        ficha.setBackground(Tema.onda(c, Tema.PANEL2, dp(12)));
        TextView titulo = Tema.texto(c, nombre, 15f, Tema.TEXTO);
        titulo.setTypeface(Tema.medio());
        ficha.addView(titulo);
        ficha.addView(Tema.texto(c, descripcion, 12.5f, Tema.SUAVE));
        ficha.setOnClickListener(v -> mostrarTexto(nombre, recurso));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(4);
        contenido.addView(ficha, lp);
    }

    private void mostrarTexto(String nombre, int recurso) {
        String licencia;
        try (InputStream entrada = c.getResources().openRawResource(recurso);
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] bloque = new byte[4096];
            int longitud;
            while ((longitud = entrada.read(bloque)) != -1) bytes.write(bloque, 0, longitud);
            licencia = bytes.toString("UTF-8");
        } catch (IOException e) {
            a.aviso("No se pudo leer la licencia", null, null);
            return;
        }
        a.abrirHoja(new TextoLicencia(a, nombre, licencia));
    }

    private static final class TextoLicencia extends Hoja {
        TextoLicencia(Anfitrion anfitrion, String nombre, String licencia) {
            super(anfitrion, nombre, R.drawable.ic_licencias);
            TextView texto = Tema.texto(c, licencia, 12f, Tema.TEXTO);
            texto.setTypeface(Typeface.MONOSPACE);
            texto.setTextIsSelectable(true);
            contenido.addView(texto);
        }

        @Override
        public void sincronizar() {
        }
    }

    @Override
    public void sincronizar() {
    }
}
