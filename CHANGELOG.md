# Changelog — NFiles (`com.nfiles.app`)

## [v0.9.2] — 2026-12-18

### Propiedades dentro de la galería de imágenes
- Al pulsar «Propiedades» en el carrusel a pantalla completa, el panel de propiedades se abre directamente encima de la galería sin cerrarla ni perder la imagen actual.
- Modo compacto de solo propiedades (sin pestaña de resumen redundante) sobre un oscurecimiento suave que mantiene nítida la imagen de fondo, respetando el ancho adaptable en horizontal y el gesto atrás predictivo.
- Carga instantánea de dimensiones EXIF sin decodificar una vista previa adicional y sincronización en vivo con la galería al marcar favorito, renombrar, borrar o usar «Ir a ubicación».

---

## [v0.9.1] — 2026-12-15

### Quick Peek adaptable en horizontal
- Al girar el teléfono a horizontal, Quick Peek mantiene la misma anchura que en vertical y se ancla al borde derecho respetando la barra de estado y los recortes laterales (`displayCutout`), con entrada, salida y gesto atrás predictivo horizontales.
- Cabecera, pestañas y botones de acción (`Renombrar`, `Borrar`, `Abrir`) quedan siempre fijos y visibles mientras el contenido central usa un contenedor scrollable acotado a la altura disponible.
- Ajuste compacto automático en horizontal para el reproductor de audio FFT, vídeo, imagen y PDF con adaptación en vivo al rotar sin cerrar Quick Peek.

---

## [v0.9.0] — 2026-12-15

### Selección múltiple en la galería de imágenes
- Nuevo botón de selección (`✓`) en la barra superior de la galería para marcar fotos mientras navegas o haces zoom.
- Indicador numérico de orden (`#1`, `#2`…) sobre la imagen activa y en la tira inferior de miniaturas, donde una pulsación larga o un toque en la insignia alterna la selección sin perder la vista actual.
- La barra inferior se adapta automáticamente al modo selección (`Todo / Ninguno`, `Compartir (N)` y `Limpiar`), y el botón atrás limpia la selección antes de cerrar la galería.
- Al compartir varias imágenes (`ACTION_SEND_MULTIPLE`), ahora se envía el tipo MIME `image/*` cuando todos los archivos son imágenes, evitando que apps de mensajería o galerías los traten como archivos genéricos.

---

## [v0.8.1] — 2026-12-11

### Gesto atrás predictivo con vista previa real
- Al deslizar hacia atrás desde cualquier subcarpeta, búsqueda o filtro por categoría, ahora se muestra debajo la carpeta anterior real mediante una caché LRU de instantáneas (`RGB_565` a escala 0.75×) con parallax y sombreado progresivo.
- Transición compuesta por hardware hasta completar la salida antes de montar la nueva lista, evitando el salto visual al soltar el gesto y manteniendo la posición de scroll guardada.
- Aplicado también al salir de Ajustes, Almacenamiento y ventanas modales.

---

## [v0.8.0] — 2026-12-11

### Navegación y selección
- Añadido el botón `Todo` / `Ninguno` en la barra de selección múltiple para marcar o limpiar de una vez toda la lista visible.
- Soporte nativo para gesto atrás predictivo (`OnBackInvokedCallback` en Android 13 y `OnBackAnimationCallback` en Android 14+) respetando el cierre escalonado de editores, visores, paneles, búsqueda y carpetas; al llegar a la raíz sin paneles abiertos, cede el gesto al sistema para volver al launcher.
- Memoria de posición de scroll por carpeta (caché LRU de hasta 64 rutas) al navegar hacia atrás, usar la barra de ruta, cambiar de volumen o salir de una búsqueda.

---

## [v0.7.1] — 2026-12-10

### Correcciones en visor PDF y zoom
- Corregido el centrado del visor PDF a pantalla completa separando el área del documento de las barras superior e inferior.
- Ajustado el cálculo de límites y área útil en `ZoomImageView` para permitir el desplazamiento completo hasta los bordes de la imagen tras hacer zoom.
- Mejorada la continuidad del gesto al levantar un dedo después de pellizcar y la respuesta del doble toque para alternar el zoom.

---

## [v0.7.0] — 2026-12-10

### Visores multimedia y documentos
- Visor PDF nativo basado en `PdfRenderer` dentro de Quick Peek (zoom 1×–5× y cambio de página) con modo lectura a pantalla completa (zoom hasta 6×, desplazamiento lateral entre páginas y caché LRU de 3 páginas).
- Mini reproductor de audio integrado mediante `MediaExtractor`, `MediaCodec` y `AudioTrack` (con fallback a `MediaPlayer`) para MP3, M4A, Opus, OGG, FLAC, WAV, AAC y otros formatos de contenedor. Incluye espectrómetro DotMatrix 16×8 calculado por FFT Radix-2 de 1024 puntos sobre las muestras PCM decodificadas (sin permiso de micrófono) y barra de progreso táctil de 24 puntos.
- Galería de imágenes a pantalla completa con deslizamiento lateral entre archivos de la carpeta, precarga de adyacentes, tira de miniaturas, favoritos, propiedades y borrado directo.

### Editor rápido de texto y código
- Editor integrado para archivos de texto, Markdown, JSON y código fuente de hasta 2 MB.
- Numeración de líneas sincronizada dibujada en Canvas, búsqueda interna con navegación entre coincidencias, ajuste de línea, contador de líneas y bytes UTF-8, y validación/formateo JSON con `org.json`.

---

## [v0.6.0] — 2026-12-09

### Actualizador integrado vía GitHub Releases
- Comprobación silenciosa en segundo plano al iniciar (con caché de 6 horas) contra GitHub Releases; si hay una versión nueva, muestra un indicador discreto en Ajustes Rápidos y en Ajustes.
- Opción manual `Buscar actualizaciones` en Ajustes Avanzados con diálogo de novedades y tamaño de descarga.
- Descarga nativa del APK con barra de progreso DotMatrix (velocidad y tiempo restante) y lanzamiento directo del instalador de Android.
- Añadidos los permisos `INTERNET` y `REQUEST_INSTALL_PACKAGES` exclusivamente para este módulo.

---

## [v0.5.0] — 2026-12-09

### Primer lanzamiento público
- Identidad y componentes propios (`com.nfiles.app`, `NFilesProvider`, `NFilesIcons`, `DotMatrixView`) con soporte para 9 idiomas.
- Temas Claro, Oscuro y AMOLED con rejilla de puntos opcional y 5 colores de acento.
- Compilación directa con el SDK de Android y firma APK Signature Scheme v3, usando únicamente los 3 permisos base de almacenamiento.

---

## [v0.4.2] — 2026-12-09

### Refactorización interna
- Descomposición modular de `MainActivity` en controladores dedicados (`UiKit`, `QuickPeekController`, `TransferOverlayController`, `SettingsController`, `QuickPanelsController` y `FabAndModalsController`) manteniendo el comportamiento intacto.
- Eliminación de código muerto, deduplicación en `FileRepository` y `ExplorerAdapter` y compilación limpia con `javac -Xlint:all,-options,-deprecation -Werror`.

---

## [v0.4.1] — 2026-12-02

### Creación rápida y accesos directos
- Menú flotante desde `+` con 3 acciones rápidas y pulsación larga para crear carpeta al instante.
- Creación de rutas anidadas separadas por `/` con vista previa, notas/archivos rápidos (`.txt`, `.md`, `.json`, `.csv`, `.log`) y pegado inteligente desde el portapapeles (imagen, texto o JSON).
- Anclado de carpetas a la pantalla de inicio mediante `ShortcutManager`.

---

## [v0.4.0] — 2026-12-02

### Transferencias, integridad y zoom
- Panel de progreso DotMatrix (2×16 puntos) con velocidad, destino, ETA y cancelación segura con limpieza de archivos parciales.
- Fusión de carpetas al copiar/mover y modal comparativo de conflictos (`Conservar ambos`, `Omitir`, `Reemplazar` y aplicar a todos).
- Pestaña de propiedades en Quick Peek con cálculo bajo demanda y verificación de hashes SHA-256 y MD5.
- Visor de imágenes con zoom por pellizco (1×–5×), doble toque y modo pantalla completa (hasta 6×) con orientación EXIF corregida.
