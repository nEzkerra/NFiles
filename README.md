# NFiles (`com.nfiles.app`)

![Platform](https://img.shields.io/badge/Android-SDK%2035%20(minSdk%2029)-111111?style=flat-square)
![Language](https://img.shields.io/badge/Java-100%25%20Nativo-111111?style=flat-square)
![Refresh Rate](https://img.shields.io/badge/UI-120%20Hz%20DotMatrix-111111?style=flat-square)
![Dependencies](https://img.shields.io/badge/Dependencias-Cero-111111?style=flat-square)
![Latest Version](https://img.shields.io/badge/Versión-v0.9.0-D71921?style=flat-square)

Explorador de archivos nativo para Android desarrollado en **Java puro**, sin dependencias externas ni Gradle, optimizado para pantallas a **120 Hz** y diseñado bajo una estética minimalista monocroma con tipografía editorial y matricial **DotMatrix**.

---

## Características principales

- **100% Java nativo (`minSdk 29` → `targetSdk 35`):** Compilación directa mediante `aapt2`, `javac`, `d8`, `zipalign` y `apksigner` en ~12 segundos sin sobrecarga de Gradle.
- **Permisos transparentes y mínimos:**
  - **Almacenamiento:** `MANAGE_EXTERNAL_STORAGE`, `READ_EXTERNAL_STORAGE` (hasta API 32) y `WRITE_EXTERNAL_STORAGE` (hasta API 29).
  - **Actualizador integrado:** `INTERNET` y `REQUEST_INSTALL_PACKAGES` (exclusivamente para consultar y descargar tus releases oficiales desde GitHub Releases).
  - Cero telemetría, cero analíticas, cero anuncios y cero permisos de cámara, ubicación, micrófono o contactos.
- **Gestión avanzada de archivos y almacenamiento:**
  - Selector multivolumen (`INT`, `SD`, `USB`/OTG) con barra matricial de 30 puntos y análisis visual de espacio con gráfico circular interactivo.
  - Miniaturas asíncronas (`LruCache`) de imágenes/vídeo en lista y cuadrícula de 2 columnas con rotación EXIF.
  - Búsqueda en tiempo real, filtros por categoría, favoritos y accesos directos de carpetas en el launcher (`ShortcutManager`).
  - **Navegación fluida 120 Hz (`v0.8.0`–`v0.8.1`):** píldora **`Todo` / `Ninguno`** en la barra de selección, **gesto atrás predictivo nativo a 120 Hz** (con vista previa real de la carpeta anterior y Back-to-Home automático en raíz) y **memoria de posición de scroll** por carpeta (caché LRU de 64 rutas).
  - Copia/movimiento con combinación de carpetas (*merge*), modal comparativo de conflictos, barra de progreso **DotMatrix 2×16** en tiempo real y cancelación segura.
  - Compresión y descompresión ZIP, notas/archivos rápidos, pegado inteligente desde el portapapeles (imagen, texto o JSON) y calculador/verificador **SHA-256 / MD5**.
- **Quick Peek Media Pro & Visor Pro:**
  - **Visor PDF nativo (`PdfRenderer`):** navegación página a página con pinch-to-zoom dentro de Quick Peek y modo lectura centrado a pantalla completa `1×`–`6×` con caché LRU y paneo completo tras hacer zoom.
  - **Mini Reproductor de Audio DotMatrix (FFT PCM real):** compatibilidad amplia (`.mp3`, `.m4a`, `.opus`, `.ogg`, `.flac`, `.wav`, `.aac`, `.amr`, `.mka`, etc.) con espectrómetro **16×8** calculado por **FFT Radix-2** sobre el audio PCM decodificado (cero permiso de micrófono) y barra interactiva de 24 puntos Canvas.
  - **Galería Swipe 120 Hz con selección múltiple (`v0.9.0`):** deslizamiento lateral entre imágenes con precarga, tira inferior de miniaturas con **selección múltiple ordenada (`#1`, `#2`…)**, barra inferior adaptativa y **compartir masivo `image/*`**, además de favoritos, propiedades y borrado directo.
  - **Editor Rápido de Texto / JSON / MD / Código:** editor nativo con números de línea sincronizados en Canvas, barra de búsqueda interna, ajuste de línea, contador UTF-8 en vivo y formateador/validador **`org.json`** para JSON.
- **Auto-Updater nativo desde GitHub Releases:**
  - Comprobación silenciosa en segundo plano al abrir la app (caché de 6 h) con burbujas guía minimalistas en *Ajustes Rápidos* y *Ajustes*.
  - Búsqueda manual en *Ajustes Avanzados*, modal de novedades estilo *Quick Peek*, descarga nativa con progreso DotMatrix y lanzamiento directo del instalador de Android.
- **Personalización e idiomas:**
  - Modos **Claro**, **Oscuro**, **AMOLED** y textura **Dot Grid**, junto con 5 colores de énfasis adaptados a contraste **WCAG AA** (`Rojo`, `Azul`, `Amarillo`, `Verde`, `Morado`).
  - Tipografía de títulos **Serif** o **DotMatrix** (5×5 Canvas).
  - **9 idiomas offline** (`es`, `en`, `pt`, `fr`, `de`, `uk`, `zh`, `ja`, `ko`, **272 claves verificadas**) + detección automática del sistema.

---

## Compilación

Requiere Android SDK 35 (p. ej. `/opt/android-sdk` o definir `ANDROID_SDK_ROOT` / `ANDROID_HOME`):

```bash
bash build.sh
```

Para firmar una release oficial en local, proporciona las variables de entorno `NFILES_KEYSTORE`, `NFILES_KEY_ALIAS`, `NFILES_KEYSTORE_PASS` y `NFILES_KEY_PASS` (o un archivo local `.signing.env` excluido de Git). Si no están presentes, `build.sh` genera automáticamente un keystore de depuración efímero dentro de `build/` para pruebas locales.

## Releases automáticas (GitHub Actions)

Al publicar una Release en GitHub, el workflow [`.github/workflows/release.yml`](.github/workflows/release.yml) compila el APK directamente en GitHub, valida `javac -Werror`, comprueba los 5 permisos declarados, verifica la firma **APK Signature Scheme v3** usando los secretos cifrados del repositorio (`NFILES_KEYSTORE_B64`, `NFILES_KEY_ALIAS`, `NFILES_KEYSTORE_PASS`, `NFILES_KEY_PASS`) y adjunta `NFiles-vX.Y.Z-native.apk` automáticamente.

Consulta el historial completo en [`CHANGELOG.md`](CHANGELOG.md).

---

> Proyecto de código independiente de diseño minimalista dot-matrix.
