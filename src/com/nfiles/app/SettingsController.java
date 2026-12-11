package com.nfiles.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.RenderEffect;
import android.graphics.Typeface;
import android.os.Build;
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

import com.nfiles.app.ThemePalette.AccentConfig;

import java.util.HashMap;
import java.util.Map;

/**
 * Manages the Extended Settings sub-screen (Theme, Typography, Language entry,
 * WCAG AA Accent Picker, Background Surface) and the Language Picker pop-up overlay.
 */
final class SettingsController {

    interface Host {
        String getThemeMode();
        String getAccentKey();
        String getBgMode();
        String getLangMode();
        void onSetThemeMode(String mode);
        void onSetTitleFont(String font);
        void onSetAccentKey(String key);
        void onSetBgMode(String bg);
        void onSetLanguageMode(String id);
        void onSettingsOpened();
        void onSettingsClosed();
        void onHideKeyboard();
        void onSyncBackgroundBlur();
        boolean isUpdateAvailable();
        boolean isUpdateChecking();
        boolean isUpdateUpToDate();
        String getAvailableUpdateTag();
        void onCheckUpdates();
    }

    private static final String APP_VERSION_BADGE = "NFILES · v" + UpdateController.CURRENT_VERSION + " NATIVE";

    private final Context ctx;
    private final ThemePalette theme;
    private final AppStrings strings;
    private final Host host;

    private boolean settingsOpen = false;
    private boolean langPopupOpen = false;

    private ScrollView settingsScreen;
    private LinearLayout settingsStack;
    private ImageView settingsBackBtn;
    private TextView settingsVersionTv;
    private TextView settingsSerifTitle;
    private DotMatrixView settingsDotTitle;
    private LinearLayout settingsGroup1;
    private View settingsDivider1;
    private TextView sThemeTitleTv;
    private TextView sThemeSubTv;
    private LinearLayout sThemeSeg;
    private final Map<String, TextView> themeButtons = new HashMap<>();
    private TextView sFontTitleTv;
    private TextView sFontSubTv;
    private LinearLayout sFontSeg;
    private final Map<String, TextView> fontButtons = new HashMap<>();
    private LinearLayout settingsLangCard;
    private TextView langRowCodeBubble;
    private TextView sLangTitleTv;
    private TextView sLangCurrentTv;
    private TextView langRowBadge;
    private ImageView sLangChevron;
    private LinearLayout settingsGroup2;
    private TextView sAccentTitleTv;
    private TextView sAccentSubTv;
    private TextView accentNameBadge;
    private LinearLayout accentSwatchesRow;
    private LinearLayout settingsGroup3;
    private TextView sBgTitleTv;
    private TextView sBgSubTv;
    private final Map<String, LinearLayout> bgButtons = new HashMap<>();
    private TextView amoledLockHint;
    private LinearLayout settingsUpdateCard;
    private FrameLayout updateIconCircle;
    private ImageView updateIconIv;
    private TextView sUpdateTitleTv;
    private TextView sUpdateSubTv;
    private TextView updateRowBadge;
    private ImageView sUpdateChevron;

    private FrameLayout langOverlay;
    private LinearLayout langPanel;
    private TextView langPopupTitleTv;
    private ImageView langPopupCloseBtn;
    private LinearLayout langPopupList;

    SettingsController(Context ctx, ThemePalette theme, AppStrings strings, Host host) {
        this.ctx = ctx;
        this.theme = theme;
        this.strings = strings;
        this.host = host;
    }

    void buildSettingsScreen(FrameLayout rootContainer) {
        settingsScreen = new ScrollView(ctx);
        settingsScreen.setVisibility(View.GONE);
        settingsScreen.setFillViewport(true);
        settingsScreen.setVerticalScrollBarEnabled(false);
        settingsScreen.setOverScrollMode(View.OVER_SCROLL_ALWAYS);

        settingsStack = new LinearLayout(ctx);
        settingsStack.setOrientation(LinearLayout.VERTICAL);
        settingsScreen.addView(settingsStack, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        settingsStack.addView(buildTopBar());
        settingsStack.addView(buildTitleBox());

        LinearLayout.LayoutParams g1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        g1Lp.bottomMargin = dp(14);
        settingsStack.addView(buildThemeAndFontCard(), g1Lp);

        LinearLayout.LayoutParams langCardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        langCardLp.bottomMargin = dp(14);
        settingsStack.addView(buildLanguageCard(), langCardLp);

        LinearLayout.LayoutParams g2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        g2Lp.bottomMargin = dp(14);
        settingsStack.addView(buildAccentCard(), g2Lp);

        LinearLayout.LayoutParams g3Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        g3Lp.bottomMargin = dp(14);
        settingsStack.addView(buildBackgroundCard(), g3Lp);

        settingsStack.addView(buildUpdatesCard());

        rootContainer.addView(settingsScreen, UiKit.matchParent());
    }

    private LinearLayout buildTopBar() {
        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        settingsBackBtn = new ImageView(ctx);
        settingsBackBtn.setScaleType(ImageView.ScaleType.CENTER);
        settingsBackBtn.setOnClickListener(v -> closeSettings());
        top.addView(settingsBackBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));
        top.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        settingsVersionTv = new TextView(ctx);
        settingsVersionTv.setText(APP_VERSION_BADGE);
        settingsVersionTv.setTypeface(Typeface.MONOSPACE);
        settingsVersionTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        top.addView(settingsVersionTv);
        return top;
    }

    private FrameLayout buildTitleBox() {
        FrameLayout titleBox = new FrameLayout(ctx);
        titleBox.setPadding(dp(4), dp(14), dp(4), dp(14));
        settingsSerifTitle = new TextView(ctx);
        settingsSerifTitle.setTypeface(Typeface.SERIF);
        settingsSerifTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 34);
        settingsSerifTitle.setIncludeFontPadding(false);
        titleBox.addView(settingsSerifTitle);

        settingsDotTitle = new DotMatrixView(ctx);
        settingsDotTitle.setPadding(0, dp(4), 0, dp(2));
        titleBox.addView(settingsDotTitle);
        return titleBox;
    }

    private LinearLayout buildThemeAndFontCard() {
        settingsGroup1 = new LinearLayout(ctx);
        settingsGroup1.setOrientation(LinearLayout.VERTICAL);

        LinearLayout themePad = new LinearLayout(ctx);
        themePad.setOrientation(LinearLayout.VERTICAL);
        themePad.setPadding(dp(16), dp(16), dp(16), dp(16));
        sThemeTitleTv = new TextView(ctx);
        sThemeTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        sThemeTitleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        themePad.addView(sThemeTitleTv);

        sThemeSubTv = new TextView(ctx);
        sThemeSubTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        themePad.addView(sThemeSubTv);

        sThemeSeg = new LinearLayout(ctx);
        sThemeSeg.setOrientation(LinearLayout.HORIZONTAL);
        sThemeSeg.setPadding(dp(4), dp(4), dp(4), dp(4));
        String[] themeKeys = {"light", "dark", "system"};
        for (String key : themeKeys) {
            TextView btn = new TextView(ctx);
            btn.setGravity(Gravity.CENTER);
            btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            btn.setPadding(dp(4), dp(9), dp(4), dp(9));
            btn.setOnClickListener(v -> host.onSetThemeMode(key));
            themeButtons.put(key, btn);
            sThemeSeg.addView(btn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        LinearLayout.LayoutParams tSegLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tSegLp.topMargin = dp(12);
        themePad.addView(sThemeSeg, tSegLp);
        settingsGroup1.addView(themePad);

        settingsDivider1 = UiKit.createDivider(ctx, theme, 0);
        settingsGroup1.addView(settingsDivider1);

        LinearLayout fontRow = new LinearLayout(ctx);
        fontRow.setOrientation(LinearLayout.HORIZONTAL);
        fontRow.setGravity(Gravity.CENTER_VERTICAL);
        fontRow.setPadding(dp(16), dp(16), dp(16), dp(16));

        LinearLayout fontTextCol = new LinearLayout(ctx);
        fontTextCol.setOrientation(LinearLayout.VERTICAL);
        sFontTitleTv = new TextView(ctx);
        sFontTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        sFontTitleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        fontTextCol.addView(sFontTitleTv);

        sFontSubTv = new TextView(ctx);
        sFontSubTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        fontTextCol.addView(sFontSubTv);
        LinearLayout.LayoutParams ftLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ftLp.rightMargin = dp(10);
        fontRow.addView(fontTextCol, ftLp);

        sFontSeg = new LinearLayout(ctx);
        sFontSeg.setOrientation(LinearLayout.HORIZONTAL);
        sFontSeg.setPadding(dp(3), dp(3), dp(3), dp(3));
        String[][] fontOpts = {{"serif", "Serif"}, {"dotmatrix", "DotMatrix"}};
        for (String[] opt : fontOpts) {
            final String key = opt[0];
            TextView btn = new TextView(ctx);
            btn.setText(opt[1]);
            btn.setSingleLine(true);
            btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            if ("dotmatrix".equals(key)) btn.setTypeface(Typeface.MONOSPACE);
            btn.setPadding(dp(12), dp(7), dp(12), dp(7));
            btn.setOnClickListener(v -> host.onSetTitleFont(key));
            fontButtons.put(key, btn);
            sFontSeg.addView(btn);
        }
        fontRow.addView(sFontSeg);
        settingsGroup1.addView(fontRow);
        return settingsGroup1;
    }

    private LinearLayout buildLanguageCard() {
        settingsLangCard = new LinearLayout(ctx);
        settingsLangCard.setOrientation(LinearLayout.HORIZONTAL);
        settingsLangCard.setGravity(Gravity.CENTER_VERTICAL);
        settingsLangCard.setPadding(dp(16), dp(14), dp(14), dp(14));
        settingsLangCard.setOnClickListener(v -> openLanguagePopup());

        langRowCodeBubble = new TextView(ctx);
        langRowCodeBubble.setGravity(Gravity.CENTER);
        langRowCodeBubble.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        langRowCodeBubble.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        langRowCodeBubble.setIncludeFontPadding(false);
        LinearLayout.LayoutParams lcbLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        lcbLp.rightMargin = dp(12);
        settingsLangCard.addView(langRowCodeBubble, lcbLp);

        LinearLayout langTextCol = new LinearLayout(ctx);
        langTextCol.setOrientation(LinearLayout.VERTICAL);
        sLangTitleTv = new TextView(ctx);
        sLangTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        sLangTitleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        langTextCol.addView(sLangTitleTv);

        sLangCurrentTv = new TextView(ctx);
        sLangCurrentTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        sLangCurrentTv.setSingleLine(true);
        sLangCurrentTv.setEllipsize(TextUtils.TruncateAt.END);
        langTextCol.addView(sLangCurrentTv);
        LinearLayout.LayoutParams ltcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ltcLp.rightMargin = dp(8);
        settingsLangCard.addView(langTextCol, ltcLp);

        langRowBadge = new TextView(ctx);
        langRowBadge.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        langRowBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        langRowBadge.setPadding(dp(10), dp(5), dp(10), dp(5));
        LinearLayout.LayoutParams lrbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lrbLp.rightMargin = dp(6);
        settingsLangCard.addView(langRowBadge, lrbLp);

        sLangChevron = new ImageView(ctx);
        settingsLangCard.addView(sLangChevron, new LinearLayout.LayoutParams(dp(16), dp(16)));
        return settingsLangCard;
    }

    private LinearLayout buildAccentCard() {
        settingsGroup2 = new LinearLayout(ctx);
        settingsGroup2.setOrientation(LinearLayout.VERTICAL);
        settingsGroup2.setPadding(dp(16), dp(16), dp(16), dp(16));

        LinearLayout accHdr = new LinearLayout(ctx);
        accHdr.setOrientation(LinearLayout.HORIZONTAL);
        accHdr.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout accCol = new LinearLayout(ctx);
        accCol.setOrientation(LinearLayout.VERTICAL);
        sAccentTitleTv = new TextView(ctx);
        sAccentTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        sAccentTitleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        accCol.addView(sAccentTitleTv);

        sAccentSubTv = new TextView(ctx);
        sAccentSubTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        accCol.addView(sAccentSubTv);
        LinearLayout.LayoutParams acLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        acLp.rightMargin = dp(8);
        accHdr.addView(accCol, acLp);

        accentNameBadge = new TextView(ctx);
        accentNameBadge.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        accentNameBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        accentNameBadge.setPadding(dp(10), dp(5), dp(10), dp(5));
        accHdr.addView(accentNameBadge);
        settingsGroup2.addView(accHdr);

        accentSwatchesRow = new LinearLayout(ctx);
        accentSwatchesRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swLp.topMargin = dp(14);
        settingsGroup2.addView(accentSwatchesRow, swLp);
        return settingsGroup2;
    }

    private LinearLayout buildBackgroundCard() {
        settingsGroup3 = new LinearLayout(ctx);
        settingsGroup3.setOrientation(LinearLayout.VERTICAL);
        settingsGroup3.setPadding(dp(16), dp(16), dp(16), dp(16));

        sBgTitleTv = new TextView(ctx);
        sBgTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        sBgTitleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        settingsGroup3.addView(sBgTitleTv);

        sBgSubTv = new TextView(ctx);
        sBgSubTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        settingsGroup3.addView(sBgSubTv);

        LinearLayout bgRow = new LinearLayout(ctx);
        bgRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = dp(12);

        String[] bgKeys = {"matte", "dots", "amoled"};
        for (int i = 0; i < bgKeys.length; i++) {
            final String key = bgKeys[i];
            LinearLayout opt = new LinearLayout(ctx);
            opt.setOrientation(LinearLayout.VERTICAL);
            opt.setGravity(Gravity.CENTER);
            opt.setPadding(dp(8), dp(13), dp(8), dp(13));
            opt.setOnClickListener(v -> host.onSetBgMode(key));

            View preview = new View(ctx);
            if ("amoled".equals(key)) {
                preview.setBackground(ThemePalette.oval(Color.BLACK, dp(1.5f), 0x66FFFFFF));
            } else if ("dots".equals(key)) {
                preview.setBackground(ThemePalette.rounded(0x33888888, dp(5), dp(1.5f), 0x88888888));
            } else {
                preview.setBackground(ThemePalette.oval(Color.TRANSPARENT, dp(1.5f), 0x88888888));
            }
            opt.addView(preview, new LinearLayout.LayoutParams(dp(20), dp(20)));

            TextView lbl = new TextView(ctx);
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            lbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            lbl.setTag("label");
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lLp.topMargin = dp(7);
            opt.addView(lbl, lLp);

            if ("amoled".equals(key)) {
                amoledLockHint = new TextView(ctx);
                amoledLockHint.setTypeface(Typeface.MONOSPACE);
                amoledLockHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f);
                amoledLockHint.setAlpha(0.75f);
                opt.addView(amoledLockHint);
            }

            bgButtons.put(key, opt);
            LinearLayout.LayoutParams oLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) oLp.leftMargin = dp(8);
            bgRow.addView(opt, oLp);
        }
        settingsGroup3.addView(bgRow, brLp);
        return settingsGroup3;
    }

    private LinearLayout buildUpdatesCard() {
        settingsUpdateCard = new LinearLayout(ctx);
        settingsUpdateCard.setOrientation(LinearLayout.HORIZONTAL);
        settingsUpdateCard.setGravity(Gravity.CENTER_VERTICAL);
        settingsUpdateCard.setPadding(dp(16), dp(14), dp(14), dp(14));
        settingsUpdateCard.setOnClickListener(v -> host.onCheckUpdates());

        updateIconCircle = new FrameLayout(ctx);
        updateIconIv = new ImageView(ctx);
        updateIconCircle.addView(updateIconIv, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        LinearLayout.LayoutParams uicLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        uicLp.rightMargin = dp(12);
        settingsUpdateCard.addView(updateIconCircle, uicLp);

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        sUpdateTitleTv = new TextView(ctx);
        sUpdateTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        sUpdateTitleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        textCol.addView(sUpdateTitleTv);

        sUpdateSubTv = new TextView(ctx);
        sUpdateSubTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        sUpdateSubTv.setSingleLine(true);
        sUpdateSubTv.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(sUpdateSubTv);
        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tcLp.rightMargin = dp(8);
        settingsUpdateCard.addView(textCol, tcLp);

        updateRowBadge = new TextView(ctx);
        updateRowBadge.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        updateRowBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        updateRowBadge.setPadding(dp(10), dp(5), dp(10), dp(5));
        LinearLayout.LayoutParams urbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        urbLp.rightMargin = dp(6);
        settingsUpdateCard.addView(updateRowBadge, urbLp);

        sUpdateChevron = new ImageView(ctx);
        settingsUpdateCard.addView(sUpdateChevron, new LinearLayout.LayoutParams(dp(16), dp(16)));
        return settingsUpdateCard;
    }

    void buildLanguagePopup(FrameLayout rootContainer) {
        langOverlay = new FrameLayout(ctx);
        langOverlay.setVisibility(View.GONE);
        langOverlay.setClickable(true);
        langOverlay.setOnClickListener(v -> closeLanguagePopup());

        langPanel = new LinearLayout(ctx);
        langPanel.setOrientation(LinearLayout.VERTICAL);
        langPanel.setPadding(dp(16), dp(16), dp(16), dp(16));
        langPanel.setElevation(dp(16));
        langPanel.setClickable(true);

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(4), 0, dp(2), dp(12));

        langPopupTitleTv = new TextView(ctx);
        langPopupTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        langPopupTitleTv.setTypeface(Typeface.DEFAULT_BOLD);
        hdr.addView(langPopupTitleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        langPopupCloseBtn = UiKit.createCircleCloseButton(ctx, theme, 32, v -> closeLanguagePopup());
        hdr.addView(langPopupCloseBtn);
        langPanel.addView(hdr);

        ScrollView sv = new ScrollView(ctx);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);

        langPopupList = new LinearLayout(ctx);
        langPopupList.setOrientation(LinearLayout.VERTICAL);
        sv.addView(langPopupList, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        langPanel.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int maxPanelW = Math.min(dp(344), Math.max(dp(280), ctx.getResources().getDisplayMetrics().widthPixels - dp(32)));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                maxPanelW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        langOverlay.addView(langPanel, lp);

        rootContainer.addView(langOverlay, UiKit.matchParent());
    }

    void applyInsets(int safeTopPx, int safeBottomPx) {
        settingsStack.setPadding(dp(16), safeTopPx + dp(8), dp(16), safeBottomPx + dp(32));

        FrameLayout.LayoutParams langLp = (FrameLayout.LayoutParams) langPanel.getLayoutParams();
        langLp.topMargin = safeTopPx + dp(28);
        langLp.bottomMargin = safeBottomPx + dp(28);
        langPanel.setLayoutParams(langLp);
    }

    void applyTheme() {
        settingsScreen.setBackground(theme.createRootBackground(ctx));
        settingsBackBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.BACK, theme.text, 18f));
        settingsBackBtn.setBackground(ThemePalette.rippleOval(
                ThemePalette.oval(theme.surface, dp(1), theme.border), theme.ripple));
        settingsVersionTv.setTextColor(theme.muted);

        UiKit.bindNFilesTitle(settingsSerifTitle, settingsDotTitle, strings.get("settings_title"), theme);

        String themeMode = host.getThemeMode();
        settingsGroup1.setBackground(ThemePalette.rounded(theme.surface, dp(26), dp(1), theme.border));
        settingsDivider1.setBackgroundColor(theme.divider);
        sThemeTitleTv.setText(strings.get("theme_title"));
        sThemeTitleTv.setTextColor(theme.text);
        sThemeSubTv.setText(strings.get("theme_sub"));
        sThemeSubTv.setTextColor(theme.muted);
        sThemeSeg.setBackground(ThemePalette.rounded(theme.surface2, dp(99), 0, 0));
        for (Map.Entry<String, TextView> e : themeButtons.entrySet()) {
            String key = e.getKey();
            boolean act = key.equals(themeMode);
            TextView b = e.getValue();
            b.setText(strings.get("theme_" + key));
            b.setTextColor(act ? theme.invText : theme.text);
            b.setTypeface(null, act ? Typeface.BOLD : Typeface.NORMAL);
            b.setBackground(act ? ThemePalette.rounded(theme.invBg, dp(99), 0, 0) : null);
        }

        boolean latin = strings.isLatinScript();
        sFontTitleTv.setText(strings.get("font_title"));
        sFontTitleTv.setTextColor(theme.text);
        sFontSubTv.setText(strings.get(latin ? "font_sub" : "font_sub_locked"));
        sFontSubTv.setTextColor(theme.muted);
        sFontSeg.setBackground(ThemePalette.rounded(theme.surface2, dp(99), 0, 0));
        for (Map.Entry<String, TextView> e : fontButtons.entrySet()) {
            String key = e.getKey();
            boolean isDotMatrix = "dotmatrix".equals(key);
            boolean dotDisabled = isDotMatrix && !latin;
            boolean act = key.equals(theme.titleFont);
            TextView b = e.getValue();
            b.setText(isDotMatrix ? (dotDisabled ? "DotMatrix ⊘" : "DotMatrix") : "Serif");
            b.setAlpha(dotDisabled ? 0.36f : 1f);
            b.setTextColor(act ? theme.invText : theme.text);
            b.setBackground(act ? ThemePalette.rounded(theme.invBg, dp(99), 0, 0) : null);
        }

        String langMode = host.getLangMode();
        AppStrings.LangOption effectiveOpt = strings.getOption(strings.getEffectiveLang());
        settingsLangCard.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(theme.surface, dp(26), dp(1), theme.border), theme.ripple, dp(26)));
        langRowCodeBubble.setText(effectiveOpt.code);
        langRowCodeBubble.setTextColor(theme.text);
        langRowCodeBubble.setBackground(ThemePalette.oval(theme.surface2, 0, 0));
        sLangTitleTv.setText(strings.get("lang_title"));
        sLangTitleTv.setTextColor(theme.text);
        String langCurrentSub = "system".equals(langMode)
                ? (strings.get("theme_system") + " · " + effectiveOpt.nativeName)
                : effectiveOpt.nativeName;
        sLangCurrentTv.setText(langCurrentSub);
        sLangCurrentTv.setTextColor(theme.muted);
        langRowBadge.setText("system".equals(langMode) ? "AUTO" : effectiveOpt.code);
        langRowBadge.setTextColor(theme.accentText);
        langRowBadge.setBackground(ThemePalette.rounded(theme.surface2, dp(99), 0, 0));
        sLangChevron.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.CHEVRON_RIGHT, theme.muted, 15f));

        langOverlay.setBackgroundColor(theme.scrim);
        langPanel.setBackground(ThemePalette.rounded(theme.surface, dp(28), dp(1), theme.border));
        langPopupTitleTv.setText(strings.get("lang_pick_title"));
        langPopupTitleTv.setTextColor(theme.text);
        langPopupCloseBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.CLOSE, theme.text, 14f));
        langPopupCloseBtn.setBackground(ThemePalette.rippleOval(ThemePalette.oval(theme.surface2, 0, 0), theme.ripple));
        if (langPopupOpen) populateLanguagePopupList();

        String accentKey = host.getAccentKey();
        settingsGroup2.setBackground(ThemePalette.rounded(theme.surface, dp(26), dp(1), theme.border));
        sAccentTitleTv.setText(strings.get("accent_title"));
        sAccentTitleTv.setTextColor(theme.text);
        sAccentSubTv.setText(strings.get("accent_sub"));
        sAccentSubTv.setTextColor(theme.muted);
        accentNameBadge.setText(strings.accentLabel(accentKey).toUpperCase(strings.getLocale()));
        accentNameBadge.setTextColor(theme.accentText);
        accentNameBadge.setBackground(ThemePalette.rounded(theme.surface2, dp(99), 0, 0));
        rebuildAccentSwatches(accentKey);

        String bgMode = host.getBgMode();
        settingsGroup3.setBackground(ThemePalette.rounded(theme.surface, dp(26), dp(1), theme.border));
        sBgTitleTv.setText(strings.get("bg_title"));
        sBgTitleTv.setTextColor(theme.text);
        sBgSubTv.setText(strings.get("bg_sub"));
        sBgSubTv.setTextColor(theme.muted);
        for (Map.Entry<String, LinearLayout> e : bgButtons.entrySet()) {
            String key = e.getKey();
            LinearLayout opt = e.getValue();
            boolean isAmoledLocked = "amoled".equals(key) && !theme.dark;
            boolean act = key.equals(bgMode);
            opt.setAlpha(isAmoledLocked ? 0.35f : 1f);
            opt.setEnabled(!isAmoledLocked);
            opt.setBackground(ThemePalette.rippleMask(
                    ThemePalette.rounded(theme.surface2, dp(18), act ? dp(2) : 0, act ? theme.accent : 0),
                    theme.ripple, dp(18)));
            TextView lbl = opt.findViewWithTag("label");
            if (lbl != null) {
                lbl.setText(strings.get("bg_" + key));
                lbl.setTextColor(theme.text);
            }
        }
        amoledLockHint.setText(strings.get("amoled_dark_only"));
        amoledLockHint.setTextColor(theme.muted);
        amoledLockHint.setVisibility(theme.dark ? View.GONE : View.VISIBLE);
        syncUpdateCard();
    }

    void syncUpdateCard() {
        settingsUpdateCard.setBackground(ThemePalette.rippleMask(
                ThemePalette.rounded(theme.surface, dp(26), dp(1), theme.border), theme.ripple, dp(26)));
        sUpdateTitleTv.setText(strings.get("update_title"));
        sUpdateTitleTv.setTextColor(theme.text);
        sUpdateChevron.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.CHEVRON_RIGHT, theme.muted, 15f));

        if (host.isUpdateChecking()) {
            updateIconCircle.setBackground(ThemePalette.oval(theme.surface2, 0, 0));
            updateIconIv.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.DOWNLOAD, theme.text, 18f));
            sUpdateSubTv.setText(strings.get("update_sub_checking"));
            sUpdateSubTv.setTextColor(theme.muted);
            updateRowBadge.setText(strings.get("update_checking_badge"));
            updateRowBadge.setTextColor(theme.muted);
            updateRowBadge.setBackground(ThemePalette.rounded(theme.surface2, dp(99), 0, 0));
        } else if (host.isUpdateAvailable()) {
            String tag = host.getAvailableUpdateTag();
            updateIconCircle.setBackground(ThemePalette.oval(theme.accent, 0, 0));
            updateIconIv.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.DOWNLOAD, Color.WHITE, 18f));
            sUpdateSubTv.setText(strings.fmt("update_sub_available", tag));
            sUpdateSubTv.setTextColor(theme.accentText);
            updateRowBadge.setText(tag);
            updateRowBadge.setTextColor(theme.accentOn);
            updateRowBadge.setBackground(ThemePalette.rounded(theme.accent, dp(99), 0, 0));
        } else if (host.isUpdateUpToDate()) {
            updateIconCircle.setBackground(ThemePalette.oval(theme.surface2, 0, 0));
            updateIconIv.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.DOWNLOAD, theme.text, 18f));
            sUpdateSubTv.setText(strings.get("update_none_available"));
            sUpdateSubTv.setTextColor(theme.muted);
            updateRowBadge.setText(strings.get("update_up_to_date_badge"));
            updateRowBadge.setTextColor(theme.text);
            updateRowBadge.setBackground(ThemePalette.rounded(theme.surface2, dp(99), 0, 0));
        } else {
            String curTag = "v" + UpdateController.CURRENT_VERSION;
            updateIconCircle.setBackground(ThemePalette.oval(theme.surface2, 0, 0));
            updateIconIv.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.DOWNLOAD, theme.text, 18f));
            sUpdateSubTv.setText(strings.fmt("update_sub_default", curTag));
            sUpdateSubTv.setTextColor(theme.muted);
            updateRowBadge.setText(curTag);
            updateRowBadge.setTextColor(theme.text);
            updateRowBadge.setBackground(ThemePalette.rounded(theme.surface2, dp(99), 0, 0));
        }
    }

    private void rebuildAccentSwatches(String accentKey) {
        accentSwatchesRow.removeAllViews();
        for (AccentConfig cfg : ThemePalette.ACCENTS.values()) {
            boolean act = cfg.key.equals(accentKey);
            int swatchColor = theme.dark ? cfg.darkAccent : cfg.lightAccent;
            int onColor = theme.dark ? cfg.darkOn : cfg.lightOn;

            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setOnClickListener(v -> host.onSetAccentKey(cfg.key));

            FrameLayout ring = new FrameLayout(ctx);
            ring.setPadding(dp(3), dp(3), dp(3), dp(3));
            if (act) {
                ring.setBackground(ThemePalette.oval(Color.TRANSPARENT, dp(2), swatchColor));
            }

            FrameLayout dot = new FrameLayout(ctx);
            dot.setBackground(ThemePalette.rippleOval(
                    ThemePalette.oval(swatchColor, act ? 0 : dp(1), theme.border), theme.ripple));
            if (act) {
                ImageView check = new ImageView(ctx);
                check.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.CHECK, onColor, 16f));
                dot.addView(check, new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
            }
            ring.addView(dot, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));
            col.addView(ring, new LinearLayout.LayoutParams(dp(48), dp(48)));

            TextView lbl = new TextView(ctx);
            lbl.setText(strings.accentShort(cfg.key));
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            lbl.setTextColor(act ? theme.text : theme.muted);
            lbl.setSingleLine(true);
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lLp.topMargin = dp(5);
            col.addView(lbl, lLp);

            accentSwatchesRow.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
    }

    boolean isSettingsOpen() {
        return settingsOpen;
    }

    boolean isLangPopupOpen() {
        return langPopupOpen;
    }

    void setRenderEffect(RenderEffect fx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            settingsScreen.setRenderEffect(settingsOpen ? fx : null);
        }
    }

    View getSettingsScreen() {
        return settingsScreen;
    }

    void openSettings() {
        settingsOpen = true;
        host.onSettingsOpened();
        settingsScreen.animate().cancel();
        settingsScreen.animate().withEndAction(null);
        settingsScreen.scrollTo(0, 0);
        settingsScreen.setScaleX(1f);
        settingsScreen.setScaleY(1f);
        settingsScreen.setTranslationY(0f);
        settingsScreen.setAlpha(0f);
        settingsScreen.setTranslationX(dp(24));
        settingsScreen.setVisibility(View.VISIBLE);
        settingsScreen.animate()
                .alpha(1f).translationX(0f)
                .setDuration(220L)
                .setInterpolator(UiKit.EASE_OUT)
                .start();
    }

    void closeSettings() {
        if (!settingsOpen) return;
        settingsOpen = false;
        host.onSyncBackgroundBlur();
        settingsScreen.animate()
                .alpha(0f).translationX(dp(20))
                .setDuration(170L)
                .setInterpolator(UiKit.EASE_OUT)
                .withEndAction(() -> {
                    settingsScreen.setVisibility(View.GONE);
                    settingsScreen.setTranslationX(0f);
                    settingsScreen.setTranslationY(0f);
                    settingsScreen.setScaleX(1f);
                    settingsScreen.setScaleY(1f);
                    settingsScreen.setAlpha(1f);
                    host.onSettingsClosed();
                })
                .start();
    }

    void closeSettingsFromPredictiveBack(boolean fromLeftEdge, Runnable onDone) {
        if (!settingsOpen) {
            if (onDone != null) onDone.run();
            return;
        }
        settingsOpen = false;
        host.onSyncBackgroundBlur();
        float dir = fromLeftEdge ? 1f : -1f;
        float exitX = dir * Math.max(dp(120), settingsScreen.getWidth() * 0.36f);
        settingsScreen.animate().cancel();
        settingsScreen.animate()
                .translationX(exitX)
                .scaleX(0.86f)
                .scaleY(0.86f)
                .alpha(0f)
                .setDuration(155L)
                .setInterpolator(UiKit.EASE_OUT)
                .withEndAction(() -> {
                    settingsScreen.setVisibility(View.GONE);
                    settingsScreen.setTranslationX(0f);
                    settingsScreen.setTranslationY(0f);
                    settingsScreen.setScaleX(1f);
                    settingsScreen.setScaleY(1f);
                    settingsScreen.setAlpha(1f);
                    if (onDone != null) onDone.run();
                    host.onSettingsClosed();
                })
                .start();
    }

    private void openLanguagePopup() {
        if (langPopupOpen) return;
        host.onHideKeyboard();
        langPopupOpen = true;
        host.onSyncBackgroundBlur();
        langPopupTitleTv.setText(strings.get("lang_pick_title"));
        populateLanguagePopupList();

        langOverlay.animate().cancel();
        langOverlay.animate().withEndAction(null);
        langPanel.animate().cancel();
        langPanel.setAlpha(0f);
        langPanel.setScaleX(0.92f);
        langPanel.setScaleY(0.92f);
        langOverlay.setAlpha(0f);
        langOverlay.setVisibility(View.VISIBLE);
        langOverlay.animate().alpha(1f).setDuration(190L).setInterpolator(UiKit.EASE_OUT).start();
        langPanel.animate()
                .scaleX(1f).scaleY(1f).alpha(1f)
                .setDuration(240L)
                .setInterpolator(UiKit.QS_SPRING)
                .start();
    }

    void closeLanguagePopup() {
        if (!langPopupOpen) return;
        langPopupOpen = false;
        host.onSyncBackgroundBlur();
        langPanel.animate()
                .scaleX(0.93f).scaleY(0.93f).alpha(0f)
                .setDuration(160L)
                .setInterpolator(UiKit.EASE_OUT)
                .start();
        langOverlay.animate()
                .alpha(0f)
                .setDuration(170L)
                .withEndAction(() -> langOverlay.setVisibility(View.GONE))
                .start();
    }

    private void populateLanguagePopupList() {
        langPopupList.removeAllViews();
        String langMode = host.getLangMode();
        String detectedSysLang = AppStrings.detectSystemLang();
        for (int i = 0; i < AppStrings.OPTIONS.size(); i++) {
            final AppStrings.LangOption opt = AppStrings.OPTIONS.get(i);
            final boolean isSys = "system".equals(opt.id);
            final boolean selected = opt.id.equals(langMode);

            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(9), dp(12), dp(9));
            int rowFill = selected ? theme.surface2 : Color.TRANSPARENT;
            int rowStrokeW = selected ? dp(1.5f) : 0;
            int rowStrokeC = selected ? theme.accent : 0;
            row.setBackground(ThemePalette.rippleMask(
                    ThemePalette.rounded(rowFill, dp(18), rowStrokeW, rowStrokeC),
                    theme.ripple, dp(18)));
            row.setOnClickListener(v -> host.onSetLanguageMode(opt.id));

            TextView codePill = new TextView(ctx);
            codePill.setText(opt.code);
            codePill.setGravity(Gravity.CENTER);
            codePill.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            codePill.setTextSize(TypedValue.COMPLEX_UNIT_SP, isSys ? 9.2f : 10.8f);
            codePill.setIncludeFontPadding(false);
            codePill.setTextColor(selected ? theme.accentOn : theme.text);
            codePill.setBackground(ThemePalette.rounded(
                    selected ? theme.accent : theme.surface2, dp(12), 0, 0));
            LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(dp(40), dp(40));
            cpLp.rightMargin = dp(11);
            row.addView(codePill, cpLp);

            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);

            LinearLayout titleRow = new LinearLayout(ctx);
            titleRow.setOrientation(LinearLayout.HORIZONTAL);
            titleRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView primaryTv = new TextView(ctx);
            primaryTv.setText(isSys ? strings.get("theme_system") : opt.nativeName);
            primaryTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            primaryTv.setTypeface(Typeface.create("sans-serif-medium", selected ? Typeface.BOLD : Typeface.NORMAL));
            primaryTv.setTextColor(theme.text);
            primaryTv.setSingleLine(true);
            primaryTv.setEllipsize(TextUtils.TruncateAt.END);
            titleRow.addView(primaryTv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            if (!opt.latin) {
                TextView serifBadge = new TextView(ctx);
                serifBadge.setText(strings.get("serif_only_badge"));
                serifBadge.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
                serifBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.2f);
                serifBadge.setTextColor(theme.muted);
                serifBadge.setPadding(dp(6), dp(2), dp(6), dp(2));
                serifBadge.setBackground(ThemePalette.rounded(
                        selected ? theme.surface : theme.surface2, dp(99), dp(0.75f), theme.border));
                LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                sbLp.leftMargin = dp(6);
                titleRow.addView(serifBadge, sbLp);
            }
            col.addView(titleRow);

            TextView subTv = new TextView(ctx);
            String subText = isSys
                    ? strings.fmt("lang_system_sub", strings.localizedLangName(detectedSysLang))
                    : strings.localizedLangName(opt.id);
            subTv.setText(subText);
            subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            subTv.setTextColor(theme.muted);
            subTv.setSingleLine(true);
            subTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(1);
            col.addView(subTv, sLp);

            LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            colLp.rightMargin = dp(8);
            row.addView(col, colLp);

            FrameLayout checkCircle = new FrameLayout(ctx);
            if (selected) {
                checkCircle.setBackground(ThemePalette.oval(theme.accent, 0, 0));
                ImageView chk = new ImageView(ctx);
                chk.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.CHECK, theme.accentOn, 12f));
                checkCircle.addView(chk, new FrameLayout.LayoutParams(dp(12), dp(12), Gravity.CENTER));
            } else {
                checkCircle.setBackground(ThemePalette.oval(Color.TRANSPARENT, dp(1.5f), theme.border));
            }
            row.addView(checkCircle, new LinearLayout.LayoutParams(dp(22), dp(22)));

            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 1) rowLp.topMargin = dp(4);
            langPopupList.addView(row, rowLp);

            if (isSys) {
                View sep = UiKit.createDivider(ctx, theme, 6);
                LinearLayout.LayoutParams sepLp = (LinearLayout.LayoutParams) sep.getLayoutParams();
                sepLp.leftMargin = dp(6);
                sepLp.rightMargin = dp(6);
                langPopupList.addView(sep, sepLp);
            }
        }
    }

    private int dp(float v) {
        return ThemePalette.dp(ctx, v);
    }
}
