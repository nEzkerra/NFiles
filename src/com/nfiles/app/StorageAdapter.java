package com.nfiles.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.nfiles.app.FileModels.FileItem;
import com.nfiles.app.FileModels.StorageReport;
import com.nfiles.app.FileModels.VolumeInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 120 Hz ViewHolder-recycled adapter for the NFiles Storage Breakdown screen:
 * Interactive Accent-Shades Pie Chart + full list of files sorted largest-first.
 */
public final class StorageAdapter extends BaseAdapter {

    public interface Callbacks {
        void onBackClick();
        void onSliceSelected(int sliceIndex);
        void onFileClick(FileItem item);
    }

    private static final int TYPE_HEADER_PIE = 0;
    private static final int TYPE_STATUS = 1;
    private static final int TYPE_FILE_ROW = 2;
    private static final int MAX_INDIVIDUAL_SLICES = 5;

    private final Context ctx;
    private final ThemePalette theme;
    private final AppStrings strings;
    private final Callbacks cb;

    private VolumeInfo volume;
    private boolean loading = true;
    private StorageReport report = new StorageReport(0, 0L, null);
    private int activePieIndex = 0;
    private boolean animatePie = false;
    private final List<PieChartView.Slice> slices = new ArrayList<>();

    public StorageAdapter(Context ctx, ThemePalette theme, AppStrings strings, Callbacks cb) {
        this.ctx = ctx;
        this.theme = theme;
        this.strings = strings;
        this.cb = cb;
    }

    public void update(VolumeInfo volume, boolean loading, StorageReport report, int activePieIndex, boolean animatePie) {
        this.volume = volume;
        this.loading = loading;
        this.report = report != null ? report : new StorageReport(0, 0L, null);
        this.activePieIndex = activePieIndex;
        this.animatePie = animatePie;
        rebuildSlices();
        notifyDataSetChanged();
    }

    private void rebuildSlices() {
        slices.clear();
        if (loading || report == null) return;
        int[] shades = theme.accentShades;
        List<FileItem> files = report.files;
        int topN = Math.min(files.size(), MAX_INDIVIDUAL_SLICES);
        long topSum = 0L;
        for (int i = 0; i < topN; i++) {
            FileItem f = files.get(i);
            topSum += f.sizeBytes;
            String ext = f.ext.isEmpty() ? strings.get("file_tag") : f.ext;
            slices.add(new PieChartView.Slice(
                    f.name,
                    (f.relFolder != null ? f.relFolder : "/") + " · " + ext,
                    f.sizeBytes,
                    shades[Math.min(i, shades.length - 1)]
            ));
        }
        long totalBytes = Math.max(0L, report.totalBytes);
        long restBytes = Math.max(0L, totalBytes - topSum);
        int restCount = Math.max(0, report.totalCount - topN);
        if (restCount > 0 && restBytes > 0L) {
            slices.add(new PieChartView.Slice(
                    strings.fmt("storage_others", restCount),
                    strings.get("storage_others_sub"),
                    restBytes,
                    shades[shades.length - 1]
            ));
        }
        if (activePieIndex >= slices.size()) activePieIndex = 0;
    }

    @Override
    public int getCount() {
        if (volume == null) return 0;
        if (loading || report.files.isEmpty()) return 2; // header + status
        return 1 + report.files.size();
    }

    @Override
    public Object getItem(int position) {
        return position;
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public int getViewTypeCount() {
        return 3;
    }

    @Override
    public int getItemViewType(int position) {
        if (position == 0) return TYPE_HEADER_PIE;
        if (loading || report.files.isEmpty()) return TYPE_STATUS;
        return TYPE_FILE_ROW;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        int type = getItemViewType(position);
        if (type == TYPE_HEADER_PIE) return bindHeader(convertView);
        if (type == TYPE_STATUS) return bindStatus(convertView);
        return bindFileRow(convertView, position - 1);
    }

    // ============================================================
    // 0. HEADER + PIE CHART CARD
    // ============================================================
    private static final class HeaderHolder {
        ImageView backBtn;
        TextView volMeta;
        TextView serifTitle;
        DotMatrixView dotTitle;
        TextView countTv;
        LinearLayout pieCard;
        TextView pieLeftHdr;
        TextView pieTotalHdr;
        PieChartView pieView;
        LinearLayout sliceBox;
        View sliceDot;
        TextView sliceName;
        TextView sliceSub;
        TextView slicePct;
        TextView sliceSize;
        LinearLayout listHdrRow;
        TextView listHdrLeft;
        TextView listHdrRight;
    }

    private View bindHeader(View convertView) {
        HeaderHolder h;
        if (convertView == null) {
            LinearLayout root = new LinearLayout(ctx);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(dp(16), dp(8), dp(16), dp(8));

            h = new HeaderHolder();

            // Top row: back + vol usage
            LinearLayout topBar = new LinearLayout(ctx);
            topBar.setOrientation(LinearLayout.HORIZONTAL);
            topBar.setGravity(Gravity.CENTER_VERTICAL);
            h.backBtn = new ImageView(ctx);
            h.backBtn.setScaleType(ImageView.ScaleType.CENTER);
            h.backBtn.setOnClickListener(v -> cb.onBackClick());
            topBar.addView(h.backBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));

            View sp = new View(ctx);
            topBar.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));

            h.volMeta = new TextView(ctx);
            h.volMeta.setTypeface(Typeface.MONOSPACE);
            h.volMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            topBar.addView(h.volMeta);
            root.addView(topBar, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            // Title row
            LinearLayout titleRow = new LinearLayout(ctx);
            titleRow.setOrientation(LinearLayout.HORIZONTAL);
            titleRow.setGravity(Gravity.BOTTOM);
            titleRow.setPadding(dp(4), dp(14), dp(4), dp(14));

            FrameLayout titleBox = new FrameLayout(ctx);
            h.serifTitle = new TextView(ctx);
            h.serifTitle.setTypeface(Typeface.SERIF);
            h.serifTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 33);
            h.serifTitle.setIncludeFontPadding(false);
            titleBox.addView(h.serifTitle);

            h.dotTitle = new DotMatrixView(ctx);
            h.dotTitle.setPadding(0, dp(4), 0, dp(2));
            titleBox.addView(h.dotTitle);

            titleRow.addView(titleBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            h.countTv = new TextView(ctx);
            h.countTv.setTypeface(Typeface.MONOSPACE);
            h.countTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            titleRow.addView(h.countTv);
            root.addView(titleRow);

            // Pie card (hidden while loading)
            h.pieCard = new LinearLayout(ctx);
            h.pieCard.setOrientation(LinearLayout.VERTICAL);
            h.pieCard.setPadding(dp(16), dp(16), dp(16), dp(16));

            LinearLayout pieHdr = new LinearLayout(ctx);
            pieHdr.setOrientation(LinearLayout.HORIZONTAL);
            h.pieLeftHdr = new TextView(ctx);
            h.pieLeftHdr.setTypeface(Typeface.MONOSPACE);
            h.pieLeftHdr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            pieHdr.addView(h.pieLeftHdr, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            h.pieTotalHdr = new TextView(ctx);
            h.pieTotalHdr.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            h.pieTotalHdr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            pieHdr.addView(h.pieTotalHdr);
            h.pieCard.addView(pieHdr);

            h.pieView = new PieChartView(ctx);
            h.pieView.setOnSliceSelectedListener(cb::onSliceSelected);
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(dp(210), dp(210));
            pLp.gravity = Gravity.CENTER_HORIZONTAL;
            pLp.topMargin = dp(8);
            pLp.bottomMargin = dp(8);
            h.pieCard.addView(h.pieView, pLp);

            // Active slice summary pill
            h.sliceBox = new LinearLayout(ctx);
            h.sliceBox.setOrientation(LinearLayout.HORIZONTAL);
            h.sliceBox.setGravity(Gravity.CENTER_VERTICAL);
            h.sliceBox.setPadding(dp(13), dp(12), dp(13), dp(12));

            h.sliceDot = new View(ctx);
            LinearLayout.LayoutParams sdLp = new LinearLayout.LayoutParams(dp(14), dp(14));
            sdLp.rightMargin = dp(10);
            h.sliceBox.addView(h.sliceDot, sdLp);

            LinearLayout sText = new LinearLayout(ctx);
            sText.setOrientation(LinearLayout.VERTICAL);
            h.sliceName = new TextView(ctx);
            h.sliceName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            h.sliceName.setTypeface(Typeface.DEFAULT_BOLD);
            h.sliceName.setSingleLine(true);
            h.sliceName.setEllipsize(TextUtils.TruncateAt.END);
            sText.addView(h.sliceName);

            h.sliceSub = new TextView(ctx);
            h.sliceSub.setTypeface(Typeface.MONOSPACE);
            h.sliceSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            h.sliceSub.setSingleLine(true);
            h.sliceSub.setEllipsize(TextUtils.TruncateAt.END);
            sText.addView(h.sliceSub);
            LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            stLp.rightMargin = dp(8);
            h.sliceBox.addView(sText, stLp);

            LinearLayout sRight = new LinearLayout(ctx);
            sRight.setOrientation(LinearLayout.VERTICAL);
            sRight.setGravity(Gravity.END);
            h.slicePct = new TextView(ctx);
            h.slicePct.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            h.slicePct.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            sRight.addView(h.slicePct);

            h.sliceSize = new TextView(ctx);
            h.sliceSize.setTypeface(Typeface.MONOSPACE);
            h.sliceSize.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            sRight.addView(h.sliceSize);
            h.sliceBox.addView(sRight);

            h.pieCard.addView(h.sliceBox, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            root.addView(h.pieCard, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            // Section header above list
            h.listHdrRow = new LinearLayout(ctx);
            h.listHdrRow.setOrientation(LinearLayout.HORIZONTAL);
            h.listHdrRow.setPadding(dp(4), dp(16), dp(4), dp(4));
            h.listHdrLeft = new TextView(ctx);
            h.listHdrLeft.setTypeface(Typeface.MONOSPACE);
            h.listHdrLeft.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            h.listHdrRow.addView(h.listHdrLeft, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            h.listHdrRight = new TextView(ctx);
            h.listHdrRight.setTypeface(Typeface.MONOSPACE);
            h.listHdrRight.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            h.listHdrRight.setText("DESC ↓");
            h.listHdrRow.addView(h.listHdrRight);
            root.addView(h.listHdrRow);

            root.setTag(h);
            convertView = root;
        } else {
            h = (HeaderHolder) convertView.getTag();
        }

        h.backBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.BACK, theme.text, 18f));
        h.backBtn.setBackground(ThemePalette.rippleOval(
                ThemePalette.oval(theme.surface, dp(1), theme.border), theme.ripple));

        h.volMeta.setText(volume.tag + " · " + FileModels.formatGB(volume.usedBytes) + " / " + FileModels.formatGB(volume.totalBytes));
        h.volMeta.setTextColor(theme.muted);

        UiKit.bindNFilesTitle(h.serifTitle, h.dotTitle, strings.get("storage_title"), theme);

        h.countTv.setTextColor(theme.muted);
        h.countTv.setText(loading ? strings.get("scanning_label") : strings.fmt("files_count", report.totalCount));

        if (loading) {
            h.pieCard.setVisibility(View.GONE);
            h.listHdrRow.setVisibility(View.GONE);
        } else {
            h.pieCard.setVisibility(View.VISIBLE);
            h.listHdrRow.setVisibility(View.VISIBLE);
            h.pieCard.setBackground(ThemePalette.rounded(theme.surface, dp(28), dp(1), theme.border));
            h.pieLeftHdr.setText(strings.get("storage_dist_title"));
            h.pieLeftHdr.setTextColor(theme.muted);
            h.pieTotalHdr.setTextColor(theme.text);
            h.pieTotalHdr.setText(FileModels.formatSize(report.totalBytes));

            h.pieView.setData(slices, report.totalBytes, activePieIndex, theme.surface, theme.surface2, animatePie);
            animatePie = false;

            if (!slices.isEmpty() && activePieIndex < slices.size()) {
                PieChartView.Slice sl = slices.get(activePieIndex);
                h.sliceBox.setVisibility(View.VISIBLE);
                h.sliceBox.setBackground(ThemePalette.rounded(theme.surface2, dp(18), 0, 0));
                h.sliceDot.setBackground(ThemePalette.oval(sl.color, 0, 0));
                h.sliceName.setText(sl.label);
                h.sliceName.setTextColor(theme.text);
                h.sliceSub.setText(sl.subtitle);
                h.sliceSub.setTextColor(theme.muted);
                double pct = report.totalBytes > 0L ? (sl.sizeBytes * 100.0) / report.totalBytes : 0.0;
                h.slicePct.setText(String.format(Locale.US, "%.1f%%", pct));
                h.slicePct.setTextColor(theme.accentText);
                h.sliceSize.setText(FileModels.formatSize(sl.sizeBytes));
                h.sliceSize.setTextColor(theme.muted);
            } else {
                h.sliceBox.setVisibility(View.GONE);
            }

            h.listHdrLeft.setText(strings.get("storage_all_files"));
            h.listHdrLeft.setTextColor(theme.muted);
            h.listHdrRight.setTextColor(theme.muted);
        }

        return convertView;
    }

    // ============================================================
    // 1. LOADING / EMPTY STATUS
    // ============================================================
    private static final class StatusHolder {
        LinearLayout card;
        ProgressBar spinner;
        TextView text;
    }

    private View bindStatus(View convertView) {
        StatusHolder h;
        if (convertView == null) {
            FrameLayout wrap = new FrameLayout(ctx);
            wrap.setPadding(dp(16), dp(4), dp(16), dp(16));

            h = new StatusHolder();
            h.card = new LinearLayout(ctx);
            h.card.setOrientation(LinearLayout.VERTICAL);
            h.card.setGravity(Gravity.CENTER);
            h.card.setPadding(dp(20), dp(42), dp(20), dp(42));

            h.spinner = new ProgressBar(ctx);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(36), dp(36));
            slp.bottomMargin = dp(14);
            h.card.addView(h.spinner, slp);

            h.text = new TextView(ctx);
            h.text.setTypeface(Typeface.MONOSPACE);
            h.text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            h.card.addView(h.text);

            wrap.addView(h.card, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            wrap.setTag(h);
            convertView = wrap;
        } else {
            h = (StatusHolder) convertView.getTag();
        }

        h.card.setBackground(ThemePalette.rounded(theme.surface, dp(28), dp(1), theme.border));
        h.spinner.setIndeterminateTintList(ColorStateList.valueOf(theme.accent));
        h.text.setTextColor(theme.muted);
        if (loading) {
            h.spinner.setVisibility(View.VISIBLE);
            h.text.setText(strings.get("storage_analyzing"));
        } else {
            h.spinner.setVisibility(View.GONE);
            h.text.setText(strings.get("storage_empty"));
        }
        return convertView;
    }

    // ============================================================
    // 2. RECYCLED FILE ROW (Sorted Largest -> Smallest)
    // ============================================================
    private static final class FileRowHolder {
        View topDivider;
        LinearLayout rowBox;
        View shadeDot;
        TextView nameTv;
        TextView subTv;
        TextView sizeTv;
        TextView pctTv;
    }

    private View bindFileRow(View convertView, int fileIndex) {
        FileRowHolder h;
        if (convertView == null) {
            LinearLayout outer = new LinearLayout(ctx);
            outer.setOrientation(LinearLayout.VERTICAL);
            outer.setPadding(dp(16), 0, dp(16), 0);

            h = new FileRowHolder();
            h.topDivider = new View(ctx);
            outer.addView(h.topDivider, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.75f))));

            h.rowBox = new LinearLayout(ctx);
            h.rowBox.setOrientation(LinearLayout.HORIZONTAL);
            h.rowBox.setGravity(Gravity.CENTER_VERTICAL);
            h.rowBox.setPadding(dp(16), dp(13), dp(16), dp(13));
            outer.addView(h.rowBox, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            h.shadeDot = new View(ctx);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(12), dp(12));
            dlp.rightMargin = dp(13);
            h.rowBox.addView(h.shadeDot, dlp);

            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            h.nameTv = new TextView(ctx);
            h.nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.8f);
            h.nameTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            h.nameTv.setSingleLine(true);
            h.nameTv.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(h.nameTv);

            h.subTv = new TextView(ctx);
            h.subTv.setTypeface(Typeface.MONOSPACE);
            h.subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            h.subTv.setSingleLine(true);
            h.subTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(2);
            col.addView(h.subTv, slp);

            LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            colLp.rightMargin = dp(10);
            h.rowBox.addView(col, colLp);

            LinearLayout rightCol = new LinearLayout(ctx);
            rightCol.setOrientation(LinearLayout.VERTICAL);
            rightCol.setGravity(Gravity.END);
            h.sizeTv = new TextView(ctx);
            h.sizeTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            h.sizeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            rightCol.addView(h.sizeTv);

            h.pctTv = new TextView(ctx);
            h.pctTv.setTypeface(Typeface.MONOSPACE);
            h.pctTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            rightCol.addView(h.pctTv);

            h.rowBox.addView(rightCol);
            outer.setTag(h);
            convertView = outer;
        } else {
            h = (FileRowHolder) convertView.getTag();
        }

        final FileItem f = report.files.get(fileIndex);
        int totalFiles = report.files.size();
        boolean isFirst = (fileIndex == 0);
        boolean isLast = (fileIndex == totalFiles - 1);
        int[] shades = theme.accentShades;
        int shadeColor = shades[Math.min(fileIndex, shades.length - 1)];

        boolean isHl = (fileIndex < MAX_INDIVIDUAL_SLICES && activePieIndex == fileIndex)
                || (fileIndex >= MAX_INDIVIDUAL_SLICES && activePieIndex == MAX_INDIVIDUAL_SLICES);

        h.topDivider.setVisibility(isFirst ? View.GONE : View.VISIBLE);
        h.topDivider.setBackgroundColor(theme.divider);

        float rTop = isFirst ? dp(26) : 0f;
        float rBot = isLast ? dp(26) : 0f;
        h.rowBox.setBackground(ThemePalette.rippleMaskCorners(
                ThemePalette.roundedCorners(isHl ? theme.surface2 : theme.surface, rTop, rBot, 0, 0),
                theme.ripple, rTop, rBot));

        h.shadeDot.setBackground(ThemePalette.oval(shadeColor, 0, 0));
        h.nameTv.setText(f.name);
        h.nameTv.setTextColor(theme.text);
        h.subTv.setText((f.relFolder != null ? f.relFolder : "/") + " · " + (f.ext.isEmpty() ? strings.get("file_tag") : f.ext));
        h.subTv.setTextColor(theme.muted);

        double share = report.totalBytes > 0L ? (f.sizeBytes * 100.0) / report.totalBytes : 0.0;
        h.sizeTv.setText(FileModels.formatSize(f.sizeBytes));
        h.sizeTv.setTextColor(theme.text);
        h.pctTv.setText(String.format(Locale.US, "%.1f%%", share));
        h.pctTv.setTextColor(theme.muted);

        h.rowBox.setOnClickListener(v -> cb.onFileClick(f));
        return convertView;
    }

    private int dp(float v) {
        return ThemePalette.dp(ctx, v);
    }
}
