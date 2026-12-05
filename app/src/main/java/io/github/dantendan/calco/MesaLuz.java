package io.github.dantendan.calco;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.DisplayMetrics;

/**
 * Ajustes de la mesa de luz: rejilla, brillo, temperatura de color, tamaño
 * real (con calibración) y calcar por partes. Son de la pantalla, no del
 * dibujo: no entran en el historial ni en lo que se exporta.
 */
public final class MesaLuz {

    public static final String[] TEMPERATURAS = {"Cálida", "Neutra", "Fría"};
    public static final String[] PAPELES = {"A5", "A4", "Pantalla"};
    /** Medidas en cm (vertical). */
    public static final float[][] MEDIDAS_PAPEL = {{14.8f, 21f}, {21f, 29.7f}, {0f, 0f}};
    public static final String[] PRESETS = {"A6", "A5", "A4"};
    public static final float[][] MEDIDAS_PRESET = {{10.5f, 14.8f}, {14.8f, 21f}, {21f, 29.7f}};

    // Rejilla.
    public boolean rejilla;
    public boolean cuadrada = true;
    public int divisiones = 8;
    public int filas = 6;
    public int columnas = 4;
    /** -1 automático, 0 claro, 1 oscuro, 2 turquesa. */
    public int color = -1;
    public float grosor = 1.5f;
    public boolean diagonales;

    // Bloqueo.
    public int brillo = 100;
    public int temperatura = 1;

    // Tamaño real y partes (se apagan al abrir la app).
    public boolean tamanoReal;
    public float cm = 15f;
    public boolean partes;
    public int papel = 1;
    /** Factor de la regla de calibración (1 = lo que dice el sistema). */
    public float calibracion = 1f;
    /** Salir del bloqueo también con dos dedos quietos 3 s (desactivado: se activa sin querer al calcar). */
    public boolean desbloqueoTactil;

    private final SharedPreferences prefs;

    public MesaLuz(Context c) {
        prefs = c.getSharedPreferences("mesa", 0);
        rejilla = prefs.getBoolean("rejilla", false);
        cuadrada = prefs.getBoolean("cuadrada", true);
        divisiones = prefs.getInt("divisiones", 8);
        filas = prefs.getInt("filas", 6);
        columnas = prefs.getInt("columnas", 4);
        color = prefs.getInt("color", -1);
        grosor = prefs.getFloat("grosor", 1.5f);
        diagonales = prefs.getBoolean("diagonales", false);
        brillo = prefs.getInt("brillo", 100);
        temperatura = prefs.getInt("temperatura", 1);
        cm = prefs.getFloat("cm", 15f);
        papel = prefs.getInt("papel", 1);
        calibracion = prefs.getFloat("calibracion", 1f);
        desbloqueoTactil = prefs.getBoolean("desbloqueoTactil", false);
    }

    public void guardar() {
        prefs.edit()
                .putBoolean("rejilla", rejilla)
                .putBoolean("desbloqueoTactil", desbloqueoTactil)
                .putBoolean("cuadrada", cuadrada)
                .putInt("divisiones", divisiones)
                .putInt("filas", filas)
                .putInt("columnas", columnas)
                .putInt("color", color)
                .putFloat("grosor", grosor)
                .putBoolean("diagonales", diagonales)
                .putInt("brillo", brillo)
                .putInt("temperatura", temperatura)
                .putFloat("cm", cm)
                .putInt("papel", papel)
                .putFloat("calibracion", calibracion)
                .apply();
    }

    /** Píxeles de pantalla por centímetro con la calibración. */
    public float pxPorCm(DisplayMetrics dm) {
        float dpi = dm.xdpi > 30 ? dm.xdpi : dm.densityDpi;
        return dpi / 2.54f * calibracion;
    }

    /** Tinte de la temperatura de color (0 = neutra). */
    public int tinte() {
        if (temperatura == 0) return 0x38FF9A3C;
        if (temperatura == 2) return 0x30509CFF;
        return 0;
    }

    /** Pasa la rejilla, el tamaño real y las partes al lienzo. */
    public void aplicar(TracingView v, DisplayMetrics dm) {
        v.setGridEnabled(rejilla);
        v.setDesbloqueoTactil(desbloqueoTactil);
        v.setRejilla(cuadrada, divisiones, filas, columnas, color, grosor, diagonales);
        v.setPxPorCm(pxPorCm(dm));
        float[] p = MEDIDAS_PAPEL[Math.max(0, Math.min(MEDIDAS_PAPEL.length - 1, papel))];
        v.setPartes(partes, p[0], p[1], papel == 2);
        if (v.tamanoReal() != tamanoReal || v.cmAncho() != cm) v.setTamanoReal(tamanoReal, cm);
    }
}
