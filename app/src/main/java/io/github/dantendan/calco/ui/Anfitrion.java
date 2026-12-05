package io.github.dantendan.calco.ui;

import android.app.Activity;

import io.github.dantendan.calco.Editor;
import io.github.dantendan.calco.TracingView;

/** Lo que las piezas de la interfaz necesitan de la pantalla principal. */
public interface Anfitrion {
    Activity actividad();

    Editor editor();

    TracingView lienzo();

    /** Abre el selector de imágenes (crea el lienzo o añade una capa). */
    void abrirImagen();

    void bloquear();

    void mostrarExportar();

    void mostrarCapas();

    void abrirHoja(Hoja hoja);

    void cerrarHoja();

    void activarVarita(boolean si);

    void alternarRejilla();

    boolean rejilla();

    void deshacer();

    void rehacer();

    /** Aviso inferior breve, con una acción opcional (p. ej. DESHACER). */
    void aviso(String texto, String accion, Runnable alPulsar);

    /** Pista que solo se enseña la primera vez. */
    void pista(String clave, String texto);
}
