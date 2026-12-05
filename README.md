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
- **Capas que se tocan.** Hasta 8 capas (imágenes, textos o emojis). Toca una para elegirla, arrástrala para moverla y pellízcala o usa las esquinas para escalarla y girarla. Fuera de la capa, dos dedos hacen zoom; tocar un hueco la suelta y el doble toque encaja la vista (sobre un texto, lo edita).
- **Deshacer y rehacer para todo.** Mover, escalar, girar, quitar el fondo, varita, lazo y pincel, textos, contorno, lienzo, opacidad, fondo, color, añadir, duplicar, ordenar, borrar y colapsar capas: los últimos 30 pasos se deshacen con ↶ y se rehacen con ↷.
- **Giro con imán.** Al girar una capa, se queda recta (0°, 90°, 180° o 270°) cuando pasas cerca, con un pequeño toque de vibración.
- **Panel de capas.** Miniatura, nombre, estado de cada capa («Con fondo», «Fondo quitado · Suave»…), ojo para ocultarla y asa ⋮⋮ para cambiar el orden arrastrando; duplicar, colapsar (solo las capas visibles; las ocultas se conservan) y vaciar el lienzo.
- **Quitar el fondo, cuando tú quieras.** Las imágenes se abren tal cual. En «Quitar fondo» eliges el nivel con una vista previa en vivo: **No · Suave · Normal · Fuerte** (Suave solo quita papel casi liso y respeta las zonas claras del dibujo; Normal sirve para la mayoría; Fuerte también se lleva sombras y manchas, aunque puede comerse zonas claras, que se recuperan con Pincel › Restaurar). Bajo «Ajuste fino» están la tolerancia y el suavizado para quien quiera precisión. Solo se quita el fondo que toca los bordes, así que las zonas claras del dibujo se respetan.
- **Recorte a mano.** **Varita** (toca un color), **lazo** (rodea una zona para conservarla o borrarla) y **pincel** para borrar o restaurar con el tamaño que quieras. Cada trazo es un paso de deshacer.
- **Texto.** Varias líneas, fuentes Anton, Lilita, sans y serif, color, contorno, sombra suave, alineación, MAYÚSCULAS y caja de fondo con esquinas redondeadas. Se crea desde Añadir › Texto y se edita tocándolo dos veces; se vuelve a dibujar nítido al hacer zoom.
- **Memes en un toque.** Clásico (Anton blanco con borde negro arriba y abajo, ajustado al ancho), Franja (banda blanca arriba con texto negro) y Póster (banda negra abajo con texto blanco). Las bandas son capas de color, así que también salen en el PNG transparente y en los stickers.
- **Emojis** como capas: unos 80 para elegir.
- **Lienzo.** Proporción Original, 1:1, 4:5, 9:16 o 16:9 y márgenes arriba y abajo. El lienzo crece y nada se recorta.
- **Contorno y sombra** por capa, para que los recortes parezcan stickers.
- **Sólo líneas.** Convierte un dibujo en líneas de alto contraste, ideal para calcar o para stickers.
- **Color.** Saturación, contraste, brillo e invertir colores; fondo blanco, negro o gris.
- **Exportar.** Vista previa y formato PNG, PNG transparente, JPG o **sticker para WhatsApp** (512×512 WebP de hasta 100 KB, recortado al dibujo y con contorno blanco opcional). Guarda en la galería, **comparte** con cualquier app o añade el sticker a WhatsApp. Si la imagen aún tiene fondo, la hoja lo avisa y lo quita con un toque.
- **Mis stickers.** Hasta 10 paquetes de 30 stickers: crea, renombra y borra paquetes, elige de 1 a 3 emojis por sticker, borra los que sobren y añade cada paquete a WhatsApp por separado.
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
- El fondo se detecta a media resolución con un relleno desde los bordes y un color de referencia mediano. La distancia de color da más peso al tono que a la luz y las líneas del dibujo hacen de barrera, así que solo se quita el fondo conectado con el borde. Cada nivel fija una tolerancia y un suavizado; la máscara se suaviza y se aplica a resolución completa.
- Los retoques a mano (varita, lazo y pincel) se guardan en una máscara de tres estados (sin tocar, borrado, conservado) que se combina con la automática; restaurar gana a la máscara automática.
- El contorno es una dilatación del canal alfa por transformada de distancia y la sombra es la silueta desplazada y desenfocada; se calculan en el hilo de procesado y se guardan en caché.
- Los textos se dibujan con la escala de la vista y se vuelven a dibujar al soltar el gesto si el zoom cambia mucho, sin crear pasos de deshacer.
- El procesado va en un hilo aparte y descarta resultados antiguos si cambias ajustes mientras trabaja.
- El historial guarda instantáneas del documento que comparten las imágenes por referencia (nada se modifica en el sitio). Si ocupa demasiada memoria, primero suelta los resultados de los pasos viejos (se recalculan al volver) y después descarta los más antiguos.
- Compartir usa un proveedor de contenido propio, no exportado, que solo sirve la imagen recién creada en la caché.
- Las imágenes se cargan con la orientación EXIF corregida y un máximo de 1800 px de lado.
- Los paquetes de stickers se sirven con `StickerContentProvider` (contrato del ejemplo oficial de WhatsApp: `metadata`, `stickers/<id>` y `stickers_asset/<id>/<fichero>`). Cada paquete vive en su carpeta con un identificador estable, su `pack.json` y un icono de bandeja PNG de 96×96. Solo se sirven el icono y los stickers listados, con la ruta comprobada. Las escrituras son atómicas (fichero temporal y renombrado). WhatsApp pide un mínimo de 3 stickers; hasta que un paquete tenga tres propios, se completa con stickers de relleno de Punto. El paquete «Calco» de versiones anteriores se migra solo, con su identificador, sin perder stickers.

## Hoja de ruta

- **1.4 (esta versión):** texto y memes, emojis, lienzo con proporciones y márgenes, contorno y sombra, quitar el fondo por niveles (ya no es automático), lazo y pincel, varios paquetes de stickers con «Mis stickers», giro con imán.
- 1.3: deshacer y rehacer global, manipulación directa de capas, barras nuevas, panel de capas con miniaturas y reordenación, hoja de exportar con compartir, iconos propios y la estética de Punto.
- Collages y un **modo automático** que propone marcos, rejillas y plantillas.
- Mesa de luz avanzada: rejilla configurable, tamaño real en centímetros y calcar por partes.

## Créditos y licencia

Un proyecto de Partida Guardada · contacto: partida1guardada@gmail.com

- Código: [licencia MIT](LICENSE).
- **Punto**, la mascota (© Partida Guardada), y las fuentes Lilita One y Anton (SIL Open Font License 1.1) tienen su propia licencia: mira [arte/LEEME.md](arte/LEEME.md).
