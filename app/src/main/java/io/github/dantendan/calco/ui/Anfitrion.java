package io.github.dantendan.calco.ui;

import android.app.Activity;

import android.net.Uri;

import io.github.dantendan.calco.Editor;
import io.github.dantendan.calco.MesaLuz;
import io.github.dantendan.calco.TracingView;

/** Lo que las piezas de la interfaz necesitan de la pantalla principal. */
public interface Anfitrion {
    Activity actividad();

    Editor editor();

    TracingView lienzo();

    /** Abre el selector de imágenes (crea el lienzo o añade una capa). */
    void abrirImagen();

    /** Elige un vídeo para convertirlo en GIF (lienzo nuevo). */
    void abrirVideo();

    /** Vista previa del vídeo en el lienzo. */
    io.github.dantendan.calco.ReproductorClip reproductor();

    void bloquear();

    void mostrarExportar();

    void mostrarCapas();

    void abrirHoja(Hoja hoja);

    void cerrarHoja();

    /** Elige un archivo .calcostickers (o .wastickers) y lo importa como paquete nuevo. */
    void importarPaquete();

    void activarVarita(boolean si);

    /** Herramienta de toque sobre el lienzo (TracingView.VARITA, LAZO, PINCEL o ninguna). */
    void herramienta(int h);

    /** Abre la hoja de texto de la capa seleccionada ({@code nueva}: recién creada). */
    void editarTexto(boolean nueva);

    /** Hoja «Añadir»: imagen, texto, meme o emoji. */
    void mostrarAnadir();

    /** Hoja «Mis stickers». */
    void mostrarStickers();

    void ocultarTeclado();

    void alternarRejilla();

    boolean rejilla();

    void deshacer();

    void rehacer();

    /** Aviso inferior breve, con una acción opcional (p. ej. DESHACER). */
    void aviso(String texto, String accion, Runnable alPulsar);

    /** Pista que solo se enseña la primera vez. */
    void pista(String clave, String texto);

    // --- 1.5 ---

    int MODO_EDITAR = 0;
    int MODO_CALCAR = 1;
    int MODO_STICKER = 2;
    int MODO_MEME = 3;
    int MODO_COLLAGE = 4;

    /** Modo de trabajo (cambia la acción principal de la barra superior). */
    int modo();

    /** Cambia de modo y lanza su acción (abrir, hoja de memes, quitar fondo, collage). */
    void elegirModo(int modo);

    /** Hoja para pasar de un modo a otro. */
    void mostrarModos();

    /** Pregunta y, si se confirma, cierra el dibujo y vuelve a la pantalla de inicio. */
    void cerrarDibujo();

    /** Exportar con un formato elegido (p. ej. sticker). */
    void mostrarExportar(int formato);

    /** Abre una imagen ya conocida (recientes). */
    void abrirUri(Uri uri);

    /** Selector de varias fotos para un collage. */
    void abrirCollage();

    /** Collage automático: propuestas para el collage o para las fotos del lienzo. */
    void autoCollage();

    /** Sorpréndeme con el collage seleccionado. */
    void sorprender();

    /** Recarga más grandes las fotos del collage que lo necesiten. */
    void asegurar(io.github.dantendan.calco.Collage c);

    /** Encuadrar la foto de un hueco del collage seleccionado. */
    void editarHueco(int hueco);

    void salirHueco();

    /** Elegir otra foto para un hueco del collage seleccionado. */
    void cambiarFotoHueco(int hueco);

    /** Fotos que esperan su collage (al dividir más de 9). */
    int fotosPendientes();

    /** Empieza el siguiente collage con las fotos pendientes. */
    void siguienteCollage();

    /** Ajustes de la mesa de luz. */
    MesaLuz mesa();

    /** Aplica al lienzo los ajustes de la mesa de luz (tras cambiarlos). */
    void aplicarMesa();

    /** Vista previa del brillo y la temperatura mientras se ajustan (null = quitarla). */
    void previaMesa(boolean si);
}
