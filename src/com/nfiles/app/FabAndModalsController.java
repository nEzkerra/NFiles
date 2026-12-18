package com.nfiles.app;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Manages the Floating "+" / "Pegar" FAB, v0.4.1 Speed-Dial Bubbles (zero blur),
 * smart Android clipboard detection, and creation/rename/delete bottom-sheet modals.
 */
final class FabAndModalsController {

    interface Host {
        LinearLayout getModalCard();
        boolean isClipboardActive();
        boolean isSelectMode();
        void executeClipboardPaste();
        String resolveCreateTargetDir();
        String shortFolderDisplayName(String dirPath);
        void showModalContent();
        void closeModal();
        boolean isModalOpen();
        void showKeyboard(View target);
        void showToast(String msg);
        void refreshListing(boolean resetScroll);
        boolean isStorageOpen();
        void triggerStorageScan();
        void onDeleteConfirmed(List<String> paths);
        void onItemRenamed(String oldPath, String newPath);
        void onFabBubblesChanged();
    }

    private static final class FabBubble {
        LinearLayout pill;
        TextView badge;
        TextView label;
        FrameLayout iconWrap;
        ImageView icon;
    }

    private static final class ClipboardPayload {
        final String kind; // "img", "json", "txt", "empty"
        final Uri imageUri;
        final String text;
        final String suggestedName;

        ClipboardPayload(String kind, Uri imageUri, String text, String suggestedName) {
            this.kind = kind;
            this.imageUri = imageUri;
            this.text = text;
            this.suggestedName = suggestedName;
        }
    }

    private final Context ctx;
    private final ThemePalette theme;
    private final AppStrings strings;
    private final FileRepository repo;
    private final Host host;

    private boolean fabBubblesOpen = false;

    private View fabBubbleBackdrop;
    private LinearLayout fabBubblesStack;
    private FabBubble bubbleClip;
    private FabBubble bubbleNote;
    private FabBubble bubbleFolder;
    private LinearLayout fabBtn;
    private ImageView fabIconIv;
    private TextView fabLabelTv;

    FabAndModalsController(Context ctx, ThemePalette theme, AppStrings strings, FileRepository repo, Host host) {
        this.ctx = ctx;
        this.theme = theme;
        this.strings = strings;
        this.repo = repo;
        this.host = host;
    }

    void buildFab(FrameLayout mainStage) {
        fabBubbleBackdrop = new View(ctx);
        fabBubbleBackdrop.setBackgroundColor(Color.TRANSPARENT);
        fabBubbleBackdrop.setVisibility(View.GONE);
        fabBubbleBackdrop.setClickable(true);
        fabBubbleBackdrop.setOnClickListener(v -> closeFabBubbles(true));
        mainStage.addView(fabBubbleBackdrop, UiKit.matchParent());

        fabBubblesStack = new LinearLayout(ctx);
        fabBubblesStack.setOrientation(LinearLayout.VERTICAL);
        fabBubblesStack.setGravity(Gravity.END);
        fabBubblesStack.setClipChildren(false);
        fabBubblesStack.setClipToPadding(false);
        fabBubblesStack.setVisibility(View.GONE);

        bubbleClip = createFabBubble(13, true, () -> {
            closeFabBubbles(true);
            openClipboardPasteModal(host.getModalCard());
        });
        LinearLayout.LayoutParams b3Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b3Lp.bottomMargin = dp(10);
        fabBubblesStack.addView(bubbleClip.pill, b3Lp);

        bubbleNote = createFabBubble(15, false, () -> {
            closeFabBubbles(true);
            promptNewTextFile(host.getModalCard());
        });
        LinearLayout.LayoutParams b2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b2Lp.bottomMargin = dp(10);
        fabBubblesStack.addView(bubbleNote.pill, b2Lp);

        bubbleFolder = createFabBubble(15, false, () -> {
            closeFabBubbles(true);
            promptNewFolder(host.getModalCard());
        });
        fabBubblesStack.addView(bubbleFolder.pill, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams stackLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        stackLp.rightMargin = dp(20);
        mainStage.addView(fabBubblesStack, stackLp);

        fabBtn = new LinearLayout(ctx);
        fabBtn.setOrientation(LinearLayout.HORIZONTAL);
        fabBtn.setGravity(Gravity.CENTER);
        fabBtn.setElevation(dp(11));
        fabBtn.setOnClickListener(v -> {
            if (host.isClipboardActive()) host.executeClipboardPaste();
            else toggleFabBubbles();
        });
        fabBtn.setOnLongClickListener(v -> {
            if (host.isClipboardActive()) return false;
            closeFabBubbles(false);
            promptNewFolder(host.getModalCard());
            return true;
        });

        fabIconIv = new ImageView(ctx);
        fabBtn.addView(fabIconIv, new LinearLayout.LayoutParams(dp(24), dp(24)));

        fabLabelTv = new TextView(ctx);
        fabLabelTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        fabLabelTv.setTypeface(Typeface.DEFAULT_BOLD);
        fabLabelTv.setVisibility(View.GONE);
        LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lblLp.leftMargin = dp(8);
        fabBtn.addView(fabLabelTv, lblLp);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM | Gravity.END);
        lp.rightMargin = dp(20);
        mainStage.addView(fabBtn, lp);
    }

    private FabBubble createFabBubble(int leftPadDp, boolean withBadge, Runnable onClick) {
        FabBubble b = new FabBubble();
        b.pill = new LinearLayout(ctx);
        b.pill.setOrientation(LinearLayout.HORIZONTAL);
        b.pill.setGravity(Gravity.CENTER_VERTICAL);
        b.pill.setPadding(dp(leftPadDp), dp(7), dp(7), dp(7));
        b.pill.setElevation(dp(10));
        b.pill.setOnClickListener(v -> onClick.run());

        if (withBadge) {
            b.badge = new TextView(ctx);
            b.badge.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            b.badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
            b.badge.setPadding(dp(7), dp(2), dp(7), dp(2));
            b.badge.setVisibility(View.GONE);
            LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            badgeLp.rightMargin = dp(8);
            b.pill.addView(b.badge, badgeLp);
        }

        b.label = new TextView(ctx);
        b.label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        b.label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.label.setSingleLine(true);
        LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lblLp.rightMargin = dp(10);
        b.pill.addView(b.label, lblLp);

        b.iconWrap = new FrameLayout(ctx);
        b.icon = new ImageView(ctx);
        b.icon.setScaleType(ImageView.ScaleType.CENTER);
        b.iconWrap.addView(b.icon, new FrameLayout.LayoutParams(dp(17), dp(17), Gravity.CENTER));
        b.pill.addView(b.iconWrap, new LinearLayout.LayoutParams(dp(34), dp(34)));
        return b;
    }

    void applyInsets(int safeBottomPx) {
        FrameLayout.LayoutParams fabLp = (FrameLayout.LayoutParams) fabBtn.getLayoutParams();
        fabLp.bottomMargin = safeBottomPx + dp(18);
        fabBtn.setLayoutParams(fabLp);

        FrameLayout.LayoutParams stackLp = (FrameLayout.LayoutParams) fabBubblesStack.getLayoutParams();
        stackLp.bottomMargin = safeBottomPx + dp(86);
        fabBubblesStack.setLayoutParams(stackLp);
    }

    void applyTheme() {
        styleFabBubble(bubbleClip, strings.get("fab_paste_clipboard"), NFilesIcons.PASTE, theme.accentText);
        bubbleClip.badge.setTextColor(theme.accentOn);
        bubbleClip.badge.setBackground(ThemePalette.rounded(theme.accent, dp(99), 0, 0));
        styleFabBubble(bubbleNote, strings.get("fab_new_file"), NFilesIcons.DOC, theme.text);
        styleFabBubble(bubbleFolder, strings.get("fab_new_folder"), NFilesIcons.FOLDER, theme.text);
        if (fabBubblesOpen) syncFabBubblesClipboardBadge();
    }

    private void styleFabBubble(FabBubble b, String text, int iconId, int iconColor) {
        b.pill.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(theme.surface, dp(99), dp(1), theme.border), theme.ripple, dp(99)));
        b.label.setText(text);
        b.label.setTextColor(theme.text);
        b.iconWrap.setBackground(ThemePalette.oval(theme.surface2, 0, 0));
        b.icon.setImageDrawable(NFilesIcons.of(ctx, iconId, iconColor, 16.5f));
    }

    void setFabVisible(boolean visible) {
        fabBtn.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    void syncFabVisuals(boolean clipboardActive, int clipboardCount, boolean animate) {
        FrameLayout.LayoutParams flp = (FrameLayout.LayoutParams) fabBtn.getLayoutParams();
        if (clipboardActive) {
            closeFabBubbles(false);
            fabIconIv.setRotation(0f);
            flp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            flp.height = dp(56);
            fabBtn.setLayoutParams(flp);
            fabBtn.setPadding(dp(20), 0, dp(22), 0);
            fabBtn.setBackground(ThemePalette.rippleMask(
                    ThemePalette.rounded(theme.accent, dp(99), 0, 0), theme.ripple, dp(99)));
            fabIconIv.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.PASTE, theme.accentOn, 20f));
            fabLabelTv.setText(clipboardCount > 1 ? strings.fmt("paste_count", clipboardCount) : strings.get("paste"));
            fabLabelTv.setTextColor(theme.accentOn);
            fabLabelTv.setVisibility(View.VISIBLE);
            fabBtn.setContentDescription(strings.get("paste"));
        } else {
            flp.width = dp(56);
            flp.height = dp(56);
            fabBtn.setLayoutParams(flp);
            fabBtn.setPadding(0, 0, 0, 0);
            fabBtn.setBackground(ThemePalette.rippleOval(ThemePalette.oval(theme.invBg, 0, 0), theme.ripple));
            fabIconIv.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.PLUS, theme.invText, 24f));
            fabLabelTv.setVisibility(View.GONE);
            fabBtn.setContentDescription(strings.get("new_folder_title"));
        }

        if (animate) {
            fabBtn.setScaleX(0.82f);
            fabBtn.setScaleY(0.82f);
            fabBtn.animate().scaleX(1f).scaleY(1f).setDuration(220L).setInterpolator(UiKit.QS_SPRING).start();
        }
    }

    boolean isFabBubblesOpen() {
        return fabBubblesOpen;
    }

    private void toggleFabBubbles() {
        if (fabBubblesOpen) closeFabBubbles(true);
        else openFabBubbles();
    }

    private void openFabBubbles() {
        if (fabBubblesOpen || host.isClipboardActive() || host.isSelectMode()) return;
        fabBubblesOpen = true;
        host.onFabBubblesChanged();
        syncFabBubblesClipboardBadge();

        fabBubbleBackdrop.setVisibility(View.VISIBLE);
        fabBubblesStack.setVisibility(View.VISIBLE);
        fabIconIv.animate().rotation(45f).setDuration(220L).setInterpolator(UiKit.QS_SPRING).start();

        View[] ordered = {bubbleFolder.pill, bubbleNote.pill, bubbleClip.pill};
        for (int i = 0; i < ordered.length; i++) {
            View b = ordered[i];
            b.animate().cancel();
            b.setAlpha(0f);
            b.setTranslationY(dp(18));
            b.setScaleX(0.86f);
            b.setScaleY(0.86f);
            b.animate()
                    .alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                    .setStartDelay(i * 35L)
                    .setDuration(230L)
                    .setInterpolator(UiKit.QS_SPRING)
                    .start();
        }
    }

    void closeFabBubbles(boolean animate) {
        if (!fabBubblesOpen) return;
        fabBubblesOpen = false;
        host.onFabBubblesChanged();
        fabBubbleBackdrop.setVisibility(View.GONE);
        if (!animate) {
            fabIconIv.animate().cancel();
            fabIconIv.setRotation(0f);
            fabBubblesStack.setVisibility(View.GONE);
            return;
        }
        fabIconIv.animate().rotation(0f).setDuration(190L).setInterpolator(UiKit.EASE_OUT).start();
        View[] ordered = {bubbleClip.pill, bubbleNote.pill, bubbleFolder.pill};
        for (int i = 0; i < ordered.length; i++) {
            View b = ordered[i];
            b.animate().cancel();
            final boolean isLast = (i == ordered.length - 1);
            b.animate()
                    .alpha(0f).translationY(dp(14)).scaleX(0.88f).scaleY(0.88f)
                    .setStartDelay(i * 18L)
                    .setDuration(150L)
                    .setInterpolator(UiKit.EASE_OUT)
                    .withEndAction(() -> {
                        if (isLast && !fabBubblesOpen) {
                            fabBubblesStack.setVisibility(View.GONE);
                        }
                    })
                    .start();
        }
    }

    private ClipboardPayload detectClipboardPayload() {
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) return new ClipboardPayload("empty", null, null, "");
            ClipData clip = cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return new ClipboardPayload("empty", null, null, "");
            ClipData.Item item = clip.getItemAt(0);
            ClipDescription desc = clip.getDescription();
            String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());

            Uri uri = item.getUri();
            if (uri != null) {
                String mime = null;
                try { mime = ctx.getContentResolver().getType(uri); } catch (Throwable ignored) {}
                if (mime == null && desc != null) {
                    for (int i = 0; i < desc.getMimeTypeCount(); i++) {
                        String mt = desc.getMimeType(i);
                        if (mt != null && mt.startsWith("image/")) { mime = mt; break; }
                    }
                }
                if (mime != null && mime.startsWith("image/")) {
                    String ext = ".png";
                    String lower = mime.toLowerCase(Locale.ROOT);
                    if (lower.contains("jpeg") || lower.contains("jpg")) ext = ".jpg";
                    else if (lower.contains("webp")) ext = ".webp";
                    else if (lower.contains("gif")) ext = ".gif";
                    return new ClipboardPayload("img", uri, null, "IMG_" + ts + ext);
                }
            }

            CharSequence cs = item.coerceToText(ctx);
            String txt = cs != null ? cs.toString() : "";
            if (!txt.trim().isEmpty()) {
                String tr = txt.trim();
                boolean looksJson = (tr.startsWith("{") && tr.endsWith("}"))
                        || (tr.startsWith("[") && tr.endsWith("]"));
                if (looksJson) {
                    return new ClipboardPayload("json", null, txt, "Datos_" + ts + ".json");
                }
                return new ClipboardPayload("txt", null, txt, "Nota_" + ts + ".txt");
            }
        } catch (Throwable ignored) {
        }
        return new ClipboardPayload("empty", null, null, "");
    }

    private void syncFabBubblesClipboardBadge() {
        ClipboardPayload p = detectClipboardPayload();
        if ("img".equals(p.kind)) {
            bubbleClip.badge.setText("IMG");
            bubbleClip.badge.setVisibility(View.VISIBLE);
            bubbleClip.icon.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.PASTE, theme.accentText, 16.5f));
        } else if ("json".equals(p.kind)) {
            bubbleClip.badge.setText("JSON");
            bubbleClip.badge.setVisibility(View.VISIBLE);
            bubbleClip.icon.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.PASTE, theme.accentText, 16.5f));
        } else if ("txt".equals(p.kind)) {
            bubbleClip.badge.setText("TXT");
            bubbleClip.badge.setVisibility(View.VISIBLE);
            bubbleClip.icon.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.PASTE, theme.accentText, 16.5f));
        } else {
            bubbleClip.badge.setVisibility(View.GONE);
            bubbleClip.icon.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.PASTE, theme.muted, 16.5f));
        }
    }

    private void promptNewFolder(LinearLayout modalCard) {
        String targetDir = host.resolveCreateTargetDir();
        if (targetDir.isEmpty()) return;

        modalCard.removeAllViews();
        modalCard.addView(UiKit.createSimpleModalHeader(ctx, theme, strings.get("new_folder_title"), host::closeModal));

        EditText inp = UiKit.styledModalInput(ctx, theme, strings.get("folder_nested_hint"), "");
        inp.setImeOptions(EditorInfo.IME_ACTION_DONE);
        modalCard.addView(inp, UiKit.modalFieldParams(ctx));

        LinearLayout treeBox = new LinearLayout(ctx);
        treeBox.setOrientation(LinearLayout.VERTICAL);
        treeBox.setPadding(dp(13), dp(9), dp(13), dp(9));
        treeBox.setBackground(ThemePalette.rounded(theme.bg, dp(16), dp(1), theme.border));
        treeBox.setVisibility(View.GONE);

        TextView treeCountTv = new TextView(ctx);
        treeCountTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        treeCountTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        treeCountTv.setTextColor(theme.accentText);
        treeBox.addView(treeCountTv);

        TextView treePathTv = new TextView(ctx);
        treePathTv.setTypeface(Typeface.MONOSPACE);
        treePathTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        treePathTv.setTextColor(theme.muted);
        LinearLayout.LayoutParams tpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tpLp.topMargin = dp(2);
        treeBox.addView(treePathTv, tpLp);

        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tbLp.bottomMargin = dp(12);
        modalCard.addView(treeBox, tbLp);

        String baseLabel = host.shortFolderDisplayName(targetDir);
        inp.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                String raw = s != null ? s.toString().trim() : "";
                String[] parts = raw.split("/");
                List<String> segs = new ArrayList<>();
                for (String p : parts) {
                    String t = p.trim();
                    if (!t.isEmpty() && !".".equals(t) && !"..".equals(t)) segs.add(t);
                }
                if (segs.size() <= 1) {
                    treeBox.setVisibility(View.GONE);
                } else {
                    treeCountTv.setText(strings.fmt("folder_nested_count", segs.size()));
                    StringBuilder sb = new StringBuilder(baseLabel);
                    for (String seg : segs) sb.append(" › ").append(seg);
                    treePathTv.setText(sb.toString());
                    treeBox.setVisibility(View.VISIBLE);
                }
            }
        });

        Runnable submit = () -> {
            String name = inp.getText() != null ? inp.getText().toString().trim() : "";
            if (name.isEmpty()) return;
            String res = repo.createFolderSync(targetDir, name);
            host.closeModal();
            host.showToast("OK".equals(res) ? strings.fmt("folder_created", name) : res);
            if ("OK".equals(res)) host.refreshListing(false);
        };
        inp.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) { submit.run(); return true; }
            return false;
        });

        modalCard.addView(UiKit.createModalActionRow(
                ctx, theme,
                strings.get("cancel"), Color.TRANSPARENT, theme.muted, false, host::closeModal,
                strings.get("create"), theme.accent, theme.accentOn, submit));

        host.showModalContent();
        host.showKeyboard(inp);
    }

    private void promptNewTextFile(LinearLayout modalCard) {
        String targetDir = host.resolveCreateTargetDir();
        if (targetDir.isEmpty()) return;

        final String[] exts = {".txt", ".md", ".json", ".csv", ".log"};
        final String[] activeExt = {".txt"};

        modalCard.removeAllViews();
        modalCard.addView(UiKit.createEyebrowHeader(
                ctx, theme, strings.get("new_file_tag"), strings.get("new_file_title"), 32, host::closeModal));

        EditText nameInp = UiKit.styledModalInput(ctx, theme, strings.get("new_file_name_hint"), "");
        nameInp.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nLp.topMargin = dp(12);
        modalCard.addView(nameInp, nLp);

        LinearLayout.LayoutParams csLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        csLp.topMargin = dp(10);
        modalCard.addView(buildExtensionChipsRow(nameInp, exts, activeExt), csLp);

        EditText bodyInp = new EditText(ctx);
        bodyInp.setHint(strings.get("new_file_body_hint"));
        bodyInp.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        bodyInp.setGravity(Gravity.TOP | Gravity.START);
        bodyInp.setMinLines(4);
        bodyInp.setMaxLines(6);
        bodyInp.setTypeface(Typeface.MONOSPACE);
        bodyInp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        bodyInp.setTextColor(theme.text);
        bodyInp.setHintTextColor(theme.muted);
        bodyInp.setPadding(dp(14), dp(11), dp(14), dp(11));
        bodyInp.setBackground(ThemePalette.rounded(theme.surface2, dp(18), 0, 0));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = dp(10);
        bLp.bottomMargin = dp(12);
        modalCard.addView(bodyInp, bLp);

        modalCard.addView(buildNoteFooter(targetDir, nameInp, bodyInp, activeExt));

        host.showModalContent();
        host.showKeyboard(nameInp);
    }

    private HorizontalScrollView buildExtensionChipsRow(EditText nameInp, String[] exts, String[] activeExt) {
        HorizontalScrollView chipsScroll = new HorizontalScrollView(ctx);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chipsRow = new LinearLayout(ctx);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);
        final List<TextView> chipViews = new ArrayList<>();

        Runnable syncChips = () -> {
            for (int i = 0; i < exts.length; i++) {
                TextView cv = chipViews.get(i);
                boolean act = exts[i].equals(activeExt[0]);
                cv.setTextColor(act ? theme.accentOn : theme.muted);
                cv.setBackground(ThemePalette.rippleMask(
                        ThemePalette.rounded(act ? theme.accent : theme.surface2, dp(99), 0, 0),
                        theme.ripple, dp(99)));
            }
        };

        for (int i = 0; i < exts.length; i++) {
            final String ext = exts[i];
            TextView chip = new TextView(ctx);
            chip.setText(ext);
            chip.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            chip.setPadding(dp(12), dp(6), dp(12), dp(6));
            chip.setOnClickListener(v -> {
                activeExt[0] = ext;
                String cur = nameInp.getText() != null ? nameInp.getText().toString().trim() : "";
                if (!cur.isEmpty()) {
                    String stripped = cur.replaceFirst("(?i)\\.(txt|md|json|csv|log)$", "");
                    String next = stripped + ext;
                    nameInp.setText(next);
                    nameInp.setSelection(stripped.length());
                }
                syncChips.run();
            });
            LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) chLp.leftMargin = dp(6);
            chipsRow.addView(chip, chLp);
            chipViews.add(chip);
        }
        syncChips.run();
        chipsScroll.addView(chipsRow);

        nameInp.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                String lower = s != null ? s.toString().trim().toLowerCase(Locale.ROOT) : "";
                for (String ext : exts) {
                    if (lower.endsWith(ext) && !ext.equals(activeExt[0])) {
                        activeExt[0] = ext;
                        syncChips.run();
                        break;
                    }
                }
            }
        });
        return chipsScroll;
    }

    private LinearLayout buildNoteFooter(String targetDir, EditText nameInp, EditText bodyInp, String[] activeExt) {
        LinearLayout footer = new LinearLayout(ctx);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);

        TextView bytesTv = new TextView(ctx);
        bytesTv.setText("UTF-8 · 0 B");
        bytesTv.setTypeface(Typeface.MONOSPACE);
        bytesTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        bytesTv.setTextColor(theme.muted);
        footer.addView(bytesTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        bodyInp.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                int len = s != null ? s.toString().getBytes(StandardCharsets.UTF_8).length : 0;
                bytesTv.setText("UTF-8 · " + FileModels.formatSize(len));
            }
        });

        TextView cancel = UiKit.pillButton(ctx, theme, strings.get("cancel"), Color.TRANSPARENT, theme.muted, false);
        cancel.setOnClickListener(v -> host.closeModal());
        footer.addView(cancel);

        TextView save = UiKit.pillButton(ctx, theme, strings.get("save"), theme.accent, theme.accentOn, true);
        save.setOnClickListener(v -> {
            String rawName = nameInp.getText() != null ? nameInp.getText().toString().trim() : "";
            if (rawName.isEmpty()) {
                host.showToast(strings.get("err_empty_name"));
                return;
            }
            if (!rawName.contains(".")) {
                rawName = rawName + activeExt[0];
            }
            String body = bodyInp.getText() != null ? bodyInp.getText().toString() : "";
            String res = repo.createTextFileSync(targetDir, rawName, body, false);
            if (res.startsWith("OK:")) {
                host.closeModal();
                host.showToast(strings.fmt("file_created", res.substring(3)));
                host.refreshListing(false);
            } else {
                host.showToast(res);
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.leftMargin = dp(8);
        footer.addView(save, slp);
        return footer;
    }

    private void openClipboardPasteModal(LinearLayout modalCard) {
        String targetDir = host.resolveCreateTargetDir();
        if (targetDir.isEmpty()) return;

        ClipboardPayload payload = detectClipboardPayload();
        if ("empty".equals(payload.kind)) {
            host.showToast(strings.get("clip_empty"));
            return;
        }

        modalCard.removeAllViews();
        String tagKey = "img".equals(payload.kind) ? "clip_tag_img"
                : ("json".equals(payload.kind) ? "clip_tag_json" : "clip_tag_txt");
        modalCard.addView(UiKit.createEyebrowHeader(
                ctx, theme, strings.get(tagKey),
                strings.fmt("clip_save_in", host.shortFolderDisplayName(targetDir)), 32, host::closeModal));

        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prevLp.topMargin = dp(12);
        modalCard.addView(buildClipboardPreview(payload), prevLp);

        EditText fnInp = UiKit.styledModalInput(ctx, theme, strings.get("new_file_name_hint"), payload.suggestedName);
        fnInp.setTypeface(Typeface.MONOSPACE);
        fnInp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        fnInp.setImeOptions(EditorInfo.IME_ACTION_DONE);
        modalCard.addView(fnInp, UiKit.modalFieldParams(ctx));

        Runnable submit = () -> {
            String fileName = fnInp.getText() != null ? fnInp.getText().toString().trim() : "";
            if (fileName.isEmpty()) {
                host.showToast(strings.get("err_empty_name"));
                return;
            }
            if ("img".equals(payload.kind) && payload.imageUri != null) {
                host.closeModal();
                repo.saveClipboardUriAsync(payload.imageUri, targetDir, fileName, res -> {
                    if (res != null && res.startsWith("OK:")) {
                        host.showToast(strings.fmt("clip_saved", res.substring(3)));
                        host.refreshListing(false);
                    } else {
                        host.showToast(res != null ? res : strings.get("clip_read_err"));
                    }
                });
            } else {
                String res = repo.createTextFileSync(targetDir, fileName, payload.text, true);
                host.closeModal();
                if (res.startsWith("OK:")) {
                    host.showToast(strings.fmt("clip_saved", res.substring(3)));
                    host.refreshListing(false);
                } else {
                    host.showToast(res);
                }
            }
        };
        fnInp.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) { submit.run(); return true; }
            return false;
        });

        modalCard.addView(UiKit.createModalActionRow(
                ctx, theme,
                strings.get("cancel"), Color.TRANSPARENT, theme.muted, false, host::closeModal,
                strings.get("clip_save_btn"), theme.accent, theme.accentOn, submit));

        host.showModalContent();
    }

    private View buildClipboardPreview(ClipboardPayload payload) {
        if ("img".equals(payload.kind) && payload.imageUri != null) {
            FrameLayout imgWrap = new FrameLayout(ctx);
            imgWrap.setBackground(ThemePalette.rounded(0xFF0B0B0C, dp(18), 0, 0));
            imgWrap.setClipToOutline(true);

            ImageView previewIv = new ImageView(ctx);
            previewIv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            imgWrap.addView(previewIv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(150), Gravity.CENTER));

            Bitmap thumb = decodeBoundedClipboardBitmap(payload.imageUri, 640);
            if (thumb != null) {
                previewIv.setImageBitmap(thumb);
            } else {
                previewIv.setScaleType(ImageView.ScaleType.CENTER);
                previewIv.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.IMAGE, 0x99FFFFFF, 34f));
            }
            return imgWrap;
        }
        UiKit.MaxHeightScrollView sv = new UiKit.MaxHeightScrollView(ctx, dp(125));
        sv.setBackground(ThemePalette.rounded(theme.surface2, dp(18), 0, 0));
        sv.setPadding(dp(13), dp(11), dp(13), dp(11));
        TextView snip = new TextView(ctx);
        String raw = payload.text != null ? payload.text : "";
        snip.setText(raw.length() > 600 ? raw.substring(0, 600) + "…" : raw);
        snip.setTypeface(Typeface.MONOSPACE);
        snip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        snip.setTextColor(theme.text);
        sv.addView(snip);
        return sv;
    }

    private Bitmap decodeBoundedClipboardBitmap(Uri uri, int maxSide) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream is = ctx.getContentResolver().openInputStream(uri)) {
                if (is == null) return null;
                BitmapFactory.decodeStream(is, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            int sample = 1;
            while ((bounds.outWidth / sample) > maxSide || (bounds.outHeight / sample) > maxSide) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            try (InputStream is2 = ctx.getContentResolver().openInputStream(uri)) {
                if (is2 == null) return null;
                return BitmapFactory.decodeStream(is2, null, opts);
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    void openRenameModal(LinearLayout modalCard, String path) {
        int slash = path.lastIndexOf('/');
        String oldName = slash >= 0 ? path.substring(slash + 1) : path;

        modalCard.removeAllViews();
        modalCard.addView(UiKit.createSimpleModalHeader(ctx, theme, strings.get("rename_title"), host::closeModal));

        EditText inp = UiKit.styledModalInput(ctx, theme, strings.get("rename_hint"), oldName);
        inp.setImeOptions(EditorInfo.IME_ACTION_DONE);
        modalCard.addView(inp, UiKit.modalFieldParams(ctx));

        Runnable submit = () -> {
            String name = inp.getText() != null ? inp.getText().toString().trim() : "";
            if (name.isEmpty()) return;
            String res = repo.renameItemSync(path, name);
            host.closeModal();
            host.showToast("OK".equals(res) ? strings.fmt("renamed_to", name) : res);
            if ("OK".equals(res)) {
                String parentDir = slash >= 0 ? path.substring(0, slash) : "";
                String newPath = parentDir.isEmpty() ? name : (parentDir + "/" + name);
                host.onItemRenamed(path, newPath);
                host.refreshListing(false);
                if (host.isStorageOpen()) host.triggerStorageScan();
            }
        };
        inp.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) { submit.run(); return true; }
            return false;
        });

        modalCard.addView(UiKit.createModalActionRow(
                ctx, theme,
                strings.get("cancel"), Color.TRANSPARENT, theme.muted, false, host::closeModal,
                strings.get("save"), theme.invBg, theme.invText, submit));

        if (!host.isModalOpen()) host.showModalContent();
        host.showKeyboard(inp);
    }

    void showDeleteConfirmModal(LinearLayout modalCard, String title, String desc, List<String> paths) {
        modalCard.removeAllViews();
        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        t.setTextColor(theme.text);
        modalCard.addView(t);

        TextView d = new TextView(ctx);
        d.setText(desc);
        d.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        d.setTextColor(theme.muted);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(8);
        dlp.bottomMargin = dp(16);
        modalCard.addView(d, dlp);

        modalCard.addView(UiKit.createModalActionRow(
                ctx, theme,
                strings.get("cancel"), theme.surface2, theme.text, true, host::closeModal,
                strings.get("confirm_delete"), theme.danger, Color.WHITE, () -> {
                    host.closeModal();
                    host.onDeleteConfirmed(paths);
                }));

        if (!host.isModalOpen()) host.showModalContent();
    }

    private int dp(float v) {
        return ThemePalette.dp(ctx, v);
    }
}
