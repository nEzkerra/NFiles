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
 * Manages the Quick Peek Pro modal (Overview / Properties tabs, zoomable image & PDF previews,
 * real-time PCM FFT DotMatrix audio player, ZIP/text snippets, on-demand SHA-256/MD5 calculator,
 * and Launcher folder shortcuts).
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
        void openGalleryForImage(String path, Bitmap initialBitmap);
        void openTextEditor(String path);
        void openPdfFullscreen(String path, String name, int initialPageIndex, int knownPageCount,
                               PdfViewerController.FullscreenPageSyncListener syncListener);
        void showToast(String msg);
        void copyToClipboard(String label, String text, String toastMsg);
        void hideKeyboard();
        String getActiveVolumeRoot();
        boolean isLandscapeModal();
        int getModalAvailableHeightPx();
    }

    private final Context ctx;
    private final ThemePalette theme;
    private final AppStrings strings;
    private final FileRepository repo;
    private final PdfViewerController pdfCtrl;
    private final Host host;

    private AtomicBoolean activeHashCancelFlag = null;
    private AudioDotEngine activeAudioEngine = null;
    private DotEqualizerView activeAudioEq = null;
    private boolean hasActivePdfSession = false;

    // Live responsive layout refs (updated cleanly on rotation without closing Quick Peek)
    private LinearLayout activeTabSeg = null;
    private UiKit.MaxHeightScrollView activeOverviewScroll = null;
    private UiKit.MaxHeightScrollView activePropsScroll = null;
    private View activeMediaPreviewView = null;
    private int activeMediaPortraitDp = 225;
    private boolean activeMediaIsPdf = false;
    private LinearLayout activeAudioPlayerCard = null;
    private View activeAudioSeekBack = null;
    private View activeAudioPlayPause = null;
    private View activeAudioSeekFwd = null;
    private boolean activeHasGoToLocation = false;
    private boolean activePropertiesOnly = false;

    QuickPeekController(Context ctx, ThemePalette theme, AppStrings strings,
                        FileRepository repo, PdfViewerController pdfCtrl, Host host) {
        this.ctx = ctx;
        this.theme = theme;
        this.strings = strings;
        this.repo = repo;
        this.pdfCtrl = pdfCtrl;
        this.host = host;
    }

    void cancelActiveHash() {
        if (activeHashCancelFlag != null) {
            activeHashCancelFlag.set(true);
            activeHashCancelFlag = null;
        }
    }

    void pauseAudioIfPlaying() {
        if (activeAudioEngine != null && activeAudioEngine.isPlaying()) {
            activeAudioEngine.pause();
        }
        if (activeAudioEq != null) {
            activeAudioEq.setPlaying(false);
        }
    }

    private void stopAndReleaseAudio() {
        if (activeAudioEngine != null) {
            activeAudioEngine.release();
            activeAudioEngine = null;
        }
        if (activeAudioEq != null) {
            activeAudioEq.reset();
            activeAudioEq = null;
        }
    }

    void onModalClosed() {
        cancelActiveHash();
        stopAndReleaseAudio();
        if (hasActivePdfSession) {
            hasActivePdfSession = false;
            pdfCtrl.closeActiveSession();
        }
        clearResponsiveRefs();
    }

    private void clearResponsiveRefs() {
        activeTabSeg = null;
        activeOverviewScroll = null;
        activePropsScroll = null;
        activeMediaPreviewView = null;
        activeMediaIsPdf = false;
        activeAudioPlayerCard = null;
        activeAudioSeekBack = null;
        activeAudioPlayPause = null;
        activeAudioSeekFwd = null;
        activeHasGoToLocation = false;
        activePropertiesOnly = false;
    }

    void onDestroy() {
        onModalClosed();
    }

    void updateLayoutForOrientation() {
        if (!host.isModalOpen() || (activeOverviewScroll == null && activePropsScroll == null)) return;
        applyResponsiveSizing();
    }

    private int computeBodyMaxHeightPx(boolean landscape, boolean hasGoToLocation, boolean propertiesOnly) {
        int availH = host.getModalAvailableHeightPx();
        int baseChromeDp = propertiesOnly
                ? (landscape ? 114 : 162)
                : (landscape ? 158 : 206);
        int chromeH = dp(baseChromeDp) + (hasGoToLocation ? dp(48) : 0);
        return Math.max(dp(112), availH - chromeH);
    }

    private void applyResponsiveSizing() {
        boolean landscape = host.isLandscapeModal();
        int bodyMaxH = computeBodyMaxHeightPx(landscape, activeHasGoToLocation, activePropertiesOnly);
        int vGap = dp(landscape ? 8 : 12);

        if (activeTabSeg != null && activeTabSeg.getLayoutParams() instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) activeTabSeg.getLayoutParams();
            lp.topMargin = vGap;
            activeTabSeg.setLayoutParams(lp);
        }
        if (activeOverviewScroll != null) {
            activeOverviewScroll.setMaxHeightPx(bodyMaxH);
            if (activeOverviewScroll.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) activeOverviewScroll.getLayoutParams();
                lp.topMargin = vGap;
                lp.bottomMargin = vGap;
                activeOverviewScroll.setLayoutParams(lp);
            }
        }
        if (activePropsScroll != null) {
            int propsPortraitCap = activePropertiesOnly ? dp(380) : dp(310);
            activePropsScroll.setMaxHeightPx(landscape ? bodyMaxH : Math.min(propsPortraitCap, bodyMaxH));
            if (activePropsScroll.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) activePropsScroll.getLayoutParams();
                lp.topMargin = vGap;
                lp.bottomMargin = vGap;
                activePropsScroll.setLayoutParams(lp);
            }
        }
        if (activeMediaPreviewView != null && activeMediaPreviewView.getLayoutParams() != null) {
            int targetH;
            if (landscape) {
                int reserve = activeMediaIsPdf ? dp(46) : 0;
                targetH = Math.max(dp(110), Math.min(dp(activeMediaPortraitDp), bodyMaxH - reserve));
            } else {
                targetH = dp(activeMediaPortraitDp);
            }
            ViewGroup.LayoutParams lp = activeMediaPreviewView.getLayoutParams();
            if (lp.height != targetH) {
                lp.height = targetH;
                activeMediaPreviewView.setLayoutParams(lp);
            }
        }
        if (activeAudioEq != null) {
            int eqDp = landscape ? Math.max(46, Math.min(64, (int) ((bodyMaxH - dp(116)) / ctx.getResources().getDisplayMetrics().density))) : 92;
            activeAudioEq.setPreferredHeightDp(eqDp);
        }
        if (activeAudioPlayerCard != null) {
            int padV = dp(landscape ? 10 : 15);
            int padH = dp(landscape ? 12 : 15);
            activeAudioPlayerCard.setPadding(padH, padV, padH, padV);
        }
        int seekSz = dp(landscape ? 36 : 44);
        int playSz = dp(landscape ? 42 : 54);
        updateSquareSize(activeAudioSeekBack, seekSz);
        updateSquareSize(activeAudioPlayPause, playSz);
        updateSquareSize(activeAudioSeekFwd, seekSz);
    }

    private static void updateSquareSize(View v, int sizePx) {
        if (v == null || v.getLayoutParams() == null) return;
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp.width != sizePx || lp.height != sizePx) {
            lp.width = sizePx;
            lp.height = sizePx;
            v.setLayoutParams(lp);
        }
    }

    void openQuickPeek(LinearLayout modalCard, String path, boolean allowGoToLocation) {
        openQuickPeek(modalCard, path, allowGoToLocation, false);
    }

    void openQuickPeek(LinearLayout modalCard, String path, boolean allowGoToLocation, boolean propertiesOnly) {
        onModalClosed();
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

        repo.loadQuickPeekAsync(path, host.getActiveVolumeRoot(), propertiesOnly, info -> {
            if (!host.isModalOpen()) return;
            if (info.error != null) {
                host.closeModal();
                host.showToast(info.error);
                return;
            }
            populateQuickPeekModal(modalCard, info, allowGoToLocation, propertiesOnly);
        });
    }

    private void populateQuickPeekModal(LinearLayout modalCard, QuickPeekInfo info,
                                        boolean allowGoToLocation, boolean propertiesOnly) {
        clearResponsiveRefs();
        modalCard.removeAllViews();
        modalCard.addView(buildQuickPeekHeader(info, propertiesOnly));

        boolean hasGoToLoc = allowGoToLocation && info.parentPath != null && !info.parentPath.isEmpty();
        activeHasGoToLocation = hasGoToLoc;
        activePropertiesOnly = propertiesOnly;
        boolean landscape = host.isLandscapeModal();
        int bodyMaxH = computeBodyMaxHeightPx(landscape, hasGoToLoc, propertiesOnly);
        int vGap = dp(landscape ? 8 : 12);

        if (propertiesOnly) {
            UiKit.MaxHeightScrollView propsScroll = buildPropertiesPane(info);
            propsScroll.setVisibility(View.VISIBLE);
            LinearLayout.LayoutParams psLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            psLp.topMargin = vGap;
            psLp.bottomMargin = vGap;
            modalCard.addView(propsScroll, psLp);
            activePropsScroll = propsScroll;
        } else {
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
            tsLp.topMargin = vGap;
            modalCard.addView(tabSeg, tsLp);
            activeTabSeg = tabSeg;

            LinearLayout overviewPane = buildOverviewPane(info);
            UiKit.MaxHeightScrollView overviewScroll = new UiKit.MaxHeightScrollView(ctx, bodyMaxH);
            overviewScroll.setVerticalScrollBarEnabled(false);
            overviewScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
            overviewScroll.addView(overviewPane, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bodyLp.topMargin = vGap;
            bodyLp.bottomMargin = vGap;
            modalCard.addView(overviewScroll, bodyLp);
            activeOverviewScroll = overviewScroll;

            UiKit.MaxHeightScrollView propsScroll = buildPropertiesPane(info);
            LinearLayout.LayoutParams psLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            psLp.topMargin = vGap;
            psLp.bottomMargin = vGap;
            modalCard.addView(propsScroll, psLp);
            activePropsScroll = propsScroll;

            setupTabSwitcher(tabOverview, tabProps, overviewScroll, propsScroll, false);
        }

        if (hasGoToLoc) {
            LinearLayout.LayoutParams locLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            locLp.bottomMargin = vGap;
            modalCard.addView(buildGoToLocationButton(info), locLp);
        }

        modalCard.addView(buildActionButtons(info));
        applyResponsiveSizing();
    }

    private LinearLayout buildQuickPeekHeader(QuickPeekInfo info, boolean propertiesOnly) {
        String eyebrow;
        if (propertiesOnly) {
            eyebrow = strings.get("qp_tab_props").toUpperCase(Locale.ROOT);
        } else {
            String tagKey = "quick_peek_tag";
            if (info.isPdf) tagKey = "qp_pdf_tag";
            else if (info.isAudio) tagKey = "qp_audio_tag";
            eyebrow = strings.get(tagKey);
        }

        LinearLayout hdr = UiKit.createEyebrowHeader(
                ctx, theme, eyebrow, info.name, 34, host::closeModal);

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
        } else if (info.isEditableText || info.isPdf) {
            ImageView extOpenBtn = new ImageView(ctx);
            extOpenBtn.setScaleType(ImageView.ScaleType.CENTER);
            extOpenBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.PIN_SHORTCUT, theme.text, 15f));
            extOpenBtn.setBackground(ThemePalette.rippleOval(ThemePalette.oval(theme.surface2, 0, 0), theme.ripple));
            extOpenBtn.setContentDescription(strings.get("open_file"));
            extOpenBtn.setOnClickListener(v -> {
                host.closeModal();
                if (!host.openFileNative(info.path)) {
                    host.showToast(strings.get("no_app_to_open"));
                }
            });
            LinearLayout.LayoutParams exBtnLp = new LinearLayout.LayoutParams(dp(34), dp(34));
            exBtnLp.rightMargin = dp(8);
            hdr.addView(extOpenBtn, insertIdx++, exBtnLp);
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

    private void setupTabSwitcher(TextView tabOverview, TextView tabProps,
                                  View overviewPane, View propsScroll, boolean startOnPropsTab) {
        final boolean[] showingProps = {startOnPropsTab};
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

        if (info.isPdf) {
            overviewPane.addView(buildPdfOverview(info));
        } else if (info.isAudio) {
            overviewPane.addView(buildAudioOverview(info));
        } else if (info.previewBitmap != null && info.isImage) {
            overviewPane.addView(buildZoomableImagePreview(info));
        } else if (info.previewBitmap != null) {
            overviewPane.addView(buildStaticMediaPreview(info));
        } else if (info.zipEntries != null && !info.zipEntries.isEmpty()) {
            overviewPane.addView(buildZipPreview(info),
                    new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(175)));
        } else if (info.isEditableText || (info.textSnippet != null && !info.textSnippet.isEmpty())) {
            overviewPane.addView(buildTextPreview(info),
                    new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(185)));
        } else {
            overviewPane.addView(buildFallbackMetaBox(info));
        }
        return overviewPane;
    }

    private LinearLayout buildPdfOverview(QuickPeekInfo info) {
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);

        if (info.pdfError != null || info.pdfPageCount <= 0) {
            TextView errBox = new TextView(ctx);
            errBox.setText(info.pdfError != null ? info.pdfError : strings.get("pdf_render_err"));
            errBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            errBox.setTextColor(theme.danger);
            errBox.setPadding(dp(15), dp(16), dp(15), dp(16));
            errBox.setBackground(ThemePalette.rounded(theme.surface2, dp(18), 0, 0));
            wrap.addView(errBox);
            return wrap;
        }

        hasActivePdfSession = true;
        final int[] curPage = {0};
        final int totalPages = info.pdfPageCount;

        FrameLayout pageBox = new FrameLayout(ctx);
        pageBox.setBackground(ThemePalette.rounded(theme.dark ? 0xFF141417 : 0xFFE5E7EB, dp(20), dp(1), theme.border));
        pageBox.setClipToOutline(true);

        ZoomImageView ziv = new ZoomImageView(ctx);
        ziv.setMaxZoom(5f);
        ziv.setPadding(dp(10), dp(10), dp(10), dp(10));
        if (info.previewBitmap != null) {
            ziv.setImageBitmap(info.previewBitmap);
        }
        pageBox.addView(ziv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(230), Gravity.CENTER));
        activeMediaPreviewView = ziv;
        activeMediaPortraitDp = 230;
        activeMediaIsPdf = true;

        ImageView expandBtn = new ImageView(ctx);
        expandBtn.setScaleType(ImageView.ScaleType.CENTER);
        expandBtn.setContentDescription(strings.get("zoom_fullscreen"));
        expandBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.EXPAND, Color.WHITE, 14.5f));
        expandBtn.setBackground(ThemePalette.rippleOval(
                ThemePalette.oval(0xB8000000, dp(1), 0x26FFFFFF), 0x33FFFFFF));
        FrameLayout.LayoutParams exLp = new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.TOP | Gravity.START);
        exLp.leftMargin = dp(10);
        exLp.topMargin = dp(10);
        pageBox.addView(expandBtn, exLp);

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
        pageBox.addView(zoomBadge, zbLp);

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
        pageBox.addView(resetPill, rpLp);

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

        wrap.addView(pageBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Page navigation & Fullscreen reader strip
        LinearLayout ctrlRow = new LinearLayout(ctx);
        ctrlRow.setOrientation(LinearLayout.HORIZONTAL);
        ctrlRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        crLp.topMargin = dp(10);
        wrap.addView(ctrlRow, crLp);

        LinearLayout navPill = new LinearLayout(ctx);
        navPill.setOrientation(LinearLayout.HORIZONTAL);
        navPill.setGravity(Gravity.CENTER_VERTICAL);
        navPill.setBackground(ThemePalette.rounded(theme.surface2, dp(99), 0, 0));
        navPill.setPadding(dp(4), dp(3), dp(4), dp(3));

        TextView prevBtn = makePdfNavGlyph("‹");
        TextView pageLbl = new TextView(ctx);
        pageLbl.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        pageLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        pageLbl.setTextColor(theme.text);
        pageLbl.setPadding(dp(8), 0, dp(8), 0);
        TextView nextBtn = makePdfNavGlyph("›");

        navPill.addView(prevBtn);
        navPill.addView(pageLbl);
        navPill.addView(nextBtn);
        ctrlRow.addView(navPill);

        ctrlRow.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        TextView readFsBtn = UiKit.pillButton(
                ctx, theme, strings.get("pdf_read_btn") + " ⛶", theme.accent, theme.accentOn, true);
        readFsBtn.setPadding(dp(15), dp(9), dp(15), dp(9));
        ctrlRow.addView(readFsBtn);

        final int[] reqSeq = {0};
        Runnable syncNavState = () -> {
            pageLbl.setText(strings.fmt("pdf_page_short", curPage[0] + 1, totalPages));
            boolean hasPrev = curPage[0] > 0;
            boolean hasNext = curPage[0] < totalPages - 1;
            prevBtn.setEnabled(hasPrev);
            prevBtn.setAlpha(hasPrev ? 1f : 0.3f);
            nextBtn.setEnabled(hasNext);
            nextBtn.setAlpha(hasNext ? 1f : 0.3f);
        };
        syncNavState.run();

        Runnable loadSelectedPage = () -> {
            syncNavState.run();
            final int tok = ++reqSeq[0];
            pdfCtrl.renderPage(info.path, curPage[0], 1100, true, (idx, cnt, bmp, err) -> {
                if (!host.isModalOpen() || tok != reqSeq[0]) return;
                if (bmp != null) {
                    ziv.setImageBitmap(bmp);
                    ziv.resetZoom(false);
                } else if (err != null) {
                    host.showToast(err);
                }
            });
        };

        prevBtn.setOnClickListener(v -> {
            if (curPage[0] > 0) {
                curPage[0]--;
                loadSelectedPage.run();
            }
        });
        nextBtn.setOnClickListener(v -> {
            if (curPage[0] < totalPages - 1) {
                curPage[0]++;
                loadSelectedPage.run();
            }
        });

        View.OnClickListener openReader = v -> host.openPdfFullscreen(
                info.path, info.name, curPage[0], totalPages, newPageIndex -> {
                    if (!host.isModalOpen()) return;
                    curPage[0] = Math.max(0, Math.min(totalPages - 1, newPageIndex));
                    loadSelectedPage.run();
                });
        expandBtn.setOnClickListener(openReader);
        readFsBtn.setOnClickListener(openReader);

        return wrap;
    }

    private TextView makePdfNavGlyph(String glyph) {
        TextView tv = new TextView(ctx);
        tv.setText(glyph);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(theme.text);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(ThemePalette.rippleOval(null, theme.ripple));
        tv.setLayoutParams(new LinearLayout.LayoutParams(dp(30), dp(30)));
        return tv;
    }

    private LinearLayout buildAudioOverview(QuickPeekInfo info) {
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);

        // 1. Metadata chips row (EXT · kbps · kHz · Size | FFT badge)
        LinearLayout chipsRow = new LinearLayout(ctx);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);
        chipsRow.setGravity(Gravity.CENTER_VERTICAL);

        if (info.ext != null && !info.ext.isEmpty()) {
            addAudioMetaChip(chipsRow, info.ext);
        }
        if (info.audioBitrateKbps > 0) {
            addAudioMetaChip(chipsRow, info.audioBitrateKbps + " kbps");
        }
        String sizeOrSr = info.audioSampleRateHz > 0
                ? ((info.audioSampleRateHz % 1000 == 0
                        ? (info.audioSampleRateHz / 1000) + " kHz"
                        : String.format(Locale.US, "%.1f kHz", info.audioSampleRateHz / 1000.0))
                        + " · " + FileModels.formatSize(info.sizeBytes))
                : FileModels.formatSize(info.sizeBytes);
        addAudioMetaChip(chipsRow, sizeOrSr);

        chipsRow.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        TextView modeChip = new TextView(ctx);
        modeChip.setText(strings.get("audio_fft_badge"));
        modeChip.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        modeChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        modeChip.setTextColor(theme.accentText);
        modeChip.setPadding(dp(8), dp(4), dp(8), dp(4));
        modeChip.setBackground(ThemePalette.rounded(theme.surface2, dp(99), 0, 0));
        chipsRow.addView(modeChip);

        wrap.addView(chipsRow);

        // 2. Main DotMatrix Player Surface
        LinearLayout playerCard = new LinearLayout(ctx);
        playerCard.setOrientation(LinearLayout.VERTICAL);
        playerCard.setPadding(dp(15), dp(15), dp(15), dp(15));
        playerCard.setBackground(ThemePalette.rounded(theme.surface2, dp(22), dp(1), theme.border));
        LinearLayout.LayoutParams pcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pcLp.topMargin = dp(10);
        wrap.addView(playerCard, pcLp);
        activeAudioPlayerCard = playerCard;

        DotEqualizerView eqView = new DotEqualizerView(ctx);
        eqView.setColors(theme.accent, theme.dark ? 0x20FFFFFF : 0x1E000000);
        playerCard.addView(eqView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        activeAudioEq = eqView;

        DotScrubberView scrubber = new DotScrubberView(ctx);
        scrubber.setColors(theme.accent, theme.dark ? 0x2EFFFFFF : 0x26000000);
        scrubber.setScrubEnabled(false);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scLp.topMargin = dp(12);
        playerCard.addView(scrubber, scLp);

        // Timers row
        LinearLayout timeRow = new LinearLayout(ctx);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trLp.topMargin = dp(4);
        playerCard.addView(timeRow, trLp);

        TextView curTimeTv = new TextView(ctx);
        curTimeTv.setText(FileModels.formatMediaTime(0L));
        curTimeTv.setTypeface(Typeface.MONOSPACE);
        curTimeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        curTimeTv.setTextColor(theme.muted);
        timeRow.addView(curTimeTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView totTimeTv = new TextView(ctx);
        totTimeTv.setText(FileModels.formatMediaTime(info.audioDurationMs));
        totTimeTv.setTypeface(Typeface.MONOSPACE);
        totTimeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        totTimeTv.setTextColor(theme.muted);
        timeRow.addView(totTimeTv);

        // Transport Controls (-10s, Accent Play/Pause, +10s)
        LinearLayout transportRow = new LinearLayout(ctx);
        transportRow.setOrientation(LinearLayout.HORIZONTAL);
        transportRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tpLp.topMargin = dp(10);
        playerCard.addView(transportRow, tpLp);

        TextView seekBackBtn = makeSeekCircle(strings.get("audio_seek_back"));
        transportRow.addView(seekBackBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        activeAudioSeekBack = seekBackBtn;

        ImageView playPauseBtn = new ImageView(ctx);
        playPauseBtn.setScaleType(ImageView.ScaleType.CENTER);
        playPauseBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.PLAY, theme.accentOn, 22f));
        playPauseBtn.setBackground(ThemePalette.rippleOval(
                ThemePalette.oval(theme.accent, 0, 0), theme.ripple));
        playPauseBtn.setEnabled(false);
        playPauseBtn.setAlpha(0.55f);
        LinearLayout.LayoutParams ppLp = new LinearLayout.LayoutParams(dp(54), dp(54));
        ppLp.leftMargin = dp(18);
        ppLp.rightMargin = dp(18);
        transportRow.addView(playPauseBtn, ppLp);
        activeAudioPlayPause = playPauseBtn;

        TextView seekFwdBtn = makeSeekCircle(strings.get("audio_seek_fwd"));
        transportRow.addView(seekFwdBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        activeAudioSeekFwd = seekFwdBtn;

        final long[] totalDurMs = {info.audioDurationMs};

        AudioDotEngine engine = new AudioDotEngine(ctx, new AudioDotEngine.Listener() {
            @Override
            public void onPrepared(long durationMs, int sampleRateHz, int bitrateKbps, boolean realFft) {
                if (!host.isModalOpen()) return;
                if (durationMs > 0L) {
                    totalDurMs[0] = durationMs;
                    totTimeTv.setText(FileModels.formatMediaTime(durationMs));
                }
                modeChip.setText(strings.get(realFft ? "audio_fft_badge" : "audio_fallback_badge"));
                modeChip.setTextColor(realFft ? theme.accentText : theme.muted);
                playPauseBtn.setEnabled(true);
                playPauseBtn.setAlpha(1f);
                scrubber.setScrubEnabled(totalDurMs[0] > 0L);
            }

            @Override
            public void onStateChanged(boolean playing) {
                if (!host.isModalOpen()) return;
                playPauseBtn.setImageDrawable(NFilesIcons.of(
                        ctx, playing ? NFilesIcons.PAUSE : NFilesIcons.PLAY, theme.accentOn, 22f));
                playPauseBtn.setScaleX(0.86f);
                playPauseBtn.setScaleY(0.86f);
                playPauseBtn.animate().scaleX(1f).scaleY(1f).setDuration(180L)
                        .setInterpolator(UiKit.QS_SPRING).start();
                eqView.setPlaying(playing);
            }

            @Override
            public void onPosition(long positionMs, long durationMs) {
                if (!host.isModalOpen()) return;
                long dur = durationMs > 0L ? durationMs : totalDurMs[0];
                curTimeTv.setText(FileModels.formatMediaTime(positionMs));
                if (dur > 0L) {
                    scrubber.setProgress((float) positionMs / dur);
                }
            }

            @Override
            public void onSpectrum(float[] bands16) {
                if (!host.isModalOpen()) return;
                eqView.updateSpectrum(bands16);
            }

            @Override
            public void onCompleted() {
                if (!host.isModalOpen()) return;
                eqView.setPlaying(false);
            }

            @Override
            public void onError(String message) {
                if (!host.isModalOpen()) return;
                playPauseBtn.setEnabled(false);
                playPauseBtn.setAlpha(0.35f);
                eqView.setPlaying(false);
                host.showToast(strings.get("audio_err_open"));
            }
        });
        activeAudioEngine = engine;
        engine.prepare(info.path);

        playPauseBtn.setOnClickListener(v -> engine.togglePlayPause());
        seekBackBtn.setOnClickListener(v -> engine.seekBy(-10000L));
        seekFwdBtn.setOnClickListener(v -> engine.seekBy(10000L));

        scrubber.setListener(new DotScrubberView.Listener() {
            @Override
            public void onScrubPreview(float ratio) {
                if (totalDurMs[0] > 0L) {
                    long target = Math.round(ratio * totalDurMs[0]);
                    curTimeTv.setText(FileModels.formatMediaTime(target));
                }
            }

            @Override
            public void onSeekCommit(float ratio) {
                long dur = engine.getDurationMs() > 0L ? engine.getDurationMs() : totalDurMs[0];
                if (dur > 0L) {
                    engine.seekTo(Math.round(ratio * dur));
                }
            }
        });

        return wrap;
    }

    private void addAudioMetaChip(LinearLayout row, String text) {
        TextView chip = new TextView(ctx);
        chip.setText(text);
        chip.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        chip.setTextColor(theme.text);
        chip.setPadding(dp(9), dp(4), dp(9), dp(4));
        chip.setBackground(ThemePalette.rounded(theme.surface2, dp(99), 0, 0));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(6);
        row.addView(chip, lp);
    }

    private TextView makeSeekCircle(String label) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tv.setTextColor(theme.text);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(ThemePalette.rippleOval(
                ThemePalette.oval(theme.surface, dp(1), theme.border), theme.ripple));
        return tv;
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
        activeMediaPreviewView = ziv;
        activeMediaPortraitDp = 235;
        activeMediaIsPdf = false;

        ImageView expandBtn = new ImageView(ctx);
        expandBtn.setScaleType(ImageView.ScaleType.CENTER);
        expandBtn.setContentDescription(strings.get("zoom_fullscreen"));
        expandBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.EXPAND, Color.WHITE, 15f));
        expandBtn.setBackground(ThemePalette.rippleOval(
                ThemePalette.oval(0xB8000000, dp(1), 0x26FFFFFF), 0x33FFFFFF));
        expandBtn.setOnClickListener(v -> host.openGalleryForImage(info.path, info.previewBitmap));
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
        activeMediaPreviewView = iv;
        activeMediaPortraitDp = 220;
        activeMediaIsPdf = false;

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
        String snippet = info.textSnippet != null && !info.textSnippet.isEmpty()
                ? info.textSnippet
                : FileModels.formatSize(info.sizeBytes);
        pre.setText(snippet);
        pre.setTypeface(Typeface.MONOSPACE);
        pre.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        pre.setTextColor(info.textSnippet != null && !info.textSnippet.isEmpty() ? theme.text : theme.muted);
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

    private UiKit.MaxHeightScrollView buildPropertiesPane(QuickPeekInfo info) {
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
            if (info.dims != null && !info.dims.isEmpty() && !"VIDEO".equals(info.dims)
                    && !info.isAudio && !info.isPdf) {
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
        View primaryView;
        if (isZip) {
            TextView primary = UiKit.pillButton(ctx, theme, strings.get("extract_zip"), theme.accent, theme.accentOn, true);
            primary.setOnClickListener(v -> {
                host.closeModal();
                host.extractZip(info.path, info.parentPath);
            });
            primaryView = primary;
        } else if (info.isDir) {
            TextView primary = UiKit.pillButton(ctx, theme, strings.get("open_folder"), theme.invBg, theme.invText, true);
            primary.setOnClickListener(v -> {
                host.closeModal();
                host.openFolder(info.path);
            });
            primaryView = primary;
        } else if (info.isEditableText) {
            LinearLayout editPill = new LinearLayout(ctx);
            editPill.setOrientation(LinearLayout.HORIZONTAL);
            editPill.setGravity(Gravity.CENTER);
            editPill.setPadding(dp(16), dp(11), dp(16), dp(11));
            editPill.setBackground(ThemePalette.rippleMask(
                    ThemePalette.rounded(theme.accent, dp(99), 0, 0), theme.ripple, dp(99)));

            ImageView editIco = new ImageView(ctx);
            editIco.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.EDIT, theme.accentOn, 14.5f));
            LinearLayout.LayoutParams eiLp = new LinearLayout.LayoutParams(dp(15), dp(15));
            eiLp.rightMargin = dp(6);
            editPill.addView(editIco, eiLp);

            TextView editLbl = new TextView(ctx);
            editLbl.setText(strings.get("edit_btn"));
            editLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            editLbl.setTypeface(Typeface.DEFAULT_BOLD);
            editLbl.setTextColor(theme.accentOn);
            editPill.addView(editLbl);

            editPill.setOnClickListener(v -> {
                host.closeModal();
                host.openTextEditor(info.path);
            });
            primaryView = editPill;
        } else {
            String label = strings.get(info.isAudio ? "audio_open_with" : "open_file");
            TextView primary = UiKit.pillButton(ctx, theme, label, theme.invBg, theme.invText, true);
            primary.setOnClickListener(v -> {
                host.closeModal();
                if (!host.openFileNative(info.path)) {
                    host.showToast(strings.get("no_app_to_open"));
                }
            });
            primaryView = primary;
        }
        actions.addView(primaryView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return actions;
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
