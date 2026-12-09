package com.nfiles.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.nfiles.app.FileModels.ConflictChoice;
import com.nfiles.app.FileModels.ConflictInfo;
import com.nfiles.app.FileModels.ConflictResolution;
import com.nfiles.app.FileModels.ProgressInfo;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Manages the Dot-Matrix Progress Sheet overlay, File Conflict Resolution modal,
 * and cancellable I/O operation lifecycle.
 */
final class TransferOverlayController {

    interface Host {
        void syncBackgroundBlur();
        void showToast(String msg);
        void onOperationFinished(boolean shouldRefresh);
    }

    private final Context ctx;
    private final ThemePalette theme;
    private final AppStrings strings;
    private final Handler mainHandler;
    private final Host host;

    private boolean progressOpen = false;
    private boolean conflictOpen = false;
    private boolean activeOpRunning = false;
    private AtomicBoolean activeOpCancelFlag = null;
    private Runnable pendingProgressShowRunnable = null;
    private FileRepository.Callback<ConflictResolution> pendingConflictResponder = null;

    private FrameLayout progressOverlay;
    private LinearLayout progressCard;
    private TextView progressOpTagTv;
    private TextView progressFileTv;
    private DotMatrixView progressPctDot;
    private LinearLayout progressMatrixBox;
    private DotProgressBarView progressDotBar;
    private TextView progressBytesTv;
    private TextView progressSpeedTv;
    private LinearLayout progressDestPill;
    private TextView progressDestTv;
    private TextView progressEtaTv;
    private TextView progressCancelBtn;

    private FrameLayout conflictOverlay;
    private LinearLayout conflictCard;

    TransferOverlayController(Context ctx, ThemePalette theme, AppStrings strings, Handler mainHandler, Host host) {
        this.ctx = ctx;
        this.theme = theme;
        this.strings = strings;
        this.mainHandler = mainHandler;
        this.host = host;
    }

    void buildOverlays(FrameLayout rootContainer) {
        buildProgressOverlay(rootContainer);
        buildConflictOverlay(rootContainer);
    }

    private void buildProgressOverlay(FrameLayout rootContainer) {
        progressOverlay = new FrameLayout(ctx);
        progressOverlay.setVisibility(View.GONE);
        progressOverlay.setClickable(true);

        progressCard = new LinearLayout(ctx);
        progressCard.setOrientation(LinearLayout.VERTICAL);
        progressCard.setPadding(dp(20), dp(20), dp(20), dp(18));
        progressCard.setElevation(dp(18));
        progressCard.setClickable(true);

        LinearLayout topRow = new LinearLayout(ctx);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout leftCol = new LinearLayout(ctx);
        leftCol.setOrientation(LinearLayout.VERTICAL);

        progressOpTagTv = new TextView(ctx);
        progressOpTagTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        progressOpTagTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        progressOpTagTv.setSingleLine(true);
        progressOpTagTv.setEllipsize(TextUtils.TruncateAt.END);
        leftCol.addView(progressOpTagTv);

        progressFileTv = new TextView(ctx);
        progressFileTv.setTypeface(Typeface.DEFAULT_BOLD);
        progressFileTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        progressFileTv.setSingleLine(true);
        progressFileTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams pfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pfLp.topMargin = dp(2);
        leftCol.addView(progressFileTv, pfLp);

        LinearLayout.LayoutParams lcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lcLp.rightMargin = dp(12);
        topRow.addView(leftCol, lcLp);

        progressPctDot = new DotMatrixView(ctx);
        progressPctDot.setConfig("0%", Color.WHITE, 3.0f, 1.2f);
        topRow.addView(progressPctDot, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        progressCard.addView(topRow);

        progressMatrixBox = new LinearLayout(ctx);
        progressMatrixBox.setOrientation(LinearLayout.VERTICAL);
        progressMatrixBox.setPadding(dp(14), dp(14), dp(14), dp(12));

        progressDotBar = new DotProgressBarView(ctx);
        progressDotBar.setGrid(2, 16, 8.5f, 6.5f);
        progressMatrixBox.addView(progressDotBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout metaRow = new LinearLayout(ctx);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams mrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mrLp.topMargin = dp(10);

        progressBytesTv = new TextView(ctx);
        progressBytesTv.setTypeface(Typeface.MONOSPACE);
        progressBytesTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        progressBytesTv.setSingleLine(true);
        metaRow.addView(progressBytesTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        progressSpeedTv = new TextView(ctx);
        progressSpeedTv.setTypeface(Typeface.MONOSPACE);
        progressSpeedTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        progressSpeedTv.setSingleLine(true);
        metaRow.addView(progressSpeedTv);
        progressMatrixBox.addView(metaRow, mrLp);

        LinearLayout.LayoutParams mbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mbLp.topMargin = dp(14);
        progressCard.addView(progressMatrixBox, mbLp);

        progressDestPill = new LinearLayout(ctx);
        progressDestPill.setOrientation(LinearLayout.HORIZONTAL);
        progressDestPill.setGravity(Gravity.CENTER_VERTICAL);
        progressDestPill.setPadding(dp(13), dp(9), dp(13), dp(9));

        progressDestTv = new TextView(ctx);
        progressDestTv.setTypeface(Typeface.MONOSPACE);
        progressDestTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        progressDestTv.setSingleLine(true);
        progressDestTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams dtLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dtLp.rightMargin = dp(8);
        progressDestPill.addView(progressDestTv, dtLp);

        progressEtaTv = new TextView(ctx);
        progressEtaTv.setTypeface(Typeface.MONOSPACE);
        progressEtaTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        progressEtaTv.setSingleLine(true);
        progressDestPill.addView(progressEtaTv);

        LinearLayout.LayoutParams dpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dpLp.topMargin = dp(10);
        progressCard.addView(progressDestPill, dpLp);

        progressCancelBtn = new TextView(ctx);
        progressCancelBtn.setGravity(Gravity.CENTER);
        progressCancelBtn.setTypeface(Typeface.DEFAULT_BOLD);
        progressCancelBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        progressCancelBtn.setPadding(dp(18), dp(12), dp(18), dp(12));
        progressCancelBtn.setOnClickListener(v -> cancelActiveOperation());
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.topMargin = dp(12);
        progressCard.addView(progressCancelBtn, cbLp);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.leftMargin = dp(14);
        lp.rightMargin = dp(14);
        progressOverlay.addView(progressCard, lp);
        rootContainer.addView(progressOverlay, UiKit.matchParent());
    }

    private void buildConflictOverlay(FrameLayout rootContainer) {
        conflictOverlay = new FrameLayout(ctx);
        conflictOverlay.setVisibility(View.GONE);
        conflictOverlay.setClickable(true);

        conflictCard = new LinearLayout(ctx);
        conflictCard.setOrientation(LinearLayout.VERTICAL);
        conflictCard.setPadding(dp(20), dp(20), dp(20), dp(18));
        conflictCard.setElevation(dp(20));
        conflictCard.setClickable(true);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.leftMargin = dp(14);
        lp.rightMargin = dp(14);
        conflictOverlay.addView(conflictCard, lp);
        rootContainer.addView(conflictOverlay, UiKit.matchParent());
    }

    void applyInsets(int safeBottomPx) {
        FrameLayout.LayoutParams prLp = (FrameLayout.LayoutParams) progressCard.getLayoutParams();
        prLp.bottomMargin = safeBottomPx + dp(14);
        progressCard.setLayoutParams(prLp);

        FrameLayout.LayoutParams cfLp = (FrameLayout.LayoutParams) conflictCard.getLayoutParams();
        cfLp.bottomMargin = safeBottomPx + dp(14);
        conflictCard.setLayoutParams(cfLp);
    }

    void applyTheme() {
        progressOverlay.setBackgroundColor(theme.scrim);
        progressCard.setBackground(ThemePalette.rounded(theme.surface, dp(28), dp(1), theme.border));
        progressOpTagTv.setTextColor(theme.accentText);
        progressFileTv.setTextColor(theme.text);
        progressMatrixBox.setBackground(ThemePalette.rounded(theme.surface2, dp(20), 0, 0));
        progressDotBar.setColors(theme.accent, theme.dark ? 0xFF2B2B2F : 0xFFD4D4D8);
        progressBytesTv.setTextColor(theme.muted);
        progressSpeedTv.setTextColor(theme.muted);
        progressDestPill.setBackground(ThemePalette.rounded(theme.bg, dp(16), dp(1), theme.border));
        progressDestTv.setTextColor(theme.muted);
        progressEtaTv.setTextColor(theme.muted);
        progressCancelBtn.setText(strings.get("prog_cancel_op"));
        progressCancelBtn.setTextColor(theme.danger);
        progressCancelBtn.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(theme.surface2, dp(99), 0, 0), theme.ripple, dp(99)));

        conflictOverlay.setBackgroundColor(theme.scrim);
        conflictCard.setBackground(ThemePalette.rounded(theme.surface, dp(28), dp(1), theme.border));
    }

    boolean isProgressOpen() {
        return progressOpen;
    }

    boolean isConflictOpen() {
        return conflictOpen;
    }

    void cancelPendingConflict() {
        resolvePendingConflict(ConflictChoice.CANCEL, false);
    }

    void onDestroy() {
        if (activeOpCancelFlag != null) activeOpCancelFlag.set(true);
        if (pendingProgressShowRunnable != null) {
            mainHandler.removeCallbacks(pendingProgressShowRunnable);
            pendingProgressShowRunnable = null;
        }
        if (pendingConflictResponder != null) {
            pendingConflictResponder.onResult(new ConflictResolution(ConflictChoice.CANCEL, false));
            pendingConflictResponder = null;
        }
    }

    AtomicBoolean beginCancellableOp() {
        return beginCancellableOp(false);
    }

    AtomicBoolean beginCancellableOp(boolean showImmediately) {
        AtomicBoolean flag = new AtomicBoolean(false);
        activeOpCancelFlag = flag;
        activeOpRunning = true;

        progressCancelBtn.setEnabled(true);
        progressCancelBtn.setAlpha(1f);
        progressCancelBtn.setText(strings.get("prog_cancel_op"));
        progressPctDot.setConfig("0%", theme.accentText, 3.0f, 1.2f);
        progressDotBar.setProgress(0, true);
        progressBytesTv.setText("");
        progressSpeedTv.setText("");
        progressDestPill.setVisibility(View.GONE);

        if (pendingProgressShowRunnable != null) {
            mainHandler.removeCallbacks(pendingProgressShowRunnable);
            pendingProgressShowRunnable = null;
        }
        if (showImmediately) {
            showProgressOverlay();
        } else {
            // Smart 350ms threshold so instant <350ms ops finish cleanly without flashing a modal
            pendingProgressShowRunnable = () -> {
                if (activeOpRunning && !conflictOpen) {
                    showProgressOverlay();
                }
            };
            mainHandler.postDelayed(pendingProgressShowRunnable, 350L);
        }
        return flag;
    }

    FileRepository.OperationListener getOperationListener() {
        return opListener;
    }

    FileRepository.ConflictCallback getConflictCallback() {
        return conflictCallback;
    }

    private void showProgressOverlay() {
        if (progressOpen) return;
        progressOpen = true;
        host.syncBackgroundBlur();
        progressDotBar.setAnimating(true);
        UiKit.animateSheetIn(progressOverlay, progressCard, 50);
    }

    private void hideProgressOverlay() {
        if (!progressOpen) return;
        progressOpen = false;
        progressDotBar.setAnimating(false);
        host.syncBackgroundBlur();
        UiKit.animateSheetOut(progressOverlay, progressCard, 36);
    }

    private void cancelActiveOperation() {
        if (activeOpCancelFlag != null) {
            activeOpCancelFlag.set(true);
        }
        progressCancelBtn.setEnabled(false);
        progressCancelBtn.setAlpha(0.55f);
        progressCancelBtn.setText(strings.get("prog_cancelling"));
    }

    private final FileRepository.OperationListener opListener = new FileRepository.OperationListener() {
        @Override
        public void onProgress(ProgressInfo info) {
            if (!activeOpRunning || info == null) return;
            progressOpTagTv.setText(info.opTag != null ? info.opTag : "");
            progressFileTv.setText(info.fileName != null ? info.fileName : "");
            progressPctDot.setConfig(info.percent + "%", theme.accentText, 3.0f, 1.2f);
            progressDotBar.setProgress(info.percent, info.indeterminate);

            if (info.totalBytes > 0L) {
                progressBytesTv.setText(FileModels.formatSize(info.processedBytes)
                        + " / " + FileModels.formatSize(info.totalBytes));
            } else {
                progressBytesTv.setText("");
            }
            progressSpeedTv.setText(FileModels.formatSpeed(info.speedBytesPerSec));

            String destStr = info.destLabel != null ? info.destLabel : "";
            String etaStr = FileModels.formatEta(info.etaSeconds);
            if (!destStr.isEmpty() || !etaStr.isEmpty()) {
                progressDestTv.setText(destStr);
                progressEtaTv.setText(etaStr);
                progressDestPill.setVisibility(View.VISIBLE);
            } else {
                progressDestPill.setVisibility(View.GONE);
            }
        }

        @Override
        public void onDone(String message, boolean shouldRefresh) {
            activeOpRunning = false;
            activeOpCancelFlag = null;
            if (pendingProgressShowRunnable != null) {
                mainHandler.removeCallbacks(pendingProgressShowRunnable);
                pendingProgressShowRunnable = null;
            }
            if (conflictOpen) {
                closeConflictOverlay();
            }
            if (progressOpen) {
                mainHandler.postDelayed(() -> hideProgressOverlay(), 220L);
            }
            if (message != null && !message.isEmpty()) host.showToast(message);
            host.onOperationFinished(shouldRefresh);
        }
    };

    private final FileRepository.ConflictCallback conflictCallback = (info, responder) -> {
        pendingConflictResponder = responder;
        showConflictOverlay(info);
    };

    private void showConflictOverlay(ConflictInfo info) {
        conflictCard.removeAllViews();
        final boolean[] applyAll = {false};

        conflictCard.addView(buildConflictHeader(info));

        LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        crLp.topMargin = dp(14);
        conflictCard.addView(buildConflictComparisonRow(info), crLp);

        LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arLp.topMargin = dp(12);
        conflictCard.addView(buildApplyAllToggle(info, applyAll), arLp);

        addConflictActions(info, applyAll);

        conflictOpen = true;
        host.syncBackgroundBlur();
        UiKit.animateSheetIn(conflictOverlay, conflictCard, 50);
    }

    private LinearLayout buildConflictHeader(ConflictInfo info) {
        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.TOP);

        LinearLayout titleCol = new LinearLayout(ctx);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        TextView tag = new TextView(ctx);
        if (info.remainingCount > 1) {
            tag.setText(strings.fmt("conflict_tag_multi", info.conflictIndex, info.conflictIndex + info.remainingCount - 1));
        } else {
            tag.setText(strings.get("conflict_tag"));
        }
        tag.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tag.setTextColor(theme.accentText);
        titleCol.addView(tag);

        TextView fnTv = new TextView(ctx);
        fnTv.setText(info.fileName);
        fnTv.setTypeface(Typeface.DEFAULT_BOLD);
        fnTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        fnTv.setTextColor(theme.text);
        fnTv.setSingleLine(true);
        fnTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams fnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fnLp.topMargin = dp(2);
        titleCol.addView(fnTv, fnLp);

        TextView descTv = new TextView(ctx);
        descTv.setText(strings.get("conflict_desc"));
        descTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        descTv.setTextColor(theme.muted);
        LinearLayout.LayoutParams dsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dsLp.topMargin = dp(3);
        titleCol.addView(descTv, dsLp);

        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tcLp.rightMargin = dp(10);
        hdr.addView(titleCol, tcLp);

        hdr.addView(UiKit.createCircleCloseButton(
                ctx, theme, 34, v -> resolvePendingConflict(ConflictChoice.CANCEL, false)));
        return hdr;
    }

    private LinearLayout buildConflictComparisonRow(ConflictInfo info) {
        LinearLayout cmpRow = new LinearLayout(ctx);
        cmpRow.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout srcCard = buildConflictSideCard(
                strings.get("conflict_src_label"), theme.accentText,
                FileModels.formatSize(info.srcSize), info.srcDate);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        scLp.rightMargin = dp(8);
        cmpRow.addView(srcCard, scLp);

        LinearLayout dstCard = buildConflictSideCard(
                strings.get("conflict_dst_label"), theme.muted,
                FileModels.formatSize(info.dstSize), info.dstDate);
        cmpRow.addView(dstCard, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return cmpRow;
    }

    private LinearLayout buildConflictSideCard(String tag, int tagColor, String sizeText, String dateText) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(11), dp(12), dp(11));
        card.setBackground(ThemePalette.rounded(theme.surface2, dp(16), 0, 0));

        TextView t = new TextView(ctx);
        t.setText(tag);
        t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        t.setTextColor(tagColor);
        t.setSingleLine(true);
        card.addView(t);

        TextView sz = new TextView(ctx);
        sz.setText(sizeText);
        sz.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        sz.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        sz.setTextColor(theme.text);
        LinearLayout.LayoutParams szLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        szLp.topMargin = dp(4);
        card.addView(sz, szLp);

        TextView dt = new TextView(ctx);
        dt.setText(dateText != null ? dateText : "");
        dt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        dt.setTextColor(theme.muted);
        dt.setSingleLine(true);
        LinearLayout.LayoutParams dtLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dtLp.topMargin = dp(2);
        card.addView(dt, dtLp);
        return card;
    }

    private LinearLayout buildApplyAllToggle(ConflictInfo info, boolean[] applyAll) {
        LinearLayout applyRow = new LinearLayout(ctx);
        applyRow.setOrientation(LinearLayout.HORIZONTAL);
        applyRow.setGravity(Gravity.CENTER_VERTICAL);
        applyRow.setPadding(dp(14), dp(11), dp(14), dp(11));
        applyRow.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(theme.bg, dp(16), dp(1), theme.border), theme.ripple, dp(16)));

        TextView applyLbl = new TextView(ctx);
        applyLbl.setText(info.remainingCount > 1
                ? strings.fmt("conflict_apply_all_n", info.remainingCount)
                : strings.get("conflict_apply_all"));
        applyLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        applyLbl.setTextColor(theme.text);
        applyRow.addView(applyLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout checkCircle = new FrameLayout(ctx);
        ImageView checkIco = new ImageView(ctx);
        checkIco.setScaleType(ImageView.ScaleType.CENTER);
        checkCircle.addView(checkIco, new FrameLayout.LayoutParams(dp(13), dp(13), Gravity.CENTER));
        applyRow.addView(checkCircle, new LinearLayout.LayoutParams(dp(22), dp(22)));

        Runnable syncCheck = () -> {
            if (applyAll[0]) {
                checkCircle.setBackground(ThemePalette.oval(theme.accent, 0, 0));
                checkIco.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.CHECK, theme.accentOn, 12f));
                checkIco.setVisibility(View.VISIBLE);
            } else {
                checkCircle.setBackground(ThemePalette.oval(Color.TRANSPARENT, dp(1.5f), theme.muted));
                checkIco.setVisibility(View.GONE);
            }
        };
        syncCheck.run();
        applyRow.setOnClickListener(v -> {
            applyAll[0] = !applyAll[0];
            syncCheck.run();
        });
        return applyRow;
    }

    private void addConflictActions(ConflictInfo info, boolean[] applyAll) {
        LinearLayout keepBtn = new LinearLayout(ctx);
        keepBtn.setOrientation(LinearLayout.HORIZONTAL);
        keepBtn.setGravity(Gravity.CENTER_VERTICAL);
        keepBtn.setPadding(dp(18), dp(13), dp(18), dp(13));
        keepBtn.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(theme.accent, dp(99), 0, 0), theme.ripple, dp(99)));
        keepBtn.setOnClickListener(v -> resolvePendingConflict(ConflictChoice.KEEP_BOTH, applyAll[0]));

        TextView keepTitle = new TextView(ctx);
        keepTitle.setText(strings.get("conflict_keep_both"));
        keepTitle.setTypeface(Typeface.DEFAULT_BOLD);
        keepTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        keepTitle.setTextColor(theme.accentOn);
        keepBtn.addView(keepTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView keepHint = new TextView(ctx);
        keepHint.setText(info.keepBothSample);
        keepHint.setTypeface(Typeface.MONOSPACE);
        keepHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        keepHint.setTextColor(theme.accentOn);
        keepHint.setAlpha(0.84f);
        keepHint.setSingleLine(true);
        keepHint.setEllipsize(TextUtils.TruncateAt.START);
        keepHint.setMaxWidth(dp(145));
        LinearLayout.LayoutParams khLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        khLp.leftMargin = dp(8);
        keepBtn.addView(keepHint, khLp);

        LinearLayout.LayoutParams kbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        kbLp.topMargin = dp(14);
        conflictCard.addView(keepBtn, kbLp);

        LinearLayout secRow = new LinearLayout(ctx);
        secRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView skipBtn = UiKit.pillButton(ctx, theme, strings.get("conflict_skip"), theme.surface2, theme.text, true);
        skipBtn.setOnClickListener(v -> resolvePendingConflict(ConflictChoice.SKIP, applyAll[0]));
        LinearLayout.LayoutParams skLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        skLp.rightMargin = dp(8);
        secRow.addView(skipBtn, skLp);

        TextView repBtn = UiKit.pillButton(ctx, theme, strings.get("conflict_replace"), theme.surface2, theme.danger, true);
        repBtn.setOnClickListener(v -> resolvePendingConflict(ConflictChoice.REPLACE, applyAll[0]));
        secRow.addView(repBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = dp(8);
        conflictCard.addView(secRow, srLp);
    }

    private void resolvePendingConflict(ConflictChoice choice, boolean applyToAll) {
        FileRepository.Callback<ConflictResolution> cb = pendingConflictResponder;
        pendingConflictResponder = null;
        closeConflictOverlay();
        if (cb != null) {
            cb.onResult(new ConflictResolution(choice, applyToAll));
        }
        if (choice != ConflictChoice.CANCEL && activeOpRunning && !progressOpen) {
            if (pendingProgressShowRunnable != null) {
                mainHandler.removeCallbacks(pendingProgressShowRunnable);
            }
            pendingProgressShowRunnable = () -> {
                if (activeOpRunning && !conflictOpen) showProgressOverlay();
            };
            mainHandler.postDelayed(pendingProgressShowRunnable, 220L);
        }
    }

    private void closeConflictOverlay() {
        if (!conflictOpen) return;
        conflictOpen = false;
        host.syncBackgroundBlur();
        UiKit.animateSheetOut(conflictOverlay, conflictCard, 36);
    }

    private int dp(float v) {
        return ThemePalette.dp(ctx, v);
    }
}
