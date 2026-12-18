package com.nfiles.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;

import com.nfiles.app.FileModels.ConflictChoice;
import com.nfiles.app.FileModels.ConflictInfo;
import com.nfiles.app.FileModels.ConflictResolution;
import com.nfiles.app.FileModels.FileItem;
import com.nfiles.app.FileModels.HashResult;
import com.nfiles.app.FileModels.ProgressInfo;
import com.nfiles.app.FileModels.QuickPeekInfo;
import com.nfiles.app.FileModels.StorageReport;
import com.nfiles.app.FileModels.TextReadResult;
import com.nfiles.app.FileModels.VolumeInfo;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * 100% Native Java storage repository for NFiles.
 * All disk I/O runs off the UI thread so the main RenderThread stays locked at 120 Hz.
 */
public final class FileRepository {

    public interface Callback<T> {
        void onResult(T result);
    }

    public interface OperationListener {
        void onProgress(ProgressInfo info);
        void onDone(String message, boolean shouldRefresh);
    }

    public interface ConflictCallback {
        void onConflict(ConflictInfo info, Callback<ConflictResolution> responder);
    }

    public interface HashProgressListener {
        void onProgress(int percent);
        void onDone(HashResult result);
    }

    private static final class OperationCancelledException extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }

    private static final Set<String> IMG_EXT = new HashSet<>(Arrays.asList(
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "dng", "svg"));
    private static final Set<String> VID_EXT = new HashSet<>(Arrays.asList(
            "mp4", "mkv", "webm", "mov", "avi", "3gp", "m4v"));
    private static final Set<String> AUD_EXT = new HashSet<>(Arrays.asList(
            "mp3", "wav", "flac", "ogg", "oga", "m4a", "aac", "opus",
            "amr", "awb", "3ga", "mka", "aif", "aiff", "wma"));
    private static final Set<String> ARC_EXT = new HashSet<>(Arrays.asList(
            "zip", "rar", "7z", "tar", "gz", "bz2", "xz"));
    private static final Set<String> TXT_EXT = new HashSet<>(Arrays.asList(
            "txt", "md", "json", "xml", "html", "css", "js", "ts", "tsx", "jsx",
            "kt", "java", "py", "c", "cpp", "h", "sh", "log", "csv", "yml", "yaml",
            "ini", "cfg", "conf", "gradle", "env", "toml", "properties", "sql"));

    public static boolean isEditableTextExtension(String extLower) {
        return extLower != null && TXT_EXT.contains(extLower.toLowerCase(Locale.ROOT));
    }

    public static boolean isPreviewableImageExtension(String extLower) {
        if (extLower == null) return false;
        String lower = extLower.toLowerCase(Locale.ROOT);
        return IMG_EXT.contains(lower) && !"svg".equals(lower) && !"dng".equals(lower);
    }

    private static final int IO_BUF_SIZE = 65536;
    private static final long PROGRESS_THROTTLE_MS = 55L;

    private final Context appCtx;
    private final AppStrings strings;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService queryExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService scanExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService opsExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService peekExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService hashExecutor = Executors.newSingleThreadExecutor();

    private final AtomicInteger latestQuerySeq = new AtomicInteger(0);
    private final AtomicInteger latestScanSeq = new AtomicInteger(0);

    private final ThreadLocal<SimpleDateFormat> dateFmt = new ThreadLocal<>();
    private final ThreadLocal<SimpleDateFormat> dateFullFmt = new ThreadLocal<>();
    private final ThreadLocal<String> dateFmtLang = new ThreadLocal<>();

    public FileRepository(Context ctx, AppStrings strings) {
        this.appCtx = ctx.getApplicationContext();
        this.strings = strings;
    }

    public void shutdown() {
        queryExecutor.shutdownNow();
        scanExecutor.shutdownNow();
        opsExecutor.shutdownNow();
        peekExecutor.shutdownNow();
        hashExecutor.shutdownNow();
    }

    private void ensureDateFormats() {
        String lang = strings.getEffectiveLang();
        if (dateFmt.get() == null || !lang.equals(dateFmtLang.get())) {
            Locale loc = strings.getLocale();
            dateFmt.set(new SimpleDateFormat("dd MMM, HH:mm", loc));
            dateFullFmt.set(new SimpleDateFormat("dd MMM yyyy · HH:mm:ss", loc));
            dateFmtLang.set(lang);
        }
    }

    private String formatDate(long millis) {
        ensureDateFormats();
        return dateFmt.get().format(new Date(millis));
    }

    private String formatDateFull(long millis) {
        ensureDateFormats();
        return dateFullFmt.get().format(new Date(millis));
    }

    // ============================================================
    // VOLUMES
    // ============================================================
    public void loadVolumesAsync(Callback<List<VolumeInfo>> cb) {
        opsExecutor.execute(() -> {
            List<VolumeInfo> list = getVolumesSync();
            mainHandler.post(() -> cb.onResult(list));
        });
    }

    private List<VolumeInfo> getVolumesSync() {
        List<VolumeInfo> list = new ArrayList<>();
        Set<String> seenPaths = new HashSet<>();

        File primary = Environment.getExternalStorageDirectory();
        if (primary != null && primary.exists()) {
            addVolume(list, seenPaths, "int", "INT", strings.get("vol_internal"), primary);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                StorageManager sm = (StorageManager) appCtx.getSystemService(Context.STORAGE_SERVICE);
                if (sm != null) {
                    List<StorageVolume> volumes = sm.getStorageVolumes();
                    for (StorageVolume sv : volumes) {
                        if (sv.isPrimary()) continue;
                        File dir = sv.getDirectory();
                        if (dir == null || !dir.exists() || !dir.canRead()) continue;
                        String desc = sv.getDescription(appCtx);
                        boolean isUsb = desc != null && desc.toLowerCase(Locale.ROOT).contains("usb");
                        String id = isUsb ? "otg_" + dir.getName() : "sd_" + dir.getName();
                        String tag = isUsb ? "OTG" : "SD";
                        String fullName = (desc != null && !desc.isEmpty())
                                ? desc
                                : (isUsb ? strings.get("vol_usb") : strings.get("vol_sd"));
                        addVolume(list, seenPaths, id, tag, fullName, dir);
                    }
                }
            } catch (Exception ignored) {
            }
        }

        File storageDir = new File("/storage");
        File[] children = storageDir.listFiles();
        if (children != null) {
            for (File child : children) {
                String n = child.getName();
                if ("emulated".equals(n) || "self".equals(n) || !child.isDirectory() || !child.canRead()) continue;
                addVolume(list, seenPaths, "ext_" + n, "SD", strings.fmt("vol_ext", n), child);
            }
        }

        return list;
    }

    private void addVolume(List<VolumeInfo> out, Set<String> seenPaths, String id, String tag, String fullName, File dir) {
        String abs = dir.getAbsolutePath();
        if (seenPaths.contains(abs)) return;
        seenPaths.add(abs);
        try {
            StatFs stat = new StatFs(abs);
            long total = stat.getTotalBytes();
            long free = stat.getAvailableBytes();
            long used = Math.max(0L, total - free);
            out.add(new VolumeInfo(id, tag, fullName, abs, used, total));
        } catch (Exception ignored) {
        }
    }

    // ============================================================
    // ASYNC LISTING, SEARCH & CATEGORY QUERIES (CANCELLABLE)
    // ============================================================
    public int nextQuerySeq() {
        return latestQuerySeq.incrementAndGet();
    }

    public void listDirectoryAsync(String dirPath, boolean showHidden, int seq, Callback<List<FileItem>> cb) {
        queryExecutor.execute(() -> {
            if (latestQuerySeq.get() != seq) return;
            List<FileItem> items = new ArrayList<>();
            try {
                File dir = new File(dirPath);
                File[] files = dir.listFiles();
                if (files != null) {
                    for (File f : files) {
                        if (latestQuerySeq.get() != seq) return;
                        if (!showHidden && f.getName().startsWith(".")) continue;
                        items.add(toFileItem(f, dirPath));
                    }
                }
            } catch (Exception ignored) {
            }
            if (latestQuerySeq.get() != seq) return;
            mainHandler.post(() -> {
                if (latestQuerySeq.get() == seq) cb.onResult(items);
            });
        });
    }

    public void listCategoryAsync(String rootPath, String category, boolean showHidden, int seq, Callback<List<FileItem>> cb) {
        queryExecutor.execute(() -> {
            if (latestQuerySeq.get() != seq) return;
            List<File> matches = new ArrayList<>();
            scanRecursive(new File(rootPath), category, null, showHidden, matches, 0, 320, seq);
            if (latestQuerySeq.get() != seq) return;
            List<FileItem> items = new ArrayList<>(matches.size());
            for (File f : matches) {
                items.add(toFileItem(f, rootPath));
            }
            if (latestQuerySeq.get() != seq) return;
            mainHandler.post(() -> {
                if (latestQuerySeq.get() == seq) cb.onResult(items);
            });
        });
    }

    public void searchFilesAsync(String rootPath, String query, boolean showHidden, int seq, Callback<List<FileItem>> cb) {
        queryExecutor.execute(() -> {
            if (latestQuerySeq.get() != seq) return;
            List<FileItem> items = new ArrayList<>();
            if (query != null && !query.trim().isEmpty()) {
                List<File> matches = new ArrayList<>();
                scanRecursive(new File(rootPath), null, query.trim().toLowerCase(Locale.ROOT), showHidden, matches, 0, 220, seq);
                if (latestQuerySeq.get() != seq) return;
                for (File f : matches) {
                    items.add(toFileItem(f, rootPath));
                }
            }
            if (latestQuerySeq.get() != seq) return;
            mainHandler.post(() -> {
                if (latestQuerySeq.get() == seq) cb.onResult(items);
            });
        });
    }

    private void scanRecursive(File dir, String category, String queryLower, boolean showHidden,
                               List<File> out, int depth, int maxResults, int seq) {
        if (latestQuerySeq.get() != seq || depth > 5 || out.size() >= maxResults || dir == null || !dir.isDirectory()) return;
        String dirName = dir.getName();
        if (depth > 0 && !showHidden && dirName.startsWith(".")) return;
        if (depth == 1 && "Android".equals(dirName)) return;

        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (latestQuerySeq.get() != seq || out.size() >= maxResults) return;
            String name = f.getName();
            if (!showHidden && name.startsWith(".")) continue;

            if (f.isDirectory()) {
                if (queryLower != null && name.toLowerCase(Locale.ROOT).contains(queryLower)) {
                    out.add(f);
                }
                scanRecursive(f, category, queryLower, showHidden, out, depth + 1, maxResults, seq);
            } else {
                if (queryLower != null) {
                    if (name.toLowerCase(Locale.ROOT).contains(queryLower)) out.add(f);
                } else if (category != null) {
                    if (category.equals(detectCategory(f))) out.add(f);
                }
            }
        }
    }

    // ============================================================
    // ASYNC STORAGE BREAKDOWN SCAN
    // ============================================================
    public void scanLargestFilesAsync(String rootPath, boolean showHidden, Callback<StorageReport> cb) {
        final int seq = latestScanSeq.incrementAndGet();
        scanExecutor.execute(() -> {
            if (latestScanSeq.get() != seq) return;
            List<File> allFiles = new ArrayList<>();
            collectAllFiles(new File(rootPath), showHidden, allFiles, 0, 8000, seq);
            if (latestScanSeq.get() != seq) return;

            long totalBytes = 0L;
            for (File f : allFiles) totalBytes += f.length();
            allFiles.sort((a, b) -> Long.compare(b.length(), a.length()));

            int limit = Math.min(allFiles.size(), 250);
            List<FileItem> top = new ArrayList<>(limit);
            for (int i = 0; i < limit; i++) {
                top.add(toFileItem(allFiles.get(i), rootPath));
            }
            StorageReport report = new StorageReport(allFiles.size(), totalBytes, top);
            mainHandler.post(() -> {
                if (latestScanSeq.get() == seq) cb.onResult(report);
            });
        });
    }

    private void collectAllFiles(File dir, boolean showHidden, List<File> out, int depth, int cap, int seq) {
        if (latestScanSeq.get() != seq || depth > 7 || out.size() >= cap || dir == null || !dir.isDirectory()) return;
        String dn = dir.getName();
        if (depth > 0 && !showHidden && dn.startsWith(".")) return;
        if (depth == 1 && "Android".equals(dn)) return;

        File[] children = dir.listFiles();
        if (children == null) return;
        for (File f : children) {
            if (latestScanSeq.get() != seq || out.size() >= cap) return;
            if (!showHidden && f.getName().startsWith(".")) continue;
            if (f.isDirectory()) {
                collectAllFiles(f, showHidden, out, depth + 1, cap, seq);
            } else if (f.isFile()) {
                out.add(f);
            }
        }
    }

    // ============================================================
    // ASYNC QUICK PEEK + FULL PROPERTIES (Direct Bitmap + EXIF)
    // ============================================================
    public void loadQuickPeekAsync(String filePath, String volumeRootPath, Callback<QuickPeekInfo> cb) {
        loadQuickPeekAsync(filePath, volumeRootPath, false, cb);
    }

    public void loadQuickPeekAsync(String filePath, String volumeRootPath, boolean propertiesOnly,
                                   Callback<QuickPeekInfo> cb) {
        peekExecutor.execute(() -> {
            QuickPeekInfo info = new QuickPeekInfo();
            try {
                File f = new File(filePath);
                if (!f.exists()) {
                    info.error = strings.get("err_file_not_found");
                    mainHandler.post(() -> cb.onResult(info));
                    return;
                }
                info.path = f.getAbsolutePath();
                String parent = f.getParent() != null ? f.getParent() : "";
                info.parentPath = parent;
                String rel = "/";
                if (volumeRootPath != null && parent.startsWith(volumeRootPath)) {
                    String sub = parent.substring(volumeRootPath.length());
                    rel = sub.isEmpty() ? "/" : sub;
                } else if (!parent.isEmpty()) {
                    rel = parent;
                }
                info.relFolder = rel;
                info.name = f.getName();
                info.isDir = f.isDirectory();
                info.sizeBytes = info.isDir ? 0L : f.length();
                info.dateText = formatDate(f.lastModified());
                info.dateFullText = formatDateFull(f.lastModified());
                info.permissionsText = readPermissionsString(f);

                if (info.isDir) {
                    info.mimeType = "inode/directory";
                    File[] list = f.listFiles();
                    info.childCount = list != null ? list.length : 0;
                    mainHandler.post(() -> cb.onResult(info));
                    return;
                }

                String ext = getExtension(f.getName());
                info.ext = ext.toUpperCase(Locale.ROOT);
                info.mimeType = NFilesProvider.guessMimeType(f.getName());

                if (isPreviewableImageExtension(ext)) {
                    if (propertiesOnly) {
                        info.isImage = true;
                        info.dims = readImageDimsSync(filePath);
                    } else {
                        Bitmap bmp = decodeImageBitmapSync(filePath, 1800, info);
                        if (bmp != null) {
                            info.previewBitmap = bmp;
                            info.isImage = true;
                        }
                    }
                } else if ("pdf".equals(ext)) {
                    info.isPdf = true;
                    try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
                         PdfRenderer renderer = new PdfRenderer(pfd)) {
                        int count = renderer.getPageCount();
                        info.pdfPageCount = count;
                        if (count > 0) {
                            try (PdfRenderer.Page page = renderer.openPage(0)) {
                                int pw = Math.max(1, page.getWidth());
                                int ph = Math.max(1, page.getHeight());
                                float scale = 1100f / Math.max(pw, ph);
                                int bw = Math.max(1, Math.round(pw * scale));
                                int bh = Math.max(1, Math.round(ph * scale));
                                Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
                                bmp.eraseColor(Color.WHITE);
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                                info.previewBitmap = bmp;
                            }
                        }
                        info.dims = strings.fmt("pdf_pages_count", count);
                    } catch (Throwable t) {
                        info.pdfError = strings.get("pdf_protected_err");
                    }
                } else if (AUD_EXT.contains(ext)) {
                    info.isAudio = true;
                    readAudioMeta(filePath, f.length(), info);
                } else if (VID_EXT.contains(ext)) {
                    try {
                        info.previewBitmap = android.media.ThumbnailUtils.createVideoThumbnail(
                                f, new android.util.Size(720, 480), null);
                    } catch (Throwable ignored) {
                    }
                    info.dims = readVideoMeta(filePath);
                } else if ("zip".equals(ext)) {
                    List<String> entries = new ArrayList<>();
                    try (ZipFile zf = new ZipFile(f)) {
                        Enumeration<? extends ZipEntry> en = zf.entries();
                        int count = 0;
                        while (en.hasMoreElements() && count < 60) {
                            entries.add(en.nextElement().getName());
                            count++;
                        }
                        info.zipCount = zf.size();
                    } catch (Exception ignored) {
                    }
                    info.zipEntries = entries;
                } else if (TXT_EXT.contains(ext)) {
                    info.isEditableText = true;
                    int maxRead = (int) Math.min(f.length(), 6144);
                    if (maxRead > 0) {
                        byte[] buf = new byte[maxRead];
                        try (FileInputStream fis = new FileInputStream(f)) {
                            int n = fis.read(buf);
                            if (n > 0) info.textSnippet = new String(buf, 0, n, StandardCharsets.UTF_8);
                        }
                    } else {
                        info.textSnippet = "";
                    }
                }
            } catch (Exception e) {
                info.error = e.getMessage() != null ? e.getMessage() : strings.get("err_file_not_found");
            }
            mainHandler.post(() -> cb.onResult(info));
        });
    }

    public void decodeImageBitmapAsync(String filePath, int maxSidePx, Callback<Bitmap> cb) {
        peekExecutor.execute(() -> {
            Bitmap bmp = decodeImageBitmapSync(filePath, maxSidePx, null);
            mainHandler.post(() -> cb.onResult(bmp));
        });
    }

    private String readImageDimsSync(String filePath) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(filePath, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            int rotDeg = readExifRotationDegrees(filePath);
            int dispW = (rotDeg == 90 || rotDeg == 270) ? bounds.outHeight : bounds.outWidth;
            int dispH = (rotDeg == 90 || rotDeg == 270) ? bounds.outWidth : bounds.outHeight;
            return dispW + " × " + dispH;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private Bitmap decodeImageBitmapSync(String filePath, int maxSidePx, QuickPeekInfo optionalInfo) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(filePath, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            int rotDeg = readExifRotationDegrees(filePath);
            if (optionalInfo != null) {
                int dispW = (rotDeg == 90 || rotDeg == 270) ? bounds.outHeight : bounds.outWidth;
                int dispH = (rotDeg == 90 || rotDeg == 270) ? bounds.outWidth : bounds.outHeight;
                optionalInfo.dims = dispW + " × " + dispH;
            }

            int sample = 1;
            while ((bounds.outWidth / (sample * 2)) >= maxSidePx
                    || (bounds.outHeight / (sample * 2)) >= maxSidePx) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            Bitmap raw = BitmapFactory.decodeFile(filePath, opts);
            return raw != null ? applyExifRotation(raw, rotDeg) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public void listSiblingImagesAsync(String imagePath, boolean showHidden, Callback<List<FileItem>> cb) {
        peekExecutor.execute(() -> {
            List<FileItem> result = new ArrayList<>();
            try {
                File target = new File(imagePath);
                File parent = target.getParentFile();
                if (parent != null && parent.isDirectory()) {
                    File[] children = parent.listFiles();
                    if (children != null) {
                        for (File c : children) {
                            if (c.isDirectory()) continue;
                            if (!showHidden && c.getName().startsWith(".") && !c.getAbsolutePath().equals(target.getAbsolutePath())) {
                                continue;
                            }
                            if (isPreviewableImageExtension(getExtension(c.getName()))) {
                                result.add(toFileItem(c, parent.getAbsolutePath()));
                            }
                        }
                    }
                    result.sort(Comparator.comparing(a -> a.name.toLowerCase(Locale.ROOT)));
                }
            } catch (Throwable ignored) {
            }
            mainHandler.post(() -> cb.onResult(result));
        });
    }

    public void readTextFileAsync(String filePath, int maxBytes, Callback<TextReadResult> cb) {
        peekExecutor.execute(() -> {
            TextReadResult res;
            try {
                File f = new File(filePath);
                if (!f.exists() || !f.isFile()) {
                    res = new TextReadResult(null, 0L, false, strings.get("err_file_not_found"));
                } else if (f.length() > maxBytes) {
                    res = new TextReadResult(null, f.length(), true, null);
                } else {
                    ByteArrayOutputStream baos = new ByteArrayOutputStream((int) Math.max(64L, f.length()));
                    byte[] buf = new byte[8192];
                    try (FileInputStream fis = new FileInputStream(f)) {
                        int n;
                        while ((n = fis.read(buf)) > 0) {
                            baos.write(buf, 0, n);
                        }
                    }
                    byte[] bytes = baos.toByteArray();
                    res = new TextReadResult(new String(bytes, StandardCharsets.UTF_8), bytes.length, false, null);
                }
            } catch (Throwable t) {
                String msg = t.getMessage() != null ? t.getMessage() : strings.get("err_file_not_found");
                res = new TextReadResult(null, 0L, false, msg);
            }
            final TextReadResult out = res;
            mainHandler.post(() -> cb.onResult(out));
        });
    }

    public void writeTextFileAsync(String filePath, String content, Callback<String> cb) {
        opsExecutor.execute(() -> {
            String status;
            try {
                File target = new File(filePath);
                byte[] bytes = (content != null ? content : "").getBytes(StandardCharsets.UTF_8);
                try (FileOutputStream fos = new FileOutputStream(target, false)) {
                    fos.write(bytes);
                    fos.flush();
                }
                status = "OK";
            } catch (Throwable t) {
                status = t.getMessage() != null ? t.getMessage() : strings.get("editor_save_err");
            }
            final String out = status;
            mainHandler.post(() -> cb.onResult(out));
        });
    }

    private String readPermissionsString(File f) {
        try {
            Set<PosixFilePermission> perms = Files.getPosixFilePermissions(f.toPath());
            return PosixFilePermissions.toString(perms);
        } catch (Throwable ignored) {
            return (f.canRead() ? "r" : "-")
                    + (f.canWrite() ? "w" : "-")
                    + (f.canExecute() ? "x" : "-");
        }
    }

    private int readExifRotationDegrees(String filePath) {
        try {
            ExifInterface exif = new ExifInterface(filePath);
            int ori = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            switch (ori) {
                case ExifInterface.ORIENTATION_ROTATE_90:  return 90;
                case ExifInterface.ORIENTATION_ROTATE_180: return 180;
                case ExifInterface.ORIENTATION_ROTATE_270: return 270;
                default: return 0;
            }
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private Bitmap applyExifRotation(Bitmap src, int degrees) {
        if (src == null || degrees == 0) return src;
        try {
            Matrix m = new Matrix();
            m.postRotate(degrees);
            Bitmap rotated = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
            if (rotated != src) src.recycle();
            return rotated;
        } catch (Throwable ignored) {
            return src;
        }
    }

    private void readAudioMeta(String filePath, long fileSizeBytes, QuickPeekInfo info) {
        MediaMetadataRetriever mmr = null;
        try {
            mmr = new MediaMetadataRetriever();
            mmr.setDataSource(filePath);
            String durStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (durStr != null) info.audioDurationMs = Math.max(0L, Long.parseLong(durStr));
            String brStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);
            if (brStr != null) info.audioBitrateKbps = Math.max(0, Integer.parseInt(brStr) / 1000);
        } catch (Throwable ignored) {
        } finally {
            if (mmr != null) {
                try { mmr.release(); } catch (Throwable ignored) {}
            }
        }

        MediaExtractor extractor = null;
        try {
            extractor = new MediaExtractor();
            extractor.setDataSource(filePath);
            int tracks = extractor.getTrackCount();
            for (int i = 0; i < tracks; i++) {
                MediaFormat fmt = extractor.getTrackFormat(i);
                String mime = fmt.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        info.audioSampleRateHz = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    }
                    if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        info.audioChannels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    }
                    if (info.audioDurationMs <= 0L && fmt.containsKey(MediaFormat.KEY_DURATION)) {
                        info.audioDurationMs = Math.max(0L, fmt.getLong(MediaFormat.KEY_DURATION) / 1000L);
                    }
                    if (info.audioBitrateKbps <= 0 && fmt.containsKey(MediaFormat.KEY_BIT_RATE)) {
                        info.audioBitrateKbps = Math.max(0, fmt.getInteger(MediaFormat.KEY_BIT_RATE) / 1000);
                    }
                    break;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (extractor != null) {
                try { extractor.release(); } catch (Throwable ignored) {}
            }
        }

        if (info.audioBitrateKbps <= 0 && info.audioDurationMs > 0L && fileSizeBytes > 0L) {
            info.audioBitrateKbps = (int) Math.max(1L, (fileSizeBytes * 8L) / info.audioDurationMs);
        }

        StringBuilder sb = new StringBuilder();
        if (info.audioDurationMs > 0L) {
            sb.append(FileModels.formatMediaTime(info.audioDurationMs));
        }
        if (info.audioBitrateKbps > 0) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(info.audioBitrateKbps).append(" kbps");
        }
        if (info.audioSampleRateHz > 0) {
            if (sb.length() > 0) sb.append(" · ");
            if (info.audioSampleRateHz % 1000 == 0) {
                sb.append(info.audioSampleRateHz / 1000).append(" kHz");
            } else {
                sb.append(String.format(Locale.US, "%.1f kHz", info.audioSampleRateHz / 1000.0));
            }
        }
        info.dims = sb.length() > 0 ? sb.toString() : null;
    }

    private String readVideoMeta(String filePath) {
        MediaMetadataRetriever mmr = null;
        try {
            mmr = new MediaMetadataRetriever();
            mmr.setDataSource(filePath);
            String w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            String h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            String dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            StringBuilder sb = new StringBuilder();
            if (w != null && h != null) sb.append(w).append(" × ").append(h);
            if (dur != null) {
                long ms = Long.parseLong(dur);
                if (sb.length() > 0) sb.append(" · ");
                sb.append(FileModels.formatMediaTime(ms));
            }
            return sb.length() > 0 ? sb.toString() : "VIDEO";
        } catch (Throwable ignored) {
            return "VIDEO";
        } finally {
            if (mmr != null) {
                try { mmr.release(); } catch (Throwable ignored) {}
            }
        }
    }

    // ============================================================
    // ASYNC ON-DEMAND HASH COMPUTATION (SHA-256 + MD5 IN 1 PASS)
    // ============================================================
    public void computeHashesAsync(String filePath, AtomicBoolean cancelFlag, HashProgressListener listener) {
        hashExecutor.execute(() -> {
            try {
                File f = new File(filePath);
                if (!f.exists() || !f.isFile()) {
                    mainHandler.post(() -> listener.onDone(new HashResult(null, null, strings.get("err_file_not_found"), false)));
                    return;
                }
                MessageDigest sha = MessageDigest.getInstance("SHA-256");
                MessageDigest md5 = MessageDigest.getInstance("MD5");
                long total = Math.max(1L, f.length());
                long readBytes = 0L;
                long lastEmit = 0L;
                byte[] buf = new byte[IO_BUF_SIZE];

                try (BufferedInputStream bis = new BufferedInputStream(new FileInputStream(f), IO_BUF_SIZE)) {
                    int n;
                    while ((n = bis.read(buf)) > 0) {
                        if (cancelFlag != null && cancelFlag.get()) {
                            mainHandler.post(() -> listener.onDone(new HashResult(null, null, null, true)));
                            return;
                        }
                        sha.update(buf, 0, n);
                        md5.update(buf, 0, n);
                        readBytes += n;
                        long now = System.currentTimeMillis();
                        if (now - lastEmit >= PROGRESS_THROTTLE_MS) {
                            lastEmit = now;
                            int pct = (int) Math.min(99L, (readBytes * 100L) / total);
                            mainHandler.post(() -> listener.onProgress(pct));
                        }
                    }
                }
                if (cancelFlag != null && cancelFlag.get()) {
                    mainHandler.post(() -> listener.onDone(new HashResult(null, null, null, true)));
                    return;
                }
                String shaHex = toHex(sha.digest());
                String md5Hex = toHex(md5.digest());
                mainHandler.post(() -> {
                    listener.onProgress(100);
                    listener.onDone(new HashResult(shaHex, md5Hex, null, false));
                });
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : "Hash error";
                mainHandler.post(() -> listener.onDone(new HashResult(null, null, msg, false)));
            }
        });
    }

    private static String toHex(byte[] bytes) {
        final char[] hex = "0123456789abcdef".toCharArray();
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            out[i * 2] = hex[v >>> 4];
            out[i * 2 + 1] = hex[v & 0x0F];
        }
        return new String(out);
    }

    // ============================================================
    // FILE OPERATIONS (CREATE, RENAME, COPY, MOVE, DELETE, ZIP, UNZIP)
    // ============================================================
    public String createFolderSync(String parentPath, String rawPath) {
        try {
            String trimmed = rawPath == null ? "" : rawPath.trim();
            if (trimmed.isEmpty()) return strings.get("err_empty_name");
            String[] rawParts = trimmed.split("/");
            List<String> cleanParts = new ArrayList<>();
            for (String p : rawParts) {
                String seg = p.trim();
                if (seg.isEmpty()) continue;
                if (".".equals(seg) || "..".equals(seg)) return strings.get("err_folder_create");
                cleanParts.add(seg);
            }
            if (cleanParts.isEmpty()) return strings.get("err_empty_name");

            File target = new File(parentPath);
            for (String seg : cleanParts) {
                target = new File(target, seg);
            }
            if (target.exists()) return strings.get("err_folder_exists");
            return target.mkdirs() ? "OK" : strings.get("err_folder_create");
        } catch (Exception e) {
            return "Error: " + e.getMessage();
        }
    }

    public String createTextFileSync(String parentPath, String name, String bodyText, boolean autoUnique) {
        try {
            String trimmed = name == null ? "" : name.trim().replace("/", "_");
            if (trimmed.isEmpty()) return strings.get("err_empty_name");
            File parent = new File(parentPath);
            File target = autoUnique ? uniqueDestParens(parent, trimmed) : new File(parent, trimmed);
            if (!autoUnique && target.exists()) return strings.get("err_item_exists");
            byte[] bytes = (bodyText != null ? bodyText : "").getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream fos = new FileOutputStream(target)) {
                fos.write(bytes);
                fos.flush();
            }
            return "OK:" + target.getName();
        } catch (Exception e) {
            return "Error: " + e.getMessage();
        }
    }

    public void saveClipboardUriAsync(Uri uri, String parentPath, String fileName, Callback<String> cb) {
        opsExecutor.execute(() -> {
            File target = null;
            boolean ok = false;
            try {
                String trimmed = fileName == null ? "" : fileName.trim().replace("/", "_");
                if (trimmed.isEmpty()) {
                    mainHandler.post(() -> cb.onResult(strings.get("err_empty_name")));
                    return;
                }
                target = uniqueDestParens(new File(parentPath), trimmed);
                try (java.io.InputStream is = appCtx.getContentResolver().openInputStream(uri)) {
                    if (is == null) {
                        mainHandler.post(() -> cb.onResult(strings.get("clip_read_err")));
                        return;
                    }
                    try (BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(target), IO_BUF_SIZE)) {
                        byte[] buf = new byte[IO_BUF_SIZE];
                        int n;
                        while ((n = is.read(buf)) > 0) {
                            bos.write(buf, 0, n);
                        }
                        bos.flush();
                    }
                }
                ok = true;
                final String savedName = target.getName();
                mainHandler.post(() -> cb.onResult("OK:" + savedName));
            } catch (Exception e) {
                if (!ok && target != null && target.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    target.delete();
                }
                String msg = e.getMessage() != null ? e.getMessage() : strings.get("clip_read_err");
                mainHandler.post(() -> cb.onResult(msg));
            }
        });
    }

    public String renameItemSync(String oldPath, String newName) {
        try {
            String trimmed = newName == null ? "" : newName.trim();
            if (trimmed.isEmpty()) return strings.get("err_empty_name");
            File src = new File(oldPath);
            File dst = new File(src.getParentFile(), trimmed);
            if (dst.exists()) return strings.get("err_item_exists");
            return src.renameTo(dst) ? "OK" : strings.get("err_rename");
        } catch (Exception e) {
            return "Error: " + e.getMessage();
        }
    }

    public void deleteItemsAsync(List<String> paths, AtomicBoolean cancelFlag, OperationListener listener) {
        opsExecutor.execute(() -> {
            try {
                int total = paths.size();
                int deleted = 0;
                for (int i = 0; i < total; i++) {
                    checkCancelled(cancelFlag);
                    File f = new File(paths.get(i));
                    int pct = (int) (((i + 1) * 100f) / Math.max(1, total));
                    emitProgress(listener, new ProgressInfo(
                            strings.fmt("prog_deleting_tag", i + 1, total),
                            f.getName(),
                            "",
                            pct,
                            i + 1, total, 0L, -1L, false
                    ));
                    if (deleteRecursive(f, cancelFlag)) deleted++;
                }
                emitDone(listener, strings.fmt("op_deleted", deleted), true);
            } catch (OperationCancelledException ce) {
                emitDone(listener, strings.get("op_cancelled"), true);
            } catch (Exception e) {
                emitDone(listener, "Error: " + e.getMessage(), false);
            }
        });
    }

    public void resolveFavoritesAsync(Set<String> favoritePaths, List<VolumeInfo> volumes, Callback<List<FileItem>> cb) {
        final Set<String> snapshot = favoritePaths != null ? new HashSet<>(favoritePaths) : new HashSet<>();
        final List<VolumeInfo> vols = volumes != null ? new ArrayList<>(volumes) : new ArrayList<>();
        peekExecutor.execute(() -> {
            List<FileItem> items = new ArrayList<>();
            for (String path : snapshot) {
                if (path == null || path.isEmpty()) continue;
                File f = new File(path);
                if (!f.exists()) continue;
                VolumeInfo matched = UiKit.findVolumeForPath(vols, path);
                items.add(toFileItem(f, matched != null ? matched.rootPath : null));
            }
            items.sort((a, b) -> {
                if (a.isDir != b.isDir) return a.isDir ? -1 : 1;
                return a.name.compareToIgnoreCase(b.name);
            });
            mainHandler.post(() -> cb.onResult(items));
        });
    }

    // ============================================================
    // COPY / MOVE WITH REAL PROGRESS, CANCELLATION, FOLDER MERGE & CONFLICTS
    // ============================================================
    private static final class TransferTracker {
        final String opVerbKey; // "prog_copying_tag" or "prog_moving_tag" or "prog_compressing_tag" or "prog_extracting_tag"
        final String destLabel;
        final long startMs = System.currentTimeMillis();
        long totalBytes;
        int totalFiles;
        long processedBytes = 0L;
        int processedFiles = 0;
        long lastEmitMs = 0L;
        long pausedMs = 0L;
        String currentFileName = "";
        ConflictChoice applyAllChoice = null;
        int conflictIndex = 0;
        int estimatedConflicts = 0;

        TransferTracker(String opVerbKey, String destLabel) {
            this.opVerbKey = opVerbKey;
            this.destLabel = destLabel != null ? destLabel : "";
        }
    }

    public void copyOrMoveAsync(boolean isMove, List<String> paths, String destDirPath, String destLabel,
                                AtomicBoolean cancelFlag, ConflictCallback conflictCb, OperationListener listener) {
        opsExecutor.execute(() -> {
            TransferTracker tracker = new TransferTracker(isMove ? "prog_moving_tag" : "prog_copying_tag", destLabel);
            try {
                File destDir = new File(destDirPath);
                String destCanonical = destDir.getCanonicalPath();

                // 1. Pre-scan total bytes, file count, and estimate collisions
                emitProgress(listener, new ProgressInfo(
                        strings.get(isMove ? "prog_preparing_move" : "prog_preparing_copy"),
                        paths.size() == 1 ? new File(paths.get(0)).getName() : strings.fmt("prog_items_count", paths.size()),
                        tracker.destLabel, 0, 0L, 0L, 0L, -1L, true
                ));

                List<File> validSources = new ArrayList<>();
                int skippedSelf = 0;
                int sameFolderAlready = 0;

                for (String p : paths) {
                    checkCancelled(cancelFlag);
                    File src = new File(p);
                    if (!src.exists()) continue;
                    String srcCanonical = src.getCanonicalPath();

                    if (src.isDirectory() && (destCanonical.equals(srcCanonical)
                            || destCanonical.startsWith(srcCanonical + File.separator))) {
                        skippedSelf++;
                        continue;
                    }
                    if (isMove && src.getParentFile() != null
                            && destCanonical.equals(src.getParentFile().getCanonicalPath())) {
                        sameFolderAlready++;
                        continue;
                    }
                    validSources.add(src);
                    tallySource(src, new File(destDir, src.getName()), tracker, cancelFlag);
                }

                if (validSources.isEmpty()) {
                    if (skippedSelf > 0) {
                        emitDone(listener, strings.get("err_self_paste"), false);
                    } else if (sameFolderAlready > 0) {
                        emitDone(listener, strings.fmt("op_moved", sameFolderAlready), false);
                    } else {
                        emitDone(listener, strings.get("err_file_not_found"), false);
                    }
                    return;
                }

                tracker.totalFiles = Math.max(1, tracker.totalFiles);
                int doneItems = sameFolderAlready;
                int skippedByConflict = 0;

                for (File src : validSources) {
                    checkCancelled(cancelFlag);
                    File dst = new File(destDir, src.getName());
                    boolean result = processTransferNode(src, dst, isMove, tracker, cancelFlag, conflictCb, listener);
                    if (result) doneItems++;
                    else skippedByConflict++;
                }

                emitTrackerProgress(tracker, listener, true);

                if (doneItems == 0 && skippedSelf > 0) {
                    emitDone(listener, strings.get("err_self_paste"), false);
                } else if (skippedSelf > 0) {
                    emitDone(listener, strings.fmt(isMove ? "op_moved" : "op_copied", doneItems) + " (" + skippedSelf + ")", true);
                } else if (doneItems == 0 && skippedByConflict > 0) {
                    emitDone(listener, strings.fmt("op_skipped_count", skippedByConflict), true);
                } else {
                    emitDone(listener, strings.fmt(isMove ? "op_moved" : "op_copied", doneItems), true);
                }
            } catch (OperationCancelledException ce) {
                emitDone(listener, strings.get("op_cancelled"), true);
            } catch (Exception e) {
                emitDone(listener, "Error: " + e.getMessage(), true);
            }
        });
    }

    private void tallySource(File src, File targetCandidate, TransferTracker tracker, AtomicBoolean cancelFlag) {
        checkCancelled(cancelFlag);
        if (src.isDirectory()) {
            File[] children = src.listFiles();
            if (children != null) {
                for (File c : children) {
                    File childTarget = (targetCandidate != null && targetCandidate.isDirectory())
                            ? new File(targetCandidate, c.getName()) : null;
                    tallySource(c, childTarget, tracker, cancelFlag);
                }
            }
        } else if (src.isFile()) {
            tracker.totalFiles++;
            tracker.totalBytes += src.length();
            if (targetCandidate != null && targetCandidate.exists()) {
                tracker.estimatedConflicts++;
            }
        }
    }

    /**
     * Transfers a single file or directory with Folder Merge + File Conflict Resolution.
     * Returns true if at least one item was transferred (not completely skipped).
     */
    private boolean processTransferNode(File src, File dst, boolean isMove, TransferTracker tracker,
                                        AtomicBoolean cancelFlag, ConflictCallback conflictCb,
                                        OperationListener listener) throws IOException {
        checkCancelled(cancelFlag);

        // Directory handling -> MERGE if destination directory already exists!
        if (src.isDirectory()) {
            if (!dst.exists()) {
                // Fast-path atomic rename on move if same mount & no conflict
                if (isMove && src.renameTo(dst)) {
                    long[] stats = new long[2];
                    measureDir(dst, stats);
                    tracker.processedBytes += stats[0];
                    tracker.processedFiles += (int) stats[1];
                    tracker.currentFileName = dst.getName();
                    emitTrackerProgress(tracker, listener, true);
                    return true;
                }
                if (!dst.mkdirs()) throw new IOException(strings.get("err_folder_create"));
            } else if (!dst.isDirectory()) {
                // Edge case: dst is a regular file with same name as source folder
                ConflictChoice choice = resolveConflictBlocking(src, dst, tracker, conflictCb);
                if (choice == ConflictChoice.CANCEL) throw new OperationCancelledException();
                if (choice == ConflictChoice.SKIP) return false;
                if (choice == ConflictChoice.KEEP_BOTH) {
                    dst = uniqueDestParens(dst.getParentFile(), src.getName());
                    if (!dst.mkdirs()) throw new IOException(strings.get("err_folder_create"));
                } else if (choice == ConflictChoice.REPLACE) {
                    if (!dst.delete()) throw new IOException(strings.get("err_folder_create"));
                    if (!dst.mkdirs()) throw new IOException(strings.get("err_folder_create"));
                }
            }

            // Recurse into children (Folder Merge!)
            File[] children = src.listFiles();
            boolean anyTransferred = false;
            boolean allChildrenMoved = true;
            if (children != null) {
                for (File child : children) {
                    checkCancelled(cancelFlag);
                    boolean childOk = processTransferNode(child, new File(dst, child.getName()),
                            isMove, tracker, cancelFlag, conflictCb, listener);
                    if (childOk) anyTransferred = true;
                    else allChildrenMoved = false;
                }
            }
            if (isMove && allChildrenMoved) {
                File[] rem = src.listFiles();
                if (rem == null || rem.length == 0) {
                    //noinspection ResultOfMethodCallIgnored
                    src.delete();
                }
            }
            return anyTransferred || (children == null || children.length == 0);
        }

        // Regular File handling
        tracker.currentFileName = src.getName();
        File finalDst = dst;

        if (dst.exists()) {
            // Copying a file into the exact same folder -> auto-handle conflict!
            ConflictChoice choice = resolveConflictBlocking(src, dst, tracker, conflictCb);
            if (choice == ConflictChoice.CANCEL) throw new OperationCancelledException();
            if (choice == ConflictChoice.SKIP) {
                tracker.processedFiles++;
                tracker.processedBytes += src.length();
                emitTrackerProgress(tracker, listener, false);
                return false;
            } else if (choice == ConflictChoice.KEEP_BOTH) {
                finalDst = uniqueDestParens(dst.getParentFile(), src.getName());
            } else if (choice == ConflictChoice.REPLACE) {
                // Guard: if src and dst are literally the exact same file (e.g., copy in same folder + replace)
                if (src.getCanonicalPath().equals(dst.getCanonicalPath())) {
                    tracker.processedFiles++;
                    tracker.processedBytes += src.length();
                    emitTrackerProgress(tracker, listener, false);
                    return true;
                }
                if (dst.isDirectory()) {
                    deleteRecursive(dst, cancelFlag);
                }
            }
        }

        emitTrackerProgress(tracker, listener, false);

        if (isMove) {
            if (!finalDst.exists() && src.renameTo(finalDst)) {
                tracker.processedFiles++;
                tracker.processedBytes += finalDst.length();
                emitTrackerProgress(tracker, listener, false);
                return true;
            }
            // Cross-volume or replace move: copy safely then delete src
            copySingleFileStreamed(src, finalDst, tracker, cancelFlag, listener);
            //noinspection ResultOfMethodCallIgnored
            src.delete();
        } else {
            copySingleFileStreamed(src, finalDst, tracker, cancelFlag, listener);
        }

        tracker.processedFiles++;
        emitTrackerProgress(tracker, listener, false);
        return true;
    }

    private ConflictChoice resolveConflictBlocking(File src, File dst, TransferTracker tracker, ConflictCallback conflictCb) {
        if (tracker.applyAllChoice != null) {
            return tracker.applyAllChoice;
        }
        if (conflictCb == null) {
            return ConflictChoice.KEEP_BOTH;
        }

        tracker.conflictIndex++;
        int remaining = Math.max(1, tracker.estimatedConflicts - tracker.conflictIndex + 1);
        File sampleKeep = uniqueDestParens(dst.getParentFile(), src.getName());
        ConflictInfo cInfo = new ConflictInfo(
                src.getName(),
                sampleKeep.getName(),
                src.isDirectory() ? 0L : src.length(),
                formatDate(src.lastModified()),
                dst.isDirectory() ? 0L : dst.length(),
                formatDate(dst.lastModified()),
                tracker.conflictIndex,
                remaining
        );

        long pauseStart = System.currentTimeMillis();
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<ConflictResolution> ref = new AtomicReference<>(new ConflictResolution(ConflictChoice.CANCEL, false));

        mainHandler.post(() -> conflictCb.onConflict(cInfo, res -> {
            if (res != null) ref.set(res);
            latch.countDown();
        }));

        try {
            latch.await();
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return ConflictChoice.CANCEL;
        } finally {
            tracker.pausedMs += (System.currentTimeMillis() - pauseStart);
        }

        ConflictResolution resolved = ref.get();
        if (resolved.applyToAll && resolved.choice != ConflictChoice.CANCEL) {
            tracker.applyAllChoice = resolved.choice;
        }
        return resolved.choice;
    }

    private void copySingleFileStreamed(File src, File dst, TransferTracker tracker,
                                        AtomicBoolean cancelFlag, OperationListener listener) throws IOException {
        boolean overwriting = dst.exists();
        File writeTarget = overwriting ? new File(dst.getParentFile(), ".nf_tmp_" + System.nanoTime() + "_" + dst.getName()) : dst;
        boolean completed = false;
        try (BufferedInputStream in = new BufferedInputStream(new FileInputStream(src), IO_BUF_SIZE);
             BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(writeTarget), IO_BUF_SIZE)) {
            byte[] buf = new byte[IO_BUF_SIZE];
            int len;
            while ((len = in.read(buf)) > 0) {
                checkCancelled(cancelFlag);
                out.write(buf, 0, len);
                tracker.processedBytes += len;
                emitTrackerProgress(tracker, listener, false);
            }
            out.flush();
            completed = true;
        } finally {
            if (!completed) {
                // Clean up incomplete file immediately on cancel/error
                //noinspection ResultOfMethodCallIgnored
                writeTarget.delete();
            }
        }
        if (overwriting) {
            //noinspection ResultOfMethodCallIgnored
            dst.delete();
            if (!writeTarget.renameTo(dst)) {
                // Fallback direct rename failure cleanup
                //noinspection ResultOfMethodCallIgnored
                writeTarget.delete();
                throw new IOException("Cannot replace " + dst.getName());
            }
        }
    }

    // ============================================================
    // COMPRESS TO ZIP (WITH REAL BYTE PROGRESS & SAFE CANCEL)
    // ============================================================
    public void compressToZipAsync(List<String> paths, String destDirPath, String zipName, String destLabel,
                                   AtomicBoolean cancelFlag, OperationListener listener) {
        opsExecutor.execute(() -> {
            TransferTracker tracker = new TransferTracker("prog_compressing_tag", destLabel);
            File destZip = uniqueDestParens(new File(destDirPath), zipName.endsWith(".zip") ? zipName : zipName + ".zip");
            boolean completed = false;
            try {
                emitProgress(listener, new ProgressInfo(
                        strings.get("prog_preparing_zip"),
                        destZip.getName(),
                        tracker.destLabel, 0, 0L, 0L, 0L, -1L, true
                ));

                List<File> sources = new ArrayList<>();
                for (String p : paths) {
                    checkCancelled(cancelFlag);
                    File f = new File(p);
                    if (f.exists()) {
                        sources.add(f);
                        tallySource(f, null, tracker, cancelFlag);
                    }
                }
                tracker.totalFiles = Math.max(1, tracker.totalFiles);

                try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(destZip), IO_BUF_SIZE))) {
                    for (File src : sources) {
                        checkCancelled(cancelFlag);
                        zipAddRecursive(src, src.getName(), zos, tracker, cancelFlag, listener);
                    }
                }
                completed = true;
                emitTrackerProgress(tracker, listener, true);
                emitDone(listener, strings.fmt("op_compressed", destZip.getName()), true);
            } catch (OperationCancelledException ce) {
                emitDone(listener, strings.get("op_cancelled"), true);
            } catch (Exception e) {
                emitDone(listener, "Error: " + e.getMessage(), true);
            } finally {
                if (!completed && destZip.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    destZip.delete();
                }
            }
        });
    }

    private void zipAddRecursive(File file, String entryName, ZipOutputStream zos, TransferTracker tracker,
                                 AtomicBoolean cancelFlag, OperationListener listener) throws IOException {
        checkCancelled(cancelFlag);
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children == null || children.length == 0) {
                zos.putNextEntry(new ZipEntry(entryName + "/"));
                zos.closeEntry();
            } else {
                for (File c : children) {
                    zipAddRecursive(c, entryName + "/" + c.getName(), zos, tracker, cancelFlag, listener);
                }
            }
        } else {
            tracker.currentFileName = file.getName();
            emitTrackerProgress(tracker, listener, false);
            zos.putNextEntry(new ZipEntry(entryName));
            try (BufferedInputStream bis = new BufferedInputStream(new FileInputStream(file), IO_BUF_SIZE)) {
                byte[] buf = new byte[IO_BUF_SIZE];
                int len;
                while ((len = bis.read(buf)) > 0) {
                    checkCancelled(cancelFlag);
                    zos.write(buf, 0, len);
                    tracker.processedBytes += len;
                    emitTrackerProgress(tracker, listener, false);
                }
            }
            zos.closeEntry();
            tracker.processedFiles++;
            emitTrackerProgress(tracker, listener, false);
        }
    }

    // ============================================================
    // EXTRACT ZIP (WITH REAL BYTE PROGRESS & SAFE CANCEL)
    // ============================================================
    public void extractZipAsync(String zipPath, String destLabel, AtomicBoolean cancelFlag, OperationListener listener) {
        opsExecutor.execute(() -> {
            TransferTracker tracker = new TransferTracker("prog_extracting_tag", destLabel);
            File currentOutFile = null;
            boolean currentFinished = true;
            try {
                File zipFile = new File(zipPath);
                String folderName = zipFile.getName().replaceAll("(?i)\\.zip$", "");
                File outDir = uniqueDestParens(zipFile.getParentFile(), folderName);
                if (!outDir.mkdirs()) throw new IOException(strings.get("err_folder_create"));
                String canonicalOut = outDir.getCanonicalPath();

                long totalUncompressed = 0L;
                int totalEntries = 0;
                try (ZipFile zf = new ZipFile(zipFile)) {
                    Enumeration<? extends ZipEntry> en = zf.entries();
                    while (en.hasMoreElements()) {
                        checkCancelled(cancelFlag);
                        ZipEntry ze = en.nextElement();
                        if (!ze.isDirectory()) {
                            totalEntries++;
                            long sz = ze.getSize();
                            if (sz > 0) totalUncompressed += sz;
                        }
                    }
                } catch (OperationCancelledException ce) {
                    throw ce;
                } catch (Exception ignored) {
                }

                tracker.totalFiles = Math.max(1, totalEntries);
                tracker.totalBytes = totalUncompressed;

                try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(zipFile), IO_BUF_SIZE))) {
                    ZipEntry entry;
                    byte[] buf = new byte[IO_BUF_SIZE];
                    while ((entry = zis.getNextEntry()) != null) {
                        checkCancelled(cancelFlag);
                        File outFile = new File(outDir, entry.getName());
                        if (!outFile.getCanonicalPath().startsWith(canonicalOut + File.separator)) {
                            throw new SecurityException("Invalid ZIP entry");
                        }
                        if (entry.isDirectory()) {
                            //noinspection ResultOfMethodCallIgnored
                            outFile.mkdirs();
                        } else {
                            File parent = outFile.getParentFile();
                            if (parent != null && !parent.exists()) {
                                //noinspection ResultOfMethodCallIgnored
                                parent.mkdirs();
                            }
                            tracker.currentFileName = outFile.getName();
                            currentOutFile = outFile;
                            currentFinished = false;
                            emitTrackerProgress(tracker, listener, false);
                            try (BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(outFile), IO_BUF_SIZE)) {
                                int len;
                                while ((len = zis.read(buf)) > 0) {
                                    checkCancelled(cancelFlag);
                                    bos.write(buf, 0, len);
                                    tracker.processedBytes += len;
                                    emitTrackerProgress(tracker, listener, false);
                                }
                            }
                            currentFinished = true;
                            tracker.processedFiles++;
                            emitTrackerProgress(tracker, listener, false);
                        }
                        zis.closeEntry();
                    }
                }
                emitTrackerProgress(tracker, listener, true);
                emitDone(listener, strings.fmt("op_extracted", outDir.getName()), true);
            } catch (OperationCancelledException ce) {
                emitDone(listener, strings.get("op_cancelled"), true);
            } catch (Exception e) {
                emitDone(listener, "Error: " + e.getMessage(), true);
            } finally {
                if (!currentFinished && currentOutFile != null && currentOutFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    currentOutFile.delete();
                }
            }
        });
    }

    private void emitTrackerProgress(TransferTracker tracker, OperationListener listener, boolean force) {
        if (listener == null) return;
        long now = System.currentTimeMillis();
        if (!force && (now - tracker.lastEmitMs) < PROGRESS_THROTTLE_MS) return;
        tracker.lastEmitMs = now;

        int pct;
        if (tracker.totalBytes > 0L) {
            pct = (int) Math.min(100L, Math.round((tracker.processedBytes * 100.0) / tracker.totalBytes));
        } else {
            pct = (int) Math.min(100L, Math.round((tracker.processedFiles * 100.0) / Math.max(1, tracker.totalFiles)));
        }

        long elapsedMs = Math.max(1L, (now - tracker.startMs) - tracker.pausedMs);
        long speed = elapsedMs > 180L && tracker.processedBytes > 0L
                ? (tracker.processedBytes * 1000L) / elapsedMs
                : 0L;
        long eta = (speed > 0L && tracker.totalBytes > tracker.processedBytes)
                ? Math.max(1L, (tracker.totalBytes - tracker.processedBytes) / speed)
                : -1L;

        int shownIdx = Math.min(tracker.totalFiles, Math.max(1, tracker.processedFiles + (pct < 100 ? 1 : 0)));
        String tag = strings.fmt(tracker.opVerbKey, shownIdx, tracker.totalFiles);

        ProgressInfo info = new ProgressInfo(
                tag,
                tracker.currentFileName,
                tracker.destLabel,
                pct,
                tracker.processedBytes,
                tracker.totalBytes,
                speed,
                eta,
                false
        );
        emitProgress(listener, info);
    }

    private static void checkCancelled(AtomicBoolean cancelFlag) {
        if (cancelFlag != null && cancelFlag.get()) {
            throw new OperationCancelledException();
        }
    }

    public boolean openFileNative(Activity activity, String path) {
        try {
            File file = new File(path);
            Uri uri = NFilesProvider.uriForFile(file);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, NFilesProvider.guessMimeType(file.getName()));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(intent, strings.get("chooser_open")));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public String shareFilesNative(Activity activity, List<String> paths) {
        try {
            ArrayList<Uri> uris = new ArrayList<>();
            List<File> validFiles = new ArrayList<>();
            for (String p : paths) {
                File f = new File(p);
                if (f.exists() && f.isFile()) {
                    uris.add(NFilesProvider.uriForFile(f));
                    validFiles.add(f);
                }
            }
            if (uris.isEmpty()) return strings.get("err_share_files_only");

            Intent intent;
            if (uris.size() == 1) {
                intent = new Intent(Intent.ACTION_SEND);
                intent.putExtra(Intent.EXTRA_STREAM, uris.get(0));
                intent.setType(NFilesProvider.guessMimeType(validFiles.get(0).getName()));
            } else {
                intent = new Intent(Intent.ACTION_SEND_MULTIPLE);
                intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
                boolean allImages = true;
                for (File f : validFiles) {
                    if (!isPreviewableImageExtension(getExtension(f.getName()))) {
                        allImages = false;
                        break;
                    }
                }
                intent.setType(allImages ? "image/*" : "*/*");
            }
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(intent, strings.get("chooser_share")));
            return "OK";
        } catch (Exception e) {
            return strings.get("err_share_failed");
        }
    }

    // ============================================================
    // INTERNAL HELPERS
    // ============================================================
    private void emitProgress(OperationListener listener, ProgressInfo info) {
        if (listener != null) mainHandler.post(() -> listener.onProgress(info));
    }

    private void emitDone(OperationListener listener, String msg, boolean refresh) {
        if (listener != null) mainHandler.post(() -> listener.onDone(msg, refresh));
    }

    private boolean deleteRecursive(File f, AtomicBoolean cancelFlag) {
        checkCancelled(cancelFlag);
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c, cancelFlag);
            }
        }
        return f.delete();
    }

    private void measureDir(File dir, long[] bytesAndFiles) {
        File[] children = dir.listFiles();
        if (children != null) {
            for (File c : children) {
                if (c.isDirectory()) {
                    measureDir(c, bytesAndFiles);
                } else {
                    bytesAndFiles[0] += c.length();
                    bytesAndFiles[1] += 1L;
                }
            }
        }
    }

    private File uniqueDestParens(File dir, String name) {
        File candidate = new File(dir, name);
        if (!candidate.exists()) return candidate;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        int n = 1;
        while (candidate.exists()) {
            candidate = new File(dir, base + " (" + n + ")" + ext);
            n++;
        }
        return candidate;
    }

    private FileItem toFileItem(File f, String rootPath) {
        boolean isDir = f.isDirectory();
        String name = f.getName();
        String ext = getExtension(name);
        String parent = f.getParent() != null ? f.getParent() : "";
        String relFolder = "/";
        if (rootPath != null && parent.startsWith(rootPath)) {
            String sub = parent.substring(rootPath.length());
            relFolder = sub.isEmpty() ? "/" : sub;
        }
        long mod = f.lastModified();
        return new FileItem(
                f.getAbsolutePath(),
                relFolder,
                name,
                isDir,
                isDir ? "folder" : detectType(ext),
                ext.toUpperCase(Locale.ROOT),
                isDir ? 0L : f.length(),
                formatDate(mod),
                mod
        );
    }

    private String getExtension(String name) {
        int dot = name.lastIndexOf('.');
        if (dot > 0 && dot < name.length() - 1) {
            return name.substring(dot + 1).toLowerCase(Locale.ROOT);
        }
        return "";
    }

    private String detectType(String ext) {
        if (IMG_EXT.contains(ext)) return "image";
        if (VID_EXT.contains(ext)) return "video";
        if (AUD_EXT.contains(ext)) return "audio";
        if (ARC_EXT.contains(ext)) return "archive";
        return "doc";
    }

    private String detectCategory(File f) {
        String ext = getExtension(f.getName());
        if (IMG_EXT.contains(ext)) return "images";
        if (VID_EXT.contains(ext)) return "videos";
        if (AUD_EXT.contains(ext)) return "audio";
        if (ARC_EXT.contains(ext)) return "archives";
        return "docs";
    }
}
