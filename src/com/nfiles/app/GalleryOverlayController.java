package com.nfiles.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.nfiles.app.FileModels.FileItem;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 120 Hz fullscreen Swipe Gallery overlay with pre-fetched image cache,
 * bottom lazy-bound thumbnail filmstrip, ordered multi-selection & batch share,
 * live favorites sync, properties, and inline single-photo delete confirmation.
 */
final class GalleryOverlayController {

    interface Host {
        boolean isFavorite(String path);
        boolean toggleFavorite(String path);
        boolean isShowHidden();
        void openProperties(String path);
        void shareFiles(List<String> paths);
        void deleteSingleFile(String path, Runnable onDeletedSuccess);
        void showToast(String msg);
        void syncBackgroundBlur();
    }

    private final Context ctx;
    private final ThemePalette theme;
    private final AppStrings strings;
    private final FileRepository repo;
    private final ThumbnailLoader thumbLoader;
    private final Host host;

    private final LruCache<String, Bitmap> fullResCache = new LruCache<String, Bitmap>(28672) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return Math.max(1, value.getByteCount() / 1024);
        }
    };

    private boolean open = false;
    private final List<FileItem> items = new ArrayList<>();
    private final LinkedHashSet<String> selectedPaths = new LinkedHashSet<>();
    private int currentIndex = 0;
    private int loadToken = 0;

    private FrameLayout overlay;
    private LinearLayout topBar;
    private TextView counterTv;
    private TextView titleTv;
    private TextView zoomBadge;
    private ImageView selectBtn;
    private ImageView favBtn;
    private ImageView closeBtn;

    private FrameLayout stageWrap;
    private ZoomImageView zoomIv;
    private ProgressBar loadingPb;
    private TextView stageOrderPill;
    private TextView prevBtn;
    private TextView nextBtn;
    private TextView resetPill;

    private LinearLayout bottomPanel;
    private HorizontalScrollView filmstripScroll;
    private LinearLayout filmstripRow;
    private final List<FrameLayout> thumbSlots = new ArrayList<>();
    private final List<Boolean> thumbBound = new ArrayList<>();

    // Inline delete confirmation sheet
    private FrameLayout deleteConfirmOverlay;
    private LinearLayout deleteConfirmCard;
    private TextView delTitleTv;
    private TextView delDescTv;
    private TextView delCancelBtn;
    private TextView delConfirmBtn;

    private TextView propsBtn;
    private TextView shareBtn;
    private TextView deleteBtn;

    GalleryOverlayController(Context ctx, ThemePalette theme, AppStrings strings,
                             FileRepository repo, ThumbnailLoader thumbLoader, Host host) {
        this.ctx = ctx;
        this.theme = theme;
        this.strings = strings;
        this.repo = repo;
        this.thumbLoader = thumbLoader;
        this.host = host;
    }

    void buildOverlay(FrameLayout rootContainer) {
        overlay = new FrameLayout(ctx);
        overlay.setVisibility(View.GONE);
        overlay.setClickable(true);
        overlay.setBackgroundColor(0xFA060608);

        LinearLayout rootCol = new LinearLayout(ctx);
        rootCol.setOrientation(LinearLayout.VERTICAL);
        overlay.addView(rootCol, UiKit.matchParent());

        // Top Bar
        topBar = new LinearLayout(ctx);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(0xE00A0A0C);

        LinearLayout titleCol = new LinearLayout(ctx);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        counterTv = new TextView(ctx);
        counterTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        counterTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        counterTv.setTextColor(0xA8FFFFFF);
        counterTv.setSingleLine(true);
        titleCol.addView(counterTv);

        titleTv = new TextView(ctx);
        titleTv.setTextColor(Color.WHITE);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        titleCol.addView(titleTv);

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

        selectBtn = new ImageView(ctx);
        selectBtn.setScaleType(ImageView.ScaleType.CENTER);
        selectBtn.setOnClickListener(v -> toggleCurrentSelection());
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        sbLp.rightMargin = dp(8);
        topBar.addView(selectBtn, sbLp);

        favBtn = new ImageView(ctx);
        favBtn.setScaleType(ImageView.ScaleType.CENTER);
        favBtn.setBackground(ThemePalette.rippleOval(
                ThemePalette.oval(0xB818181A, dp(1), 0x26FFFFFF), 0x33FFFFFF));
        favBtn.setOnClickListener(v -> {
            FileItem cur = getCurrentItem();
            if (cur == null) return;
            host.toggleFavorite(cur.path);
            syncFavIcon(true);
        });
        LinearLayout.LayoutParams fbLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        fbLp.rightMargin = dp(8);
        topBar.addView(favBtn, fbLp);

        closeBtn = new ImageView(ctx);
        closeBtn.setScaleType(ImageView.ScaleType.CENTER);
        closeBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.CLOSE, Color.WHITE, 16f));
        closeBtn.setBackground(ThemePalette.rippleOval(
                ThemePalette.oval(0xB818181A, dp(1), 0x26FFFFFF), 0x33FFFFFF));
        closeBtn.setOnClickListener(v -> close());
        topBar.addView(closeBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));

        rootCol.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Interactive Image Stage
        stageWrap = new FrameLayout(ctx);
        stageWrap.setClipChildren(true);
        rootCol.addView(stageWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        zoomIv = new ZoomImageView(ctx);
        zoomIv.setMaxZoom(6f);
        zoomIv.setOnSwipeListener(new ZoomImageView.OnSwipeListener() {
            @Override
            public boolean onSwipeNext() {
                return stepRelative(1);
            }

            @Override
            public boolean onSwipePrev() {
                return stepRelative(-1);
            }
        });
        stageWrap.addView(zoomIv, UiKit.matchParent());

        loadingPb = new ProgressBar(ctx);
        loadingPb.setVisibility(View.GONE);
        stageWrap.addView(loadingPb, new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER));

        stageOrderPill = new TextView(ctx);
        stageOrderPill.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        stageOrderPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        stageOrderPill.setSingleLine(true);
        stageOrderPill.setPadding(dp(11), dp(5), dp(11), dp(5));
        stageOrderPill.setVisibility(View.GONE);
        FrameLayout.LayoutParams sopLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        sopLp.leftMargin = dp(14);
        sopLp.topMargin = dp(12);
        stageWrap.addView(stageOrderPill, sopLp);

        prevBtn = makeNavCircle("‹", v -> stepRelative(-1));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(38), dp(38), Gravity.START | Gravity.CENTER_VERTICAL);
        plp.leftMargin = dp(10);
        stageWrap.addView(prevBtn, plp);

        nextBtn = makeNavCircle("›", v -> stepRelative(1));
        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(dp(38), dp(38), Gravity.END | Gravity.CENTER_VERTICAL);
        nlp.rightMargin = dp(10);
        stageWrap.addView(nextBtn, nlp);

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

        zoomIv.setOnZoomChangeListener(scale -> {
            boolean zoomed = scale > 1.04f;
            if (zoomed) {
                zoomBadge.setText(String.format(Locale.US, "%.1f×", scale));
                zoomBadge.setVisibility(View.VISIBLE);
                resetPill.setVisibility(View.VISIBLE);
                prevBtn.setVisibility(View.GONE);
                nextBtn.setVisibility(View.GONE);
            } else {
                zoomBadge.setVisibility(View.GONE);
                resetPill.setVisibility(View.GONE);
                syncArrowButtons();
            }
        });

        // Bottom Filmstrip & Quick Actions Panel
        bottomPanel = new LinearLayout(ctx);
        bottomPanel.setOrientation(LinearLayout.VERTICAL);
        bottomPanel.setBackgroundColor(0xEE0C0C0E);
        bottomPanel.setPadding(0, dp(10), 0, dp(12));

        View topHair = new View(ctx);
        topHair.setBackgroundColor(0x1EFFFFFF);
        bottomPanel.addView(topHair, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.75f))));

        filmstripScroll = new HorizontalScrollView(ctx);
        filmstripScroll.setHorizontalScrollBarEnabled(false);
        filmstripScroll.setClipToPadding(false);
        filmstripScroll.setPadding(dp(14), dp(10), dp(14), dp(10));
        filmstripScroll.setOnScrollChangeListener((v, scrollX, scrollY, oldX, oldY) -> bindVisibleFilmstrip());

        filmstripRow = new LinearLayout(ctx);
        filmstripRow.setOrientation(LinearLayout.HORIZONTAL);
        filmstripRow.setGravity(Gravity.CENTER_VERTICAL);
        filmstripScroll.addView(filmstripRow, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bottomPanel.addView(filmstripScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout actionRow = new LinearLayout(ctx);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setPadding(dp(14), dp(2), dp(14), 0);

        propsBtn = makeBottomPill(Color.WHITE, () -> {
            if (!selectedPaths.isEmpty()) {
                toggleSelectAll();
                return;
            }
            FileItem cur = getCurrentItem();
            if (cur == null) return;
            host.openProperties(cur.path);
        });
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        b1.rightMargin = dp(8);
        actionRow.addView(propsBtn, b1);

        shareBtn = makeBottomPill(Color.WHITE, () -> {
            if (!selectedPaths.isEmpty()) {
                host.shareFiles(new ArrayList<>(selectedPaths));
                return;
            }
            FileItem cur = getCurrentItem();
            if (cur != null) host.shareFiles(Collections.singletonList(cur.path));
        });
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        b2.rightMargin = dp(8);
        actionRow.addView(shareBtn, b2);

        deleteBtn = makeBottomPill(0xFFFF6B6B, () -> {
            if (!selectedPaths.isEmpty()) {
                clearSelection();
                return;
            }
            promptDeleteCurrent();
        });
        actionRow.addView(deleteBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        bottomPanel.addView(actionRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        rootCol.addView(bottomPanel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        buildInlineDeleteOverlay();
        overlay.addView(deleteConfirmOverlay, UiKit.matchParent());

        rootContainer.addView(overlay, UiKit.matchParent());
    }

    private void buildInlineDeleteOverlay() {
        deleteConfirmOverlay = new FrameLayout(ctx);
        deleteConfirmOverlay.setVisibility(View.GONE);
        deleteConfirmOverlay.setClickable(true);
        deleteConfirmOverlay.setBackgroundColor(0xA8000000);
        deleteConfirmOverlay.setOnClickListener(v -> hideDeleteConfirm());

        deleteConfirmCard = new LinearLayout(ctx);
        deleteConfirmCard.setOrientation(LinearLayout.VERTICAL);
        deleteConfirmCard.setPadding(dp(20), dp(18), dp(20), dp(18));
        deleteConfirmCard.setClickable(true);
        deleteConfirmCard.setBackground(ThemePalette.rounded(0xFF161618, dp(26), dp(1), 0x1FFFFFFF));

        delTitleTv = new TextView(ctx);
        delTitleTv.setTextColor(Color.WHITE);
        delTitleTv.setTypeface(Typeface.DEFAULT_BOLD);
        delTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        deleteConfirmCard.addView(delTitleTv);

        delDescTv = new TextView(ctx);
        delDescTv.setTextColor(0xB0FFFFFF);
        delDescTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.topMargin = dp(8);
        dLp.bottomMargin = dp(16);
        deleteConfirmCard.addView(delDescTv, dLp);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);

        delCancelBtn = new TextView(ctx);
        delCancelBtn.setTextColor(Color.WHITE);
        delCancelBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        delCancelBtn.setPadding(dp(16), dp(10), dp(16), dp(10));
        delCancelBtn.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(0x22FFFFFF, dp(99), 0, 0), 0x33FFFFFF, dp(99)));
        delCancelBtn.setOnClickListener(v -> hideDeleteConfirm());
        row.addView(delCancelBtn);

        delConfirmBtn = new TextView(ctx);
        delConfirmBtn.setTextColor(Color.WHITE);
        delConfirmBtn.setTypeface(Typeface.DEFAULT_BOLD);
        delConfirmBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        delConfirmBtn.setPadding(dp(18), dp(10), dp(18), dp(10));
        delConfirmBtn.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(0xFFEF4444, dp(99), 0, 0), 0x33FFFFFF, dp(99)));
        delConfirmBtn.setOnClickListener(v -> executeDeleteCurrent());
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.leftMargin = dp(10);
        row.addView(delConfirmBtn, cLp);

        deleteConfirmCard.addView(row);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        cardLp.leftMargin = dp(16);
        cardLp.rightMargin = dp(16);
        cardLp.bottomMargin = dp(24);
        deleteConfirmOverlay.addView(deleteConfirmCard, cardLp);
    }

    private TextView makeNavCircle(String glyph, View.OnClickListener onClick) {
        TextView tv = new TextView(ctx);
        tv.setText(glyph);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(ThemePalette.rippleOval(
                ThemePalette.oval(0x8C000000, dp(1), 0x26FFFFFF), 0x33FFFFFF));
        tv.setOnClickListener(onClick);
        return tv;
    }

    private TextView makeBottomPill(int textColor, Runnable onClick) {
        TextView tv = new TextView(ctx);
        tv.setTextColor(textColor);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setPadding(dp(8), dp(10), dp(8), dp(10));
        tv.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(0x1CFFFFFF, dp(99), 0, 0), 0x33FFFFFF, dp(99)));
        tv.setOnClickListener(v -> onClick.run());
        return tv;
    }

    void applyInsets(int safeTopPx, int safeBottomPx) {
        topBar.setPadding(dp(16), safeTopPx + dp(10), dp(16), dp(10));
        bottomPanel.setPadding(0, dp(4), 0, safeBottomPx + dp(12));
        FrameLayout.LayoutParams cLp = (FrameLayout.LayoutParams) deleteConfirmCard.getLayoutParams();
        cLp.bottomMargin = safeBottomPx + dp(20);
        deleteConfirmCard.setLayoutParams(cLp);
    }

    void applyTheme() {
        resetPill.setText(strings.get("zoom_reset"));
        resetPill.setTextColor(theme.accentOn);
        resetPill.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(theme.accent, dp(99), 0, 0), theme.ripple, dp(99)));
        delCancelBtn.setText(strings.get("cancel"));
        delConfirmBtn.setText(strings.get("confirm_delete"));
        syncSelectionUi(false);
        if (open) {
            syncFavIcon(false);
        }
    }

    boolean isOpen() {
        return open;
    }

    void open(String targetPath, List<FileItem> siblingImages, Bitmap initialBitmap) {
        if (targetPath == null || targetPath.isEmpty()) return;
        loadToken++;
        items.clear();
        selectedPaths.clear();
        if (siblingImages != null) {
            items.addAll(siblingImages);
        }

        int foundIdx = findIndexByPath(targetPath);
        if (foundIdx < 0) {
            java.io.File f = new java.io.File(targetPath);
            String name = f.getName();
            int dot = name.lastIndexOf('.');
            String ext = (dot > 0 && dot < name.length() - 1)
                    ? name.substring(dot + 1).toUpperCase(Locale.ROOT) : "";
            items.add(new FileItem(f.getAbsolutePath(), "/", name, false, "image", ext,
                    f.length(), "", f.lastModified()));
            foundIdx = 0;
        }
        currentIndex = foundIdx;

        if (initialBitmap != null && !initialBitmap.isRecycled()) {
            fullResCache.put(targetPath, initialBitmap);
        }

        open = true;
        deleteConfirmOverlay.setVisibility(View.GONE);
        host.syncBackgroundBlur();

        rebuildFilmstrip();
        showCurrentItem(0);

        overlay.animate().cancel();
        overlay.animate().withEndAction(null);
        overlay.setAlpha(0f);
        overlay.setVisibility(View.VISIBLE);
        overlay.animate().alpha(1f).setDuration(200L).setInterpolator(UiKit.EASE_OUT).start();

        // If opened from Search / Storage / Favorites with only 1 item, enrich filmstrip with folder siblings
        if (siblingImages == null || siblingImages.size() <= 1) {
            final int tok = loadToken;
            repo.listSiblingImagesAsync(targetPath, host.isShowHidden(), loaded -> {
                if (!open || tok != loadToken || loaded == null || loaded.size() <= 1) return;
                String activePath = getCurrentItem() != null ? getCurrentItem().path : targetPath;
                items.clear();
                items.addAll(loaded);
                int newIdx = findIndexByPath(activePath);
                currentIndex = newIdx >= 0 ? newIdx : 0;
                rebuildFilmstrip();
                syncSelectionUi(false);
                syncArrowButtons();
                prefetchAdjacent();
            });
        }
    }

    void close() {
        if (!open) return;
        if (deleteConfirmOverlay.getVisibility() == View.VISIBLE) {
            hideDeleteConfirm();
            return;
        }
        if (!selectedPaths.isEmpty()) {
            clearSelection();
            return;
        }
        closeImmediateInternal();
    }

    void forceClose() {
        if (!open) return;
        deleteConfirmOverlay.animate().cancel();
        deleteConfirmOverlay.setVisibility(View.GONE);
        closeImmediateInternal();
    }

    private void closeImmediateInternal() {
        selectedPaths.clear();
        open = false;
        loadToken++;
        host.syncBackgroundBlur();
        overlay.animate()
                .alpha(0f)
                .setDuration(170L)
                .setInterpolator(UiKit.EASE_OUT)
                .withEndAction(() -> {
                    overlay.setVisibility(View.GONE);
                    zoomIv.setImageBitmap(null);
                    filmstripRow.removeAllViews();
                    thumbSlots.clear();
                    thumbBound.clear();
                    fullResCache.evictAll();
                })
                .start();
    }

    void refreshFavoriteState() {
        if (!open) return;
        syncFavIcon(false);
    }

    void onFileRenamed(String oldPath, String newPath) {
        if (!open || oldPath == null || newPath == null || oldPath.equals(newPath)) return;
        int idx = findIndexByPath(oldPath);
        if (idx < 0) return;

        Bitmap cached = fullResCache.remove(oldPath);
        boolean wasSelected = selectedPaths.contains(oldPath);

        java.io.File renamedFile = new java.io.File(newPath);
        String newName = renamedFile.getName();
        int dot = newName.lastIndexOf('.');
        String extLower = (dot > 0 && dot < newName.length() - 1)
                ? newName.substring(dot + 1).toLowerCase(Locale.ROOT) : "";

        if (!FileRepository.isPreviewableImageExtension(extLower)) {
            selectedPaths.remove(oldPath);
            items.remove(idx);
            if (items.isEmpty()) {
                forceClose();
                return;
            }
            if (currentIndex >= items.size()) {
                currentIndex = items.size() - 1;
            } else if (idx < currentIndex) {
                currentIndex--;
            }
            rebuildFilmstrip();
            showCurrentItem(0);
            return;
        }

        if (cached != null && !cached.isRecycled()) {
            fullResCache.put(newPath, cached);
        }
        if (wasSelected) {
            LinkedHashSet<String> updatedSel = new LinkedHashSet<>(selectedPaths.size());
            for (String p : selectedPaths) {
                updatedSel.add(oldPath.equals(p) ? newPath : p);
            }
            selectedPaths.clear();
            selectedPaths.addAll(updatedSel);
        }

        FileItem prev = items.get(idx);
        FileItem updated = new FileItem(
                renamedFile.getAbsolutePath(),
                prev.relFolder,
                newName,
                false,
                "image",
                extLower.toUpperCase(Locale.ROOT),
                renamedFile.exists() ? renamedFile.length() : prev.sizeBytes,
                prev.dateText,
                renamedFile.exists() ? renamedFile.lastModified() : prev.modified
        );
        items.set(idx, updated);
        if (idx < thumbBound.size()) {
            thumbBound.set(idx, Boolean.FALSE);
        }
        syncFavIcon(false);
        syncSelectionUi(false);
        bindVisibleFilmstrip();
    }

    void onFilesDeleted(List<String> paths) {
        if (!open || paths == null || paths.isEmpty()) return;
        boolean removedAny = false;
        boolean removedCurrent = false;
        for (String p : paths) {
            if (p == null || new java.io.File(p).exists()) continue;
            selectedPaths.remove(p);
            fullResCache.remove(p);
            int idx = findIndexByPath(p);
            if (idx >= 0) {
                items.remove(idx);
                removedAny = true;
                if (idx == currentIndex) {
                    removedCurrent = true;
                } else if (idx < currentIndex) {
                    currentIndex--;
                }
            }
        }
        if (!removedAny) return;
        if (items.isEmpty()) {
            forceClose();
            return;
        }
        if (currentIndex >= items.size()) {
            currentIndex = items.size() - 1;
        } else if (currentIndex < 0) {
            currentIndex = 0;
        }
        rebuildFilmstrip();
        if (removedCurrent) {
            showCurrentItem(0);
        } else {
            syncSelectionUi(false);
            syncArrowButtons();
        }
    }

    private int findIndexByPath(String path) {
        if (path == null) return -1;
        for (int i = 0; i < items.size(); i++) {
            if (path.equals(items.get(i).path)) return i;
        }
        return -1;
    }

    private FileItem getCurrentItem() {
        if (currentIndex < 0 || currentIndex >= items.size()) return null;
        return items.get(currentIndex);
    }

    private boolean stepRelative(int delta) {
        if (!open || items.isEmpty()) return false;
        int next = currentIndex + delta;
        if (next < 0 || next >= items.size()) return false;
        currentIndex = next;
        showCurrentItem(delta);
        return true;
    }

    private void showCurrentItem(int slideDir) {
        FileItem cur = getCurrentItem();
        if (cur == null) return;
        final int token = ++loadToken;

        zoomBadge.setVisibility(View.GONE);
        resetPill.setVisibility(View.GONE);
        syncFavIcon(false);
        syncArrowButtons();
        syncSelectionUi(false);
        scrollFilmstripToCurrent();

        Bitmap cached = fullResCache.get(cur.path);
        if (cached != null && !cached.isRecycled()) {
            loadingPb.setVisibility(View.GONE);
            zoomIv.setImageBitmap(cached);
            if (slideDir != 0) {
                animateStageSlideIn(slideDir);
            }
            prefetchAdjacent();
            return;
        }

        loadingPb.setVisibility(View.VISIBLE);
        int maxSide = Math.min(Math.max(ctx.getResources().getDisplayMetrics().heightPixels, 1800), 2200);
        repo.decodeImageBitmapAsync(cur.path, maxSide, bmp -> {
            if (!open || token != loadToken) return;
            loadingPb.setVisibility(View.GONE);
            if (bmp != null && !bmp.isRecycled()) {
                fullResCache.put(cur.path, bmp);
                zoomIv.setImageBitmap(bmp);
                if (slideDir != 0) {
                    animateStageSlideIn(slideDir);
                }
                prefetchAdjacent();
            } else {
                zoomIv.setImageBitmap(null);
                host.showToast(strings.get("gallery_err"));
            }
        });
    }

    private void animateStageSlideIn(int slideDir) {
        zoomIv.animate().cancel();
        zoomIv.setTranslationX(slideDir > 0 ? dp(44) : -dp(44));
        zoomIv.setAlpha(0f);
        zoomIv.animate()
                .translationX(0f)
                .alpha(1f)
                .setDuration(190L)
                .setInterpolator(UiKit.EASE_OUT)
                .start();
    }

    private void prefetchAdjacent() {
        int maxSide = Math.min(Math.max(ctx.getResources().getDisplayMetrics().heightPixels, 1800), 2200);
        int[] neighborIdx = {currentIndex + 1, currentIndex - 1};
        for (int idx : neighborIdx) {
            if (idx < 0 || idx >= items.size()) continue;
            final String path = items.get(idx).path;
            if (fullResCache.get(path) != null) continue;
            repo.decodeImageBitmapAsync(path, maxSide, bmp -> {
                if (open && bmp != null && !bmp.isRecycled()) {
                    fullResCache.put(path, bmp);
                }
            });
        }
    }

    private void toggleCurrentSelection() {
        FileItem cur = getCurrentItem();
        if (cur == null) return;
        if (selectedPaths.contains(cur.path)) {
            selectedPaths.remove(cur.path);
        } else {
            selectedPaths.add(cur.path);
        }
        syncSelectionUi(true);
    }

    private void toggleSelectByIndex(int idx) {
        if (idx < 0 || idx >= items.size()) return;
        String path = items.get(idx).path;
        if (selectedPaths.contains(path)) {
            selectedPaths.remove(path);
        } else {
            selectedPaths.add(path);
        }
        syncSelectionUi(idx == currentIndex);
    }

    private boolean isAllSelected() {
        if (items.isEmpty() || selectedPaths.size() < items.size()) return false;
        for (FileItem item : items) {
            if (!selectedPaths.contains(item.path)) return false;
        }
        return true;
    }

    private void toggleSelectAll() {
        if (items.isEmpty()) return;
        if (isAllSelected()) {
            selectedPaths.clear();
        } else {
            for (FileItem item : items) {
                selectedPaths.add(item.path);
            }
        }
        syncSelectionUi(false);
    }

    private void clearSelection() {
        if (selectedPaths.isEmpty()) return;
        selectedPaths.clear();
        syncSelectionUi(false);
    }

    private Map<String, Integer> buildSelectionOrderMap() {
        Map<String, Integer> map = new HashMap<>(Math.max(4, selectedPaths.size() * 2));
        int order = 1;
        for (String p : selectedPaths) {
            map.put(p, order++);
        }
        return map;
    }

    private void syncSelectionUi(boolean popSelectBtn) {
        boolean hasSel = !selectedPaths.isEmpty();
        Map<String, Integer> orderMap = hasSel ? buildSelectionOrderMap() : Collections.emptyMap();
        FileItem cur = getCurrentItem();
        Integer curOrder = (cur != null && hasSel) ? orderMap.get(cur.path) : null;
        boolean curSelected = curOrder != null;

        // Top-bar quick selection button
        if (curSelected) {
            selectBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.CHECK, theme.accentOn, 16f));
            selectBtn.setBackground(ThemePalette.rippleOval(
                    ThemePalette.oval(theme.accent, 0, 0), theme.ripple));
        } else {
            selectBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.CHECK, Color.WHITE, 16f));
            selectBtn.setBackground(ThemePalette.rippleOval(
                    ThemePalette.oval(0xB818181A, dp(1), 0x26FFFFFF), 0x33FFFFFF));
        }
        if (popSelectBtn) {
            selectBtn.setScaleX(0.65f);
            selectBtn.setScaleY(0.65f);
            selectBtn.animate().scaleX(1f).scaleY(1f).setDuration(210L).setInterpolator(UiKit.QS_SPRING).start();
        }

        // Discreet #N pill in stageWrap top-left
        if (curSelected) {
            stageOrderPill.setText("#" + curOrder);
            stageOrderPill.setTextColor(theme.accentOn);
            stageOrderPill.setBackground(ThemePalette.rounded(theme.accent, dp(99), 0, 0));
            stageOrderPill.setVisibility(View.VISIBLE);
        } else {
            stageOrderPill.setVisibility(View.GONE);
        }

        // Header counter & title
        updateHeaderMeta();

        // Adaptive 3-pill bottom action bar
        if (hasSel) {
            boolean allSel = isAllSelected();
            propsBtn.setText(strings.get(allSel ? "gallery_select_none" : "gallery_select_all"));
            propsBtn.setTextColor(Color.WHITE);
            propsBtn.setBackground(ThemePalette.rippleMask(
                    ThemePalette.rounded(allSel ? 0x2CFFFFFF : 0x1CFFFFFF, dp(99),
                            allSel ? dp(1) : 0, allSel ? theme.accent : 0),
                    0x33FFFFFF, dp(99)));

            shareBtn.setText(strings.fmt("gallery_share_count", selectedPaths.size()));
            shareBtn.setTextColor(theme.accentOn);
            shareBtn.setBackground(ThemePalette.rippleMask(
                    ThemePalette.rounded(theme.accent, dp(99), 0, 0), theme.ripple, dp(99)));

            deleteBtn.setText(strings.get("gallery_clear_sel"));
            deleteBtn.setTextColor(Color.WHITE);
            deleteBtn.setBackground(ThemePalette.rippleMask(
                    ThemePalette.rounded(0x1CFFFFFF, dp(99), 0, 0), 0x33FFFFFF, dp(99)));
        } else {
            propsBtn.setText(strings.get("gallery_props"));
            propsBtn.setTextColor(Color.WHITE);
            propsBtn.setBackground(ThemePalette.rippleMask(
                    ThemePalette.rounded(0x1CFFFFFF, dp(99), 0, 0), 0x33FFFFFF, dp(99)));

            shareBtn.setText(strings.get("share"));
            shareBtn.setTextColor(Color.WHITE);
            shareBtn.setBackground(ThemePalette.rippleMask(
                    ThemePalette.rounded(0x1CFFFFFF, dp(99), 0, 0), 0x33FFFFFF, dp(99)));

            deleteBtn.setText(strings.get("delete"));
            deleteBtn.setTextColor(0xFFFF6B6B);
            deleteBtn.setBackground(ThemePalette.rippleMask(
                    ThemePalette.rounded(0x1CFFFFFF, dp(99), 0, 0), 0x33FFFFFF, dp(99)));
        }

        updateFilmstripVisuals(orderMap);
    }

    private void updateHeaderMeta() {
        FileItem cur = getCurrentItem();
        if (cur == null) return;
        int total = Math.max(1, items.size());
        if (!selectedPaths.isEmpty()) {
            counterTv.setText(strings.fmt("gallery_counter_sel", currentIndex + 1, total, selectedPaths.size()));
        } else {
            counterTv.setText(strings.fmt("gallery_counter", currentIndex + 1, total));
        }
        titleTv.setText(cur.name);
    }

    private void syncArrowButtons() {
        boolean showPrev = currentIndex > 0;
        boolean showNext = currentIndex < items.size() - 1;
        prevBtn.setVisibility(showPrev ? View.VISIBLE : View.GONE);
        nextBtn.setVisibility(showNext ? View.VISIBLE : View.GONE);
    }

    private void syncFavIcon(boolean pop) {
        FileItem cur = getCurrentItem();
        boolean fav = cur != null && host.isFavorite(cur.path);
        favBtn.setImageDrawable(NFilesIcons.of(ctx,
                fav ? NFilesIcons.STAR_FILLED : NFilesIcons.STAR_OUTLINE,
                fav ? theme.accent : Color.WHITE, 16f));
        if (pop) {
            favBtn.setScaleX(0.65f);
            favBtn.setScaleY(0.65f);
            favBtn.animate().scaleX(1f).scaleY(1f).setDuration(210L).setInterpolator(UiKit.QS_SPRING).start();
        }
    }

    private void rebuildFilmstrip() {
        filmstripRow.removeAllViews();
        thumbSlots.clear();
        thumbBound.clear();

        int slotW = dp(58);
        int slotH = dp(48);
        int gap = dp(8);
        int badgeSize = dp(18);
        for (int i = 0; i < items.size(); i++) {
            final int idx = i;
            FrameLayout slot = new FrameLayout(ctx);
            slot.setClipToOutline(true);

            // Index 0: thumbIv (required by bindVisibleFilmstrip)
            ImageView thumbIv = new ImageView(ctx);
            thumbIv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            slot.addView(thumbIv, UiKit.matchParent());

            // Index 1: fallbackIv (required by bindVisibleFilmstrip)
            ImageView fallbackIv = new ImageView(ctx);
            fallbackIv.setScaleType(ImageView.ScaleType.CENTER);
            fallbackIv.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.IMAGE, 0x70FFFFFF, 18f));
            slot.addView(fallbackIv, UiKit.matchParent());

            // Index 2: circular selection order / quick-check badge
            TextView orderBadge = new TextView(ctx);
            orderBadge.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            orderBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
            orderBadge.setGravity(Gravity.CENTER);
            orderBadge.setIncludeFontPadding(false);
            orderBadge.setSingleLine(true);
            orderBadge.setVisibility(View.GONE);
            orderBadge.setOnClickListener(v -> toggleSelectByIndex(idx));
            FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(
                    badgeSize, badgeSize, Gravity.TOP | Gravity.END);
            bLp.topMargin = dp(3);
            bLp.rightMargin = dp(3);
            slot.addView(orderBadge, bLp);

            slot.setOnLongClickListener(v -> {
                toggleSelectByIndex(idx);
                return true;
            });

            slot.setOnClickListener(v -> {
                if (idx == currentIndex) {
                    if (!selectedPaths.isEmpty()) {
                        toggleSelectByIndex(idx);
                    }
                } else {
                    int dir = idx > currentIndex ? 1 : -1;
                    currentIndex = idx;
                    showCurrentItem(dir);
                }
            });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(slotW, slotH);
            if (i < items.size() - 1) lp.rightMargin = gap;
            filmstripRow.addView(slot, lp);
            thumbSlots.add(slot);
            thumbBound.add(Boolean.FALSE);
        }
        updateFilmstripSelection();
        filmstripScroll.post(this::bindVisibleFilmstrip);
    }

    private void updateFilmstripSelection() {
        updateFilmstripVisuals(selectedPaths.isEmpty() ? Collections.emptyMap() : buildSelectionOrderMap());
        scrollFilmstripToCurrent();
    }

    private void updateFilmstripVisuals(Map<String, Integer> orderMap) {
        int borderW = dp(2);
        boolean hasSel = !selectedPaths.isEmpty();
        for (int i = 0; i < thumbSlots.size() && i < items.size(); i++) {
            FrameLayout slot = thumbSlots.get(i);
            boolean active = i == currentIndex;
            Integer order = hasSel ? orderMap.get(items.get(i).path) : null;
            boolean isSel = order != null;

            int strokeW = active ? borderW : (isSel ? dp(1.5f) : dp(1));
            int strokeCol = (active || isSel) ? theme.accent : 0x22FFFFFF;
            slot.setBackground(ThemePalette.rounded(0xFF1A1A1E, dp(10), strokeW, strokeCol));
            slot.setAlpha(active ? 1f : (isSel ? 0.92f : 0.56f));

            TextView badge = (TextView) slot.getChildAt(2);
            if (isSel) {
                badge.setText(String.valueOf(order));
                badge.setTextColor(theme.accentOn);
                badge.setBackground(ThemePalette.oval(theme.accent, 0, 0));
                badge.setVisibility(View.VISIBLE);
            } else if (hasSel) {
                badge.setText("✓");
                badge.setTextColor(0x99FFFFFF);
                badge.setBackground(ThemePalette.oval(0x99101012, dp(1), 0x66FFFFFF));
                badge.setVisibility(View.VISIBLE);
            } else {
                badge.setVisibility(View.GONE);
            }
        }
    }

    private void scrollFilmstripToCurrent() {
        if (currentIndex >= 0 && currentIndex < thumbSlots.size()) {
            final View target = thumbSlots.get(currentIndex);
            filmstripScroll.post(() -> {
                int center = target.getLeft() - (filmstripScroll.getWidth() - target.getWidth()) / 2;
                filmstripScroll.smoothScrollTo(Math.max(0, center), 0);
                bindVisibleFilmstrip();
            });
        }
    }

    private void bindVisibleFilmstrip() {
        if (!open || thumbSlots.isEmpty()) return;
        int sx = filmstripScroll.getScrollX();
        int sw = Math.max(ctx.getResources().getDisplayMetrics().widthPixels, filmstripScroll.getWidth());
        int minX = sx - dp(160);
        int maxX = sx + sw + dp(160);
        int slotPx = dp(58);

        for (int i = 0; i < thumbSlots.size(); i++) {
            if (Boolean.TRUE.equals(thumbBound.get(i))) continue;
            FrameLayout slot = thumbSlots.get(i);
            int left = slot.getLeft() > 0 ? slot.getLeft() : i * dp(66);
            int right = left + slotPx;
            if (right >= minX && left <= maxX) {
                thumbBound.set(i, Boolean.TRUE);
                ImageView thumbIv = (ImageView) slot.getChildAt(0);
                ImageView fallbackIv = (ImageView) slot.getChildAt(1);
                thumbLoader.bind(thumbIv, fallbackIv, null, items.get(i), slotPx);
            }
        }
    }

    private void promptDeleteCurrent() {
        FileItem cur = getCurrentItem();
        if (cur == null) return;
        delTitleTv.setText(strings.fmt("delete_single_title", cur.name));
        delDescTv.setText(strings.get("delete_single_desc"));
        deleteConfirmOverlay.animate().cancel();
        deleteConfirmOverlay.setAlpha(0f);
        deleteConfirmOverlay.setVisibility(View.VISIBLE);
        deleteConfirmOverlay.animate().alpha(1f).setDuration(160L).start();
    }

    private void hideDeleteConfirm() {
        if (deleteConfirmOverlay.getVisibility() != View.VISIBLE) return;
        deleteConfirmOverlay.animate()
                .alpha(0f)
                .setDuration(140L)
                .withEndAction(() -> deleteConfirmOverlay.setVisibility(View.GONE))
                .start();
    }

    private void executeDeleteCurrent() {
        FileItem cur = getCurrentItem();
        if (cur == null) return;
        final String targetPath = cur.path;
        hideDeleteConfirm();
        host.deleteSingleFile(targetPath, () -> {
            if (!open) return;
            selectedPaths.remove(targetPath);
            fullResCache.remove(targetPath);
            int removedIdx = findIndexByPath(targetPath);
            if (removedIdx >= 0) {
                items.remove(removedIdx);
                if (items.isEmpty()) {
                    selectedPaths.clear();
                    close();
                    return;
                }
                if (currentIndex >= items.size()) {
                    currentIndex = items.size() - 1;
                }
                rebuildFilmstrip();
                showCurrentItem(0);
            }
        });
    }

    private int dp(float v) {
        return ThemePalette.dp(ctx, v);
    }
}
