# Changelog — NFiles (`com.nfiles.app`)

## [v0.9.0] (`versionCode 17`) — 2026-12-15

### Nuevas características — Selección múltiple y compartir masivo en Galería Swipe (`GalleryOverlayController`, `MainActivity`, `FileRepository`, `AppStrings`)
- **Selección rápida ordenada (`#1`, `#2`…) dentro de la Galería Swipe:**
  - Añadido estado ordenado `LinkedHashSet<String> selectedPaths` (se limpia al abrir y al cerrar definitivamente) y botón circular **`✓`** (`selectBtn`, `38dp × 38dp`) en `topBar` junto a Favoritos para marcar/desmarcar la foto visible sin interrumpir el swipe a 120 Hz ni el zoom.
  - Cuando hay selección activa: `selectBtn` se rellena con `theme.accent` sobre las fotos marcadas, `stageWrap` muestra una píldora discreta **`#N`** en la esquina superior izquierda y `counterTv` pasa a formato **`X / Y · N SEL.`**.
- **Tira de miniaturas interactiva con insignias de orden:**
  - Añadida insignia circular de orden en el índice `2` de cada miniatura (preservando intactos `thumbIv` en índice `0` y `fallbackIv` en índice `1` para el lazy-binding).
  - Pulsación larga sobre cualquier miniatura, clic en su insignia `✓`/`#N` o clic sobre la miniatura activa (en modo selección) alterna su selección; tocar cualquier otra miniatura navega a ella en grande sin perder la selección acumulada.
- **Barra inferior adaptativa de 3 píldoras y cierre seguro en 2 pasos:**
  - En modo normal conserva **`Propiedades` | `Compartir` | `Borrar`**; al activar selección reutiliza las mismas 3 píldoras como **`Todo` / `Ninguno` | `Compartir (N)`** (destacada en `theme.accent` / `theme.accentOn`) **`| Limpiar`**.
  - Al pulsar Atrás/Cerrar con selección activa limpia primero la selección; al segundo toque cierra la galería. Borrar una foto marcada la elimina también de `selectedPaths`.
- **Compartir masivo compatible con mensajería y galerías (`FileRepository`):**
  - Actualizado `GalleryOverlayController.Host.shareFiles(List<String>)` conectado a `repo.shareFilesNative(...)`.
  - En `ACTION_SEND_MULTIPLE`, detecta automáticamente si todos los archivos son imágenes (`isPreviewableImageExtension`) para enviar MIME **`image/*`** en lugar de `*/*`.
- **Localización y permisos:**
  - Añadidas **5 claves simétricas** (`gallery_select_all`, `gallery_select_none`, `gallery_clear_sel`, `gallery_share_count`, `gallery_counter_sel`) en los **9 idiomas** (**272 claves verificadas**).
  - Mantenidos estrictamente los **5 permisos** y cero dependencias externas.

---

## [v0.8.1] (`versionCode 16`) — 2026-12-11

### Corrección y mejora del gesto atrás predictivo a 120 Hz (`MainActivity`, `SettingsController`, `UiKit`)
- **Previsualización real de la carpeta anterior al deslizar hacia atrás:**
  - Envoltorio `explorerViewport` con capa inferior `backPeekIv` + `backPeekScrim` alimentada por una caché LRU ligera (`folderPeekSnapshots`, máx. 6 niveles, `RGB_565` a escala 0.75×, invalidada automáticamente al cambiar tema/fondo/idioma/vista).
  - Al deslizar hacia atrás desde cualquier subcarpeta, búsqueda o categoría, se revela en tiempo real la carpeta padre real debajo con efecto parallax suave y aclarado progresivo del scrim.
- **Fluidez real 120 Hz sin saltos ni tirones:**
  - Composición acelerada por GPU (`LAYER_TYPE_HARDWARE`) durante el gesto, curva desacelerada estilo Material 3 Predictive Back, pivote adaptado al borde del gesto, esquinas redondeadas progresivas (`dp(24)`) y borde sutil monocromo (`theme.border`) visible incluso en modo AMOLED.
  - Eliminado el salto hacia atrás al soltar el dedo: la carpeta saliente continúa su desplazamiento hacia fuera de forma continua mientras la nueva lectura del directorio se mantiene en espera hasta finalizar la salida (`150 ms`), sustituyendo la instantánea por el `ListView` real (ya posicionado en su `ScrollAnchor`) en el mismo frame sin parpadeo.
  - Extendido también a **Ajustes** (`SettingsController`), **Almacenamiento** (`storageScreen`) revelando `mainStage` detrás, y modales (`modalCard`) con salida continua sin salto.

---

## [v0.8.0] (`versionCode 15`) — 2026-12-11

### Nuevas características — Selección rápida, Atrás predictivo y Memoria de scroll
- **Botón «Seleccionar todo» (`Todo` / `Ninguno`) en la barra de selección (`MainActivity`, `AppStrings`):**
  - Añadida píldora compacta **`Todo` / `Ninguno`** en la cabecera de `selectionBar` junto a **Cancelar** (manteniendo las 5 acciones limpias en `selectionActionsRow`).
  - Marca todos los elementos visibles ordenados (`lastSortedItems`) con un toque; cuando todos están seleccionados, la píldora se resalta con el color de énfasis activo (`theme.accent`) y al pulsarla limpia la selección (`clearSelection()`).
  - Añadidas las claves simétricas `select_all` y `select_none` en los **9 idiomas** de `AppStrings.java` (**267 claves verificadas**).
- **Gesto atrás predictivo nativo (`AndroidManifest.xml`, `MainActivity`, `SettingsController`, `FabAndModalsController`):**
  - Activado `android:enableOnBackInvokedCallback="true"` en `AndroidManifest.xml`.
  - Registrados `OnBackInvokedCallback` (API 33) y `OnBackAnimationCallback` (API 34+) con previsualización fluida a 120 Hz replicando exactamente la prioridad interna de `onBackPressed()` (editor de texto → PDF → galería → conflicto/progreso → selector de idioma → modal → Quick Settings/Favoritos → ajustes → almacenamiento → burbujas FAB → selección → búsqueda → categoría → subir carpeta → portapapeles).
  - Sincronización dinámica mediante `syncBackCallbackState()`: cuando el usuario está en la raíz del volumen sin overlays, selección, búsqueda, categoría ni portapapeles activos, el callback se desregistra para permitir el **Back-to-Home predictivo nativo** de Android hacia el launcher.
- **Memoria de posición de scroll al navegar (`MainActivity`):**
  - Registro ligero `ScrollAnchor(index, topPx, viewMode)` en un caché LRU acotado (`LinkedHashMap`, máximo 64 rutas) respetando el padding superior de `explorerList` mediante `setSelectionFromTop`.
  - Guarda la posición al entrar en subcarpetas, cambiar de volumen, iniciar búsqueda o activar categorías; la restaura automáticamente al subir de carpeta (`goUp()`), pulsar un breadcrumb ancestro, volver a un volumen visitado o salir de búsqueda/categoría.
  - Prioridad absoluta garantizada para `pendingRevealPath` (*Ir a ubicación*), validación de coherencia con `viewMode` (`list` vs `grid`) y acotación segura del índice si cambiaron los archivos.

### Permisos y compatibilidad
- Mantenidos estrictamente los mismos **5 permisos** y cero dependencias externas.

---

## [v0.7.1] (`versionCode 14`) — 2026-12-10

### Correcciones en Visor PDF y Gestos (`PdfViewerController`, `ZoomImageView`)
- **Centrado exacto en modo Lectura PDF a pantalla completa (`PdfViewerController`):**
  - Reorganizado el overlay de lectura en una columna vertical con visor dedicado entre la barra superior y la barra inferior (`stageWrap`), evitando el desplazamiento hacia abajo/derecha y el recorte provocado por el padding asimétrico anterior.
- **Movimiento libre al hacer zoom y gestos refinados (`ZoomImageView`):**
  - Corregidos `fitImageToView()` y `fixTranslation()` para calcular dimensiones y límites sobre el área útil real (descontando `padding`) con `setCropToPadding(true)`, desbloqueando el desplazamiento completo hasta los bordes tras hacer zoom.
  - Añadido seguimiento continuo al levantar un dedo tras el pellizco (`ACTION_POINTER_UP`), paneo simultáneo durante zoom de dos dedos y corrección de orden en `ACTION_DOWN` para que el doble toque anime correctamente sin autocancelarse.

---

## [v0.7.0] (`versionCode 13`) — 2026-12-10

### Nuevas características — Quick Peek Media Pro & Visor Pro
- **Visor PDF nativo integrado (`PdfViewerController`):**
  - Vista previa interactiva de páginas PDF dentro de *Quick Peek* mediante `android.graphics.pdf.PdfRenderer` conectada a `ZoomImageView` (`1×`–`5×`), selector de página `‹ X / Y ›` y acceso directo al modo **Lectura** a pantalla completa (`1×`–`6×` con swipe horizontal entre páginas y caché LRU de 3 páginas sobre fondo blanco limpio).
  - Gestión segura de PDFs protegidos/cifrados y apertura externa discreta opcional.
- **Mini Reproductor de Audio DotMatrix con FFT PCM en tiempo real (`AudioDotEngine`, `DotEqualizerView`, `DotScrubberView`):**
  - Reproducción nativa multiformato (`.mp3`, `.m4a`, `.opus`, `.ogg`, `.oga`, `.flac`, `.wav`, `.aac`, `.amr`, `.mka`, `.3ga`, `.aif`, etc.) usando `MediaExtractor` + `MediaCodec` + `AudioTrack`, con fallback automático a `MediaPlayer` para contenedores atípicos.
  - **Espectrómetro DotMatrix `16×8` a 120 Hz** dirigido directamente por una **FFT Radix-2 de 1024 puntos** calculada en tiempo real sobre las muestras PCM decodificadas (espectro clásico izquierda → derecha de graves a agudos con caída suave y punto de pico por columna, **0 permisos nuevos / sin permiso de micrófono**).
  - Barra interactiva táctil de **24 puntos Canvas** (cero sliders *Liquid Glass*), saltos `-10s` / `+10s`, inicio en pausa esperando al usuario, liberación inmediata al cerrar *Quick Peek* y pausa automática en segundo plano.
- **Galería Swipe 120 Hz (`GalleryOverlayController`, `ZoomImageView`):**
  - Deslizamiento lateral fluido a `1×` entre todas las imágenes de la carpeta actual (o hermana desde Favoritos/Espacio), con precarga de adyacentes, tira inferior de miniaturas cacheadas en `ThumbnailLoader`, estrella de favoritos sincronizada, compartir, propiedades directas y borrado in situ.
- **Editor rápido nativo TXT / JSON / MD / Código (`TextEditorController`):**
  - Compatible con todos los archivos de texto y código soportados (`.txt`, `.md`, `.json`, `.csv`, `.log`, `.xml`, `.html`, `.css`, `.js`, `.ts`, `.tsx`, `.jsx`, `.kt`, `.java`, `.py`, `.c`, `.cpp`, `.h`, `.sh`, `.yml`, `.yaml`, `.ini`, `.cfg`, `.conf`, `.gradle`, `.env`, `.toml`, `.properties`, `.sql`, hasta 2 MB).
  - Gutter sincronizado en Canvas con números de línea para líneas visibles, barra interna **Buscar** (`‹`/`›` con salto y conteo), alternador de ajuste de línea, contador en vivo de líneas y bytes UTF-8, guardia ante cambios sin guardar y validador/formateador JSON en vivo (`org.json`).

### Permisos, calidad y localización
- Mantenidos estrictamente los mismos **5 permisos** de `v0.6.0` (cero `RECORD_AUDIO`, cero trackers y cero dependencias externas).
- Añadidas **39 claves simétricas** en los **9 idiomas** (`AppStrings.java`), alcanzando **265 claves verificadas** en cada idioma.

---

## [v0.6.0] (`versionCode 12`) — 2026-12-09

### Nuevas características — Auto-Updater nativo integrado
- **Comprobación silenciosa al arrancar y búsqueda manual bajo demanda:**
  - Al abrir la aplicación, consulta silenciosamente en segundo plano la última release pública en GitHub (`nEzkerra/NFiles` con caché de 6 horas) sin mostrar mensajes intrusivos si hay actualización disponible.
  - Nueva tarjeta **`Buscar actualizaciones`** en *Ajustes Avanzados* que consulta GitHub Releases en tiempo real:
    - Si ya estás al día, muestra el mensaje informativo **"No hay actualizaciones disponibles"**.
    - Si hay una versión más reciente, abre un modal estilo *Quick Peek* con las novedades, tamaño de descarga y acciones **Actualizar** / **Cancelar**.
- **Burbujas guía minimalistas en el color de énfasis:**
  - Cuando existe una actualización disponible, aparece automáticamente una pequeña burbuja circular con el **color de énfasis activo** y una **flecha blanca hacia abajo (`↓`)** sobre el botón de *Ajustes Rápidos* y encima del botón **`Ajustes`** dentro del panel desplegable.
- **Descarga nativa DotMatrix 2×16 e instalación directa:**
  - Al pulsar **Actualizar**, la descarga del `.apk` se muestra al instante en el panel nativo de progreso (**matriz DotMatrix 2×16 + porcentaje 5×5 + velocidad, bytes y ETA** con cancelación segura).
  - Al llegar al 100%, lanza directamente el instalador del sistema de Android (`NFilesProvider` + `REQUEST_INSTALL_PACKAGES`) respetando todos tus datos actuales.

### Permisos, localización y repositorio abierto
- Añadidos únicamente los permisos estrictamente necesarios **`INTERNET`** y **`REQUEST_INSTALL_PACKAGES`** junto a los 3 permisos mínimos de almacenamiento (cero trackers, cero analíticas, cero publicidad).
- Añadidas **15 nuevas claves** y actualizado `perm_badge` en los **9 idiomas** (`AppStrings.java`), alcanzando **226 claves simétricas verificadas** en cada idioma.
- Publicado el repositorio **`nEzkerra/NFiles`** en abierto con compilación, lint estricto (`javac -Werror`), verificación de permisos y firma **APK Signature Scheme v3** automáticas en GitHub Actions.

---

## [v0.5.0] (`versionCode 11`) — 2026-12-09

### Rebranding completo y migración a GitHub
- **Nueva identidad `NFiles` (`com.nfiles.app`):**
  - Refactorizados paquete (`com.nfiles.app`), etiqueta de aplicación (`NFiles`), tema (`Theme.NFiles`), proveedor (`NFilesProvider`), conjunto de iconos (`NFilesIcons`), preferencias internas (`nfiles_prefs`) y todas las referencias internas de código.
- **Tipografía matricial `DotMatrix` y acento rojo simplificado:**
  - Renombrado el componente de tipografía matricial a `DotMatrixView` y la opción de fuente a **DotMatrix** en los **9 idiomas**.
  - Renombrado el color de énfasis rojo de marca a **Rojo** / **Red** (y equivalente natural) en los **9 idiomas** de `AppStrings.java`.
- **Seguridad y firma limpia:**
  - Generado keystore limpio `nfiles.keystore` (excluido de Git mediante `.gitignore`) con soporte en `build.sh` para variables de entorno / `.signing.env` y fallback efímero de depuración local.
  - Migrado el repositorio fuente a GitHub (`nEzkerra/NFiles`, privado) excluyendo prototipos HTML y artefactos compilados.

---

## [v0.4.2] (`versionCode 10`) — 2026-12-09

### Refactorización y limpieza de código (comportamiento 100% idéntico)
- **Descomposición modular de `MainActivity.java`:**
  - Reducido `MainActivity.java` de `5,499` líneas a `1,752` líneas extrayendo 6 módulos cohesivos sin alterar el comportamiento ni la fluidez 120 Hz: `UiKit.java`, `QuickPeekController.java`, `TransferOverlayController.java`, `SettingsController.java`, `QuickPanelsController.java` y `FabAndModalsController.java`.
- **Eliminación de código muerto y funciones huérfanas:**
  - Eliminados métodos sin referencias (`FileRepository.getDefaultPinned`, `FileRepository.listSubDirsSyncAsync`, `AppStrings.getLangPref`, `ThemePalette.getAccentConfig`, `ThemePalette.ripple`, `ZoomImageView.getCurrentZoom`), campos, parámetros e imports sin uso, y **7 claves huérfanas** en los 9 idiomas (`AppStrings.java`, pasando de 218 a **211 claves simétricas** verificadas).
  - Reducida la visibilidad de métodos auxiliares internos a `private` y deduplicada la lógica repetida en `FileRepository` (`measureDir` en una sola pasada y limpieza centralizada en `extractZipAsync`) y `ExplorerAdapter` (`bindItemIconAndThumb`, `bindRightActionSlot`).
- **Verificación estricta y compatibilidad:**
  - Compilación limpia con `javac -Xlint:all,-options,-deprecation -Werror` (0 errores, 0 advertencias).
  - Mantenidos los **3 permisos mínimos de almacenamiento**, arquitectura 100% Java nativo (SDK 35, 120 Hz), las 4 correcciones críticas de no-regresión y la firma **APK Signature Scheme v3**.

---

## [v0.4.1] (`versionCode 9`) — 2026-12-02

### Nuevas características
- **Burbujas flotantes desde el botón `+` (sin desenfoque, foco intacto):**
  - Al pulsar `+`, el icono rota 45° a `×` y despliega **3 píldoras flotantes escalonadas** hacia arriba sin oscurecer ni desenfocar la lista de archivos.
  - **Pulsación larga en `+`:** atajo directo a *Nueva carpeta*.
- **Carpetas anidadas / árbol rápido:**
  - El modal de *Nueva carpeta* acepta rutas separadas por `/` (p. ej. `Proyecto/2026/Assets`), muestra una vista previa en vivo de la jerarquía y crea todos los niveles de golpe.
- **Nuevo archivo de texto / Nota rápida:**
  - Modal con campo de nombre, **5 chips de extensión** (`.txt`, `.md`, `.json`, `.csv`, `.log`), cuerpo multilínea opcional y contador UTF-8 en vivo.
- **Pegar del portapapeles (Imagen / Texto / JSON):**
  - La burbuja superior detecta automáticamente el contenido del portapapeles de Android (`IMG`, `TXT` o `JSON`) mostrando una insignia de color de énfasis.
  - Abre una vista previa rápida con nombre editable para guardar imágenes copiadas (`PNG`/`JPG`/`WEBP`/`GIF`) o notas/JSON en la carpeta actual.
- **Anclar carpeta al inicio desde Quick Peek (`ShortcutManager`):**
  - Nuevo botón circular en la cabecera de Quick Peek (solo para carpetas, junto a `★` y `✕`) para crear un **acceso directo en el launcher del sistema** con icono adaptativo monocromo y punto de color de énfasis que abre la app directamente en esa carpeta (`singleTop`, cero permisos extra).
- **Icono Quick Peek actualizado a tres puntos verticales:**
  - Sustituido el icono del ojo en todas las tarjetas de archivo y carpeta (tanto en vista Lista como en vista Iconos) por **3 puntos verticales** minimalistas (`THREE_DOTS`), manteniendo intacto el ojo en Ajustes Rápidos para *Ocultos (.)*.

### Mejoras internas y localización
- Añadidas **21 nuevas claves** en los **9 idiomas** (`AppStrings.java`), alcanzando **218 claves verificadas** en cada idioma.
- Mantenidos los **3 permisos mínimos de almacenamiento**, arquitectura 100% Java nativo (SDK 35, 120 Hz) y firma **APK Signature Scheme v3**.

---

## [v0.4.0] (`versionCode 8`) — 2026-12-02

### Nuevas características
- **Progreso real Dot-Matrix con cancelación segura:**
  - Nuevo panel de progreso nativo minimalista con barra matricial Canvas de **2 filas × 16 columnas (32 puntos)** en el color de énfasis activo y pulso sutil en el punto en curso (`DotProgressBarView`).
  - Indicador de **porcentaje en tipografía matricial** adaptado al color de énfasis.
  - Medición en tiempo real de bytes procesados/totales, velocidad de transferencia (`MB/s` / `KB/s`), ruta de destino y tiempo estimado restante (ETA) para **Copiar, Mover, Crear ZIP, Extraer ZIP y Borrar**.
  - Botón **Cancelar operación** con detención segura y limpieza automática de archivos o ZIPs incompletos.
  - Retardo inteligente de `350 ms` para evitar parpadeos en operaciones instantáneas.
- **Resolución de conflictos al Copiar / Mover + Combinación de carpetas (*Merge*):**
  - Al copiar o mover carpetas hacia un destino donde ya existe una carpeta homónima, el contenido se **combina automáticamente** (*merge*), preguntando únicamente cuando colisionan archivos concretos.
  - Nuevo modal comparativo **Origen vs Destino** (tamaño y fecha de modificación) con las acciones: **`Conservar ambos`** (`nombre (1).ext`, destacada con el color de énfasis), **`Omitir`** y **`Reemplazar`**.
  - Opción **"Aplicar a todos los conflictos"** para resolver lotes completos en un toque.
- **Propiedades completas + Cálculo de integridad SHA-256 / MD5 en Quick Peek:**
  - Nueva barra de pestañas **`Resumen`** / **`Propiedades`** dentro de Quick Peek.
  - Visualización de ruta completa (tocable para copiar al portapapeles), tamaño exacto en bytes, tipo MIME, dimensiones/duración multimedia, fecha completa con segundos y permisos POSIX.
  - Calculador bajo demanda en segundo plano (una sola lectura del archivo) para **SHA-256** y **MD5**, con mini barra de progreso de 12 puntos, botones individuales **COPIAR** y verificador en vivo al pegar un hash (`✓ OK` / `✕ ≠`).
- **Pinch-to-Zoom 120 Hz + Visor a pantalla completa en Quick Peek:**
  - Nuevo visor nativo `ZoomImageView` sin barras ni controles intrusivos: soporte de **pellizco (`1×`–`5×`)**, **doble toque (`1× ↔ 2.5×`)**, arrastre limitado a los bordes, insignia temporal de aumento y píldora rápida **`Reset 1×`**.
  - Botón **`⛶`** en la esquina de la imagen para abrir el **visor a pantalla completa** dentro de la propia app (hasta `6×` de zoom).
  - Decodificación de previsualizaciones a mayor resolución con corrección automática de orientación **EXIF**.

### Mejoras internas y localización
- Añadidas **44 nuevas claves de traducción** en los **9 idiomas** (`es`, `en`, `pt`, `fr`, `de`, `uk`, `zh`, `ja`, `ko`), alcanzando **197 claves verificadas** en cada idioma.
- Mantenida la arquitectura 100% Java nativo (SDK 35, 120 Hz, cero dependencias externas), los **3 permisos mínimos de almacenamiento** y la firma **APK Signature Scheme v3**.
