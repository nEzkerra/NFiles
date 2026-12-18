# NFiles (`com.nfiles.app`) — Project Handoff & Architecture Guide

> **Current Version:** `v0.9.2` (`versionCode 19`) — 100% Native Android (Pure Java, Android SDK 35, 120 Hz, zero WebView, zero external dependencies).
> **Visible App Name:** `NFiles` (`android:label="NFiles"`)
> **Android Package ID:** `com.nfiles.app`
> **Primary Repository (GitHub):** `nEzkerra/NFiles` (public)
> **Release Signing Keystore:** `nfiles.keystore` (gitignored, excluded from Git — Certificate SHA-256: `AA:8F:F0:10:35:7D:7D:28:C5:31:39:AC:CB:CB:39:37:F5:DD:38:24:2E:5F:F6:DF:C3:C2:FA:33:F0:48:4A:09`)
> **Google Drive Signing Backup Folder:** `NFiles-Signing` (ID: `1qYboK8Q4CiM-_yq6d4I5gj2RWL9S131u` under `11Oc1ji9gdIS3lQx3ZXze5cvsSjSmOvmF`)

---

## 1. Non-Negotiable Principles & User Preferences

- **Language with User:** Always communicate with the user in **Spanish**.
- **Strictly Minimal Permissions (NEVER add others):**
  - `android.permission.MANAGE_EXTERNAL_STORAGE`
  - `android.permission.READ_EXTERNAL_STORAGE` (`maxSdkVersion="32"`)
  - `android.permission.WRITE_EXTERNAL_STORAGE` (`maxSdkVersion="29"`)
  - `android.permission.INTERNET` *(strictly for GitHub Releases updater & APK download)*
  - `android.permission.REQUEST_INSTALL_PACKAGES` *(strictly for in-app APK update installer hand-off)*
  - **ZERO** camera, contacts, location, microphone (`RECORD_AUDIO`), vibrate, or telemetry permissions. Always verify with `aapt2 dump permissions` on every build.
- **Minimal Monochrome & DotMatrix Design Identity:**
  - Clean matte monochrome surfaces (Light `#F3F4F6`/`#FFFFFF`, Dark `#0B0B0C`/`#161618`, optional **AMOLED** `#000000` locked to Dark mode only, optional subtle **Dot Grid** canvas texture).
  - **5 WCAG AA Contrast-Adaptive Accents** (`red` / `"Rojo"`, `blue`, `yellow`, `green`, `purple`) defined in `ThemePalette.java`, each passing ≥ 4.5:1 contrast in both Light and Dark modes.
  - **NO Liquid Glass sliders** and **NO haptic feedback** (explicitly rejected by the user).
  - **120 Hz Native Smoothness:** Requests highest display refresh rate (`preferredDisplayModeId` / `preferredRefreshRate`), uses `ViewHolder`-recycled `ListView` adapters (`ExplorerAdapter`, `StorageAdapter`), direct `Canvas` custom views, and GPU `RenderEffect` blur (API 31+).
- **Offline Zero-Gradle Build Pipeline (`build.sh`):**
  - Compiles in ~12 seconds using Android SDK 35 tools directly: `aapt2 compile` → `aapt2 link` → `javac -source 11 -target 11` → `d8 --min-api 29` → `zipalign` → `apksigner` (APK Signature Scheme v2/v3).
  - Always run strict lint verification: `javac -Xlint:all,-options,-deprecation -Werror` (must have 0 errors and 0 warnings).
- **Mandatory Versioning & GitHub Release Policy:**
  - **Every code modification MUST bump the app version** (`android:versionCode` +1 and semantic `android:versionName`):
    - **Minor modifications** (bug fixes, refactors, code cleanup, small adjustments): increment the patch number (e.g., `0.9.2` → `0.9.3`).
    - **Major modifications** (significant new features or architectural changes): increment the minor/major number (e.g., `0.9.2` → `0.10.0`).
    - Keep all version references synchronized before building: `AndroidManifest.xml` (`versionCode` & `versionName`), `UpdateController.CURRENT_VERSION`, `CHANGELOG.md`, and `NFILES_HANDOFF.md` (`build.sh` reads `versionName` automatically from `AndroidManifest.xml` and honors `ANDROID_SDK_ROOT`/`ANDROID_HOME`).
  - **GitHub (`nEzkerra/NFiles`) + GitHub Releases + GitHub Actions is the primary release flow:**
    - Commit source changes cleanly to GitHub (never commit `build/`, `*.keystore`, `*.jks`, `.signing.env`, or `*.apk`).
    - Never hardcode keystore passwords in Git. Release signing secrets (`NFILES_KEYSTORE_B64`, `NFILES_KEY_ALIAS`, `NFILES_KEYSTORE_PASS`, `NFILES_KEY_PASS`) are stored encrypted in GitHub Actions Secrets, with a backup in the private Google Drive `NFiles-Signing` folder.
    - To publish a release, create the GitHub Release (`gh release create vX.Y.Z ...` without binary upload from VM): `.github/workflows/release.yml` automatically builds, runs strict `javac -Werror` lint, verifies strictly the 5 declared permissions, signs v3 with `nfiles.keystore`, and attaches `NFiles-vX.Y.Z-native.apk` using `GITHUB_TOKEN`.

---

## 2. Implemented Feature Set (Up to `v0.9.2`)

1. **Main File Explorer (`MainActivity.java`, `ExplorerAdapter.java`, `FileRepository.java`):**
   - Multi-volume switcher pills (`INT`, `SD`, `USB` / OTG) with live storage usage.
   - **Hero Storage Widget:** 30-dot matrix bar (`DotMatrixBarView`) + circular accent button with perfectly centered `USADO / XX% / ANALIZAR ›` text (opens Storage Breakdown).
   - **Category Filter Pills:** Images, Videos, ZIP/RAR, Docs.
   - **Navigable Subfolder Breadcrumbs & Scroll Position Memory:** Horizontal scrollable pill path (`INT › DCIM › Camera`) backed by a 64-entry bounded LRU `ScrollAnchor(index, topPx, viewMode)` cache that remembers exact scroll offsets across folder navigation, ancestor breadcrumb taps, volume switches, and search/category exits while keeping `pendingRevealPath` at absolute priority.
   - **Native 120 Hz Predictive Back Gesture with Parent-Folder Peek (API 33+ / 34+):** `android:enableOnBackInvokedCallback="true"` with isolated `OnBackInvokedCallback` / `OnBackAnimationCallback` dynamically synchronized via `syncBackCallbackState()` (native Android Back-to-Home at root), GPU `LAYER_TYPE_HARDWARE` rounded-card physics, bounded 6-level LRU parent-folder snapshot reveal (`backPeekIv` + parallax), deferred listing swap for zero-flicker exit, and continuous exits for Settings, Storage, and Modals.
   - **Async Real Thumbnails (`ThumbnailLoader.java`):** `LruCache`-backed async image & video thumbnail decoding with EXIF orientation support and circular `▶` badge on videos, rendered in both List and 2-Column Grid views.
   - **Minimal 3-Dot Quick Peek Icon:** All file/folder rows and grid cards use crisp 3 vertical dots (`NFilesIcons.THREE_DOTS`) while Quick Settings keeps `NFilesIcons.EYE` for Hidden Files.
   - **Real-Time Search:** Debounced (200 ms) search across the active volume showing relative folder paths.
   - **Long-Press Multi-Selection + `Todo` / `Ninguno` Pill:** No always-visible checkboxes; long-pressing an item reveals animated selection bubbles and the floating bottom action bar with a compact **`Todo` / `Ninguno`** pill in the header (highlighted in `theme.accent` when all visible items are selected) alongside **Cancelar** and the 5 actions (`Copiar`, `Mover`, `ZIP`, `Enviar`, `Borrar`).
2. **Floating `+` Speed-Dial Bubbles (Zero Blur) & Quick Creation:**
   - Tapping `+` rotates it 45° into `×` and springs 3 staggered pill bubbles upward without blurring or dimming the file list; long-pressing `+` opens *Nueva carpeta* directly.
   - **Nested Folders:** Supports `/` paths (e.g. `Proyecto/2026/Assets`) with a live hierarchy preview pill and single-step `mkdirs()`.
   - **Quick Text File / Note:** Filename input + 5 extension chips (`.txt`, `.md`, `.json`, `.csv`, `.log`) + optional multiline UTF-8 body with live byte counter.
   - **Smart Clipboard Paste:** Detects clipboard Image URIs (`IMG`) or Text/JSON (`TXT`/`JSON`) with an accent badge on the top bubble and opens a confirmation preview modal with editable filename before saving.
3. **Real Destination Copy / Move Clipboard Mode + Conflict Resolution:**
   - Selecting items and tapping **Copiar** or **Mover** enters Clipboard Mode (`Pegar` / `Pegar (N)` FAB + top-left Cancel `✕` button).
   - User navigates freely across folders/volumes and taps `Pegar` (guarded against pasting a folder inside itself via canonical path checks).
   - **Folder Merge & File Conflict Modal:** Existing destination folders are merged recursively; colliding files pause the transfer and display a modal comparing Source vs Destination size/date with **`Conservar ambos`** (`nombre (1).ext`, accent primary), **`Omitir`**, **`Reemplazar`**, and an **"Aplicar a todos"** toggle.
4. **Dot-Matrix Real Progress & Safe Cancellation:**
   - Byte-level progress sheet (`DotProgressBarView`, 2 rows × 16 cols = 32 accent dots + pulsing leading dot) with **DotMatrix percentage (`DotMatrixView`)**, transferred bytes, live speed, destination path, ETA, and safe **Cancel** button (cleans up partial files/ZIPs) with a 350 ms smart delay.
5. **Favorites Bubble & Quick Peek Media Pro (`QuickPeekController.java`, `PdfViewerController.java`, `AudioDotEngine.java`):**
   - Star (`★`/`☆`) circular button on the **left** of the search bar, mirroring Quick Settings (GPU `RenderEffect` blur + spring expansion animation).
   - **Launcher Folder Shortcut:** Quick Peek header pin button (`NFilesIcons.PIN_SHORTCUT`) using `ShortcutManager.requestPinShortcut` (adaptive monochrome icon with accent dot, opens folder directly via `singleTop`).
   - **Responsive Quick Peek Modal (`Resumen` / `Propiedades` tabs, Portrait Bottom Sheet ↔ Landscape Right-Anchored Side Sheet):** Keeps consistent portrait card width anchored on the right edge in landscape (respecting status bar & display cutouts), with pinned header/tabs/action buttons, bounded scrollable center body, and live rotation support.
     - **Pinch-to-Zoom (`ZoomImageView`) + Visor Pro Swipe Gallery (`GalleryOverlayController.java`):** EXIF-rotated high-res preview with native 120 Hz pinch-to-zoom (1×–5×), double-tap (1×↔2.5×), `Reset 1×` pill, and `⛶` launching Fullscreen Swipe Gallery (`1×`–`6×` zoom, swipe between folder images, lazy-bound bottom thumbnail filmstrip with ordered `#1..#N` multi-selection & `image/*` batch share, adaptive 3-pill bottom bar, favorites, inline delete, and **in-gallery Properties-only Quick Peek** overlaid on a soft dim scrim with zero blur, zero redundant bitmap decode, predictive back dismissal, and live favorite/rename/delete/location sync).
     - **Native PDF Viewer (`PdfViewerController.java`):** Thread-confined `PdfRenderer` rendering on crisp white paper inside Quick Peek (`‹ X / Y ›` page bar + pinch-to-zoom) and centered fullscreen Reader (`1×`–`6×`, 3-page LRU cache, horizontal swipe, smooth post-zoom panning, synced page state).
     - **Real-Time PCM FFT DotMatrix Audio Player (`AudioDotEngine.java`, `DotEqualizerView.java`, `DotScrubberView.java`):** Supports `.mp3`, `.m4a`, `.opus`, `.ogg`, `.oga`, `.flac`, `.wav`, `.aac`, `.amr`, `.mka`, `.3ga`, `.aif`, etc. via `MediaExtractor` + `MediaCodec` + `AudioTrack` (automatic `MediaPlayer` fallback), starting paused/ready with **0 permissions** and driving a **16×8** left-to-right **Radix-2 1024-pt FFT** visualizer with decaying peaks + 24-dot interactive Canvas scrubber; releases cleanly on close and pauses on `onPause`.
     - **Native Quick Text / JSON / MD / Code Editor (`TextEditorController.java`):** Accessible via **`Editar`** button in Quick Peek for all recognized text/code files (up to 2 MB), featuring Canvas synchronized line-number gutter, inline Find (`‹`/`›`), word-wrap toggle, live UTF-8 byte & line count, unsaved changes prompt, and `org.json` live validation + pretty-formatting.
     - **Full Properties + On-Demand SHA-256 / MD5:** Tappable full path, exact byte size, MIME type, media dimensions, full timestamp, POSIX permissions, single-pass async SHA-256 + MD5 calculator (with mini 12-dot accent loader and cancellation on close), copy buttons, and live hash verifier.
     - Plus ZIP entry list, text snippet viewer, Star toggle, **`Ir a ubicación`**, Rename, Delete, Extract ZIP, and Open (`NFilesProvider`).
6. **Quick Settings Bubble (Right of Search Bar):**
   - View toggle (`Lista` / `Iconos`), Hidden files `(.)` toggle, Sort By (`Nombre`, `Fecha`, `Peso`, `Tipo`) + `↑ ASC` / `↓ DESC`, and shortcut to Extended Settings.
7. **Storage Breakdown Sub-Screen (`StorageAdapter.java`, `PieChartView.java`):**
   - Interactive Canvas pie chart shaded with 6 tonal variants of the active accent color + full largest-to-smallest file list with Quick Peek & `Ir a ubicación`.
8. **Full Offline Multilingual Engine (`AppStrings.java`) & Language Pop-up:**
   - **`Sistema` (`AUTO`)** auto-detection via `LocaleList.getDefault()` (fallback `en`) + live `onConfigurationChanged` (`locale|layoutDirection`) handling.
   - **9 complete languages (272 symmetric keys each):** `es`, `en`, `pt`, `fr`, `de`, `uk`, `zh`, `ja`, `ko`.
   - Automatic Serif fallback on non-Latin scripts (`uk`, `zh`, `ja`, `ko`) with `DotMatrix ⊘` lock.
9. **Native GitHub Releases Auto-Updater (`UpdateController.java`):**
   - Silent background check on startup (6 h cache) showing ONLY guided accent + white-arrow badges on Quick Settings button and above the `Ajustes` button (zero startup toast).
   - Manual check card in Extended Settings (`Buscar actualizaciones`), Quick-Peek-style release modal, immediate DotMatrix 2×16 + 5×5 download progress, and standard Android APK installer hand-off (`NFilesProvider` + `REQUEST_INSTALL_PACKAGES`).

---

## 3. Source Code Map (`NFiles/`)

```
.
├── .antigravityignore           # Excludes build/, binaries, secrets & IDE/OS metadata from agent context
├── .github/
│   └── workflows/
│       └── release.yml          # Automated APK build, lint/perm/v3 gates & Release upload
├── .gitignore                   # Excludes build/, *.keystore, *.jks, .signing.env, *.apk
├── AndroidManifest.xml          # package="com.nfiles.app", label="NFiles", v0.9.1 (code 18), singleTop, predictive back
├── build.sh                     # Offline SDK 35 build & v3 signing script (env/.signing.env + debug fallback)
├── CHANGELOG.md                 # Full release history (v0.4.0 – v0.9.1)
├── NFILES_HANDOFF.md            # This handoff document
├── README.md                    # GitHub project overview & build instructions
├── res/
│   ├── drawable/                # Launcher vector drawables
│   ├── mipmap-anydpi-v26/       # Adaptive launcher icons
│   └── values/styles.xml        # Theme.NFiles (DeviceDefault.NoActionBar)
└── src/com/nfiles/app/
    ├── MainActivity.java              # Activity coordinator: lifecycle, insets, navigation, scroll memory, predictive back, selection & clipboard
    ├── UiKit.java                     # Shared native UI builders, title binding, update badges, volume lookup & animators
    ├── UpdateController.java          # GitHub Releases auto-updater, Quick-Peek update modal, APK download & installer launch
    ├── QuickPeekController.java       # Quick Peek Pro modal (image, PDF, audio FFT player, text snippet, SHA-256/MD5 & shortcuts)
    ├── AudioDotEngine.java            # Zero-perm MediaExtractor/MediaCodec/AudioTrack engine + 1024-pt Radix-2 FFT & MediaPlayer fallback
    ├── DotEqualizerView.java          # 120 Hz 16x8 Canvas frequency equalizer with decaying peak-hold dots
    ├── DotScrubberView.java           # Interactive 24-dot Canvas audio scrubber
    ├── PdfViewerController.java       # Thread-confined PdfRenderer engine + inline & fullscreen 120 Hz PDF reader
    ├── GalleryOverlayController.java  # 120 Hz fullscreen swipe gallery with ordered multi-selection, batch image/* share, filmstrip & delete
    ├── TextEditorController.java      # Native TXT/JSON/MD/code quick editor with Canvas gutter, JSON format/lint & Find bar
    ├── TransferOverlayController.java # Dot-matrix progress sheet, conflict resolution modal & cancellable op lifecycle
    ├── SettingsController.java        # Extended Settings sub-screen (theme, font, accent, bg, updates) & Language Picker pop-up
    ├── QuickPanelsController.java     # Quick Settings (right) & Favorites (left) top-bar bubble overlays
    ├── FabAndModalsController.java    # Floating "+" / "Pegar" FAB, 3 speed-dial bubbles, clipboard paste & file modals
    ├── AppStrings.java                # 9-language + System offline i18n engine (272 symmetric keys)
    ├── ThemePalette.java              # Light/Dark/AMOLED/DotGrid tokens, 5 WCAG AA accents, Prefs ("nfiles_prefs")
    ├── ExplorerAdapter.java           # 120 Hz ViewHolder ListView adapter (Header, Hero, Cats, Crumbs, List/Grid)
    ├── StorageAdapter.java            # 120 Hz Storage Breakdown adapter (Pie + sorted file list)
    ├── FileRepository.java            # Async I/O: volumes, listing, search, categories, ZIP/unzip, copy/move, hashes, media/text I/O
    ├── FileModels.java                # FileItem, VolumeInfo, QuickPeekInfo, TextReadResult, ProgressInfo, ConflictInfo, HashResult
    ├── ThumbnailLoader.java           # Async LruCache image/video thumbnail loader with EXIF rotation
    ├── NFilesProvider.java            # Zero-dependency ContentProvider (com.nfiles.app.provider)
    ├── NFilesIcons.java               # Crisp Canvas vector icon renderer (incl. THREE_DOTS, PIN_SHORTCUT, EXPAND, PAUSE, EDIT)
    ├── DotMatrixView.java             # Custom 5x5 DotMatrix Canvas typography view (titles & progress %)
    ├── DotMatrixBarView.java          # 30-dot storage progress widget
    ├── DotProgressBarView.java        # 120 Hz Canvas dot-matrix transfer & hash progress bar (2x16 / 1x12)
    ├── ZoomImageView.java             # Native pinch-to-zoom, double-tap, 1x horizontal swipe & bounded pan ImageView
    └── PieChartView.java              # Interactive Canvas storage pie chart
```

---

## 4. Previously Fixed Bugs (Do Not Regress)

1. **Storage Circle Text Misalignment:** `LinearLayout.addView(tv)` without explicit `LayoutParams` left-aligned text; always keep `LayoutParams(MATCH_PARENT, WRAP_CONTENT)`, `Gravity.CENTER`, `TEXT_ALIGNMENT_CENTER`, and `setIncludeFontPadding(false)` in `ExplorerAdapter.bindHero`.
2. **IME Keyboard Covering Bottom-Sheet Modals:** `applyInsets()` reads `WindowInsets.Type.ime()` and positions `modalCard` above `Math.max(safeBottomPx, imeBottomPx) + dp(12)`.
3. **1-Frame Flash on Bubble Overlays:** Always set `alpha = 0f` and initial `scaleX/Y` BEFORE setting `overlay.setVisibility(View.VISIBLE)`.
4. **Self-Copy/Move Folder Recursion:** Guarded in `FileRepository.copyOrMoveAsync` using `getCanonicalPath()`.

---

## 5. Recommended Next Roadmap Ideas

- Batch rename (pattern/counter/replace) from the selection bar.
- Storage large-folders breakdown & duplicate-file finder.
