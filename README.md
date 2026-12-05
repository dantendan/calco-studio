<p align="center">
  <img src="docs/img/icono.png" width="160" alt="Icono de Calco Studio: Punto junto a un folio con una estrella a medio calcar">
</p>

<h1 align="center">Calco Studio</h1>
<p align="center"><b>Calca, recorta y crea.</b><br>
Mesa de luz y editor de imágenes por capas para Android: calcos, stickers de WhatsApp, memes y collages.<br>
Sin cuenta, sin anuncios, sin marca de agua y sin conexión a internet.</p>

<p align="center">
  <a href="https://dantendan.github.io/calco-studio/">Página web</a> ·
  <a href="https://github.com/dantendan/calco-studio/releases/latest">Descargar la APK</a>
</p>

---

## Qué hace

- **Mesa de luz.** Pon una imagen, coloca un folio encima y pulsa el **candado**: la interfaz desaparece, el brillo sube al máximo, la pantalla no se apaga y el tacto queda desactivado para que el papel no mueva nada. Se sale pulsando **VOL+ y VOL− a la vez** o manteniendo **dos dedos quietos 3 segundos** (un anillo muestra el progreso).
- **Capas que se tocan.** Hasta 8 imágenes. Toca una para elegirla, arrástrala para moverla y pellízcala o usa las esquinas para escalarla y girarla. Fuera de la capa, dos dedos hacen zoom; tocar un hueco la suelta y el doble toque encaja la vista.
- **Deshacer y rehacer para todo.** Mover, escalar, girar, recortar, retoques de la varita, opacidad, fondo, color, añadir, duplicar, ordenar, borrar y colapsar capas: los últimos 30 pasos se deshacen con ↶ y se rehacen con ↷.
- **Panel de capas.** Miniatura, nombre, ojo para ocultarla y asa ⋮⋮ para cambiar el orden arrastrando; duplicar, colapsar y vaciar el lienzo.
- **Quitar el fondo.** Automático por capa (pensado para dibujos sobre papel y fondos lisos) y con **varita mágica** para retocar.
- **Sólo líneas.** Convierte un dibujo en líneas de alto contraste, ideal para calcar o para stickers.
- **Color.** Saturación, contraste, brillo e invertir colores; fondo blanco, negro o gris.
- **Exportar.** Vista previa y formato PNG, PNG transparente, JPG o **sticker para WhatsApp** (512×512 WebP recortado al dibujo, en su propio paquete). Guarda en la galería, **comparte** con cualquier app o añade el sticker a WhatsApp.
- **Fácil de usar.** Barra superior fija, herramientas abajo que cambian según lo que tengas seleccionado, paneles que dejan ver el resultado en vivo y pistas breves la primera vez.
- **Abre desde otras apps** con «Compartir» o «Abrir con».

## Instalar

1. Descarga `CalcoStudio-<versión>.apk` desde [Releases](https://github.com/dantendan/calco-studio/releases/latest).
2. Ábrela en el móvil. Si Android lo pide, permite instalar apps desde ese origen (el navegador o el gestor de archivos).
3. Requiere **Android 8.0** o superior.

La APK se firma siempre con la misma clave. Las versiones nuevas se instalan encima sin perder nada.

## Privacidad

Calco Studio **no tiene permiso de internet**: no puede enviar nada a ningún sitio. Las imágenes se procesan en el móvil y solo salen de él cuando tú las guardas o las compartes. En Android 9 o anterior pide permiso de almacenamiento únicamente para guardar en la galería.

## Compilar

Requiere JDK 17 y el SDK de Android.

```bash
./gradlew assembleRelease
```

La APK queda en `app/build/outputs/apk/release/`. Sin clave de publicación propia se firma con la de depuración; para usar una, crea un `keystore.properties` (con `storeFile`, `storePassword`, `keyAlias` y `keyPassword`) fuera del repositorio y apunta a él con la variable `CALCO_KEYSTORE_PROPS`.

El icono se regenera con `python3 herramientas/icono.py` (necesita Pillow).

## Detalles técnicos

- Java puro, sin dependencias externas. Android 8 (API 26) o superior.
- El fondo se detecta a media resolución con un relleno desde los bordes y un color de referencia mediano; la máscara se suaviza y se aplica a resolución completa.
- El procesado va en un hilo aparte y descarta resultados antiguos si cambias ajustes mientras trabaja.
- El historial guarda instantáneas del documento que comparten las imágenes por referencia (nada se modifica en el sitio). Si ocupa demasiada memoria, primero suelta los resultados de los pasos viejos (se recalculan al volver) y después descarta los más antiguos.
- Compartir usa un proveedor de contenido propio, no exportado, que solo sirve la imagen recién creada en la caché.
- Las imágenes se cargan con la orientación EXIF corregida y un máximo de 1800 px de lado.
- El paquete de stickers se sirve con `StickerContentProvider`. WhatsApp pide un mínimo de 3 stickers; hasta que haya tres dibujos propios, el paquete se completa con dos stickers de relleno de Punto.

## Hoja de ruta

- **1.3 (esta versión):** deshacer y rehacer global, manipulación directa de capas, barras nuevas, panel de capas con miniaturas y reordenación, hoja de exportar con compartir, iconos propios y la estética de Punto.
- Texto y memes, contorno y sombra para stickers, varios paquetes.
- Collages y un **modo automático** que propone marcos, rejillas y plantillas.
- Mesa de luz avanzada: rejilla configurable, tamaño real en centímetros y calcar por partes.

## Créditos y licencia

Un proyecto de Partida Guardada · contacto: partida1guardada@gmail.com

- Código: [licencia MIT](LICENSE).
- **Punto**, la mascota (© Partida Guardada), y la fuente Lilita One tienen su propia licencia: mira [arte/LEEME.md](arte/LEEME.md).
