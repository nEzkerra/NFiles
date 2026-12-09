package com.nfiles.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.nfiles.app.FileModels.HashResult;
import com.nfiles.app.FileModels.QuickPeekInfo;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Manages the Quick Peek Pro modal (Overview / Properties tabs, zoomable previews,
 * ZIP/text snippets, on-demand SHA-256/MD5 calculator, and Launcher folder shortcuts)
 * as well as the Fullscreen Pinch-to-Zoom image viewer overlay.
 */
final class QuickPeekController {

    interface Host {
        void showModalContent();
        void closeModal();
        boolean isModalOpen();
        boolean isFavorite(String path);
        boolean toggleFavorite(String path);
        void goToItemLocation(String parentPath, String targetPath);
        void openRenameModal(String path);
        void confirmDeleteSingle(String path);
        void extractZip(String zipPath, String destParentPath);
        void openFolder(String folderPath);
        boolean openFileNative(String filePath);
        void showToast(String msg);
        void copyToClipboard(String label, String text, String toastMsg);
        void hideKeyboard();
        void syncBackgroundBlur();
        String getActiveVolumeRoot();
    }

    private final Context ctx;
    private final ThemePalette theme;
    private final AppStrings strings;
    private final FileRepository repo;
    private final Host host;

    private AtomicBoolean activeHashCancelFlag = null;
    private boolean fullscreenOpen = false;

    private FrameLayout fullscreenOverlay;
    private ZoomImageView fullscreenZoomIv;
    private LinearLayout fullscreenTopBar;
    private TextView fullscreenTitleTv;
    private TextView fullscreenMetaTv;
    private TextView fullscreenZoomBadge;
    private TextView fullscreenResetPill;

    QuickPeekController(Context ctx, ThemePalette theme, AppStrings strings, FileRepository repo, Host host) {
        this.ctx = ctx;
        this.theme = theme;
        this.strings = strings;
        this.repo = repo;
        this.host = host;
    }

    void buildFullscreenOverlay(FrameLayout rootContainer) {
        fullscreenOverlay = new FrameLayout(ctx);
        fullscreenOverlay.setVisibility(View.GONE);
        fullscreenOverlay.setClickable(true);
        fullscreenOverlay.setBackgroundColor(0xF8000000);

        fullscreenZoomIv = new ZoomImageView(ctx);
        fullscreenZoomIv.setMaxZoom(6f);
        fullscreenOverlay.addView(fullscreenZoomIv, UiKit.matchParent());

        fullscreenTopBar = new LinearLayout(ctx);
        fullscreenTopBar.setOrientation(LinearLayout.HORIZONTAL);
        fullscreenTopBar.setGravity(Gravity.CENTER_VERTICAL);
        fullscreenTopBar.setPadding(dp(16), dp(12), dp(16), dp(12));

        LinearLayout titleCol = new LinearLayout(ctx);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        fullscreenTitleTv = new TextView(ctx);
        fullscreenTitleTv.setTextColor(Color.WHITE);
        fullscreenTitleTv.setTypeface(Typeface.DEFAULT_BOLD);
        fullscreenTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        fullscreenTitleTv.setSingleLine(true);
        fullscreenTitleTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        titleCol.addView(fullscreenTitleTv);

        fullscreenMetaTv = new TextView(ctx);
        fullscreenMetaTv.setTextColor(0xB8FFFFFF);
        fullscreenMetaTv.setTypeface(Typeface.MONOSPACE);
        fullscreenMetaTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        fullscreenMetaTv.setSingleLine(true);
        titleCol.addView(fullscreenMetaTv);

        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tcLp.rightMargin = dp(10);
        fullscreenTopBar.addView(titleCol, tcLp);

        fullscreenZoomBadge = new TextView(ctx);
        fullscreenZoomBadge.setTextColor(Color.WHITE);
        fullscreenZoomBadge.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        fullscreenZoomBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        fullscreenZoomBadge.setPadding(dp(10), dp(5), dp(10), dp(5));
        fullscreenZoomBadge.setBackground(ThemePalette.rounded(0xB818181A, dp(99), dp(1), 0x26FFFFFF));
        fullscreenZoomBadge.setVisibility(View.GONE);
        LinearLayout.LayoutParams zbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        zbLp.rightMargin = dp(8);
        fullscreenTopBar.addView(fullscreenZoomBadge, zbLp);

        ImageView fullscreenCloseBtn = new ImageView(ctx);
        fullscreenCloseBtn.setScaleType(ImageView.ScaleType.CENTER);
        fullscreenCloseBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.CLOSE, Color.WHITE, 16f));
        fullscreenCloseBtn.setBackground(ThemePalette.rippleOval(
                ThemePalette.oval(0xB818181A, dp(1), 0x26FFFFFF), 0x33FFFFFF));
        fullscreenCloseBtn.setOnClickListener(v -> closeFullscreenZoom());
        fullscreenTopBar.addView(fullscreenCloseBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));

        fullscreenOverlay.addView(fullscreenTopBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        fullscreenResetPill = new TextView(ctx);
        fullscreenResetPill.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        fullscreenResetPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        fullscreenResetPill.setPadding(dp(16), dp(9), dp(16), dp(9));
        fullscreenResetPill.setVisibility(View.GONE);
        fullscreenResetPill.setOnClickListener(v -> fullscreenZoomIv.resetZoom(true));

        FrameLayout.LayoutParams rpLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        fullscreenOverlay.addView(fullscreenResetPill, rpLp);

        fullscreenZoomIv.setOnZoomChangeListener(scale -> {
            if (scale > 1.04f) {
                fullscreenZoomBadge.setText(String.format(Locale.US, "%.1f×", scale));
                fullscreenZoomBadge.setVisibility(View.VISIBLE);
                fullscreenResetPill.setVisibility(View.VISIBLE);
            } else {
                fullscreenZoomBadge.setVisibility(View.GONE);
                fullscreenResetPill.setVisibility(View.GONE);
            }
        });

        rootContainer.addView(fullscreenOverlay, UiKit.matchParent());
    }

    void applyFullscreenInsets(int safeTopPx, int safeBottomPx) {
        fullscreenTopBar.setPadding(dp(16), safeTopPx + dp(10), dp(16), dp(12));
        FrameLayout.LayoutParams fsResetLp = (FrameLayout.LayoutParams) fullscreenResetPill.getLayoutParams();
        fsResetLp.bottomMargin = safeBottomPx + dp(22);
        fullscreenResetPill.setLayoutParams(fsResetLp);
    }

    void applyTheme() {
        fullscreenResetPill.setText(strings.get("zoom_reset"));
        fullscreenResetPill.setTextColor(theme.accentOn);
        fullscreenResetPill.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(theme.accent, dp(99), 0, 0), theme.ripple, dp(99)));
    }

    boolean isFullscreenOpen() {
        return fullscreenOpen;
    }

    void cancelActiveHash() {
        if (activeHashCancelFlag != null) {
            activeHashCancelFlag.set(true);
            activeHashCancelFlag = null;
        }
    }

    void openQuickPeek(LinearLayout modalCard, String path, boolean allowGoToLocation) {
        cancelActiveHash();
        modalCard.removeAllViews();

        LinearLayout loadingBox = new LinearLayout(ctx);
        loadingBox.setOrientation(LinearLayout.HORIZONTAL);
        loadingBox.setGravity(Gravity.CENTER);
        loadingBox.setPadding(dp(12), dp(26), dp(12), dp(26));

        ProgressBar pb = new ProgressBar(ctx);
        pb.setIndeterminateTintList(ColorStateList.valueOf(theme.accent));
        loadingBox.addView(pb, new LinearLayout.LayoutParams(dp(28), dp(28)));

        TextView lt = new TextView(ctx);
        lt.setText(strings.get("quick_peek_loading"));
        lt.setTypeface(Typeface.MONOSPACE);
        lt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        lt.setTextColor(theme.muted);
        LinearLayout.LayoutParams ltlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ltlp.leftMargin = dp(12);
        loadingBox.addView(lt, ltlp);
        modalCard.addView(loadingBox);
        host.showModalContent();

        repo.loadQuickPeekAsync(path, host.getActiveVolumeRoot(), info -> {
            if (!host.isModalOpen()) return;
            if (info.error != null) {
                host.closeModal();
                host.showToast(info.error);
                return;
            }
            populateQuickPeekModal(modalCard, info, allowGoToLocation);
        });
    }

    private void populateQuickPeekModal(LinearLayout modalCard, QuickPeekInfo info, boolean allowGoToLocation) {
        modalCard.removeAllViews();
        modalCard.addView(buildQuickPeekHeader(info));

        LinearLayout tabSeg = new LinearLayout(ctx);
        tabSeg.setOrientation(LinearLayout.HORIZONTAL);
        tabSeg.setPadding(dp(4), dp(4), dp(4), dp(4));
        tabSeg.setBackground(ThemePalette.rounded(theme.surface2, dp(99), 0, 0));

        TextView tabOverview = new TextView(ctx);
        tabOverview.setText(strings.get("qp_tab_overview"));
        tabOverview.setGravity(Gravity.CENTER);
        tabOverview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tabOverview.setPadding(dp(10), dp(7), dp(10), dp(7));
        tabSeg.addView(tabOverview, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tabProps = new TextView(ctx);
        tabProps.setText(strings.get("qp_tab_props"));
        tabProps.setGravity(Gravity.CENTER);
        tabProps.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tabProps.setPadding(dp(10), dp(7), dp(10), dp(7));
        tabSeg.addView(tabProps, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams tsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tsLp.topMargin = dp(12);
        modalCard.addView(tabSeg, tsLp);

        LinearLayout overviewPane = buildOverviewPane(info);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bodyLp.topMargin = dp(12);
        bodyLp.bottomMargin = dp(12);
        modalCard.addView(overviewPane, bodyLp);

        ScrollView propsScroll = buildPropertiesPane(info);
        LinearLayout.LayoutParams psLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        psLp.topMargin = dp(12);
        psLp.bottomMargin = dp(12);
        modalCard.addView(propsScroll, psLp);

        setupTabSwitcher(tabOverview, tabProps, overviewPane, propsScroll);

        if (allowGoToLocation && info.parentPath != null && !info.parentPath.isEmpty()) {
            LinearLayout.LayoutParams locLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            locLp.bottomMargin = dp(12);
            modalCard.addView(buildGoToLocationButton(info), locLp);
        }

        modalCard.addView(buildActionButtons(info));
    }

    private LinearLayout buildQuickPeekHeader(QuickPeekInfo info) {
        LinearLayout hdr = UiKit.createEyebrowHeader(
                ctx, theme, strings.get("quick_peek_tag"), info.name, 34, host::closeModal);

        int insertIdx = hdr.getChildCount() - 1;
        if (info.isDir) {
            ImageView pinShortcutBtn = new ImageView(ctx);
            pinShortcutBtn.setScaleType(ImageView.ScaleType.CENTER);
            pinShortcutBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.PIN_SHORTCUT, theme.text, 15.5f));
            pinShortcutBtn.setBackground(ThemePalette.rippleOval(ThemePalette.oval(theme.surface2, 0, 0), theme.ripple));
            pinShortcutBtn.setContentDescription(strings.get("pin_shortcut_desc"));
            pinShortcutBtn.setOnClickListener(v -> pinFolderShortcutToLauncher(info));
            LinearLayout.LayoutParams psBtnLp = new LinearLayout.LayoutParams(dp(34), dp(34));
            psBtnLp.rightMargin = dp(8);
            hdr.addView(pinShortcutBtn, insertIdx++, psBtnLp);
        }

        ImageView favToggleBtn = new ImageView(ctx);
        favToggleBtn.setScaleType(ImageView.ScaleType.CENTER);
        boolean isFavNow = host.isFavorite(info.path);
        favToggleBtn.setImageDrawable(NFilesIcons.of(ctx,
                isFavNow ? NFilesIcons.STAR_FILLED : NFilesIcons.STAR_OUTLINE,
                isFavNow ? theme.accent : theme.text, 16f));
        favToggleBtn.setBackground(ThemePalette.rippleOval(ThemePalette.oval(theme.surface2, 0, 0), theme.ripple));
        favToggleBtn.setContentDescription(strings.get(isFavNow ? "fav_removed" : "fav_added"));
        favToggleBtn.setOnClickListener(v -> {
            boolean added = host.toggleFavorite(info.path);
            favToggleBtn.setImageDrawable(NFilesIcons.of(ctx,
                    added ? NFilesIcons.STAR_FILLED : NFilesIcons.STAR_OUTLINE,
                    added ? theme.accent : theme.text, 16f));
            favToggleBtn.setContentDescription(strings.get(added ? "fav_removed" : "fav_added"));
            favToggleBtn.setScaleX(0.65f);
            favToggleBtn.setScaleY(0.65f);
            favToggleBtn.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(UiKit.QS_SPRING).start();
        });
        LinearLayout.LayoutParams ftLp = new LinearLayout.LayoutParams(dp(34), dp(34));
        ftLp.rightMargin = dp(8);
        hdr.addView(favToggleBtn, insertIdx, ftLp);
        return hdr;
    }

    private void setupTabSwitcher(TextView tabOverview, TextView tabProps, View overviewPane, View propsScroll) {
        final boolean[] showingProps = {false};
        Runnable syncTabs = () -> {
            if (showingProps[0]) {
                tabProps.setBackground(ThemePalette.rounded(theme.surface, dp(99), 0, 0));
                tabProps.setTextColor(theme.text);
                tabProps.setTypeface(Typeface.DEFAULT_BOLD);
                tabOverview.setBackground(null);
                tabOverview.setTextColor(theme.muted);
                tabOverview.setTypeface(Typeface.DEFAULT);
                overviewPane.setVisibility(View.GONE);
                propsScroll.setVisibility(View.VISIBLE);
            } else {
                tabOverview.setBackground(ThemePalette.rounded(theme.surface, dp(99), 0, 0));
                tabOverview.setTextColor(theme.text);
                tabOverview.setTypeface(Typeface.DEFAULT_BOLD);
                tabProps.setBackground(null);
                tabProps.setTextColor(theme.muted);
                tabProps.setTypeface(Typeface.DEFAULT);
                propsScroll.setVisibility(View.GONE);
                overviewPane.setVisibility(View.VISIBLE);
                host.hideKeyboard();
            }
        };
        tabOverview.setOnClickListener(v -> { showingProps[0] = false; syncTabs.run(); });
        tabProps.setOnClickListener(v -> { showingProps[0] = true; syncTabs.run(); });
        syncTabs.run();
    }

    private LinearLayout buildOverviewPane(QuickPeekInfo info) {
        LinearLayout overviewPane = new LinearLayout(ctx);
        overviewPane.setOrientation(LinearLayout.VERTICAL);

        if (info.previewBitmap != null && info.isImage) {
            overviewPane.addView(buildZoomableImagePreview(info));
        } else if (info.previewBitmap != null) {
            overviewPane.addView(buildStaticMediaPreview(info));
        } else if (info.zipEntries != null && !info.zipEntries.isEmpty()) {
            overviewPane.addView(buildZipPreview(info),
                    new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(175)));
        } else if (info.textSnippet != null && !info.textSnippet.isEmpty()) {
            overviewPane.addView(buildTextPreview(info),
                    new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(185)));
        } else {
            overviewPane.addView(buildFallbackMetaBox(info));
        }
        return overviewPane;
    }

    private FrameLayout buildZoomableImagePreview(QuickPeekInfo info) {
        FrameLayout imgWrap = new FrameLayout(ctx);
        imgWrap.setBackground(ThemePalette.rounded(0xFF0B0B0C, dp(20), 0, 0));
        imgWrap.setClipToOutline(true);

        ZoomImageView ziv = new ZoomImageView(ctx);
        ziv.setMaxZoom(5f);
        ziv.setImageBitmap(info.previewBitmap);
        imgWrap.addView(ziv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(235), Gravity.CENTER));

        ImageView expandBtn = new ImageView(ctx);
        expandBtn.setScaleType(ImageView.ScaleType.CENTER);
        expandBtn.setContentDescription(strings.get("zoom_fullscreen"));
        expandBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.EXPAND, Color.WHITE, 15f));
        expandBtn.setBackground(ThemePalette.rippleOval(
                ThemePalette.oval(0xB8000000, dp(1), 0x26FFFFFF), 0x33FFFFFF));
        expandBtn.setOnClickListener(v -> openFullscreenZoom(info));
        FrameLayout.LayoutParams exLp = new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.TOP | Gravity.START);
        exLp.leftMargin = dp(10);
        exLp.topMargin = dp(10);
        imgWrap.addView(expandBtn, exLp);

        TextView zoomBadge = new TextView(ctx);
        zoomBadge.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        zoomBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        zoomBadge.setTextColor(Color.WHITE);
        zoomBadge.setPadding(dp(9), dp(4), dp(9), dp(4));
        zoomBadge.setBackground(ThemePalette.rounded(0xB8000000, dp(99), 0, 0));
        zoomBadge.setVisibility(View.GONE);
        FrameLayout.LayoutParams zbLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        zbLp.rightMargin = dp(10);
        zbLp.topMargin = dp(10);
        imgWrap.addView(zoomBadge, zbLp);

        if (info.dims != null) {
            addPreviewDimsBadge(imgWrap, info.dims + " · " + info.ext);
        }

        TextView resetPill = new TextView(ctx);
        resetPill.setText(strings.get("zoom_reset"));
        resetPill.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        resetPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        resetPill.setTextColor(theme.accentOn);
        resetPill.setPadding(dp(10), dp(4), dp(10), dp(4));
        resetPill.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(theme.accent, dp(99), 0, 0), theme.ripple, dp(99)));
        resetPill.setVisibility(View.GONE);
        resetPill.setOnClickListener(v -> ziv.resetZoom(true));
        FrameLayout.LayoutParams rpLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        rpLp.rightMargin = dp(10);
        rpLp.bottomMargin = dp(10);
        imgWrap.addView(resetPill, rpLp);

        ziv.setOnZoomChangeListener(scale -> {
            if (scale > 1.04f) {
                zoomBadge.setText(String.format(Locale.US, "%.1f×", scale));
                zoomBadge.setVisibility(View.VISIBLE);
                resetPill.setVisibility(View.VISIBLE);
            } else {
                zoomBadge.setVisibility(View.GONE);
                resetPill.setVisibility(View.GONE);
            }
        });

        return imgWrap;
    }

    private FrameLayout buildStaticMediaPreview(QuickPeekInfo info) {
        FrameLayout imgWrap = new FrameLayout(ctx);
        imgWrap.setBackground(ThemePalette.rounded(0xFF0B0B0C, dp(20), 0, 0));
        imgWrap.setClipToOutline(true);

        ImageView iv = new ImageView(ctx);
        iv.setImageBitmap(info.previewBitmap);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setAdjustViewBounds(true);
        iv.setMaxHeight(dp(230));
        imgWrap.addView(iv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(220), Gravity.CENTER));

        if (info.dims != null) {
            addPreviewDimsBadge(imgWrap,
                    info.dims + (info.ext != null && !info.ext.isEmpty() ? " · " + info.ext : ""));
        }
        return imgWrap;
    }

    private void addPreviewDimsBadge(FrameLayout imgWrap, String text) {
        TextView badge = new TextView(ctx);
        badge.setText(text);
        badge.setTypeface(Typeface.MONOSPACE);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        badge.setTextColor(Color.WHITE);
        badge.setPadding(dp(10), dp(4), dp(10), dp(4));
        badge.setBackground(ThemePalette.rounded(0xB8000000, dp(99), 0, 0));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.START);
        blp.leftMargin = dp(10);
        blp.bottomMargin = dp(10);
        imgWrap.addView(badge, blp);
    }

    private ScrollView buildZipPreview(QuickPeekInfo info) {
        ScrollView sv = new ScrollView(ctx);
        sv.setBackground(ThemePalette.rounded(theme.surface2, dp(18), 0, 0));
        sv.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView cnt = new TextView(ctx);
        cnt.setText(strings.fmt("archive_entries", info.zipCount > 0 ? info.zipCount : info.zipEntries.size()));
        cnt.setTypeface(Typeface.MONOSPACE);
        cnt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        cnt.setTextColor(theme.muted);
        col.addView(cnt);

        for (String en : info.zipEntries) {
            TextView row = new TextView(ctx);
            row.setText(en);
            row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            row.setTextColor(theme.text);
            row.setSingleLine(true);
            row.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            row.setPadding(0, dp(6), 0, dp(2));
            col.addView(row);
        }
        sv.addView(col);
        return sv;
    }

    private ScrollView buildTextPreview(QuickPeekInfo info) {
        ScrollView sv = new ScrollView(ctx);
        sv.setBackground(ThemePalette.rounded(theme.surface2, dp(18), 0, 0));
        sv.setPadding(dp(14), dp(12), dp(14), dp(12));
        TextView pre = new TextView(ctx);
        pre.setText(info.textSnippet);
        pre.setTypeface(Typeface.MONOSPACE);
        pre.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        pre.setTextColor(theme.text);
        pre.setTextIsSelectable(true);
        sv.addView(pre);
        return sv;
    }

    private LinearLayout buildFallbackMetaBox(QuickPeekInfo info) {
        LinearLayout metaBox = new LinearLayout(ctx);
        metaBox.setOrientation(LinearLayout.HORIZONTAL);
        metaBox.setPadding(dp(15), dp(14), dp(15), dp(14));
        metaBox.setBackground(ThemePalette.rounded(theme.surface2, dp(18), 0, 0));
        TextView left = new TextView(ctx);
        TextView right = new TextView(ctx);
        if (info.isDir) {
            left.setText(strings.get("elements_label"));
            left.setTextColor(theme.muted);
            right.setText(String.valueOf(info.childCount));
            right.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            right.setTextColor(theme.text);
        } else {
            left.setText((info.ext != null && !info.ext.isEmpty() ? info.ext : strings.get("file_tag"))
                    + " · " + FileModels.formatSize(info.sizeBytes));
            left.setTypeface(Typeface.MONOSPACE);
            left.setTextColor(theme.text);
            right.setText(info.dateText != null ? info.dateText : "");
            right.setTextColor(theme.muted);
        }
        left.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        right.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        metaBox.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        metaBox.addView(right);
        return metaBox;
    }

    private ScrollView buildPropertiesPane(QuickPeekInfo info) {
        UiKit.MaxHeightScrollView propsScroll = new UiKit.MaxHeightScrollView(ctx, dp(310));
        propsScroll.setVerticalScrollBarEnabled(false);
        propsScroll.setVisibility(View.GONE);

        LinearLayout propsPane = new LinearLayout(ctx);
        propsPane.setOrientation(LinearLayout.VERTICAL);

        LinearLayout metaCard = new LinearLayout(ctx);
        metaCard.setOrientation(LinearLayout.VERTICAL);
        metaCard.setPadding(dp(14), dp(12), dp(14), dp(12));
        metaCard.setBackground(ThemePalette.rounded(theme.surface2, dp(18), 0, 0));

        addPropRow(metaCard, strings.get("prop_path"), info.path, false, true, () ->
                host.copyToClipboard("Path", info.path, strings.get("prop_path_copied")));
        if (info.isDir) {
            addPropRow(metaCard, strings.get("elements_label"), String.valueOf(info.childCount), true, false, null);
        } else {
            String sizeFull = FileModels.formatSize(info.sizeBytes) + " (" + FileModels.formatExactBytes(info.sizeBytes) + ")";
            addPropRow(metaCard, strings.get("prop_exact_size"), sizeFull, true, false, null);
            if (info.mimeType != null && !info.mimeType.isEmpty()) {
                addPropRow(metaCard, strings.get("prop_mime"), info.mimeType, true, false, null);
            }
            if (info.dims != null && !info.dims.isEmpty() && !"VIDEO".equals(info.dims)) {
                addPropRow(metaCard, strings.get("prop_dims"), info.dims, true, false, null);
            }
        }
        if (info.dateFullText != null && !info.dateFullText.isEmpty()) {
            addPropRow(metaCard, strings.get("prop_modified"), info.dateFullText, true, false, null);
        }
        if (info.permissionsText != null && !info.permissionsText.isEmpty()) {
            addPropRow(metaCard, strings.get("prop_perms"), info.permissionsText, true, false, null);
        }
        propsPane.addView(metaCard);

        if (!info.isDir) {
            LinearLayout.LayoutParams hcLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hcLp.topMargin = dp(10);
            propsPane.addView(buildHashCard(info), hcLp);
        }

        propsScroll.addView(propsPane);
        return propsScroll;
    }

    private void addPropRow(LinearLayout parent, String label, String value,
                            boolean withDivider, boolean tappable, Runnable onClick) {
        if (withDivider) {
            parent.addView(UiKit.createDivider(ctx, theme, 8));
        }
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        if (tappable && onClick != null) {
            row.setOnClickListener(v -> onClick.run());
        }

        TextView lTv = new TextView(ctx);
        lTv.setText(label);
        lTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        lTv.setTextColor(theme.muted);
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lLp.rightMargin = dp(12);
        row.addView(lTv, lLp);

        TextView vTv = new TextView(ctx);
        vTv.setText(value != null ? value : "");
        vTv.setGravity(Gravity.END);
        vTv.setTypeface(Typeface.MONOSPACE);
        vTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        vTv.setTextColor(tappable ? theme.accentText : theme.text);
        row.addView(vTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        parent.addView(row);
    }

    private LinearLayout buildHashCard(QuickPeekInfo info) {
        LinearLayout hashCard = new LinearLayout(ctx);
        hashCard.setOrientation(LinearLayout.VERTICAL);
        hashCard.setPadding(dp(14), dp(12), dp(14), dp(12));
        hashCard.setBackground(ThemePalette.rounded(theme.surface2, dp(18), 0, 0));

        LinearLayout hashHdr = new LinearLayout(ctx);
        hashHdr.setOrientation(LinearLayout.HORIZONTAL);
        hashHdr.setGravity(Gravity.CENTER_VERTICAL);

        TextView hashTitle = new TextView(ctx);
        hashTitle.setText(strings.get("hash_section_title"));
        hashTitle.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        hashTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        hashTitle.setTextColor(theme.accentText);
        hashHdr.addView(hashTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView calcBtn = new TextView(ctx);
        calcBtn.setText(strings.get("hash_calc_btn"));
        calcBtn.setTypeface(Typeface.DEFAULT_BOLD);
        calcBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        calcBtn.setTextColor(theme.accentOn);
        calcBtn.setPadding(dp(13), dp(6), dp(13), dp(6));
        calcBtn.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(theme.accent, dp(99), 0, 0), theme.ripple, dp(99)));
        hashHdr.addView(calcBtn);
        hashCard.addView(hashHdr);

        TextView idleHint = new TextView(ctx);
        idleHint.setText(strings.get("hash_idle_hint"));
        idleHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        idleHint.setTextColor(theme.muted);
        LinearLayout.LayoutParams ihLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ihLp.topMargin = dp(8);
        hashCard.addView(idleHint, ihLp);

        LinearLayout hashLoadBox = new LinearLayout(ctx);
        hashLoadBox.setOrientation(LinearLayout.VERTICAL);
        hashLoadBox.setVisibility(View.GONE);
        DotProgressBarView hashDots = new DotProgressBarView(ctx);
        hashDots.setGrid(1, 12, 7.0f, 4.0f);
        hashDots.setColors(theme.accent, theme.dark ? 0xFF333338 : 0xFFCCCCCC);
        hashLoadBox.addView(hashDots, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView hashLoadLbl = new TextView(ctx);
        hashLoadLbl.setText(strings.get("hash_calculating"));
        hashLoadLbl.setTypeface(Typeface.MONOSPACE);
        hashLoadLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        hashLoadLbl.setTextColor(theme.muted);
        LinearLayout.LayoutParams hlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlLp.topMargin = dp(6);
        hashLoadBox.addView(hashLoadLbl, hlLp);
        LinearLayout.LayoutParams hlbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlbLp.topMargin = dp(10);
        hashCard.addView(hashLoadBox, hlbLp);

        LinearLayout hashResBox = new LinearLayout(ctx);
        hashResBox.setOrientation(LinearLayout.VERTICAL);
        hashResBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams hrbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hrbLp.topMargin = dp(10);
        hashCard.addView(hashResBox, hrbLp);

        calcBtn.setOnClickListener(v -> {
            cancelActiveHash();
            AtomicBoolean hCancel = new AtomicBoolean(false);
            activeHashCancelFlag = hCancel;

            idleHint.setVisibility(View.GONE);
            hashResBox.setVisibility(View.GONE);
            hashResBox.removeAllViews();
            hashLoadBox.setVisibility(View.VISIBLE);
            hashDots.setProgress(0, true);
            hashDots.setAnimating(true);
            calcBtn.setEnabled(false);
            calcBtn.setAlpha(0.55f);

            repo.computeHashesAsync(info.path, hCancel, new FileRepository.HashProgressListener() {
                @Override
                public void onProgress(int percent) {
                    if (hCancel.get() || !host.isModalOpen()) return;
                    hashDots.setProgress(percent, false);
                }

                @Override
                public void onDone(HashResult res) {
                    hashDots.setAnimating(false);
                    if (hCancel.get() || !host.isModalOpen() || res.cancelled) return;
                    hashLoadBox.setVisibility(View.GONE);
                    calcBtn.setEnabled(true);
                    calcBtn.setAlpha(1f);
                    calcBtn.setText(strings.get("hash_recalc_btn"));

                    if (res.error != null) {
                        idleHint.setText(res.error);
                        idleHint.setVisibility(View.VISIBLE);
                        return;
                    }

                    hashResBox.removeAllViews();
                    hashResBox.addView(buildHashValueBox("SHA-256", res.sha256));
                    LinearLayout md5Box = buildHashValueBox("MD5", res.md5);
                    LinearLayout.LayoutParams md5Lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    md5Lp.topMargin = dp(8);
                    hashResBox.addView(md5Box, md5Lp);

                    LinearLayout.LayoutParams vrLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    vrLp.topMargin = dp(8);
                    hashResBox.addView(buildHashVerifyRow(res), vrLp);
                    hashResBox.setVisibility(View.VISIBLE);
                }
            });
        });

        return hashCard;
    }

    private LinearLayout buildHashValueBox(String algo, String hex) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(11), dp(9), dp(11), dp(9));
        box.setBackground(ThemePalette.rounded(theme.surface, dp(14), 0, 0));

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        TextView lbl = new TextView(ctx);
        lbl.setText(algo);
        lbl.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        lbl.setTextColor(theme.muted);
        hdr.addView(lbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView copyBtn = new TextView(ctx);
        copyBtn.setText(strings.get("hash_copy"));
        copyBtn.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        copyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        copyBtn.setTextColor(theme.accentText);
        copyBtn.setPadding(dp(8), dp(2), dp(2), dp(2));
        copyBtn.setOnClickListener(v -> host.copyToClipboard(algo, hex, strings.fmt("hash_copied", algo)));
        hdr.addView(copyBtn);
        box.addView(hdr);

        TextView val = new TextView(ctx);
        val.setText(hex);
        val.setTypeface(Typeface.MONOSPACE);
        val.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        val.setTextColor(theme.text);
        val.setTextIsSelectable(true);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = dp(4);
        box.addView(val, vlp);
        return box;
    }

    private LinearLayout buildHashVerifyRow(HashResult res) {
        LinearLayout verifyRow = new LinearLayout(ctx);
        verifyRow.setOrientation(LinearLayout.HORIZONTAL);
        verifyRow.setGravity(Gravity.CENTER_VERTICAL);

        EditText verifyInp = new EditText(ctx);
        verifyInp.setHint(strings.get("hash_verify_hint"));
        verifyInp.setSingleLine(true);
        verifyInp.setTypeface(Typeface.MONOSPACE);
        verifyInp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        verifyInp.setTextColor(theme.text);
        verifyInp.setHintTextColor(theme.muted);
        verifyInp.setPadding(dp(12), dp(8), dp(12), dp(8));
        verifyInp.setBackground(ThemePalette.rounded(theme.surface, dp(99), dp(1), theme.border));
        verifyRow.addView(verifyInp, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView verifyBadge = new TextView(ctx);
        verifyBadge.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        verifyBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        verifyBadge.setTextColor(Color.WHITE);
        verifyBadge.setPadding(dp(10), dp(6), dp(10), dp(6));
        verifyBadge.setVisibility(View.GONE);
        LinearLayout.LayoutParams vbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vbLp.leftMargin = dp(6);
        verifyRow.addView(verifyBadge, vbLp);

        verifyInp.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                String q = s != null ? s.toString().trim().toLowerCase(Locale.ROOT) : "";
                if (q.isEmpty()) {
                    verifyBadge.setVisibility(View.GONE);
                    return;
                }
                boolean match = q.equalsIgnoreCase(res.sha256) || q.equalsIgnoreCase(res.md5);
                verifyBadge.setText(strings.get(match ? "hash_match_ok" : "hash_match_fail"));
                verifyBadge.setBackground(ThemePalette.rounded(
                        match ? 0xFF15803D : theme.danger, dp(99), 0, 0));
                verifyBadge.setVisibility(View.VISIBLE);
            }
        });
        return verifyRow;
    }

    private LinearLayout buildGoToLocationButton(QuickPeekInfo info) {
        LinearLayout locBtn = new LinearLayout(ctx);
        locBtn.setOrientation(LinearLayout.HORIZONTAL);
        locBtn.setGravity(Gravity.CENTER_VERTICAL);
        locBtn.setPadding(dp(14), dp(11), dp(14), dp(11));
        locBtn.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(theme.surface2, dp(18), 0, 0), theme.ripple, dp(18)));
        locBtn.setOnClickListener(v -> host.goToItemLocation(info.parentPath, info.path));

        ImageView fIco = new ImageView(ctx);
        fIco.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.FOLDER, theme.accentText, 17f));
        LinearLayout.LayoutParams fiLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        fiLp.rightMargin = dp(10);
        locBtn.addView(fIco, fiLp);

        LinearLayout locCol = new LinearLayout(ctx);
        locCol.setOrientation(LinearLayout.VERTICAL);
        TextView locTitle = new TextView(ctx);
        locTitle.setText(strings.get("go_to_location"));
        locTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        locTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        locTitle.setTextColor(theme.text);
        locCol.addView(locTitle);

        TextView locSub = new TextView(ctx);
        locSub.setText(info.relFolder != null ? info.relFolder : "/");
        locSub.setTypeface(Typeface.MONOSPACE);
        locSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        locSub.setTextColor(theme.muted);
        locSub.setSingleLine(true);
        locSub.setEllipsize(TextUtils.TruncateAt.START);
        locCol.addView(locSub);
        LinearLayout.LayoutParams lcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lcLp.rightMargin = dp(8);
        locBtn.addView(locCol, lcLp);

        ImageView chev = new ImageView(ctx);
        chev.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.CHEVRON_RIGHT, theme.muted, 15f));
        locBtn.addView(chev, new LinearLayout.LayoutParams(dp(15), dp(15)));
        return locBtn;
    }

    private LinearLayout buildActionButtons(QuickPeekInfo info) {
        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.HORIZONTAL);

        TextView renameBtn = UiKit.pillButton(ctx, theme, strings.get("rename"), theme.surface2, theme.text, false);
        renameBtn.setOnClickListener(v -> host.openRenameModal(info.path));
        LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rbLp.rightMargin = dp(8);
        actions.addView(renameBtn, rbLp);

        TextView delBtn = UiKit.pillButton(ctx, theme, strings.get("delete"), theme.surface2, theme.danger, false);
        delBtn.setOnClickListener(v -> host.confirmDeleteSingle(info.path));
        LinearLayout.LayoutParams dbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dbLp.rightMargin = dp(8);
        actions.addView(delBtn, dbLp);

        boolean isZip = "ZIP".equalsIgnoreCase(info.ext);
        TextView primary;
        if (isZip) {
            primary = UiKit.pillButton(ctx, theme, strings.get("extract_zip"), theme.accent, theme.accentOn, true);
            primary.setOnClickListener(v -> {
                host.closeModal();
                host.extractZip(info.path, info.parentPath);
            });
        } else if (info.isDir) {
            primary = UiKit.pillButton(ctx, theme, strings.get("open_folder"), theme.invBg, theme.invText, true);
            primary.setOnClickListener(v -> {
                host.closeModal();
                host.openFolder(info.path);
            });
        } else {
            primary = UiKit.pillButton(ctx, theme, strings.get("open_file"), theme.invBg, theme.invText, true);
            primary.setOnClickListener(v -> {
                host.closeModal();
                if (!host.openFileNative(info.path)) {
                    host.showToast(strings.get("no_app_to_open"));
                }
            });
        }
        actions.addView(primary, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return actions;
    }

    private void openFullscreenZoom(QuickPeekInfo info) {
        if (info == null || info.previewBitmap == null) return;
        fullscreenTitleTv.setText(info.name);
        String meta = (info.dims != null ? info.dims : "")
                + (info.ext != null && !info.ext.isEmpty() ? " · " + info.ext : "")
                + " · " + FileModels.formatSize(info.sizeBytes);
        fullscreenMetaTv.setText(meta);
        fullscreenZoomIv.setImageBitmap(info.previewBitmap);
        fullscreenZoomIv.resetZoom(false);
        fullscreenZoomBadge.setVisibility(View.GONE);
        fullscreenResetPill.setVisibility(View.GONE);

        fullscreenOpen = true;
        host.syncBackgroundBlur();
        fullscreenOverlay.animate().cancel();
        fullscreenOverlay.animate().withEndAction(null);
        fullscreenOverlay.setAlpha(0f);
        fullscreenOverlay.setVisibility(View.VISIBLE);
        fullscreenOverlay.animate().alpha(1f).setDuration(200L).start();
    }

    void closeFullscreenZoom() {
        if (!fullscreenOpen) return;
        fullscreenOpen = false;
        host.syncBackgroundBlur();
        fullscreenOverlay.animate()
                .alpha(0f).setDuration(170L)
                .withEndAction(() -> {
                    fullscreenOverlay.setVisibility(View.GONE);
                    fullscreenZoomIv.setImageBitmap(null);
                })
                .start();
    }

    private void pinFolderShortcutToLauncher(QuickPeekInfo info) {
        if (info == null || !info.isDir || info.path == null) return;
        try {
            ShortcutManager sm = ctx.getSystemService(ShortcutManager.class);
            if (sm == null || !sm.isRequestPinShortcutSupported()) {
                host.showToast(strings.get("pin_shortcut_unsupported"));
                return;
            }

            Intent launchIntent = new Intent(ctx, MainActivity.class);
            launchIntent.setAction(Intent.ACTION_VIEW);
            launchIntent.putExtra(MainActivity.EXTRA_OPEN_FOLDER_PATH, info.path);
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);

            String shortcutId = "folder_" + Integer.toHexString(info.path.hashCode());
            String label = (info.name != null && !info.name.isEmpty()) ? info.name : "Folder";

            Bitmap iconBmp = createNFilesFolderShortcutBitmap();
            Icon icon = Icon.createWithAdaptiveBitmap(iconBmp);

            ShortcutInfo shortcut = new ShortcutInfo.Builder(ctx, shortcutId)
                    .setShortLabel(label)
                    .setLongLabel(label)
                    .setIcon(icon)
                    .setIntent(launchIntent)
                    .build();

            sm.requestPinShortcut(shortcut, null);
            host.showToast(strings.get("pin_shortcut_sent"));
        } catch (Throwable e) {
            host.showToast(strings.get("pin_shortcut_unsupported"));
        }
    }

    private Bitmap createNFilesFolderShortcutBitmap() {
        int size = 192;
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawColor(theme.dark ? 0xFF161618 : 0xFFF3F4F6);

        Drawable folder = NFilesIcons.of(ctx, NFilesIcons.FOLDER, theme.dark ? 0xFFF5F5F5 : 0xFF0C0C0C, 32f);
        int pad = 52;
        folder.setBounds(pad, pad, size - pad, size - pad);
        folder.draw(c);

        Paint dotP = new Paint(Paint.ANTI_ALIAS_FLAG);
        dotP.setColor(theme.accent);
        c.drawCircle(size - 56f, 56f, 11f, dotP);
        return bmp;
    }

    private int dp(float v) {
        return ThemePalette.dp(ctx, v);
    }
}
