# NFiles (`com.nfiles.app`)

Explorador de archivos nativo para Android desarrollado en **Java puro**, sin dependencias externas ni Gradle, optimizado para pantallas a **120 Hz** y diseñado bajo una estética minimalista monocroma con tipografía editorial y matricial **DotMatrix**.

## Características principales

- **100% Java nativo (Android SDK 35, `minSdk 29`):** Compilación directa offline mediante `aapt2`, `javac`, `d8`, `zipalign` y `apksigner` en ~12 segundos.
- **Permisos estrictamente mínimos:** Solo solicita acceso al almacenamiento (`MANAGE_EXTERNAL_STORAGE`, `READ_EXTERNAL_STORAGE` hasta API 32, `WRITE_EXTERNAL_STORAGE` hasta API 29). Cero permisos de internet, cámara, ubicación, micrófono o contactos.
- **Gestión completa de almacenamiento y archivos:**
  - Selector multivolumen (`INT`, `SD`, `USB`/OTG) con barra matricial de 30 puntos y análisis visual de espacio con gráfico circular.
  - Miniaturas asíncronas de imágenes/vídeo en lista y cuadrícula de 2 columnas con soporte EXIF.
  - Búsqueda en tiempo real, filtros por categoría, favoritos y accesos directos de carpetas en el launcher (`ShortcutManager`).
  - Copia/movimiento con combinación de carpetas (*merge*), modal comparativo de conflictos, barra de progreso DotMatrix en tiempo real y cancelación segura.
  - Compresión y descompresión ZIP, notas/archivos de texto rápidos, pegado inteligente desde el portapapeles (imagen, texto o JSON), visor de imágenes con pinch-to-zoom (`1×`–`6×`) y calculador/verificador **SHA-256 / MD5**.
- **Personalización e idiomas:**
  - Modos Claro, Oscuro, **AMOLED** y textura **Dot Grid**, junto con 5 colores de énfasis adaptados a contraste **WCAG AA** (`Rojo`, `Azul`, `Amarillo`, `Verde`, `Morado`).
  - Tipografía de títulos **Serif** o **DotMatrix** (5×5 Canvas).
  - **9 idiomas offline** (`es`, `en`, `pt`, `fr`, `de`, `uk`, `zh`, `ja`, `ko`) + detección automática del sistema.

## Compilación

Requiere Android SDK 35 instalado en `/opt/android-sdk` (o ajustar `SDK` en `build.sh`):

```bash
bash build.sh
```

Para firmar una release oficial en local, proporciona las variables de entorno `NFILES_KEYSTORE`, `NFILES_KEY_ALIAS`, `NFILES_KEYSTORE_PASS` y `NFILES_KEY_PASS` (o un archivo local `.signing.env` excluido de Git). Si no están presentes, `build.sh` genera automáticamente un keystore de depuración efímero dentro de `build/` para pruebas locales.

## Releases automáticas (GitHub Actions)

Al publicar una Release en GitHub, el workflow [`.github/workflows/release.yml`](.github/workflows/release.yml) compila el APK directamente en GitHub, valida `javac -Werror`, comprueba los 3 permisos mínimos de almacenamiento, verifica la firma APK Signature Scheme v3 usando los secretos cifrados del repositorio (`NFILES_KEYSTORE_B64`, `NFILES_KEY_ALIAS`, `NFILES_KEYSTORE_PASS`, `NFILES_KEY_PASS`) y adjunta `NFiles-vX.Y.Z-native.apk` automáticamente.

---

> Proyecto de código independiente de diseño minimalista dot-matrix.
