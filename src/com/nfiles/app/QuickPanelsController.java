package com.nfiles.app;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.nfiles.app.FileModels.FileItem;
import com.nfiles.app.FileModels.VolumeInfo;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Manages the top-bar bubble overlays: Quick Settings (right) and Favorites (left).
 */
final class QuickPanelsController {

    interface Host {
        String getViewMode();
        boolean isShowHidden();
        String getSortBy();
        String getSortDir();
        Set<String> getFavoritePaths();
        List<VolumeInfo> getVolumes();
        void onToggleViewMode();
        void onToggleHidden();
        void onSetSortBy(String field);
        void onToggleSortDir();
        void onOpenSettings();
        void onOpenFavoriteFolder(VolumeInfo matchedVol, String folderPath);
        void onOpenQuickPeek(String path, boolean allowGoToLocation);
        void onRemoveFavorite(String path);
        void onHideKeyboard();
        void onSyncBackgroundBlur();
        boolean isUpdateAvailable();
    }

    private final Context ctx;
    private final ThemePalette theme;
    private final AppStrings strings;
    private final FileRepository repo;
    private final Host host;

    private boolean qsOpen = false;
    private boolean favOpen = false;

    private FrameLayout qsOverlay;
    private LinearLayout qsPanel;
    private TextView qsHeaderTv;
    private ImageView qsCloseBtn;
    private LinearLayout qsViewTile;
    private ImageView qsViewIconIv;
    private TextView qsViewCaptionTv;
    private TextView qsViewValueTv;
    private LinearLayout qsHiddenTile;
    private ImageView qsHiddenIconIv;
    private View qsHiddenDot;
    private TextView qsHiddenCaptionTv;
    private TextView qsHiddenValueTv;
    private LinearLayout qsSortBox;
    private TextView qsSortTitleTv;
    private TextView qsSortDirBtn;
    private LinearLayout qsSortSeg;
    private final Map<String, TextView> sortButtons = new HashMap<>();
    private LinearLayout qsSettingsBtn;
    private ImageView qsSettingsIcon;
    private TextView qsSettingsLabel;
    private ImageView qsSettingsChevron;
    private ImageView qsSettingsUpdateBadge;

    private FrameLayout favOverlay;
    private LinearLayout favPanel;
    private TextView favHeaderTv;
    private ImageView favCloseBtn;
    private LinearLayout favListContainer;

    QuickPanelsController(Context ctx, ThemePalette theme, AppStrings strings, FileRepository repo, Host host) {
        this.ctx = ctx;
        this.theme = theme;
        this.strings = strings;
        this.repo = repo;
        this.host = host;
    }

    void buildOverlays(FrameLayout rootContainer) {
        buildQuickSettingsOverlay(rootContainer);
        buildFavoritesOverlay(rootContainer);
    }

    private void buildQuickSettingsOverlay(FrameLayout rootContainer) {
        qsOverlay = new FrameLayout(ctx);
        qsOverlay.setVisibility(View.GONE);
        qsOverlay.setClickable(true);
        qsOverlay.setOnClickListener(v -> closeQS());

        qsPanel = new LinearLayout(ctx);
        qsPanel.setOrientation(LinearLayout.VERTICAL);
        qsPanel.setPadding(dp(14), dp(14), dp(14), dp(14));
        qsPanel.setElevation(dp(14));
        qsPanel.setClickable(true);
        qsPanel.setClipChildren(false);
        qsPanel.setClipToPadding(false);

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(4), 0, dp(2), dp(10));

        qsHeaderTv = new TextView(ctx);
        qsHeaderTv.setTypeface(Typeface.MONOSPACE);
        qsHeaderTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        hdr.addView(qsHeaderTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        qsCloseBtn = UiKit.createCircleCloseButton(ctx, theme, 32, v -> closeQS());
        hdr.addView(qsCloseBtn);
        qsPanel.addView(hdr);

        LinearLayout tilesRow = new LinearLayout(ctx);
        tilesRow.setOrientation(LinearLayout.HORIZONTAL);

        qsViewTile = new LinearLayout(ctx);
        qsViewTile.setOrientation(LinearLayout.VERTICAL);
        qsViewTile.setPadding(dp(14), dp(14), dp(14), dp(14));
        qsViewTile.setOnClickListener(v -> host.onToggleViewMode());
        qsViewIconIv = new ImageView(ctx);
        qsViewTile.addView(qsViewIconIv, new LinearLayout.LayoutParams(dp(19), dp(19)));
        qsViewTile.addView(new View(ctx), new LinearLayout.LayoutParams(1, 0, 1f));
        qsViewCaptionTv = new TextView(ctx);
        qsViewCaptionTv.setTypeface(Typeface.MONOSPACE);
        qsViewCaptionTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        qsViewCaptionTv.setAlpha(0.68f);
        qsViewTile.addView(qsViewCaptionTv);
        qsViewValueTv = new TextView(ctx);
        qsViewValueTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        qsViewValueTv.setTypeface(Typeface.DEFAULT_BOLD);
        qsViewTile.addView(qsViewValueTv);

        LinearLayout.LayoutParams vtLp = new LinearLayout.LayoutParams(0, dp(96), 1f);
        vtLp.rightMargin = dp(4);
        tilesRow.addView(qsViewTile, vtLp);

        qsHiddenTile = new LinearLayout(ctx);
        qsHiddenTile.setOrientation(LinearLayout.VERTICAL);
        qsHiddenTile.setPadding(dp(14), dp(14), dp(14), dp(14));
        qsHiddenTile.setOnClickListener(v -> host.onToggleHidden());
        LinearLayout hidTop = new LinearLayout(ctx);
        hidTop.setOrientation(LinearLayout.HORIZONTAL);
        hidTop.setGravity(Gravity.CENTER_VERTICAL);
        qsHiddenIconIv = new ImageView(ctx);
        hidTop.addView(qsHiddenIconIv, new LinearLayout.LayoutParams(dp(18), dp(18)));
        hidTop.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));
        qsHiddenDot = new View(ctx);
        hidTop.addView(qsHiddenDot, new LinearLayout.LayoutParams(dp(10), dp(10)));
        qsHiddenTile.addView(hidTop, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        qsHiddenTile.addView(new View(ctx), new LinearLayout.LayoutParams(1, 0, 1f));
        qsHiddenCaptionTv = new TextView(ctx);
        qsHiddenCaptionTv.setTypeface(Typeface.MONOSPACE);
        qsHiddenCaptionTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        qsHiddenCaptionTv.setAlpha(0.68f);
        qsHiddenTile.addView(qsHiddenCaptionTv);
        qsHiddenValueTv = new TextView(ctx);
        qsHiddenValueTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        qsHiddenValueTv.setTypeface(Typeface.DEFAULT_BOLD);
        qsHiddenTile.addView(qsHiddenValueTv);

        LinearLayout.LayoutParams htLp = new LinearLayout.LayoutParams(0, dp(96), 1f);
        htLp.leftMargin = dp(4);
        tilesRow.addView(qsHiddenTile, htLp);

        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trLp.bottomMargin = dp(10);
        qsPanel.addView(tilesRow, trLp);

        qsSortBox = new LinearLayout(ctx);
        qsSortBox.setOrientation(LinearLayout.VERTICAL);
        qsSortBox.setPadding(dp(12), dp(12), dp(12), dp(12));

        LinearLayout sortTop = new LinearLayout(ctx);
        sortTop.setOrientation(LinearLayout.HORIZONTAL);
        sortTop.setGravity(Gravity.CENTER_VERTICAL);
        qsSortTitleTv = new TextView(ctx);
        qsSortTitleTv.setTypeface(Typeface.MONOSPACE);
        qsSortTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        sortTop.addView(qsSortTitleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        qsSortDirBtn = new TextView(ctx);
        qsSortDirBtn.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        qsSortDirBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        qsSortDirBtn.setPadding(dp(10), dp(5), dp(10), dp(5));
        qsSortDirBtn.setOnClickListener(v -> host.onToggleSortDir());
        sortTop.addView(qsSortDirBtn);
        qsSortBox.addView(sortTop, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        qsSortSeg = new LinearLayout(ctx);
        qsSortSeg.setOrientation(LinearLayout.HORIZONTAL);
        qsSortSeg.setPadding(dp(4), dp(4), dp(4), dp(4));
        String[] sortKeys = {"name", "date", "size", "type"};
        for (String key : sortKeys) {
            TextView sb = new TextView(ctx);
            sb.setGravity(Gravity.CENTER);
            sb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            sb.setPadding(dp(2), dp(7), dp(2), dp(7));
            sb.setOnClickListener(v -> host.onSetSortBy(key));
            sortButtons.put(key, sb);
            qsSortSeg.addView(sb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        segLp.topMargin = dp(10);
        qsSortBox.addView(qsSortSeg, segLp);

        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbLp.bottomMargin = dp(10);
        qsPanel.addView(qsSortBox, sbLp);

        FrameLayout qsSettingsWrap = new FrameLayout(ctx);
        qsSettingsWrap.setClipChildren(false);
        qsSettingsWrap.setClipToPadding(false);

        qsSettingsBtn = new LinearLayout(ctx);
        qsSettingsBtn.setOrientation(LinearLayout.HORIZONTAL);
        qsSettingsBtn.setGravity(Gravity.CENTER_VERTICAL);
        qsSettingsBtn.setPadding(dp(16), dp(13), dp(14), dp(13));
        qsSettingsBtn.setOnClickListener(v -> host.onOpenSettings());

        qsSettingsIcon = new ImageView(ctx);
        LinearLayout.LayoutParams sicLp = new LinearLayout.LayoutParams(dp(16), dp(16));
        sicLp.rightMargin = dp(10);
        qsSettingsBtn.addView(qsSettingsIcon, sicLp);

        qsSettingsLabel = new TextView(ctx);
        qsSettingsLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        qsSettingsLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        qsSettingsBtn.addView(qsSettingsLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        qsSettingsChevron = new ImageView(ctx);
        qsSettingsChevron.setAlpha(0.55f);
        qsSettingsBtn.addView(qsSettingsChevron, new LinearLayout.LayoutParams(dp(15), dp(15)));

        qsSettingsWrap.addView(qsSettingsBtn, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        qsSettingsUpdateBadge = UiKit.createUpdateBadge(ctx);
        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP | Gravity.END);
        badgeLp.topMargin = -dp(6);
        badgeLp.rightMargin = dp(10);
        qsSettingsWrap.addView(qsSettingsUpdateBadge, badgeLp);

        qsPanel.addView(qsSettingsWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(
                dp(286), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        panelLp.rightMargin = dp(16);
        qsOverlay.addView(qsPanel, panelLp);

        rootContainer.addView(qsOverlay, UiKit.matchParent());
    }

    private void buildFavoritesOverlay(FrameLayout rootContainer) {
        favOverlay = new FrameLayout(ctx);
        favOverlay.setVisibility(View.GONE);
        favOverlay.setClickable(true);
        favOverlay.setOnClickListener(v -> closeFavorites());

        favPanel = new LinearLayout(ctx);
        favPanel.setOrientation(LinearLayout.VERTICAL);
        favPanel.setPadding(dp(14), dp(14), dp(14), dp(14));
        favPanel.setElevation(dp(14));
        favPanel.setClickable(true);

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(4), 0, dp(2), dp(10));

        favHeaderTv = new TextView(ctx);
        favHeaderTv.setTypeface(Typeface.MONOSPACE);
        favHeaderTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        hdr.addView(favHeaderTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        favCloseBtn = UiKit.createCircleCloseButton(ctx, theme, 32, v -> closeFavorites());
        hdr.addView(favCloseBtn);
        favPanel.addView(hdr);

        ScrollView sv = new ScrollView(ctx);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);

        favListContainer = new LinearLayout(ctx);
        favListContainer.setOrientation(LinearLayout.VERTICAL);
        sv.addView(favListContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        favPanel.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(
                dp(294), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        panelLp.leftMargin = dp(16);
        favOverlay.addView(favPanel, panelLp);

        rootContainer.addView(favOverlay, UiKit.matchParent());
    }

    void applyInsets(int safeTopPx, int safeBottomPx) {
        FrameLayout.LayoutParams qsLp = (FrameLayout.LayoutParams) qsPanel.getLayoutParams();
        qsLp.topMargin = safeTopPx + dp(8);
        qsPanel.setLayoutParams(qsLp);

        FrameLayout.LayoutParams favLp = (FrameLayout.LayoutParams) favPanel.getLayoutParams();
        favLp.topMargin = safeTopPx + dp(8);
        favLp.bottomMargin = safeBottomPx + dp(20);
        favPanel.setLayoutParams(favLp);
    }

    void applyTheme() {
        favOverlay.setBackgroundColor(theme.scrim);
        favPanel.setBackground(ThemePalette.rounded(theme.surface, dp(28), dp(1), theme.border));
        favHeaderTv.setText(strings.get("favorites_header"));
        favHeaderTv.setTextColor(theme.muted);
        favCloseBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.CLOSE, theme.text, 14f));
        favCloseBtn.setBackground(ThemePalette.rippleOval(ThemePalette.oval(theme.surface2, 0, 0), theme.ripple));
        if (favOpen) refreshFavoritesPanel();

        String viewMode = host.getViewMode();
        boolean showHidden = host.isShowHidden();
        String sortBy = host.getSortBy();
        String sortDir = host.getSortDir();

        qsOverlay.setBackgroundColor(theme.scrim);
        qsPanel.setBackground(ThemePalette.rounded(theme.surface, dp(28), dp(1), theme.border));
        qsHeaderTv.setText(strings.get("qs_header"));
        qsHeaderTv.setTextColor(theme.muted);
        qsCloseBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.CLOSE, theme.text, 14f));
        qsCloseBtn.setBackground(ThemePalette.rippleOval(ThemePalette.oval(theme.surface2, 0, 0), theme.ripple));

        qsViewTile.setBackground(ThemePalette.rippleMask(ThemePalette.rounded(theme.invBg, dp(22), 0, 0), theme.ripple, dp(22)));
        qsViewIconIv.setImageDrawable(NFilesIcons.of(ctx, "list".equals(viewMode) ? NFilesIcons.LIST : NFilesIcons.GRID, theme.invText, 19f));
        qsViewCaptionTv.setText(strings.get("qs_view"));
        qsViewCaptionTv.setTextColor(theme.invText);
        qsViewValueTv.setTextColor(theme.invText);
        qsViewValueTv.setText(strings.get("list".equals(viewMode) ? "view_list" : "view_grid"));

        int hidBg = showHidden ? theme.invBg : theme.surface2;
        int hidFg = showHidden ? theme.invText : theme.text;
        qsHiddenTile.setBackground(ThemePalette.rippleMask(ThemePalette.rounded(hidBg, dp(22), 0, 0), theme.ripple, dp(22)));
        qsHiddenIconIv.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.EYE, hidFg, 18f));
        qsHiddenDot.setBackground(ThemePalette.oval(showHidden ? theme.accent : theme.border, 0, 0));
        qsHiddenCaptionTv.setText(strings.get("qs_hidden"));
        qsHiddenCaptionTv.setTextColor(hidFg);
        qsHiddenValueTv.setTextColor(hidFg);
        qsHiddenValueTv.setText(strings.get(showHidden ? "hidden_shown" : "hidden_hidden"));

        qsSortBox.setBackground(ThemePalette.rounded(theme.surface2, dp(22), 0, 0));
        qsSortTitleTv.setText(strings.get("qs_sort_by"));
        qsSortTitleTv.setTextColor(theme.muted);
        qsSortDirBtn.setText("asc".equals(sortDir) ? "↑ ASC" : "↓ DESC");
        qsSortDirBtn.setTextColor(theme.text);
        qsSortDirBtn.setBackground(ThemePalette.rippleMask(ThemePalette.rounded(theme.surface, dp(99), 0, 0), theme.ripple, dp(99)));
        qsSortSeg.setBackground(ThemePalette.rounded(theme.surface, dp(99), 0, 0));
        for (Map.Entry<String, TextView> e : sortButtons.entrySet()) {
            String key = e.getKey();
            boolean act = key.equals(sortBy);
            TextView b = e.getValue();
            b.setText(strings.get("sort_" + key));
            b.setTextColor(act ? theme.invText : theme.muted);
            b.setTypeface(null, act ? Typeface.BOLD : Typeface.NORMAL);
            b.setBackground(act ? ThemePalette.rounded(theme.invBg, dp(99), 0, 0) : null);
        }

        qsSettingsBtn.setBackground(ThemePalette.rippleMask(ThemePalette.rounded(theme.surface2, dp(99), 0, 0), theme.ripple, dp(99)));
        qsSettingsIcon.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.SETTINGS, theme.text, 16f));
        qsSettingsLabel.setText(strings.get("settings_btn"));
        qsSettingsLabel.setTextColor(theme.text);
        qsSettingsChevron.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.CHEVRON_RIGHT, theme.text, 15f));
        syncUpdateBadge(false);
    }

    void syncUpdateBadge(boolean animatePop) {
        UiKit.bindUpdateBadge(
                ctx, qsSettingsUpdateBadge, theme, theme.surface, host.isUpdateAvailable(), animatePop);
    }

    boolean isQsOpen() {
        return qsOpen;
    }

    boolean isFavOpen() {
        return favOpen;
    }

    void openQS() {
        if (qsOpen) return;
        if (favOpen) closeFavorites();
        host.onHideKeyboard();
        qsOpen = true;
        host.onSyncBackgroundBlur();
        UiKit.animateBubbleOpen(qsOverlay, qsPanel, () -> {
            qsPanel.setPivotX(qsPanel.getWidth() - dp(22));
            qsPanel.setPivotY(dp(22));
        });
    }

    void closeQS() {
        if (!qsOpen) return;
        qsOpen = false;
        host.onSyncBackgroundBlur();
        UiKit.animateBubbleClose(qsOverlay, qsPanel);
    }

    void openFavorites(View anchorBtn) {
        if (favOpen) return;
        if (qsOpen) closeQS();
        host.onHideKeyboard();
        favOpen = true;
        host.onSyncBackgroundBlur();
        refreshFavoritesPanel();
        UiKit.animateBubbleOpen(favOverlay, favPanel, () -> {
            float pivotX = Math.max(dp(22), anchorBtn.getX() + anchorBtn.getWidth() * 0.5f - dp(16));
            favPanel.setPivotX(pivotX);
            favPanel.setPivotY(dp(22));
        });
    }

    void closeFavorites() {
        if (!favOpen) return;
        favOpen = false;
        host.onSyncBackgroundBlur();
        UiKit.animateBubbleClose(favOverlay, favPanel);
    }

    void refreshFavoritesPanel() {
        favListContainer.removeAllViews();
        Set<String> favoritePaths = host.getFavoritePaths();
        String favHdr = strings.get("favorites_header");
        if (favoritePaths.isEmpty()) {
            favHeaderTv.setText(favHdr);
            renderEmptyFavoritesMessage();
            return;
        }
        favHeaderTv.setText(favHdr + " · " + favoritePaths.size());
        repo.resolveFavoritesAsync(favoritePaths, host.getVolumes(), items -> {
            if (!favOpen) return;
            favListContainer.removeAllViews();
            if (items.isEmpty()) {
                favHeaderTv.setText(favHdr);
                renderEmptyFavoritesMessage();
                return;
            }
            favHeaderTv.setText(favHdr + " · " + items.size());
            for (int i = 0; i < items.size(); i++) {
                final FileItem it = items.get(i);
                LinearLayout row = buildFavoriteRow(it);
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) rLp.topMargin = dp(7);
                favListContainer.addView(row, rLp);
            }
        });
    }

    private LinearLayout buildFavoriteRow(FileItem it) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(11), dp(10), dp(8), dp(10));
        row.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(theme.surface2, dp(18), 0, 0), theme.ripple, dp(18)));
        row.setOnClickListener(v -> {
            closeFavorites();
            if (it.isDir) {
                VolumeInfo vol = UiKit.findVolumeForPath(host.getVolumes(), it.path);
                host.onOpenFavoriteFolder(vol, it.path);
            } else {
                host.onOpenQuickPeek(it.path, true);
            }
        });

        FrameLayout iconBg = new FrameLayout(ctx);
        iconBg.setBackground(ThemePalette.oval(it.isDir ? theme.invBg : theme.surface, 0, 0));
        ImageView ico = new ImageView(ctx);
        ico.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.iconForType(it.type),
                it.isDir ? theme.invText : theme.text, 16f));
        iconBg.addView(ico, new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(dp(34), dp(34));
        ibLp.rightMargin = dp(10);
        row.addView(iconBg, ibLp);

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(ctx);
        name.setText(it.name);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setTextColor(theme.text);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(name);

        TextView sub = new TextView(ctx);
        sub.setText(it.isDir ? (strings.get("folder_tag") + " · " + it.relFolder) : (FileModels.formatSize(it.sizeBytes) + " · " + it.relFolder));
        sub.setTypeface(Typeface.MONOSPACE);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        sub.setTextColor(theme.muted);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(sub);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cLp.rightMargin = dp(6);
        row.addView(col, cLp);

        ImageView unstar = new ImageView(ctx);
        unstar.setScaleType(ImageView.ScaleType.CENTER);
        unstar.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.STAR_FILLED, theme.accentText, 15f));
        unstar.setBackground(ThemePalette.rippleOval(null, theme.ripple));
        unstar.setContentDescription(strings.get("fav_removed"));
        unstar.setOnClickListener(v -> host.onRemoveFavorite(it.path));
        row.addView(unstar, new LinearLayout.LayoutParams(dp(32), dp(32)));
        return row;
    }

    private void renderEmptyFavoritesMessage() {
        LinearLayout empty = new LinearLayout(ctx);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(16), dp(26), dp(16), dp(26));
        empty.setBackground(ThemePalette.rounded(theme.surface2, dp(22), 0, 0));

        ImageView starIv = new ImageView(ctx);
        starIv.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.STAR_OUTLINE, theme.muted, 26f));
        starIv.setAlpha(0.65f);
        empty.addView(starIv, new LinearLayout.LayoutParams(dp(26), dp(26)));

        TextView title = new TextView(ctx);
        title.setText(strings.get("no_favorites_title"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setTextColor(theme.text);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = dp(10);
        empty.addView(title, tLp);

        TextView hint = new TextView(ctx);
        hint.setText(strings.get("no_favorites_hint"));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        hint.setTextColor(theme.muted);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.topMargin = dp(4);
        empty.addView(hint, hLp);

        favListContainer.addView(empty, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private int dp(float v) {
        return ThemePalette.dp(ctx, v);
    }
}
