package com.nfiles.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.Layout;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Native fullscreen quick editor for TXT / JSON / MD / code files in NFiles.
 * Features synchronized canvas line-number gutter (120 Hz), live UTF-8 byte & line counter,
 * org.json live syntax validation & pretty-formatting, inline find bar with next/prev selection,
 * word-wrap toggle, IME-safe bottom inset, and unsaved-changes guard.
 */
final class TextEditorController {

    private static final int MAX_EDITOR_BYTES = 2 * 1024 * 1024; // 2 MB cap

    interface Host {
        void syncBackgroundBlur();
        void showToast(String msg);
        boolean openFileNative(String filePath);
        void onFileSaved(String filePath);
        void hideKeyboard();
    }

    private final Context ctx;
    private final ThemePalette theme;
    private final AppStrings strings;
    private final FileRepository repo;
    private final Host host;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private boolean open = false;
    private boolean loading = false;
    private boolean saving = false;
    private boolean suppressTextEvents = false;
    private boolean dirty = false;
    private boolean isJsonFile = false;
    private boolean jsonValid = true;
    private boolean findOpen = false;
    private boolean wordWrap = true;
    private int openToken = 0;

    private String currentPath;
    private String currentName;

    private final List<Integer> findMatches = new ArrayList<>();
    private int findActiveIdx = -1;
    private Runnable pendingValidateRunnable;

    private FrameLayout overlay;
    private LinearLayout mainColumn;
    private LinearLayout topBar;
    private View topBarHair;
    private ImageView backBtn;
    private TextView filenameTv;
    private View dirtyDot;
    private TextView statsTv;
    private ImageView externalBtn;
    private TextView saveBtn;

    private LinearLayout toolbar;
    private View toolbarHair;
    private TextView formatJsonBtn;
    private TextView findToggleBtn;
    private TextView wrapToggleBtn;
    private TextView jsonStatusPill;

    private LinearLayout findBar;
    private View findBarHair;
    private EditText findInput;
    private TextView findCountTv;
    private TextView findPrevBtn;
    private TextView findNextBtn;
    private ImageView findCloseBtn;

    private ProgressBar loadingPb;
    private LineNumberEditText editorEt;

    // Inline unsaved-changes confirmation card
    private FrameLayout unsavedOverlay;
    private LinearLayout unsavedCard;
    private TextView unsavedTitleTv;
    private TextView unsavedDescTv;
    private TextView unsavedCancelBtn;
    private TextView unsavedDiscardBtn;
    private TextView unsavedSaveBtn;

    TextEditorController(Context ctx, ThemePalette theme, AppStrings strings, FileRepository repo, Host host) {
        this.ctx = ctx;
        this.theme = theme;
        this.strings = strings;
        this.repo = repo;
        this.host = host;
    }

    void buildOverlay(FrameLayout rootContainer) {
        overlay = new FrameLayout(ctx);
        overlay.setVisibility(View.GONE);
        overlay.setClickable(true);

        mainColumn = new LinearLayout(ctx);
        mainColumn.setOrientation(LinearLayout.VERTICAL);
        overlay.addView(mainColumn, UiKit.matchParent());

        // 1. Top Header Bar
        topBar = new LinearLayout(ctx);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);

        backBtn = new ImageView(ctx);
        backBtn.setScaleType(ImageView.ScaleType.CENTER);
        backBtn.setOnClickListener(v -> handleCloseAttempt());
        LinearLayout.LayoutParams bkLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        bkLp.rightMargin = dp(10);
        topBar.addView(backBtn, bkLp);

        LinearLayout titleCol = new LinearLayout(ctx);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        LinearLayout nameRow = new LinearLayout(ctx);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);

        filenameTv = new TextView(ctx);
        filenameTv.setTypeface(Typeface.DEFAULT_BOLD);
        filenameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        filenameTv.setSingleLine(true);
        filenameTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        nameRow.addView(filenameTv, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        dirtyDot = new View(ctx);
        dirtyDot.setVisibility(View.GONE);
        LinearLayout.LayoutParams ddLp = new LinearLayout.LayoutParams(dp(7), dp(7));
        ddLp.leftMargin = dp(6);
        nameRow.addView(dirtyDot, ddLp);

        titleCol.addView(nameRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        statsTv = new TextView(ctx);
        statsTv.setTypeface(Typeface.MONOSPACE);
        statsTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        statsTv.setSingleLine(true);
        titleCol.addView(statsTv);

        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tcLp.rightMargin = dp(8);
        topBar.addView(titleCol, tcLp);

        externalBtn = new ImageView(ctx);
        externalBtn.setScaleType(ImageView.ScaleType.CENTER);
        externalBtn.setOnClickListener(v -> {
            if (currentPath != null && !host.openFileNative(currentPath)) {
                host.showToast(strings.get("no_app_to_open"));
            }
        });
        LinearLayout.LayoutParams exLp = new LinearLayout.LayoutParams(dp(36), dp(36));
        exLp.rightMargin = dp(8);
        topBar.addView(externalBtn, exLp);

        saveBtn = new TextView(ctx);
        saveBtn.setTypeface(Typeface.DEFAULT_BOLD);
        saveBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        saveBtn.setPadding(dp(16), dp(9), dp(16), dp(9));
        saveBtn.setOnClickListener(v -> saveFile(false));
        topBar.addView(saveBtn);

        mainColumn.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        topBarHair = new View(ctx);
        mainColumn.addView(topBarHair, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.75f))));

        // 2. Editor Toolbar
        toolbar = new LinearLayout(ctx);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(14), dp(8), dp(14), dp(8));

        formatJsonBtn = new TextView(ctx);
        formatJsonBtn.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        formatJsonBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        formatJsonBtn.setPadding(dp(11), dp(6), dp(11), dp(6));
        formatJsonBtn.setOnClickListener(v -> formatJsonContent());
        LinearLayout.LayoutParams fjLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fjLp.rightMargin = dp(6);
        toolbar.addView(formatJsonBtn, fjLp);

        findToggleBtn = new TextView(ctx);
        findToggleBtn.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        findToggleBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        findToggleBtn.setPadding(dp(11), dp(6), dp(11), dp(6));
        findToggleBtn.setOnClickListener(v -> toggleFindBar());
        LinearLayout.LayoutParams ftLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ftLp.rightMargin = dp(6);
        toolbar.addView(findToggleBtn, ftLp);

        wrapToggleBtn = new TextView(ctx);
        wrapToggleBtn.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        wrapToggleBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        wrapToggleBtn.setPadding(dp(11), dp(6), dp(11), dp(6));
        wrapToggleBtn.setOnClickListener(v -> {
            wordWrap = !wordWrap;
            applyWordWrap();
            syncToolbarTheme();
        });
        toolbar.addView(wrapToggleBtn);

        toolbar.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        jsonStatusPill = new TextView(ctx);
        jsonStatusPill.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        jsonStatusPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        jsonStatusPill.setPadding(dp(9), dp(4), dp(9), dp(4));
        jsonStatusPill.setVisibility(View.GONE);
        toolbar.addView(jsonStatusPill);

        mainColumn.addView(toolbar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        toolbarHair = new View(ctx);
        mainColumn.addView(toolbarHair, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.75f))));

        // 3. Inline Find Bar
        findBar = new LinearLayout(ctx);
        findBar.setOrientation(LinearLayout.HORIZONTAL);
        findBar.setGravity(Gravity.CENTER_VERTICAL);
        findBar.setPadding(dp(14), dp(6), dp(10), dp(6));
        findBar.setVisibility(View.GONE);

        findInput = new EditText(ctx);
        findInput.setBackground(null);
        findInput.setSingleLine(true);
        findInput.setTypeface(Typeface.MONOSPACE);
        findInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        findInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        findInput.setPadding(dp(2), dp(6), dp(6), dp(6));
        findInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                recomputeFindMatches(true);
            }
        });
        findInput.setOnEditorActionListener((v, actionId, ev) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                jumpFindMatch(1);
                return true;
            }
            return false;
        });
        findBar.addView(findInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        findCountTv = new TextView(ctx);
        findCountTv.setTypeface(Typeface.MONOSPACE);
        findCountTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        findCountTv.setPadding(dp(6), 0, dp(6), 0);
        findBar.addView(findCountTv);

        findPrevBtn = makeMiniFindBtn("‹", v -> jumpFindMatch(-1));
        findBar.addView(findPrevBtn);
        findNextBtn = makeMiniFindBtn("›", v -> jumpFindMatch(1));
        LinearLayout.LayoutParams fnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fnLp.leftMargin = dp(4);
        findBar.addView(findNextBtn, fnLp);

        findCloseBtn = new ImageView(ctx);
        findCloseBtn.setScaleType(ImageView.ScaleType.CENTER);
        findCloseBtn.setOnClickListener(v -> toggleFindBar());
        LinearLayout.LayoutParams fcLp = new LinearLayout.LayoutParams(dp(30), dp(30));
        fcLp.leftMargin = dp(6);
        findBar.addView(findCloseBtn, fcLp);

        mainColumn.addView(findBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        findBarHair = new View(ctx);
        findBarHair.setVisibility(View.GONE);
        mainColumn.addView(findBarHair, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.75f))));

        // 4. Code Area with Synchronized Canvas Line Gutter
        FrameLayout editorWrap = new FrameLayout(ctx);
        mainColumn.addView(editorWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        editorEt = new LineNumberEditText(ctx);
        editorEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                if (suppressTextEvents) return;
                if (!dirty) {
                    dirty = true;
                    dirtyDot.setVisibility(View.VISIBLE);
                }
                scheduleMetaAndJsonUpdate();
            }
        });
        editorWrap.addView(editorEt, UiKit.matchParent());

        loadingPb = new ProgressBar(ctx);
        loadingPb.setVisibility(View.GONE);
        editorWrap.addView(loadingPb, new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER));

        // 5. Inline Unsaved Changes Prompt
        buildUnsavedPrompt();
        overlay.addView(unsavedOverlay, UiKit.matchParent());

        rootContainer.addView(overlay, UiKit.matchParent());
    }

    private TextView makeMiniFindBtn(String txt, View.OnClickListener onClick) {
        TextView tv = new TextView(ctx);
        tv.setText(txt);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(10), dp(4), dp(10), dp(4));
        tv.setOnClickListener(onClick);
        return tv;
    }

    private void buildUnsavedPrompt() {
        unsavedOverlay = new FrameLayout(ctx);
        unsavedOverlay.setVisibility(View.GONE);
        unsavedOverlay.setClickable(true);
        unsavedOverlay.setOnClickListener(v -> hideUnsavedPrompt());

        unsavedCard = new LinearLayout(ctx);
        unsavedCard.setOrientation(LinearLayout.VERTICAL);
        unsavedCard.setPadding(dp(20), dp(18), dp(20), dp(18));
        unsavedCard.setClickable(true);

        unsavedTitleTv = new TextView(ctx);
        unsavedTitleTv.setTypeface(Typeface.DEFAULT_BOLD);
        unsavedTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        unsavedCard.addView(unsavedTitleTv);

        unsavedDescTv = new TextView(ctx);
        unsavedDescTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(8);
        dlp.bottomMargin = dp(16);
        unsavedCard.addView(unsavedDescTv, dlp);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);

        unsavedCancelBtn = new TextView(ctx);
        unsavedCancelBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        unsavedCancelBtn.setPadding(dp(12), dp(10), dp(12), dp(10));
        unsavedCancelBtn.setOnClickListener(v -> hideUnsavedPrompt());
        row.addView(unsavedCancelBtn);

        unsavedDiscardBtn = new TextView(ctx);
        unsavedDiscardBtn.setTypeface(Typeface.DEFAULT_BOLD);
        unsavedDiscardBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        unsavedDiscardBtn.setPadding(dp(14), dp(10), dp(14), dp(10));
        unsavedDiscardBtn.setOnClickListener(v -> {
            hideUnsavedPrompt();
            forceClose();
        });
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.leftMargin = dp(8);
        row.addView(unsavedDiscardBtn, dLp);

        unsavedSaveBtn = new TextView(ctx);
        unsavedSaveBtn.setTypeface(Typeface.DEFAULT_BOLD);
        unsavedSaveBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        unsavedSaveBtn.setPadding(dp(16), dp(10), dp(16), dp(10));
        unsavedSaveBtn.setOnClickListener(v -> {
            hideUnsavedPrompt();
            saveFile(true);
        });
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.leftMargin = dp(8);
        row.addView(unsavedSaveBtn, sLp);

        unsavedCard.addView(row);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.leftMargin = dp(14);
        lp.rightMargin = dp(14);
        lp.bottomMargin = dp(20);
        unsavedOverlay.addView(unsavedCard, lp);
    }

    void applyInsets(int safeTopPx, int safeBottomPx, int imeBottomPx) {
        topBar.setPadding(dp(14), safeTopPx + dp(10), dp(14), dp(10));
        mainColumn.setPadding(0, 0, 0, Math.max(safeBottomPx, imeBottomPx));
        FrameLayout.LayoutParams uLp = (FrameLayout.LayoutParams) unsavedCard.getLayoutParams();
        uLp.bottomMargin = Math.max(safeBottomPx, imeBottomPx) + dp(16);
        unsavedCard.setLayoutParams(uLp);
    }

    void applyTheme() {
        overlay.setBackgroundColor("amoled".equals(theme.bgMode) && theme.dark ? Color.BLACK : theme.bg);
        topBar.setBackgroundColor(theme.surface);
        topBarHair.setBackgroundColor(theme.border);
        toolbar.setBackgroundColor(theme.surface);
        toolbarHair.setBackgroundColor(theme.border);
        findBar.setBackgroundColor(theme.surface2);
        findBarHair.setBackgroundColor(theme.border);

        backBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.BACK, theme.text, 18f));
        backBtn.setBackground(ThemePalette.rippleOval(ThemePalette.oval(theme.surface2, 0, 0), theme.ripple));
        filenameTv.setTextColor(theme.text);
        dirtyDot.setBackground(ThemePalette.oval(theme.accent, 0, 0));
        statsTv.setTextColor(theme.muted);

        externalBtn.setContentDescription(strings.get("open_file"));
        externalBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.PIN_SHORTCUT, theme.text, 15f));
        externalBtn.setBackground(ThemePalette.rippleOval(ThemePalette.oval(theme.surface2, 0, 0), theme.ripple));

        saveBtn.setText(strings.get("editor_save"));
        saveBtn.setTextColor(theme.accentOn);
        saveBtn.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(theme.accent, dp(99), 0, 0), theme.ripple, dp(99)));

        formatJsonBtn.setText(strings.get("editor_format_json"));
        findToggleBtn.setText(strings.get("editor_find"));
        wrapToggleBtn.setText(strings.get("editor_wrap"));

        findInput.setHint(strings.get("editor_find_hint"));
        findInput.setTextColor(theme.text);
        findInput.setHintTextColor(theme.muted);
        findCountTv.setTextColor(theme.muted);
        findPrevBtn.setTextColor(theme.text);
        findPrevBtn.setBackground(ThemePalette.rippleMask(ThemePalette.rounded(theme.surface, dp(99), 0, 0), theme.ripple, dp(99)));
        findNextBtn.setTextColor(theme.text);
        findNextBtn.setBackground(ThemePalette.rippleMask(ThemePalette.rounded(theme.surface, dp(99), 0, 0), theme.ripple, dp(99)));
        findCloseBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.CLOSE, theme.muted, 14f));
        findCloseBtn.setBackground(ThemePalette.rippleOval(null, theme.ripple));

        editorEt.setTextColor(theme.text);
        editorEt.setHighlightColor(withAlpha(theme.accent, 0x44));
        editorEt.applyPalette(theme.surface, theme.muted, theme.border);

        unsavedOverlay.setBackgroundColor(theme.scrim);
        unsavedCard.setBackground(ThemePalette.rounded(theme.surface, dp(26), dp(1), theme.border));
        unsavedTitleTv.setText(strings.get("editor_unsaved_title"));
        unsavedTitleTv.setTextColor(theme.text);
        unsavedDescTv.setText(strings.get("editor_unsaved_desc"));
        unsavedDescTv.setTextColor(theme.muted);
        unsavedCancelBtn.setText(strings.get("cancel"));
        unsavedCancelBtn.setTextColor(theme.muted);
        unsavedCancelBtn.setBackground(ThemePalette.rippleMask(ThemePalette.rounded(theme.surface2, dp(99), 0, 0), theme.ripple, dp(99)));
        unsavedDiscardBtn.setText(strings.get("editor_discard"));
        unsavedDiscardBtn.setTextColor(theme.danger);
        unsavedDiscardBtn.setBackground(ThemePalette.rippleMask(ThemePalette.rounded(theme.surface2, dp(99), 0, 0), theme.ripple, dp(99)));
        unsavedSaveBtn.setText(strings.get("editor_save"));
        unsavedSaveBtn.setTextColor(theme.accentOn);
        unsavedSaveBtn.setBackground(ThemePalette.rippleMask(ThemePalette.rounded(theme.accent, dp(99), 0, 0), theme.ripple, dp(99)));

        syncToolbarTheme();
        if (open) updateMetaNow();
    }

    boolean isOpen() {
        return open;
    }

    boolean onBackPressed() {
        if (!open) return false;
        if (unsavedOverlay.getVisibility() == View.VISIBLE) {
            hideUnsavedPrompt();
            return true;
        }
        handleCloseAttempt();
        return true;
    }

    void open(String filePath) {
        if (filePath == null || filePath.isEmpty()) return;
        File f = new File(filePath);
        if (!f.exists() || !f.isFile()) {
            host.showToast(strings.get("err_file_not_found"));
            return;
        }
        if (f.length() > MAX_EDITOR_BYTES) {
            host.showToast(strings.get("editor_file_too_large"));
            return;
        }

        openToken++;
        final int token = openToken;
        currentPath = f.getAbsolutePath();
        currentName = f.getName();
        isJsonFile = currentName.toLowerCase(Locale.ROOT).endsWith(".json");
        dirty = false;
        findOpen = false;
        loading = true;
        saving = false;
        jsonValid = true;

        filenameTv.setText(currentName);
        dirtyDot.setVisibility(View.GONE);
        statsTv.setText(strings.get("loading_generic"));
        findBar.setVisibility(View.GONE);
        findBarHair.setVisibility(View.GONE);
        formatJsonBtn.setVisibility(isJsonFile ? View.VISIBLE : View.GONE);
        jsonStatusPill.setVisibility(isJsonFile ? View.VISIBLE : View.GONE);

        suppressTextEvents = true;
        editorEt.setText("");
        editorEt.setEnabled(false);
        suppressTextEvents = false;
        loadingPb.setVisibility(View.VISIBLE);

        applyWordWrap();
        syncToolbarTheme();

        open = true;
        unsavedOverlay.setVisibility(View.GONE);
        host.syncBackgroundBlur();

        overlay.animate().cancel();
        overlay.animate().withEndAction(null);
        overlay.setAlpha(0f);
        overlay.setTranslationY(dp(18));
        overlay.setVisibility(View.VISIBLE);
        overlay.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(200L)
                .setInterpolator(UiKit.EASE_OUT)
                .start();

        repo.readTextFileAsync(currentPath, MAX_EDITOR_BYTES, res -> {
            if (!open || token != openToken) return;
            loading = false;
            loadingPb.setVisibility(View.GONE);
            if (res.tooLarge) {
                host.showToast(strings.get("editor_file_too_large"));
                forceClose();
                return;
            }
            if (res.error != null) {
                host.showToast(res.error);
                forceClose();
                return;
            }
            suppressTextEvents = true;
            editorEt.setText(res.content != null ? res.content : "");
            editorEt.setEnabled(true);
            editorEt.setSelection(0);
            suppressTextEvents = false;
            dirty = false;
            dirtyDot.setVisibility(View.GONE);
            updateMetaNow();
        });
    }

    private void handleCloseAttempt() {
        if (!open) return;
        if (dirty) {
            showUnsavedPrompt();
        } else {
            forceClose();
        }
    }

    private void forceClose() {
        if (!open) return;
        open = false;
        openToken++;
        if (pendingValidateRunnable != null) mainHandler.removeCallbacks(pendingValidateRunnable);
        host.hideKeyboard();
        host.syncBackgroundBlur();
        overlay.animate()
                .alpha(0f)
                .translationY(dp(16))
                .setDuration(165L)
                .setInterpolator(UiKit.EASE_OUT)
                .withEndAction(() -> {
                    overlay.setVisibility(View.GONE);
                    suppressTextEvents = true;
                    editorEt.setText("");
                    suppressTextEvents = false;
                })
                .start();
    }

    private void showUnsavedPrompt() {
        host.hideKeyboard();
        unsavedOverlay.animate().cancel();
        unsavedOverlay.setAlpha(0f);
        unsavedOverlay.setVisibility(View.VISIBLE);
        unsavedOverlay.animate().alpha(1f).setDuration(160L).start();
    }

    private void hideUnsavedPrompt() {
        if (unsavedOverlay.getVisibility() != View.VISIBLE) return;
        unsavedOverlay.animate()
                .alpha(0f)
                .setDuration(140L)
                .withEndAction(() -> unsavedOverlay.setVisibility(View.GONE))
                .start();
    }

    private void saveFile(boolean closeAfterSave) {
        if (!open || loading || saving || currentPath == null) return;
        saving = true;
        saveBtn.setEnabled(false);
        saveBtn.setAlpha(0.6f);
        final String path = currentPath;
        final String name = currentName;
        final String body = editorEt.getText() != null ? editorEt.getText().toString() : "";

        repo.writeTextFileAsync(path, body, status -> {
            saving = false;
            saveBtn.setEnabled(true);
            saveBtn.setAlpha(1f);
            if (!open) return;
            if ("OK".equals(status)) {
                dirty = false;
                dirtyDot.setVisibility(View.GONE);
                updateMetaNow();
                host.showToast(strings.fmt("editor_saved", name));
                host.onFileSaved(path);
                if (closeAfterSave) forceClose();
            } else {
                host.showToast(status);
            }
        });
    }

    private void formatJsonContent() {
        if (!isJsonFile || loading) return;
        String raw = editorEt.getText() != null ? editorEt.getText().toString() : "";
        String trimmed = raw.trim();
        try {
            String formatted;
            if (trimmed.startsWith("[")) {
                formatted = new JSONArray(trimmed).toString(2);
            } else {
                formatted = new JSONObject(trimmed).toString(2);
            }
            suppressTextEvents = true;
            editorEt.setText(formatted + "\n");
            editorEt.setSelection(0);
            suppressTextEvents = false;
            dirty = true;
            dirtyDot.setVisibility(View.VISIBLE);
            updateMetaNow();
            host.showToast(strings.get("editor_json_formatted"));
        } catch (Throwable t) {
            host.showToast(strings.get("editor_json_fix_first"));
        }
    }

    private void toggleFindBar() {
        findOpen = !findOpen;
        findBar.setVisibility(findOpen ? View.VISIBLE : View.GONE);
        findBarHair.setVisibility(findOpen ? View.VISIBLE : View.GONE);
        syncToolbarTheme();
        if (findOpen) {
            findInput.requestFocus();
            findInput.postDelayed(() -> {
                InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(findInput, InputMethodManager.SHOW_IMPLICIT);
            }, 50L);
            recomputeFindMatches(false);
        } else {
            findMatches.clear();
            findActiveIdx = -1;
            editorEt.requestFocus();
        }
    }

    private void recomputeFindMatches(boolean jumpToFirst) {
        findMatches.clear();
        findActiveIdx = -1;
        if (!findOpen) return;
        String q = findInput.getText() != null ? findInput.getText().toString().trim() : "";
        String text = editorEt.getText() != null ? editorEt.getText().toString() : "";
        if (!q.isEmpty() && !text.isEmpty()) {
            String qLow = q.toLowerCase(Locale.ROOT);
            String tLow = text.toLowerCase(Locale.ROOT);
            int idx = 0;
            while (idx <= tLow.length() - qLow.length()) {
                int hit = tLow.indexOf(qLow, idx);
                if (hit < 0) break;
                findMatches.add(hit);
                idx = hit + Math.max(1, qLow.length());
            }
        }
        if (findMatches.isEmpty()) {
            findCountTv.setText(strings.get("editor_find_none"));
        } else {
            if (jumpToFirst) {
                findActiveIdx = 0;
                selectCurrentFindMatch(false);
            } else {
                findCountTv.setText(strings.fmt("editor_find_count", 0, findMatches.size()));
            }
        }
    }

    private void jumpFindMatch(int delta) {
        if (findMatches.isEmpty()) {
            findCountTv.setText(strings.get("editor_find_none"));
            return;
        }
        if (findActiveIdx < 0) {
            findActiveIdx = delta >= 0 ? 0 : findMatches.size() - 1;
        } else {
            findActiveIdx = (findActiveIdx + delta + findMatches.size()) % findMatches.size();
        }
        selectCurrentFindMatch(true);
    }

    private void selectCurrentFindMatch(boolean moveFocusToEditor) {
        if (findActiveIdx < 0 || findActiveIdx >= findMatches.size()) return;
        String q = findInput.getText() != null ? findInput.getText().toString().trim() : "";
        int start = findMatches.get(findActiveIdx);
        int len = editorEt.getText() != null ? editorEt.getText().length() : 0;
        int end = Math.min(len, start + q.length());
        if (start >= 0 && start <= end) {
            if (moveFocusToEditor) editorEt.requestFocus();
            editorEt.setSelection(start, end);
            Layout layout = editorEt.getLayout();
            if (layout != null) {
                int line = layout.getLineForOffset(start);
                int y = Math.max(0, layout.getLineTop(line) - dp(48));
                editorEt.scrollTo(0, y);
            }
        }
        findCountTv.setText(strings.fmt("editor_find_count", findActiveIdx + 1, findMatches.size()));
    }

    private void applyWordWrap() {
        int selStart = Math.max(0, editorEt.getSelectionStart());
        int selEnd = Math.max(0, editorEt.getSelectionEnd());
        editorEt.setHorizontallyScrolling(!wordWrap);
        int len = editorEt.getText() != null ? editorEt.getText().length() : 0;
        editorEt.setSelection(Math.min(selStart, len), Math.min(selEnd, len));
    }

    private void syncToolbarTheme() {
        formatJsonBtn.setTextColor(theme.text);
        formatJsonBtn.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(theme.surface2, dp(99), 0, 0), theme.ripple, dp(99)));

        findToggleBtn.setTextColor(findOpen ? theme.accentOn : theme.text);
        findToggleBtn.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(findOpen ? theme.accent : theme.surface2, dp(99), 0, 0),
                theme.ripple, dp(99)));

        wrapToggleBtn.setTextColor(wordWrap ? theme.invText : theme.text);
        wrapToggleBtn.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(wordWrap ? theme.invBg : theme.surface2, dp(99), 0, 0),
                theme.ripple, dp(99)));
    }

    private void scheduleMetaAndJsonUpdate() {
        if (pendingValidateRunnable != null) mainHandler.removeCallbacks(pendingValidateRunnable);
        pendingValidateRunnable = this::updateMetaNow;
        mainHandler.postDelayed(pendingValidateRunnable, 160L);
    }

    private void updateMetaNow() {
        String text = editorEt.getText() != null ? editorEt.getText().toString() : "";
        int lines = countLogicalLines(text);
        int bytes = text.getBytes(StandardCharsets.UTF_8).length;
        statsTv.setText(strings.fmt("editor_stats", lines, FileModels.formatSize(bytes)));
        editorEt.updateDigitCount(lines);

        if (isJsonFile) {
            String trimmed = text.trim();
            boolean valid = false;
            if (!trimmed.isEmpty()) {
                try {
                    if (trimmed.startsWith("{")) {
                        new JSONObject(trimmed);
                        valid = true;
                    } else if (trimmed.startsWith("[")) {
                        new JSONArray(trimmed);
                        valid = true;
                    }
                } catch (Throwable ignored) {
                }
            }
            jsonValid = valid;
            jsonStatusPill.setVisibility(View.VISIBLE);
            jsonStatusPill.setText(strings.get(jsonValid ? "editor_json_valid" : "editor_json_invalid"));
            jsonStatusPill.setTextColor(jsonValid ? (theme.dark ? 0xFF4ADE80 : 0xFF15803D) : theme.danger);
            jsonStatusPill.setBackground(ThemePalette.rounded(
                    jsonValid ? 0x2422C55E : 0x24EF4444, dp(99), 0, 0));
        } else {
            jsonStatusPill.setVisibility(View.GONE);
        }
        if (findOpen) recomputeFindMatches(false);
    }

    private static int countLogicalLines(String text) {
        if (text == null || text.isEmpty()) return 1;
        int count = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') count++;
        }
        return count;
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    private int dp(float v) {
        return ThemePalette.dp(ctx, v);
    }

    /**
     * Custom EditText drawing synchronized line numbers on Canvas for visible visual lines only.
     * Supports pinned horizontal gutter and exact alignment across wrapped & unwrapped lines at 120 Hz.
     */
    private static final class LineNumberEditText extends EditText {

        private final Paint gutterBgPaint = new Paint();
        private final Paint gutterLinePaint = new Paint();
        private final Paint gutterTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private int gutterWidthPx;
        private int lastDigits = 2;

        LineNumberEditText(Context ctx) {
            super(ctx);
            setBackground(null);
            setGravity(Gravity.TOP | Gravity.START);
            setTypeface(Typeface.MONOSPACE);
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            setLineSpacing(ThemePalette.dpF(ctx, 3f), 1.0f);

            gutterTextPaint.setTypeface(Typeface.MONOSPACE);
            gutterTextPaint.setTextSize(getTextSize() * 0.85f);
            gutterTextPaint.setTextAlign(Paint.Align.RIGHT);

            updateDigitCount(1);
        }

        void applyPalette(int gutterBgColor, int numColor, int borderColor) {
            gutterBgPaint.setColor(gutterBgColor);
            gutterTextPaint.setColor(numColor);
            gutterTextPaint.setAlpha(155);
            gutterLinePaint.setColor(borderColor);
            gutterLinePaint.setStrokeWidth(Math.max(1f, ThemePalette.dpF(getContext(), 0.75f)));
            invalidate();
        }

        void updateDigitCount(int totalLines) {
            int digits = Math.max(2, String.valueOf(Math.max(1, totalLines)).length());
            if (digits != lastDigits || gutterWidthPx <= 0) {
                lastDigits = digits;
                gutterWidthPx = ThemePalette.dp(getContext(), 16 + digits * 8.5f);
                setPadding(
                        gutterWidthPx + ThemePalette.dp(getContext(), 10),
                        ThemePalette.dp(getContext(), 12),
                        ThemePalette.dp(getContext(), 14),
                        ThemePalette.dp(getContext(), 28)
                );
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);

            int sx = getScrollX();
            int sy = getScrollY();
            int viewH = getHeight();

            // Sticky gutter overlay on the left edge so horizontally scrolled text passes underneath cleanly
            canvas.drawRect(sx, sy, sx + gutterWidthPx, sy + viewH, gutterBgPaint);
            canvas.drawLine(sx + gutterWidthPx, sy, sx + gutterWidthPx, sy + viewH, gutterLinePaint);

            Layout layout = getLayout();
            CharSequence cs = getText();
            if (layout == null || cs == null) return;

            int lineCount = layout.getLineCount();
            if (lineCount <= 0) return;

            int padTop = getExtendedPaddingTop();
            int firstVis = Math.max(0, layout.getLineForVertical(Math.max(0, sy - padTop)));
            int lastVis = Math.min(lineCount - 1, layout.getLineForVertical(Math.max(0, sy + viewH - padTop)));

            int firstStart = layout.getLineStart(firstVis);
            int logicalLine = 1;
            int limit = Math.min(firstStart, cs.length());
            for (int idx = 0; idx < limit; idx++) {
                if (cs.charAt(idx) == '\n') logicalLine++;
            }

            float rightX = sx + gutterWidthPx - ThemePalette.dpF(getContext(), 8f);
            for (int v = firstVis; v <= lastVis; v++) {
                int start = layout.getLineStart(v);
                boolean isLogicalStart = (start == 0) || (start <= cs.length() && cs.charAt(start - 1) == '\n');
                if (v > firstVis && isLogicalStart) {
                    logicalLine++;
                }
                if (isLogicalStart) {
                    float baseline = padTop + layout.getLineBaseline(v);
                    canvas.drawText(String.valueOf(logicalLine), rightX, baseline, gutterTextPaint);
                }
            }
        }
    }
}
