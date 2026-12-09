package com.nfiles.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.nfiles.app.FileModels.FileItem;
import com.nfiles.app.FileModels.VolumeInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 120 Hz ViewHolder-recycled BaseAdapter for the main NFiles explorer.
 * Combines Header, Hero Storage Widget, Category Pills, and either List or 2-column Grid
 * inside a single smooth native ListView with zero nested scrolling.
 */
public final class ExplorerAdapter extends BaseAdapter {

    public interface Callbacks {
        void onSwitchVolume(String volumeId);
        void onOpenStorageBreakdown();
        void onSelectCategory(String categoryId);
        void onBreadcrumbClick(String folderPath);
        void onItemClick(FileItem item);
        void onItemLongPress(FileItem item);
        void onQuickPeekClick(FileItem item);
        void onToggleSelectClick(FileItem item);
    }

    private static final int TYPE_HEADER = 0;
    private static final int TYPE_HERO = 1;
    private static final int TYPE_CATEGORIES = 2;
    private static final int TYPE_STATUS = 3;
    private static final int TYPE_LIST_ROW = 4;
    private static final int TYPE_GRID_PAIR = 5;
    private static final int TYPE_BREADCRUMBS = 6;

    private final Context ctx;
    private final ThemePalette theme;
    private final ThumbnailLoader thumbs;
    private final AppStrings strings;
    private final Callbacks cb;

    private List<VolumeInfo> volumes = Collections.emptyList();
    private VolumeInfo activeVolume;
    private String currentPath = "";
    private String pageTitle = "Files";
    private boolean isRoot = true;
    private boolean showLocation = false;
    private boolean loading = false;
    private String loadingLabel = "";
    private String searchQuery = "";
    private boolean gridMode = false;
    private boolean selectMode = false;
    private boolean animateBubblesOnce = false;
    private String highlightPath = null;
    private List<FileItem> items = Collections.emptyList();
    private Set<String> selectedPaths = new HashSet<>();
    private Set<String> pinnedPaths = new HashSet<>();

    // Flattened row descriptors for O(1) getViewType / getView
    private final List<RowSpec> rows = new ArrayList<>();

    private static final class RowSpec {
        final int type;
        final int itemIndex; // for LIST_ROW or left item of GRID_PAIR
        final int itemCount; // total items (for rounded group corners)

        RowSpec(int type, int itemIndex, int itemCount) {
            this.type = type;
            this.itemIndex = itemIndex;
            this.itemCount = itemCount;
        }
    }

    public ExplorerAdapter(Context ctx, ThemePalette theme, ThumbnailLoader thumbs, AppStrings strings, Callbacks cb) {
        this.ctx = ctx;
        this.theme = theme;
        this.thumbs = thumbs;
        this.strings = strings;
        this.cb = cb;
    }

    public void updateState(List<VolumeInfo> volumes,
                            VolumeInfo activeVolume,
                            String currentPath,
                            String pageTitle,
                            boolean isRoot,
                            boolean showLocation,
                            boolean loading,
                            String loadingLabel,
                            String searchQuery,
                            boolean gridMode,
                            boolean selectMode,
                            boolean triggerBubbleAnim,
                            String highlightPath,
                            List<FileItem> sortedItems,
                            Set<String> selectedPaths,
                            Set<String> pinnedPaths) {
        this.volumes = volumes != null ? volumes : Collections.emptyList();
        this.activeVolume = activeVolume;
        this.currentPath = currentPath != null ? currentPath : "";
        this.pageTitle = pageTitle != null ? pageTitle : strings.get("files_title");
        this.isRoot = isRoot;
        this.showLocation = showLocation;
        this.loading = loading;
        this.loadingLabel = loadingLabel != null ? loadingLabel : strings.get("loading_generic");
        this.searchQuery = searchQuery != null ? searchQuery : "";
        this.gridMode = gridMode;
        this.selectMode = selectMode;
        this.animateBubblesOnce = triggerBubbleAnim;
        this.highlightPath = highlightPath;
        this.items = sortedItems != null ? sortedItems : Collections.emptyList();
        this.selectedPaths = selectedPaths != null ? selectedPaths : Collections.emptySet();
        this.pinnedPaths = pinnedPaths != null ? pinnedPaths : Collections.emptySet();

        rebuildRows();
        notifyDataSetChanged();
    }

    private boolean shouldShowBreadcrumbs() {
        return !isRoot
                && !showLocation
                && activeVolume != null
                && currentPath.startsWith(activeVolume.rootPath)
                && currentPath.length() > activeVolume.rootPath.length();
    }

    private void rebuildRows() {
        rows.clear();
        if (activeVolume == null) return;
        rows.add(new RowSpec(TYPE_HEADER, -1, 0));
        if (isRoot) {
            rows.add(new RowSpec(TYPE_HERO, -1, 0));
            rows.add(new RowSpec(TYPE_CATEGORIES, -1, 0));
        } else if (shouldShowBreadcrumbs()) {
            rows.add(new RowSpec(TYPE_BREADCRUMBS, -1, 0));
        }
        if (loading || items.isEmpty()) {
            rows.add(new RowSpec(TYPE_STATUS, -1, 0));
        } else if (!gridMode) {
            int n = items.size();
            for (int i = 0; i < n; i++) {
                rows.add(new RowSpec(TYPE_LIST_ROW, i, n));
            }
        } else {
            int n = items.size();
            for (int i = 0; i < n; i += 2) {
                rows.add(new RowSpec(TYPE_GRID_PAIR, i, n));
            }
        }
    }

    public int findRowPositionForPath(String targetPath) {
        if (targetPath == null || targetPath.isEmpty()) return -1;
        for (int pos = 0; pos < rows.size(); pos++) {
            RowSpec spec = rows.get(pos);
            if (spec.type == TYPE_LIST_ROW) {
                if (targetPath.equals(items.get(spec.itemIndex).path)) return pos;
            } else if (spec.type == TYPE_GRID_PAIR) {
                if (targetPath.equals(items.get(spec.itemIndex).path)) return pos;
                if (spec.itemIndex + 1 < items.size()
                        && targetPath.equals(items.get(spec.itemIndex + 1).path)) {
                    return pos;
                }
            }
        }
        return -1;
    }

    @Override
    public int getCount() {
        return rows.size();
    }

    @Override
    public Object getItem(int position) {
        return rows.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public int getViewTypeCount() {
        return 7;
    }

    @Override
    public int getItemViewType(int position) {
        return rows.get(position).type;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        RowSpec spec = rows.get(position);
        switch (spec.type) {
            case TYPE_HEADER:
                return bindHeader(convertView);
            case TYPE_HERO:
                return bindHero(convertView);
            case TYPE_CATEGORIES:
                return bindCategories(convertView);
            case TYPE_BREADCRUMBS:
                return bindBreadcrumbs(convertView);
            case TYPE_STATUS:
                return bindStatus(convertView);
            case TYPE_LIST_ROW:
                return bindListRow(convertView, spec.itemIndex, spec.itemCount);
            case TYPE_GRID_PAIR:
                return bindGridPair(convertView, spec.itemIndex);
            default:
                return new View(ctx);
        }
    }

    // ============================================================
    // 0. HEADER (Title + Volume Switcher Pills)
    // ============================================================
    private static final class HeaderHolder {
        TextView serifTitle;
        DotMatrixView dotTitle;
        LinearLayout volumesRow;
    }

    private View bindHeader(View convertView) {
        HeaderHolder h;
        if (convertView == null) {
            LinearLayout root = new LinearLayout(ctx);
            root.setOrientation(LinearLayout.HORIZONTAL);
            root.setGravity(Gravity.BOTTOM);
            int padH = dp(20);
            root.setPadding(padH, dp(4), padH, dp(12));

            FrameLayout titleBox = new FrameLayout(ctx);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.rightMargin = dp(8);
            root.addView(titleBox, tlp);

            h = new HeaderHolder();
            h.serifTitle = new TextView(ctx);
            h.serifTitle.setTypeface(Typeface.SERIF);
            h.serifTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 33);
            h.serifTitle.setSingleLine(true);
            h.serifTitle.setEllipsize(TextUtils.TruncateAt.END);
            h.serifTitle.setIncludeFontPadding(false);
            titleBox.addView(h.serifTitle);

            h.dotTitle = new DotMatrixView(ctx);
            h.dotTitle.setPadding(0, dp(4), 0, dp(2));
            titleBox.addView(h.dotTitle);

            h.volumesRow = new LinearLayout(ctx);
            h.volumesRow.setOrientation(LinearLayout.HORIZONTAL);
            h.volumesRow.setGravity(Gravity.CENTER_VERTICAL);
            root.addView(h.volumesRow);

            root.setTag(h);
            convertView = root;
        } else {
            h = (HeaderHolder) convertView.getTag();
        }

        UiKit.bindNFilesTitle(h.serifTitle, h.dotTitle, pageTitle, theme);

        h.volumesRow.removeAllViews();
        for (int i = 0; i < volumes.size(); i++) {
            VolumeInfo v = volumes.get(i);
            boolean active = activeVolume != null && v.id.equals(activeVolume.id);
            TextView pill = new TextView(ctx);
            pill.setText(v.tag);
            pill.setTypeface(Typeface.MONOSPACE, active ? Typeface.BOLD : Typeface.NORMAL);
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            pill.setTextColor(active ? theme.invText : theme.muted);
            pill.setPadding(dp(11), dp(6), dp(11), dp(6));
            Drawable bg = active
                    ? ThemePalette.rounded(theme.invBg, dp(99), 0, 0)
                    : ThemePalette.rounded(theme.surface, dp(99), dp(1), theme.border);
            pill.setBackground(ThemePalette.rippleMask(bg, theme.ripple, dp(99)));
            pill.setOnClickListener(view -> cb.onSwitchVolume(v.id));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = dp(5);
            h.volumesRow.addView(pill, lp);
        }

        return convertView;
    }

    // ============================================================
    // 1. HERO STORAGE WIDGET (30-Dot Matrix + Clickable Accent Circle)
    // ============================================================
    private static final class HeroHolder {
        LinearLayout leftCard;
        TextView volLabel;
        TextView totalLabel;
        DotMatrixView usedDot;
        DotMatrixBarView dotBar;
        LinearLayout circleBtn;
        TextView usedTag;
        TextView pctText;
        TextView analyzeTag;
    }

    private View bindHero(View convertView) {
        HeroHolder h;
        if (convertView == null) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(dp(16), 0, dp(16), dp(14));
            row.setGravity(Gravity.CENTER_VERTICAL);

            h = new HeroHolder();
            h.leftCard = new LinearLayout(ctx);
            h.leftCard.setOrientation(LinearLayout.VERTICAL);
            h.leftCard.setPadding(dp(16), dp(14), dp(16), dp(14));
            LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, dp(118), 2f);
            leftLp.rightMargin = dp(10);
            row.addView(h.leftCard, leftLp);

            LinearLayout topMeta = new LinearLayout(ctx);
            topMeta.setOrientation(LinearLayout.HORIZONTAL);
            h.volLabel = new TextView(ctx);
            h.volLabel.setTypeface(Typeface.MONOSPACE);
            h.volLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
            h.volLabel.setSingleLine(true);
            h.volLabel.setEllipsize(TextUtils.TruncateAt.END);
            topMeta.addView(h.volLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            h.totalLabel = new TextView(ctx);
            h.totalLabel.setTypeface(Typeface.MONOSPACE);
            h.totalLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
            topMeta.addView(h.totalLabel);
            h.leftCard.addView(topMeta, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            h.usedDot = new DotMatrixView(ctx);
            LinearLayout.LayoutParams ndLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ndLp.topMargin = dp(11);
            ndLp.bottomMargin = dp(11);
            h.leftCard.addView(h.usedDot, ndLp);

            h.dotBar = new DotMatrixBarView(ctx);
            h.leftCard.addView(h.dotBar, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            // Right circular accent button (1:1 aspect ratio matching card height)
            h.circleBtn = new LinearLayout(ctx);
            h.circleBtn.setOrientation(LinearLayout.VERTICAL);
            h.circleBtn.setGravity(Gravity.CENTER);
            h.circleBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
            h.circleBtn.setOnClickListener(v -> cb.onOpenStorageBreakdown());
            LinearLayout.LayoutParams circleLp = new LinearLayout.LayoutParams(dp(118), dp(118));
            row.addView(h.circleBtn, circleLp);

            h.usedTag = new TextView(ctx);
            h.usedTag.setTypeface(Typeface.MONOSPACE);
            h.usedTag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
            h.usedTag.setAlpha(0.85f);
            h.usedTag.setGravity(Gravity.CENTER);
            h.usedTag.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            h.usedTag.setIncludeFontPadding(false);
            h.circleBtn.addView(h.usedTag, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            h.pctText = new TextView(ctx);
            h.pctText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 25);
            h.pctText.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            h.pctText.setGravity(Gravity.CENTER);
            h.pctText.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            h.pctText.setIncludeFontPadding(false);
            LinearLayout.LayoutParams pctLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pctLp.topMargin = dp(2);
            h.circleBtn.addView(h.pctText, pctLp);

            h.analyzeTag = new TextView(ctx);
            h.analyzeTag.setTypeface(Typeface.MONOSPACE);
            h.analyzeTag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f);
            h.analyzeTag.setAlpha(0.88f);
            h.analyzeTag.setGravity(Gravity.CENTER);
            h.analyzeTag.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            h.analyzeTag.setIncludeFontPadding(false);
            LinearLayout.LayoutParams anLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            anLp.topMargin = dp(3);
            h.circleBtn.addView(h.analyzeTag, anLp);

            row.setTag(h);
            convertView = row;
        } else {
            h = (HeroHolder) convertView.getTag();
        }

        h.leftCard.setBackground(ThemePalette.rounded(theme.surface, dp(26), dp(1), theme.border));
        h.volLabel.setText(activeVolume.shortLabel());
        h.volLabel.setTextColor(theme.muted);
        h.totalLabel.setText(FileModels.formatGB(activeVolume.totalBytes));
        h.totalLabel.setTextColor(theme.muted);
        h.usedDot.setConfig(FileModels.formatGB(activeVolume.usedBytes), theme.text, 3.1f, 1.25f);
        int pct = activeVolume.usedPercent();
        h.dotBar.setData(pct, theme.accent, theme.text, theme.surface2);

        h.circleBtn.setBackground(ThemePalette.rippleOval(ThemePalette.oval(theme.accent, 0, 0), theme.ripple));
        h.usedTag.setText(strings.get("used_label"));
        h.usedTag.setTextColor(theme.accentOn);
        h.pctText.setTextColor(theme.accentOn);
        h.pctText.setText(pct + "%");
        h.analyzeTag.setText(strings.get("analyze_label"));
        h.analyzeTag.setTextColor(theme.accentOn);

        return convertView;
    }

    // ============================================================
    // 2. CATEGORY PILLS
    // ============================================================
    private static final String[][] CATS = {
            {"images", String.valueOf(NFilesIcons.IMAGE)},
            {"videos", String.valueOf(NFilesIcons.VIDEO)},
            {"archives", String.valueOf(NFilesIcons.ARCHIVE)},
            {"docs", String.valueOf(NFilesIcons.DOC)}
    };

    private View bindCategories(View convertView) {
        HorizontalScrollView hsv;
        LinearLayout row;
        if (convertView == null) {
            hsv = new HorizontalScrollView(ctx);
            hsv.setHorizontalScrollBarEnabled(false);
            hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            hsv.setPadding(0, 0, 0, dp(14));

            row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(dp(16), dp(1), dp(16), dp(1));
            hsv.addView(row);
            hsv.setTag(row);
            convertView = hsv;
        } else {
            row = (LinearLayout) convertView.getTag();
        }

        row.removeAllViews();
        for (int i = 0; i < CATS.length; i++) {
            final String catId = CATS[i][0];
            final String label = strings.categoryLabel(catId);
            final int iconId = Integer.parseInt(CATS[i][1]);

            LinearLayout pill = new LinearLayout(ctx);
            pill.setOrientation(LinearLayout.HORIZONTAL);
            pill.setGravity(Gravity.CENTER_VERTICAL);
            pill.setPadding(dp(14), dp(10), dp(15), dp(10));
            pill.setBackground(ThemePalette.rippleMask(
                    ThemePalette.rounded(theme.surface, dp(99), dp(1), theme.border),
                    theme.ripple, dp(99)));
            pill.setOnClickListener(v -> cb.onSelectCategory(catId));

            ImageView iv = new ImageView(ctx);
            iv.setImageDrawable(NFilesIcons.of(ctx, iconId, theme.text, 17f));
            iv.setAlpha(0.84f);
            pill.addView(iv, new LinearLayout.LayoutParams(dp(17), dp(17)));

            TextView tv = new TextView(ctx);
            tv.setText(label);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            tv.setTextColor(theme.text);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.leftMargin = dp(8);
            pill.addView(tv, tlp);

            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) plp.leftMargin = dp(8);
            row.addView(pill, plp);
        }
        return convertView;
    }

    // ============================================================
    // 2B. NAVIGABLE SUBFOLDER BREADCRUMBS (INT › DCIM › Camera)
    // ============================================================
    private View bindBreadcrumbs(View convertView) {
        HorizontalScrollView hsv;
        LinearLayout row;
        if (convertView == null) {
            hsv = new HorizontalScrollView(ctx);
            hsv.setHorizontalScrollBarEnabled(false);
            hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            hsv.setPadding(0, 0, 0, dp(12));

            row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), 0, dp(16), 0);
            hsv.addView(row);
            hsv.setTag(row);
            convertView = hsv;
        } else {
            hsv = (HorizontalScrollView) convertView;
            row = (LinearLayout) convertView.getTag();
        }

        row.removeAllViews();
        if (activeVolume == null) return convertView;

        List<String> labels = new ArrayList<>();
        List<String> paths = new ArrayList<>();
        labels.add(activeVolume.tag);
        paths.add(activeVolume.rootPath);

        if (currentPath.startsWith(activeVolume.rootPath)
                && currentPath.length() > activeVolume.rootPath.length()) {
            String rel = currentPath.substring(activeVolume.rootPath.length());
            if (rel.startsWith("/")) rel = rel.substring(1);
            String[] parts = rel.split("/");
            StringBuilder acc = new StringBuilder(activeVolume.rootPath);
            for (String p : parts) {
                if (p == null || p.isEmpty()) continue;
                acc.append('/').append(p);
                labels.add(p);
                paths.add(acc.toString());
            }
        }

        int n = labels.size();
        for (int i = 0; i < n; i++) {
            final boolean isLast = (i == n - 1);
            final String targetPath = paths.get(i);

            if (i > 0) {
                TextView sep = new TextView(ctx);
                sep.setText("›");
                sep.setTypeface(Typeface.MONOSPACE);
                sep.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                sep.setTextColor(theme.muted);
                sep.setAlpha(0.6f);
                sep.setPadding(dp(5), 0, dp(5), 0);
                row.addView(sep);
            }

            TextView chip = new TextView(ctx);
            chip.setText(labels.get(i));
            chip.setTypeface(Typeface.MONOSPACE, isLast ? Typeface.BOLD : Typeface.NORMAL);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            chip.setSingleLine(true);
            chip.setPadding(dp(11), dp(6), dp(11), dp(6));

            if (isLast) {
                chip.setTextColor(theme.text);
                chip.setBackground(ThemePalette.rounded(theme.surface2, dp(99), 0, 0));
            } else {
                chip.setTextColor(theme.muted);
                chip.setBackground(ThemePalette.rippleMask(
                        ThemePalette.rounded(theme.surface, dp(99), dp(1), theme.border),
                        theme.ripple, dp(99)));
                chip.setOnClickListener(v -> cb.onBreadcrumbClick(targetPath));
            }
            row.addView(chip);
        }

        // Auto-scroll to show the deepest active folder segment
        final HorizontalScrollView scrollTarget = hsv;
        scrollTarget.post(() -> scrollTarget.fullScroll(View.FOCUS_RIGHT));
        return convertView;
    }

    // ============================================================
    // 3. LOADING / EMPTY STATUS CARD
    // ============================================================
    private static final class StatusHolder {
        LinearLayout card;
        ProgressBar spinner;
        TextView title;
        TextView subtitle;
    }

    private View bindStatus(View convertView) {
        StatusHolder h;
        if (convertView == null) {
            FrameLayout wrap = new FrameLayout(ctx);
            wrap.setPadding(dp(16), 0, dp(16), dp(14));

            h = new StatusHolder();
            h.card = new LinearLayout(ctx);
            h.card.setOrientation(LinearLayout.VERTICAL);
            h.card.setGravity(Gravity.CENTER);
            h.card.setPadding(dp(20), dp(40), dp(20), dp(40));

            h.spinner = new ProgressBar(ctx);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(34), dp(34));
            slp.bottomMargin = dp(12);
            h.card.addView(h.spinner, slp);

            h.title = new TextView(ctx);
            h.title.setTypeface(Typeface.MONOSPACE);
            h.title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            h.card.addView(h.title);

            h.subtitle = new TextView(ctx);
            h.subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            h.subtitle.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = dp(6);
            h.card.addView(h.subtitle, subLp);

            wrap.addView(h.card, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            wrap.setTag(h);
            convertView = wrap;
        } else {
            h = (StatusHolder) convertView.getTag();
        }

        h.card.setBackground(ThemePalette.rounded(theme.surface, dp(26), dp(1), theme.border));
        h.spinner.setIndeterminateTintList(ColorStateList.valueOf(theme.accent));
        h.title.setTextColor(theme.muted);
        h.subtitle.setTextColor(theme.muted);

        if (loading) {
            h.spinner.setVisibility(View.VISIBLE);
            h.title.setText(loadingLabel);
            h.subtitle.setVisibility(View.GONE);
        } else {
            h.spinner.setVisibility(View.GONE);
            h.subtitle.setVisibility(View.VISIBLE);
            if (!searchQuery.isEmpty()) {
                h.title.setText(strings.get("empty_search_title"));
                h.subtitle.setText(strings.fmt("empty_search_sub", searchQuery));
            } else {
                h.title.setText(strings.get("empty_dir_title"));
                h.subtitle.setText(strings.get("empty_dir_sub"));
            }
        }
        return convertView;
    }

    // ============================================================
    // 4. RECYCLED LIST ROW (Grouped Card Corners + Long-Press Selection)
    // ============================================================
    private static final class ListRowHolder {
        LinearLayout rowBox;
        View topDivider;
        FrameLayout iconBg;
        ImageView iconIv;
        ImageView thumbIv;
        FrameLayout videoBadge;
        TextView nameTv;
        ImageView pinDot;
        TextView subTv;
        ImageView eyeBtn;
        FrameLayout checkBtn;
        ImageView checkIv;
    }

    private FrameLayout createVideoBadge(int playDp) {
        FrameLayout badge = new FrameLayout(ctx);
        badge.setBackground(ThemePalette.oval(0xA6000000, 0, 0));
        ImageView play = new ImageView(ctx);
        play.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.PLAY, Color.WHITE, playDp));
        badge.addView(play, new FrameLayout.LayoutParams(dp(playDp), dp(playDp), Gravity.CENTER));
        badge.setVisibility(View.GONE);
        return badge;
    }

    private View bindListRow(View convertView, int index, int totalCount) {
        ListRowHolder h;
        if (convertView == null) {
            LinearLayout outer = new LinearLayout(ctx);
            outer.setOrientation(LinearLayout.VERTICAL);
            outer.setPadding(dp(16), 0, dp(16), 0);

            h = new ListRowHolder();
            h.topDivider = new View(ctx);
            outer.addView(h.topDivider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.75f))));

            h.rowBox = new LinearLayout(ctx);
            h.rowBox.setOrientation(LinearLayout.HORIZONTAL);
            h.rowBox.setGravity(Gravity.CENTER_VERTICAL);
            h.rowBox.setPadding(dp(15), dp(13), dp(14), dp(13));
            outer.addView(h.rowBox, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            h.iconBg = new FrameLayout(ctx);
            h.iconBg.setClipToOutline(true);
            h.iconIv = new ImageView(ctx);
            h.iconBg.addView(h.iconIv, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));

            h.thumbIv = new ImageView(ctx);
            h.thumbIv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            h.thumbIv.setVisibility(View.GONE);
            h.iconBg.addView(h.thumbIv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            h.videoBadge = createVideoBadge(10);
            h.iconBg.addView(h.videoBadge, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));

            LinearLayout.LayoutParams bgLp = new LinearLayout.LayoutParams(dp(42), dp(42));
            bgLp.rightMargin = dp(13);
            h.rowBox.addView(h.iconBg, bgLp);

            LinearLayout textCol = new LinearLayout(ctx);
            textCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tcLp.rightMargin = dp(8);
            h.rowBox.addView(textCol, tcLp);

            LinearLayout nameRow = new LinearLayout(ctx);
            nameRow.setOrientation(LinearLayout.HORIZONTAL);
            nameRow.setGravity(Gravity.CENTER_VERTICAL);

            h.nameTv = new TextView(ctx);
            h.nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.2f);
            h.nameTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            h.nameTv.setSingleLine(true);
            h.nameTv.setEllipsize(TextUtils.TruncateAt.END);
            nameRow.addView(h.nameTv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            h.pinDot = new ImageView(ctx);
            LinearLayout.LayoutParams pinLp = new LinearLayout.LayoutParams(dp(11), dp(11));
            pinLp.leftMargin = dp(6);
            nameRow.addView(h.pinDot, pinLp);
            textCol.addView(nameRow);

            h.subTv = new TextView(ctx);
            h.subTv.setTypeface(Typeface.MONOSPACE);
            h.subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.2f);
            h.subTv.setSingleLine(true);
            h.subTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = dp(2);
            textCol.addView(h.subTv, subLp);

            // Right control slot: Quick Peek Three-Dots OR Selection Bubble (never both)
            h.eyeBtn = new ImageView(ctx);
            h.eyeBtn.setScaleType(ImageView.ScaleType.CENTER);
            h.rowBox.addView(h.eyeBtn, new LinearLayout.LayoutParams(dp(36), dp(36)));

            h.checkBtn = new FrameLayout(ctx);
            h.checkIv = new ImageView(ctx);
            h.checkBtn.addView(h.checkIv, new FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER));
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(dp(24), dp(24));
            cLp.leftMargin = dp(6);
            cLp.rightMargin = dp(6);
            h.rowBox.addView(h.checkBtn, cLp);

            outer.setTag(h);
            convertView = outer;
        } else {
            h = (ListRowHolder) convertView.getTag();
        }

        final FileItem item = items.get(index);
        boolean isFirst = (index == 0);
        boolean isLast = (index == totalCount - 1);
        boolean isSel = selectedPaths.contains(item.path);
        boolean isHl = highlightPath != null && highlightPath.equals(item.path);
        boolean isFav = pinnedPaths.contains(item.path);

        float rTop = isFirst ? dp(26) : 0f;
        float rBot = isLast ? dp(26) : 0f;
        int fill = (isSel || isHl) ? theme.surface2 : theme.surface;
        int strokeW = isHl ? dp(2) : 0;
        int strokeC = isHl ? theme.accent : 0;

        h.topDivider.setVisibility(isFirst ? View.GONE : View.VISIBLE);
        h.topDivider.setBackgroundColor(theme.divider);

        h.rowBox.setBackground(ThemePalette.rippleMaskCorners(
                ThemePalette.roundedCorners(fill, rTop, rBot, strokeW, strokeC),
                theme.ripple, rTop, rBot));

        bindItemIconAndThumb(h.iconBg, h.iconIv, h.thumbIv, h.videoBadge, item, 12, 52);

        h.nameTv.setText(item.name);
        h.nameTv.setTextColor(isHl ? theme.accentText : theme.text);

        if (isFav) {
            h.pinDot.setVisibility(View.VISIBLE);
            h.pinDot.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.STAR_FILLED, theme.accentText, 11f));
        } else {
            h.pinDot.setVisibility(View.GONE);
        }

        String metaBase = item.isDir
                ? strings.get("folder_tag")
                : ((item.ext.isEmpty() ? strings.get("file_tag") : item.ext) + " · " + FileModels.formatSize(item.sizeBytes));
        String sub = showLocation
                ? (metaBase + " · " + (item.relFolder != null ? item.relFolder : "/"))
                : (metaBase + " · " + item.dateText);
        h.subTv.setText(sub);
        h.subTv.setTextColor(theme.muted);

        bindRightActionSlot(h.eyeBtn, h.checkBtn, h.checkIv, item, isSel, 18f);

        h.rowBox.setOnClickListener(v -> cb.onItemClick(item));
        h.rowBox.setOnLongClickListener(v -> {
            cb.onItemLongPress(item);
            return true;
        });

        return convertView;
    }

    // ============================================================
    // 5. RECYCLED 2-COLUMN GRID PAIR
    // ============================================================
    private static final class GridCardHolder {
        LinearLayout card;
        FrameLayout iconBg;
        ImageView iconIv;
        ImageView thumbIv;
        FrameLayout videoBadge;
        ImageView eyeBtn;
        FrameLayout checkBtn;
        ImageView checkIv;
        TextView nameTv;
        TextView subTv;
    }

    private static final class GridPairHolder {
        GridCardHolder left;
        GridCardHolder right;
    }

    private GridCardHolder createGridCard() {
        GridCardHolder g = new GridCardHolder();
        g.card = new LinearLayout(ctx);
        g.card.setOrientation(LinearLayout.VERTICAL);
        g.card.setPadding(dp(14), dp(14), dp(14), dp(14));

        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        g.iconBg = new FrameLayout(ctx);
        g.iconBg.setClipToOutline(true);
        g.iconIv = new ImageView(ctx);
        g.iconBg.addView(g.iconIv, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));

        g.thumbIv = new ImageView(ctx);
        g.thumbIv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        g.thumbIv.setVisibility(View.GONE);
        g.iconBg.addView(g.thumbIv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        g.videoBadge = createVideoBadge(11);
        g.iconBg.addView(g.videoBadge, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));

        top.addView(g.iconBg, new LinearLayout.LayoutParams(dp(46), dp(46)));

        View spacer = new View(ctx);
        top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        g.eyeBtn = new ImageView(ctx);
        g.eyeBtn.setScaleType(ImageView.ScaleType.CENTER);
        top.addView(g.eyeBtn, new LinearLayout.LayoutParams(dp(32), dp(32)));

        g.checkBtn = new FrameLayout(ctx);
        g.checkIv = new ImageView(ctx);
        g.checkBtn.addView(g.checkIv, new FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER));
        top.addView(g.checkBtn, new LinearLayout.LayoutParams(dp(24), dp(24)));

        g.card.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View vSpacer = new View(ctx);
        g.card.addView(vSpacer, new LinearLayout.LayoutParams(1, 0, 1f));

        g.nameTv = new TextView(ctx);
        g.nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        g.nameTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        g.nameTv.setSingleLine(true);
        g.nameTv.setEllipsize(TextUtils.TruncateAt.END);
        g.card.addView(g.nameTv);

        g.subTv = new TextView(ctx);
        g.subTv.setTypeface(Typeface.MONOSPACE);
        g.subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        g.subTv.setSingleLine(true);
        g.subTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(2);
        g.card.addView(g.subTv, slp);

        return g;
    }

    private View bindGridPair(View convertView, int leftIndex) {
        GridPairHolder h;
        if (convertView == null) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(dp(16), 0, dp(16), dp(10));

            h = new GridPairHolder();
            h.left = createGridCard();
            h.right = createGridCard();

            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(0, dp(132), 1f);
            lLp.rightMargin = dp(5);
            row.addView(h.left.card, lLp);

            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, dp(132), 1f);
            rLp.leftMargin = dp(5);
            row.addView(h.right.card, rLp);

            row.setTag(h);
            convertView = row;
        } else {
            h = (GridPairHolder) convertView.getTag();
        }

        bindGridCard(h.left, items.get(leftIndex));
        if (leftIndex + 1 < items.size()) {
            h.right.card.setVisibility(View.VISIBLE);
            bindGridCard(h.right, items.get(leftIndex + 1));
        } else {
            h.right.card.setVisibility(View.INVISIBLE);
            h.right.thumbIv.setTag(null);
            h.right.thumbIv.setImageDrawable(null);
            h.right.card.setOnClickListener(null);
            h.right.card.setOnLongClickListener(null);
        }
        return convertView;
    }

    private void bindGridCard(GridCardHolder g, final FileItem item) {
        boolean isSel = selectedPaths.contains(item.path);
        boolean isHl = highlightPath != null && highlightPath.equals(item.path);

        int strokeW = (isSel || isHl) ? dp(2) : dp(1);
        int strokeC = (isSel || isHl) ? theme.accent : theme.border;
        int fill = isHl ? theme.surface2 : theme.surface;
        g.card.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(fill, dp(24), strokeW, strokeC),
                theme.ripple, dp(24)));

        bindItemIconAndThumb(g.iconBg, g.iconIv, g.thumbIv, g.videoBadge, item, 14, 64);

        g.nameTv.setText(item.name);
        g.nameTv.setTextColor(isHl ? theme.accentText : theme.text);

        String sub = showLocation
                ? (item.relFolder != null ? item.relFolder : "/")
                : (item.isDir ? strings.get("folder_tag") : FileModels.formatSize(item.sizeBytes));
        g.subTv.setText(sub);
        g.subTv.setTextColor(theme.muted);

        bindRightActionSlot(g.eyeBtn, g.checkBtn, g.checkIv, item, isSel, 17f);

        g.card.setOnClickListener(v -> cb.onItemClick(item));
        g.card.setOnLongClickListener(v -> {
            cb.onItemLongPress(item);
            return true;
        });
    }

    private void bindItemIconAndThumb(FrameLayout iconBg, ImageView iconIv, ImageView thumbIv,
                                      FrameLayout videoBadge, FileItem item, int cornerDp, int thumbSizeDp) {
        boolean hasThumb = ThumbnailLoader.isThumbnailSupported(item);
        if (hasThumb) {
            iconBg.setBackground(ThemePalette.rounded(theme.surface2, dp(cornerDp), 0, 0));
        } else {
            iconBg.setBackground(ThemePalette.oval(item.isDir ? theme.invBg : theme.surface2, 0, 0));
        }
        iconIv.setImageDrawable(NFilesIcons.of(
                ctx, NFilesIcons.iconForType(item.type),
                item.isDir ? theme.invText : theme.text, 19f));
        thumbs.bind(thumbIv, iconIv, videoBadge, item, dp(thumbSizeDp));
    }

    private void bindRightActionSlot(ImageView eyeBtn, FrameLayout checkBtn, ImageView checkIv,
                                     FileItem item, boolean isSel, float dotsSizeDp) {
        if (!selectMode) {
            eyeBtn.setVisibility(View.VISIBLE);
            checkBtn.setVisibility(View.GONE);
            eyeBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.THREE_DOTS, theme.muted, dotsSizeDp));
            eyeBtn.setBackground(ThemePalette.rippleOval(null, theme.ripple));
            eyeBtn.setOnClickListener(v -> cb.onQuickPeekClick(item));
        } else {
            eyeBtn.setVisibility(View.GONE);
            checkBtn.setVisibility(View.VISIBLE);
            bindCheckBubble(checkBtn, checkIv, isSel);
            checkBtn.setOnClickListener(v -> cb.onToggleSelectClick(item));
        }
    }

    private void bindCheckBubble(FrameLayout bubble, ImageView checkIv, boolean isSel) {
        if (isSel) {
            bubble.setBackground(ThemePalette.oval(theme.accent, 0, 0));
            checkIv.setVisibility(View.VISIBLE);
            checkIv.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.CHECK, theme.accentOn, 13f));
        } else {
            bubble.setBackground(ThemePalette.oval(Color.TRANSPARENT, dp(1.5f), theme.muted));
            checkIv.setVisibility(View.GONE);
        }
        if (animateBubblesOnce) {
            bubble.setScaleX(0.45f);
            bubble.setScaleY(0.45f);
            bubble.setAlpha(0f);
            bubble.animate()
                    .scaleX(1f).scaleY(1f).alpha(1f)
                    .setDuration(190)
                    .setInterpolator(new OvershootInterpolator(1.4f))
                    .start();
        } else {
            bubble.setScaleX(1f);
            bubble.setScaleY(1f);
            bubble.setAlpha(1f);
        }
    }

    public void clearBubbleAnimFlag() {
        animateBubblesOnce = false;
    }

    private int dp(float v) {
        return ThemePalette.dp(ctx, v);
    }
}
