package com.nfiles.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.pdf.PdfRenderer;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.text.TextUtils;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Thread-confined native PDF rendering engine (android.graphics.pdf.PdfRenderer)
 * serving both Quick Peek's inline page navigator and the 120 Hz Fullscreen PDF Reader.
 * Zero external dependencies and zero extra permissions.
 */
final class PdfViewerController {

    interface Host {
        void syncBackgroundBlur();
        void showToast(String msg);
        boolean openFileNative(String filePath);
    }

    interface PageCallback {
        void onRendered(int pageIndex, int pageCount, Bitmap bitmap, String error);
    }

    interface FullscreenPageSyncListener {
        void onPageChanged(int pageIndex);
    }

    private final Context ctx;
    private final ThemePalette theme;
    private final AppStrings strings;
    private final Host host;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService pdfExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "nfiles-pdf");
        t.setDaemon(true);
        return t;
    });
    private final LruCache<String, Bitmap> pageCache;

    // Worker-thread confined PdfRenderer session
    private String sessionPath;
    private ParcelFileDescriptor sessionPfd;
    private PdfRenderer sessionRenderer;
    private int sessionPageCount = 0;

    // Fullscreen UI
    private boolean open = false;
    private String fsPath;
    private int fsPageIndex = 0;
    private int fsPageCount = 0;
    private int fsToken = 0;
    private FullscreenPageSyncListener syncListener;

    private FrameLayout overlay;
    private LinearLayout topBar;
    private TextView headerTagTv;
    private TextView headerTitleTv;
    private TextView zoomBadge;
    private ImageView externalBtn;
    private ImageView closeBtn;
    private ZoomImageView zoomIv;
    private ProgressBar loadingPb;
    private TextView resetPill;
    private LinearLayout bottomBar;
    private TextView prevBtn;
    private TextView pageCounterTv;
    private TextView nextBtn;

    PdfViewerController(Context ctx, ThemePalette theme, AppStrings strings, Host host) {
        this.ctx = ctx;
        this.theme = theme;
        this.strings = strings;
        this.host = host;
        this.pageCache = new LruCache<String, Bitmap>(16384) { // ~16 MB
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
        };
    }

    void renderPage(String filePath, int pageIndex, int maxSidePx, boolean prefetchNext, PageCallback cb) {
        if (filePath == null || filePath.isEmpty()) {
            cb.onRendered(0, 0, null, strings.get("err_file_not_found"));
            return;
        }
        String cacheKey = filePath + "|" + pageIndex + "|" + maxSidePx;
        Bitmap cached = pageCache.get(cacheKey);
        if (cached != null && !cached.isRecycled()) {
            int knownCount = filePath.equals(sessionPath) ? sessionPageCount : 0;
            if (knownCount > 0) {
                cb.onRendered(pageIndex, knownCount, cached, null);
                if (prefetchNext && pageIndex + 1 < knownCount) {
                    prefetchPage(filePath, pageIndex + 1, maxSidePx);
                }
                return;
            }
        }

        pdfExecutor.execute(() -> {
            Bitmap bmp = null;
            String err = null;
            int count = 0;
            int safeIndex = Math.max(0, pageIndex);
            try {
                ensureSessionLocked(filePath);
                count = sessionPageCount;
                if (count <= 0) {
                    err = strings.get("pdf_render_err");
                } else {
                    if (safeIndex >= count) safeIndex = count - 1;
                    String safeKey = filePath + "|" + safeIndex + "|" + maxSidePx;
                    bmp = pageCache.get(safeKey);
                    if (bmp == null || bmp.isRecycled()) {
                        bmp = renderSinglePageLocked(sessionRenderer, safeIndex, maxSidePx);
                        if (bmp != null) {
                            pageCache.put(safeKey, bmp);
                        } else {
                            err = strings.get("pdf_render_err");
                        }
                    }
                    if (prefetchNext && safeIndex + 1 < count) {
                        String nextKey = filePath + "|" + (safeIndex + 1) + "|" + maxSidePx;
                        if (pageCache.get(nextKey) == null) {
                            Bitmap nextBmp = renderSinglePageLocked(sessionRenderer, safeIndex + 1, maxSidePx);
                            if (nextBmp != null) pageCache.put(nextKey, nextBmp);
                        }
                    }
                }
            } catch (Throwable t) {
                err = strings.get("pdf_protected_err");
            }

            final int outIndex = safeIndex;
            final int outCount = count;
            final Bitmap outBmp = bmp;
            final String outErr = err;
            mainHandler.post(() -> cb.onRendered(outIndex, outCount, outBmp, outErr));
        });
    }

    private void prefetchPage(String filePath, int nextIndex, int maxSidePx) {
        String nextKey = filePath + "|" + nextIndex + "|" + maxSidePx;
        if (pageCache.get(nextKey) != null) return;
        pdfExecutor.execute(() -> {
            try {
                if (!filePath.equals(sessionPath) || sessionRenderer == null) return;
                if (nextIndex >= 0 && nextIndex < sessionPageCount && pageCache.get(nextKey) == null) {
                    Bitmap b = renderSinglePageLocked(sessionRenderer, nextIndex, maxSidePx);
                    if (b != null) pageCache.put(nextKey, b);
                }
            } catch (Throwable ignored) {
            }
        });
    }

    private void ensureSessionLocked(String filePath) throws Exception {
        if (filePath.equals(sessionPath) && sessionRenderer != null) {
            return;
        }
        closeSessionLocked();
        File f = new File(filePath);
        if (!f.exists() || !f.isFile()) {
            throw new IllegalStateException("File not found");
        }
        ParcelFileDescriptor pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
        try {
            PdfRenderer renderer = new PdfRenderer(pfd);
            sessionPath = filePath;
            sessionPfd = pfd;
            sessionRenderer = renderer;
            sessionPageCount = renderer.getPageCount();
        } catch (Throwable t) {
            try { pfd.close(); } catch (Throwable ignored) {}
            throw t;
        }
    }

    private static Bitmap renderSinglePageLocked(PdfRenderer renderer, int pageIndex, int maxSidePx) {
        if (renderer == null || pageIndex < 0 || pageIndex >= renderer.getPageCount()) return null;
        try (PdfRenderer.Page page = renderer.openPage(pageIndex)) {
            int pw = Math.max(1, page.getWidth());
            int ph = Math.max(1, page.getHeight());
            float scale = (float) maxSidePx / Math.max(pw, ph);
            int bw = Math.max(1, Math.round(pw * scale));
            int bh = Math.max(1, Math.round(ph * scale));
            Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            bmp.eraseColor(Color.WHITE);
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            return bmp;
        }
    }

    private void closeSessionLocked() {
        sessionPath = null;
        sessionPageCount = 0;
        if (sessionRenderer != null) {
            try { sessionRenderer.close(); } catch (Throwable ignored) {}
            sessionRenderer = null;
        }
        if (sessionPfd != null) {
            try { sessionPfd.close(); } catch (Throwable ignored) {}
            sessionPfd = null;
        }
    }

    void closeActiveSession() {
        pdfExecutor.execute(this::closeSessionLocked);
    }

    void shutdown() {
        pdfExecutor.execute(() -> {
            closeSessionLocked();
            pageCache.evictAll();
        });
        pdfExecutor.shutdownNow();
    }

    // ============================================================
    // FULLSCREEN PDF READER OVERLAY
    // ============================================================
    void buildOverlay(FrameLayout rootContainer) {
        overlay = new FrameLayout(ctx);
        overlay.setVisibility(View.GONE);
        overlay.setClickable(true);
        overlay.setBackgroundColor(0xF808080A);

        LinearLayout rootCol = new LinearLayout(ctx);
        rootCol.setOrientation(LinearLayout.VERTICAL);
        overlay.addView(rootCol, UiKit.matchParent());

        // Top Bar
        topBar = new LinearLayout(ctx);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(0xE80A0A0C);

        LinearLayout titleCol = new LinearLayout(ctx);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        headerTagTv = new TextView(ctx);
        headerTagTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        headerTagTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        titleCol.addView(headerTagTv);

        headerTitleTv = new TextView(ctx);
        headerTitleTv.setTextColor(Color.WHITE);
        headerTitleTv.setTypeface(Typeface.DEFAULT_BOLD);
        headerTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        headerTitleTv.setSingleLine(true);
        headerTitleTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        titleCol.addView(headerTitleTv);

        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tcLp.rightMargin = dp(8);
        topBar.addView(titleCol, tcLp);

        zoomBadge = new TextView(ctx);
        zoomBadge.setTextColor(Color.WHITE);
        zoomBadge.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        zoomBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        zoomBadge.setPadding(dp(10), dp(5), dp(10), dp(5));
        zoomBadge.setBackground(ThemePalette.rounded(0xB818181A, dp(99), dp(1), 0x26FFFFFF));
        zoomBadge.setVisibility(View.GONE);
        LinearLayout.LayoutParams zbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        zbLp.rightMargin = dp(8);
        topBar.addView(zoomBadge, zbLp);

        externalBtn = new ImageView(ctx);
        externalBtn.setScaleType(ImageView.ScaleType.CENTER);
        externalBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.PIN_SHORTCUT, Color.WHITE, 15.5f));
        externalBtn.setBackground(ThemePalette.rippleOval(
                ThemePalette.oval(0xB818181A, dp(1), 0x26FFFFFF), 0x33FFFFFF));
        externalBtn.setOnClickListener(v -> {
            if (fsPath != null && !host.openFileNative(fsPath)) {
                host.showToast(strings.get("no_app_to_open"));
            }
        });
        LinearLayout.LayoutParams extLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        extLp.rightMargin = dp(8);
        topBar.addView(externalBtn, extLp);

        closeBtn = new ImageView(ctx);
        closeBtn.setScaleType(ImageView.ScaleType.CENTER);
        closeBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.CLOSE, Color.WHITE, 16f));
        closeBtn.setBackground(ThemePalette.rippleOval(
                ThemePalette.oval(0xB818181A, dp(1), 0x26FFFFFF), 0x33FFFFFF));
        closeBtn.setOnClickListener(v -> close());
        topBar.addView(closeBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));

        rootCol.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Centered PDF Stage strictly between Top Bar and Bottom Bar
        FrameLayout stageWrap = new FrameLayout(ctx);
        stageWrap.setClipChildren(true);
        rootCol.addView(stageWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        zoomIv = new ZoomImageView(ctx);
        zoomIv.setMaxZoom(6f);
        zoomIv.setPadding(dp(12), dp(12), dp(12), dp(12));
        zoomIv.setOnSwipeListener(new ZoomImageView.OnSwipeListener() {
            @Override
            public boolean onSwipeNext() {
                return goToPageRelative(1);
            }

            @Override
            public boolean onSwipePrev() {
                return goToPageRelative(-1);
            }
        });
        stageWrap.addView(zoomIv, UiKit.matchParent());

        loadingPb = new ProgressBar(ctx);
        loadingPb.setVisibility(View.GONE);
        stageWrap.addView(loadingPb, new FrameLayout.LayoutParams(
                dp(36), dp(36), Gravity.CENTER));

        // Reset Zoom floating pill inside stageWrap
        resetPill = new TextView(ctx);
        resetPill.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        resetPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        resetPill.setPadding(dp(16), dp(9), dp(16), dp(9));
        resetPill.setVisibility(View.GONE);
        resetPill.setOnClickListener(v -> zoomIv.resetZoom(true));
        FrameLayout.LayoutParams rpLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        rpLp.bottomMargin = dp(14);
        stageWrap.addView(resetPill, rpLp);

        // Bottom Bar
        bottomBar = new LinearLayout(ctx);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER_VERTICAL);
        bottomBar.setBackgroundColor(0xEE0C0C0E);
        bottomBar.setPadding(dp(16), dp(12), dp(16), dp(12));

        prevBtn = new TextView(ctx);
        prevBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        prevBtn.setTypeface(Typeface.DEFAULT_BOLD);
        prevBtn.setTextColor(Color.WHITE);
        prevBtn.setPadding(dp(16), dp(9), dp(16), dp(9));
        prevBtn.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(0x26FFFFFF, dp(99), 0, 0), 0x33FFFFFF, dp(99)));
        prevBtn.setOnClickListener(v -> goToPageRelative(-1));
        bottomBar.addView(prevBtn);

        pageCounterTv = new TextView(ctx);
        pageCounterTv.setTextColor(Color.WHITE);
        pageCounterTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        pageCounterTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        pageCounterTv.setGravity(Gravity.CENTER);
        bottomBar.addView(pageCounterTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        nextBtn = new TextView(ctx);
        nextBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        nextBtn.setTypeface(Typeface.DEFAULT_BOLD);
        nextBtn.setTextColor(Color.WHITE);
        nextBtn.setPadding(dp(16), dp(9), dp(16), dp(9));
        nextBtn.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(0x26FFFFFF, dp(99), 0, 0), 0x33FFFFFF, dp(99)));
        nextBtn.setOnClickListener(v -> goToPageRelative(1));
        bottomBar.addView(nextBtn);

        rootCol.addView(bottomBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        zoomIv.setOnZoomChangeListener(scale -> {
            if (scale > 1.04f) {
                zoomBadge.setText(String.format(Locale.US, "%.1f×", scale));
                zoomBadge.setVisibility(View.VISIBLE);
                resetPill.setVisibility(View.VISIBLE);
            } else {
                zoomBadge.setVisibility(View.GONE);
                resetPill.setVisibility(View.GONE);
            }
        });

        rootContainer.addView(overlay, UiKit.matchParent());
    }

    void applyInsets(int safeTopPx, int safeBottomPx) {
        topBar.setPadding(dp(16), safeTopPx + dp(10), dp(16), dp(12));
        bottomBar.setPadding(dp(16), dp(12), dp(16), safeBottomPx + dp(14));
    }

    void applyTheme() {
        headerTagTv.setText(strings.get("qp_pdf_tag"));
        headerTagTv.setTextColor(theme.accentText);
        externalBtn.setContentDescription(strings.get("open_file"));
        prevBtn.setText("‹ " + strings.get("pdf_prev"));
        nextBtn.setText(strings.get("pdf_next") + " ›");
        resetPill.setText(strings.get("zoom_reset"));
        resetPill.setTextColor(theme.accentOn);
        resetPill.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(theme.accent, dp(99), 0, 0), theme.ripple, dp(99)));
    }

    boolean isOpen() {
        return open;
    }

    void open(String filePath, String fileName, int initialPageIndex, int knownPageCount,
              FullscreenPageSyncListener syncListener) {
        if (filePath == null || filePath.isEmpty()) return;
        this.fsPath = filePath;
        this.fsPageIndex = Math.max(0, initialPageIndex);
        this.fsPageCount = Math.max(0, knownPageCount);
        this.syncListener = syncListener;
        this.fsToken++;

        headerTitleTv.setText(fileName);
        zoomBadge.setVisibility(View.GONE);
        resetPill.setVisibility(View.GONE);
        syncPageNavUi();

        open = true;
        host.syncBackgroundBlur();
        overlay.animate().cancel();
        overlay.animate().withEndAction(null);
        overlay.setAlpha(0f);
        overlay.setVisibility(View.VISIBLE);
        overlay.animate().alpha(1f).setDuration(200L).setInterpolator(UiKit.EASE_OUT).start();

        loadFullscreenPage(this.fsPageIndex);
    }

    void close() {
        if (!open) return;
        open = false;
        fsToken++;
        host.syncBackgroundBlur();
        overlay.animate()
                .alpha(0f)
                .setDuration(170L)
                .setInterpolator(UiKit.EASE_OUT)
                .withEndAction(() -> {
                    overlay.setVisibility(View.GONE);
                    zoomIv.setImageBitmap(null);
                })
                .start();
    }

    private boolean goToPageRelative(int delta) {
        if (!open || fsPageCount <= 0) return false;
        int target = fsPageIndex + delta;
        if (target < 0 || target >= fsPageCount) return false;
        fsPageIndex = target;
        if (syncListener != null) syncListener.onPageChanged(target);
        loadFullscreenPage(target);
        return true;
    }

    private void loadFullscreenPage(int pageIndex) {
        final int token = ++fsToken;
        syncPageNavUi();
        loadingPb.setVisibility(View.VISIBLE);

        int maxSide = Math.min(Math.max(ctx.getResources().getDisplayMetrics().widthPixels * 2, 1600), 2200);
        renderPage(fsPath, pageIndex, maxSide, true, (renderedIdx, count, bmp, err) -> {
            if (!open || token != fsToken) return;
            loadingPb.setVisibility(View.GONE);
            if (count > 0) {
                fsPageCount = count;
                fsPageIndex = renderedIdx;
            }
            syncPageNavUi();
            if (bmp != null) {
                zoomIv.setImageBitmap(bmp);
                zoomIv.resetZoom(false);
            } else if (err != null) {
                host.showToast(err);
            }
        });
    }

    private void syncPageNavUi() {
        int dispPage = fsPageIndex + 1;
        int total = Math.max(1, fsPageCount);
        pageCounterTv.setText(strings.fmt("pdf_page_of", dispPage, total));
        boolean hasPrev = fsPageIndex > 0;
        boolean hasNext = fsPageCount > 0 && fsPageIndex < fsPageCount - 1;
        prevBtn.setEnabled(hasPrev);
        prevBtn.setAlpha(hasPrev ? 1f : 0.35f);
        nextBtn.setEnabled(hasNext);
        nextBtn.setAlpha(hasNext ? 1f : 0.35f);
    }

    private int dp(float v) {
        return ThemePalette.dp(ctx, v);
    }
}
