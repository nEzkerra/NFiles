package com.nfiles.app;

import android.graphics.Bitmap;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure Java data models and formatting helpers for NFiles Native.
 * Eliminates all JSON serialization and Base64 overhead.
 */
public final class FileModels {

    private FileModels() {}

    public static final class VolumeInfo {
        public final String id;
        public final String tag;
        public final String name;
        public final String rootPath;
        public final long usedBytes;
        public final long totalBytes;

        public VolumeInfo(String id, String tag, String name, String rootPath, long usedBytes, long totalBytes) {
            this.id = id;
            this.tag = tag;
            this.name = name;
            this.rootPath = rootPath;
            this.usedBytes = usedBytes;
            this.totalBytes = totalBytes;
        }

        public int usedPercent() {
            if (totalBytes <= 0L) return 0;
            return (int) Math.min(100L, Math.round((usedBytes * 100.0) / totalBytes));
        }

        public String shortLabel() {
            if (name == null || name.isEmpty()) return tag;
            int sp = name.indexOf(' ');
            String first = sp > 0 ? name.substring(0, sp) : name;
            return first.toUpperCase(Locale.ROOT);
        }
    }

    public static final class FileItem {
        public final String path;
        public final String relFolder;
        public final String name;
        public final boolean isDir;
        public final String type;      // folder, image, video, audio, archive, doc
        public final String ext;       // uppercase extension or ""
        public final long sizeBytes;
        public final String dateText;
        public final long modified;

        public FileItem(String path, String relFolder, String name,
                        boolean isDir, String type, String ext,
                        long sizeBytes, String dateText, long modified) {
            this.path = path;
            this.relFolder = relFolder;
            this.name = name;
            this.isDir = isDir;
            this.type = type;
            this.ext = ext;
            this.sizeBytes = sizeBytes;
            this.dateText = dateText;
            this.modified = modified;
        }
    }

    public static final class StorageReport {
        public final int totalCount;
        public final long totalBytes;
        public final List<FileItem> files;

        public StorageReport(int totalCount, long totalBytes, List<FileItem> files) {
            this.totalCount = totalCount;
            this.totalBytes = totalBytes;
            this.files = files != null ? files : new ArrayList<>();
        }
    }

    public static final class QuickPeekInfo {
        public String path;
        public String parentPath;
        public String relFolder;
        public String name;
        public boolean isDir;
        public boolean isImage;
        public boolean isPdf;
        public int pdfPageCount;
        public String pdfError;
        public boolean isAudio;
        public long audioDurationMs;
        public int audioBitrateKbps;
        public int audioSampleRateHz;
        public int audioChannels;
        public boolean isEditableText;
        public long sizeBytes;
        public String dateText;
        public String dateFullText;
        public String mimeType;
        public String permissionsText;
        public String ext;
        public int childCount;
        public String dims;
        public Bitmap previewBitmap;
        public List<String> zipEntries;
        public int zipCount;
        public String textSnippet;
        public String error;
    }

    public static final class TextReadResult {
        public final String content;
        public final long byteCount;
        public final boolean tooLarge;
        public final String error;

        public TextReadResult(String content, long byteCount, boolean tooLarge, String error) {
            this.content = content;
            this.byteCount = byteCount;
            this.tooLarge = tooLarge;
            this.error = error;
        }
    }

    public static final class HashResult {
        public final String sha256;
        public final String md5;
        public final String error;
        public final boolean cancelled;

        public HashResult(String sha256, String md5, String error, boolean cancelled) {
            this.sha256 = sha256;
            this.md5 = md5;
            this.error = error;
            this.cancelled = cancelled;
        }
    }

    public static final class ProgressInfo {
        public final String opTag;
        public final String fileName;
        public final String destLabel;
        public final int percent;
        public final long processedBytes;
        public final long totalBytes;
        public final long speedBytesPerSec;
        public final long etaSeconds;
        public final boolean indeterminate;

        public ProgressInfo(String opTag, String fileName, String destLabel, int percent,
                            long processedBytes, long totalBytes, long speedBytesPerSec,
                            long etaSeconds, boolean indeterminate) {
            this.opTag = opTag;
            this.fileName = fileName;
            this.destLabel = destLabel;
            this.percent = Math.max(0, Math.min(100, percent));
            this.processedBytes = Math.max(0L, processedBytes);
            this.totalBytes = Math.max(0L, totalBytes);
            this.speedBytesPerSec = Math.max(0L, speedBytesPerSec);
            this.etaSeconds = etaSeconds;
            this.indeterminate = indeterminate;
        }
    }

    public enum ConflictChoice {
        KEEP_BOTH,
        SKIP,
        REPLACE,
        CANCEL
    }

    public static final class ConflictResolution {
        public final ConflictChoice choice;
        public final boolean applyToAll;

        public ConflictResolution(ConflictChoice choice, boolean applyToAll) {
            this.choice = choice;
            this.applyToAll = applyToAll;
        }
    }

    public static final class ConflictInfo {
        public final String fileName;
        public final String keepBothSample;
        public final long srcSize;
        public final String srcDate;
        public final long dstSize;
        public final String dstDate;
        public final int conflictIndex;
        public final int remainingCount;

        public ConflictInfo(String fileName, String keepBothSample,
                            long srcSize, String srcDate,
                            long dstSize, String dstDate,
                            int conflictIndex, int remainingCount) {
            this.fileName = fileName;
            this.keepBothSample = keepBothSample;
            this.srcSize = srcSize;
            this.srcDate = srcDate;
            this.dstSize = dstSize;
            this.dstDate = dstDate;
            this.conflictIndex = conflictIndex;
            this.remainingCount = remainingCount;
        }
    }

    public static String formatSize(long bytes) {
        if (bytes <= 0L) return "0 B";
        final String[] units = {"B", "KB", "MB", "GB", "TB"};
        int idx = 0;
        double n = bytes;
        while (n >= 1024.0 && idx < units.length - 1) {
            n /= 1024.0;
            idx++;
        }
        if (idx == 0) return ((long) n) + " B";
        return String.format(Locale.US, "%.1f %s", n, units[idx]);
    }

    public static String formatExactBytes(long bytes) {
        return String.format(Locale.US, "%,d B", Math.max(0L, bytes));
    }

    public static String formatSpeed(long bytesPerSec) {
        if (bytesPerSec <= 0L) return "";
        return formatSize(bytesPerSec) + "/s";
    }

    public static String formatEta(long seconds) {
        if (seconds < 0L) return "";
        if (seconds < 60L) return "~" + Math.max(1L, seconds) + " s";
        long mins = seconds / 60L;
        long rem = seconds % 60L;
        return "~" + mins + "m " + rem + "s";
    }

    public static String formatMediaTime(long ms) {
        long totalSec = Math.max(0L, ms) / 1000L;
        long hours = totalSec / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        long secs = totalSec % 60L;
        if (hours > 0L) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs);
        }
        return String.format(Locale.US, "%02d:%02d", mins, secs);
    }

    public static String formatGB(long bytes) {
        double gb = Math.max(0L, bytes) / (1024.0 * 1024.0 * 1024.0);
        return String.format(Locale.US, "%.1f GB", gb);
    }
}
