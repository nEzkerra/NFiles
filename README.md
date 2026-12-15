# NFiles

Explorador de archivos para Android (`com.nfiles.app`) escrito en Java puro, sin Gradle, sin AndroidX y sin dependencias externas. Compila directamente con las herramientas del SDK 35 (`aapt2`, `javac`, `d8`, `zipalign` y `apksigner`) y construye toda su interfaz mediante vistas personalizadas en `Canvas`.

> [!NOTE]
> **Hecho 100 % con IA:** Todo el código de NFiles se ha generado mediante *vibecoding* con Google Antigravity. Se indica de forma explícita desde el inicio para quienes prefieran evitar software desarrollado con IA.

## Arquitectura y visores

Todo el proyecto se apoya únicamente en las APIs estándar de Android (API 29 a 35). La navegación funciona a 120 Hz e incluye gesto atrás predictivo nativo (`OnBackAnimationCallback` en Android 14+) con vista previa en vivo de la carpeta anterior, además de memoria de posición de scroll por ruta mediante caché LRU.

Para evitar dependencias de terceros, los visores y el editor están integrados directamente en la app:

- **Visor PDF:** renderizado mediante `PdfRenderer` dentro de Quick Peek y en modo lectura a pantalla completa con zoom hasta 6× y caché LRU de páginas.
- **Reproductor de audio con FFT:** decodificación con `MediaExtractor`, `MediaCodec` y `AudioTrack` (con fallback a `MediaPlayer`) y espectrómetro DotMatrix 16×8 calculado por FFT Radix-2 de 1024 puntos directamente sobre las muestras PCM, sin pedir permiso de micrófono.
- **Galería de imágenes:** desplazamiento lateral con precarga, tira de miniaturas, selección múltiple ordenada (`#1`, `#2`…) y envío conjunto con MIME `image/*`.
- **Editor de texto y código:** soporte para TXT, Markdown, JSON y código fuente (hasta 2 MB) con numeración de líneas en Canvas, búsqueda interna, ajuste de línea, conteo de bytes UTF-8 y validación/formateo JSON con `org.json`.

En apariencia ofrece modos Claro, Oscuro y AMOLED con textura opcional de rejilla de puntos, 5 colores de acento ajustados a contraste WCAG AA, títulos en Serif o tipografía matricial 5×5, y 9 idiomas disponibles offline (`es`, `en`, `pt`, `fr`, `de`, `uk`, `zh`, `ja`, `ko`).

## Gestión de archivos

Soporta almacenamiento interno, tarjetas SD y unidades USB/OTG, vista en lista o cuadrícula con miniaturas cacheadas y rotación EXIF, desglose visual de espacio, búsqueda instantánea, filtros por tipo, favoritos y accesos directos de carpeta en el launcher (`ShortcutManager`).

Para operaciones en disco incluye copia y movimiento con fusión de carpetas y comparativa de conflictos, barra de progreso matricial con velocidad, ETA y cancelación segura, compresión/extracción ZIP, notas rápidas, pegado desde el portapapeles (imagen, texto o JSON) y cálculo/verificación de hashes SHA-256 y MD5.

## Actualizaciones y permisos

El actualizador integrado consulta GitHub Releases cada 6 horas en segundo plano (o manualmente desde Ajustes), muestra las notas de la versión y descarga el APK para abrir el instalador de Android.

El manifiesto declara únicamente 5 permisos:

- `MANAGE_EXTERNAL_STORAGE`, `READ_EXTERNAL_STORAGE` (hasta API 32) y `WRITE_EXTERNAL_STORAGE` (hasta API 29) para acceder al almacenamiento.
- `INTERNET` y `REQUEST_INSTALL_PACKAGES` exclusivamente para consultar y descargar actualizaciones desde GitHub Releases.

No incluye analíticas, telemetría ni rastreadores.

## Compilación

Requiere JDK 11+ y Android SDK 35 (por defecto en `/opt/android-sdk`, o configurable con `ANDROID_SDK_ROOT` / `ANDROID_HOME`):

```bash
bash build.sh
```

Para firmar una release en local, define `NFILES_KEYSTORE`, `NFILES_KEY_ALIAS`, `NFILES_KEYSTORE_PASS` y `NFILES_KEY_PASS` (o usa un archivo `.signing.env`). Si no se especifican, `build.sh` genera un keystore temporal de depuración dentro de `build/`.

Al publicar una release en GitHub, [`.github/workflows/release.yml`](.github/workflows/release.yml) compila con `javac -Werror`, valida que el APK mantenga exactamente los 5 permisos declarados, comprueba la firma APK Signature Scheme v3 y adjunta el binario a la release.

Historial completo en [`CHANGELOG.md`](CHANGELOG.md).
