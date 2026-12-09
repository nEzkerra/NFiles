package com.nfiles.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.media.ThumbnailUtils;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.util.Size;
import android.view.View;
import android.widget.ImageView;

import com.nfiles.app.FileModels.FileItem;

import java.io.File;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 120 Hz asynchronous image & video thumbnail loader backed by an in-memory LruCache.
 * Decodes scaled, EXIF-oriented, center-cropped thumbnails on low-priority worker threads
 * so fast flings through large DCIM/Download folders never drop frames.
 */
public final class ThumbnailLoader {

    private static final Set<String> THUMB_IMG_EXT = new HashSet<>(Arrays.asList(
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif"));
    private static final Set<String> THUMB_VID_EXT = new HashSet<>(Arrays.asList(
            "mp4", "mkv", "webm", "mov", "avi", "3gp", "m4v"));

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor;
    private final LruCache<String, Bitmap> memCache;
    private final LruCache<String, Boolean> failedCache;

    public ThumbnailLoader() {
        long maxKb = Runtime.getRuntime().maxMemory() / 1024L;
        int cacheKb = (int) Math.max(4096L, Math.min(24576L, maxKb / 8L));
        memCache = new LruCache<String, Bitmap>(cacheKb) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
        };
        failedCache = new LruCache<>(512);

        executor = Executors.newFixedThreadPool(3, r -> {
            Thread t = new Thread(r, "nfiles-thumb");
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        });
    }

    public void shutdown() {
        executor.shutdownNow();
        memCache.evictAll();
        failedCache.evictAll();
    }

    public static boolean isThumbnailSupported(FileItem item) {
        if (item == null || item.isDir || item.ext == null || item.ext.isEmpty()) return false;
        String lower = item.ext.toLowerCase(Locale.ROOT);
        return THUMB_IMG_EXT.contains(lower) || THUMB_VID_EXT.contains(lower);
    }

    public static boolean isVideoItem(FileItem item) {
        if (item == null || item.isDir || item.ext == null) return false;
        return THUMB_VID_EXT.contains(item.ext.toLowerCase(Locale.ROOT));
    }

    /**
     * Binds a thumbnail into thumbIv (or keeps fallbackIconIv visible if unsupported / loading).
     * Handles ViewHolder recycling safely via view tags.
     */
    public void bind(ImageView thumbIv, ImageView fallbackIconIv, View videoBadge, FileItem item, int targetSizePx) {
        if (!isThumbnailSupported(item)) {
            thumbIv.setTag(null);
            thumbIv.setImageDrawable(null);
            thumbIv.setVisibility(View.GONE);
            if (videoBadge != null) videoBadge.setVisibility(View.GONE);
            fallbackIconIv.setVisibility(View.VISIBLE);
            return;
        }

        final String key = item.path + "|" + item.modified + "|" + targetSizePx;
        final boolean isVideo = isVideoItem(item);
        thumbIv.setTag(key);

        if (failedCache.get(key) != null) {
            thumbIv.setImageDrawable(null);
            thumbIv.setVisibility(View.GONE);
            if (videoBadge != null) videoBadge.setVisibility(View.GONE);
            fallbackIconIv.setVisibility(View.VISIBLE);
            return;
        }

        Bitmap cached = memCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            thumbIv.animate().cancel();
            thumbIv.setAlpha(1f);
            thumbIv.setImageBitmap(cached);
            thumbIv.setVisibility(View.VISIBLE);
            fallbackIconIv.setVisibility(View.GONE);
            if (videoBadge != null) videoBadge.setVisibility(isVideo ? View.VISIBLE : View.GONE);
            return;
        }

        // Cache miss: show clean fallback while decoding asynchronously
        thumbIv.animate().cancel();
        thumbIv.setImageDrawable(null);
        thumbIv.setVisibility(View.GONE);
        if (videoBadge != null) videoBadge.setVisibility(View.GONE);
        fallbackIconIv.setVisibility(View.VISIBLE);

        final String path = item.path;
        final String extLower = item.ext.toLowerCase(Locale.ROOT);

        executor.execute(() -> {
            // Skip work if row already recycled away before decode started
            if (!key.equals(thumbIv.getTag())) return;

            Bitmap decoded = isVideo
                    ? decodeVideoThumb(path, targetSizePx)
                    : decodeImageThumb(path, extLower, targetSizePx);

            if (decoded != null) {
                memCache.put(key, decoded);
            } else {
                failedCache.put(key, Boolean.TRUE);
            }

            mainHandler.post(() -> {
                if (!key.equals(thumbIv.getTag())) return;
                if (decoded != null && !decoded.isRecycled()) {
                    thumbIv.setImageBitmap(decoded);
                    thumbIv.setAlpha(0f);
                    thumbIv.setVisibility(View.VISIBLE);
                    fallbackIconIv.setVisibility(View.GONE);
                    if (videoBadge != null) videoBadge.setVisibility(isVideo ? View.VISIBLE : View.GONE);
                    thumbIv.animate().alpha(1f).setDuration(140).start();
                }
            });
        });
    }

    private Bitmap decodeImageThumb(String path, String extLower, int sizePx) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            int sample = 1;
            int minSide = Math.min(bounds.outWidth, bounds.outHeight);
            while ((minSide / (sample * 2)) >= sizePx) {
                sample *= 2;
            }

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            if ("jpg".equals(extLower) || "jpeg".equals(extLower)) {
                opts.inPreferredConfig = Bitmap.Config.RGB_565;
            }
            Bitmap raw = BitmapFactory.decodeFile(path, opts);
            if (raw == null) return null;

            Bitmap oriented = applyExifOrientation(path, extLower, raw);
            return ThumbnailUtils.extractThumbnail(
                    oriented, sizePx, sizePx, ThumbnailUtils.OPTIONS_RECYCLE_INPUT);
        } catch (Throwable t) {
            return null;
        }
    }

    private Bitmap applyExifOrientation(String path, String extLower, Bitmap src) {
        if (!"jpg".equals(extLower) && !"jpeg".equals(extLower)
                && !"heic".equals(extLower) && !"heif".equals(extLower)
                && !"webp".equals(extLower)) {
            return src;
        }
        try {
            ExifInterface exif = new ExifInterface(path);
            int orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            Matrix m = new Matrix();
            switch (orientation) {
                case ExifInterface.ORIENTATION_ROTATE_90:
                    m.postRotate(90f);
                    break;
                case ExifInterface.ORIENTATION_ROTATE_180:
                    m.postRotate(180f);
                    break;
                case ExifInterface.ORIENTATION_ROTATE_270:
                    m.postRotate(270f);
                    break;
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                    m.preScale(-1f, 1f);
                    break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                    m.preScale(1f, -1f);
                    break;
                default:
                    return src;
            }
            Bitmap rotated = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
            if (rotated != src) src.recycle();
            return rotated;
        } catch (Throwable ignored) {
            return src;
        }
    }

    private Bitmap decodeVideoThumb(String path, int sizePx) {
        try {
            File file = new File(path);
            Bitmap bmp = ThumbnailUtils.createVideoThumbnail(file, new Size(sizePx, sizePx), null);
            if (bmp != null) {
                return ThumbnailUtils.extractThumbnail(
                        bmp, sizePx, sizePx, ThumbnailUtils.OPTIONS_RECYCLE_INPUT);
            }
        } catch (Throwable ignored) {
        }

        // Fallback via MediaMetadataRetriever for containers not handled by ThumbnailUtils
        MediaMetadataRetriever mmr = null;
        try {
            mmr = new MediaMetadataRetriever();
            mmr.setDataSource(path);
            Bitmap frame = mmr.getScaledFrameAtTime(
                    -1L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, sizePx * 2, sizePx * 2);
            if (frame == null) frame = mmr.getFrameAtTime();
            if (frame != null) {
                return ThumbnailUtils.extractThumbnail(
                        frame, sizePx, sizePx, ThumbnailUtils.OPTIONS_RECYCLE_INPUT);
            }
        } catch (Throwable ignored) {
        } finally {
            if (mmr != null) {
                try {
                    mmr.release();
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }
}
