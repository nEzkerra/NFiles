package com.nfiles.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.nfiles.app.FileModels.VolumeInfo;

import java.util.List;

/**
 * Shared native UI builders, NFiles typography/title binding, and 120 Hz animation helpers.
 */
final class UiKit {

    static final PathInterpolator EASE_OUT = new PathInterpolator(0.2f, 0.9f, 0.2f, 1.0f);
    static final PathInterpolator QS_SPRING = new PathInterpolator(0.2f, 1.06f, 0.32f, 1.0f);

    private UiKit() {}

    static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    static VolumeInfo findVolumeForPath(List<VolumeInfo> volumes, String path) {
        if (volumes == null || path == null || path.isEmpty()) return null;
        for (VolumeInfo v : volumes) {
            if (path.equals(v.rootPath) || path.startsWith(v.rootPath + "/")) {
                return v;
            }
        }
        return null;
    }

    static void bindNFilesTitle(TextView serifTitle, DotMatrixView dotTitle, String text, ThemePalette theme) {
        if ("dotmatrix".equals(theme.titleFont)) {
            serifTitle.setVisibility(View.GONE);
            dotTitle.setVisibility(View.VISIBLE);
            dotTitle.setConfig(text, theme.text, 4.3f, 1.6f);
        } else {
            dotTitle.setVisibility(View.GONE);
            serifTitle.setVisibility(View.VISIBLE);
            serifTitle.setText(text);
            serifTitle.setTextColor(theme.text);
        }
    }

    static ImageView createCircleCloseButton(Context ctx, ThemePalette theme, int sizeDp, View.OnClickListener onClick) {
        int px = ThemePalette.dp(ctx, sizeDp);
        ImageView closeBtn = new ImageView(ctx);
        closeBtn.setScaleType(ImageView.ScaleType.CENTER);
        closeBtn.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.CLOSE, theme.text, 14f));
        closeBtn.setBackground(ThemePalette.rippleOval(ThemePalette.oval(theme.surface2, 0, 0), theme.ripple));
        closeBtn.setOnClickListener(onClick);
        closeBtn.setLayoutParams(new LinearLayout.LayoutParams(px, px));
        return closeBtn;
    }

    static ImageView createUpdateBadge(Context ctx) {
        ImageView badge = new ImageView(ctx);
        badge.setScaleType(ImageView.ScaleType.CENTER);
        badge.setVisibility(View.GONE);
        badge.setClickable(false);
        return badge;
    }

    static void bindUpdateBadge(Context ctx, ImageView badge, ThemePalette theme, int cutoutBorderColor,
                                boolean visible, boolean animatePop) {
        if (badge == null) return;
        badge.setBackground(ThemePalette.oval(theme.accent, ThemePalette.dp(ctx, 2), cutoutBorderColor));
        badge.setImageDrawable(NFilesIcons.of(ctx, NFilesIcons.ARROW_DOWN, Color.WHITE, 9.5f));
        if (!visible) {
            badge.animate().cancel();
            badge.setVisibility(View.GONE);
            return;
        }
        boolean wasHidden = badge.getVisibility() != View.VISIBLE;
        badge.setVisibility(View.VISIBLE);
        if (wasHidden && animatePop) {
            badge.animate().cancel();
            badge.setScaleX(0.25f);
            badge.setScaleY(0.25f);
            badge.setAlpha(0f);
            badge.animate()
                    .scaleX(1f).scaleY(1f).alpha(1f)
                    .setDuration(240L)
                    .setInterpolator(QS_SPRING)
                    .start();
        } else {
            badge.setScaleX(1f);
            badge.setScaleY(1f);
            badge.setAlpha(1f);
        }
    }

    static LinearLayout createSimpleModalHeader(Context ctx, ThemePalette theme, String title, Runnable onClose) {
        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        t.setTextColor(theme.text);
        hdr.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        hdr.addView(createCircleCloseButton(ctx, theme, 32, v -> onClose.run()));
        return hdr;
    }

    static LinearLayout createEyebrowHeader(Context ctx, ThemePalette theme, String eyebrow, String title,
                                            int closeSizeDp, Runnable onClose) {
        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleCol = new LinearLayout(ctx);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        TextView tag = new TextView(ctx);
        tag.setText(eyebrow);
        tag.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        tag.setTextColor(theme.accentText);
        titleCol.addView(tag);

        TextView titleTv = new TextView(ctx);
        titleTv.setText(title);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        titleTv.setTextColor(theme.text);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(titleTv);

        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tcLp.rightMargin = ThemePalette.dp(ctx, 10);
        hdr.addView(titleCol, tcLp);

        hdr.addView(createCircleCloseButton(ctx, theme, closeSizeDp, v -> onClose.run()));
        return hdr;
    }

    static EditText styledModalInput(Context ctx, ThemePalette theme, String hint, String initial) {
        EditText inp = new EditText(ctx);
        inp.setHint(hint);
        inp.setText(initial);
        inp.setSelection(initial.length());
        inp.setSingleLine(true);
        inp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        inp.setTextColor(theme.text);
        inp.setHintTextColor(theme.muted);
        inp.setPadding(ThemePalette.dp(ctx, 16), ThemePalette.dp(ctx, 12),
                ThemePalette.dp(ctx, 16), ThemePalette.dp(ctx, 12));
        inp.setBackground(ThemePalette.rounded(theme.surface2, ThemePalette.dp(ctx, 99), 0, 0));
        return inp;
    }

    static LinearLayout.LayoutParams modalFieldParams(Context ctx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ThemePalette.dp(ctx, 14);
        lp.bottomMargin = ThemePalette.dp(ctx, 14);
        return lp;
    }

    static TextView pillButton(Context ctx, ThemePalette theme, String text, int bgColor, int fgColor, boolean bold) {
        TextView btn = new TextView(ctx);
        btn.setText(text);
        btn.setGravity(Gravity.CENTER);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        btn.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.create("sans-serif-medium", Typeface.NORMAL));
        btn.setTextColor(fgColor);
        btn.setPadding(ThemePalette.dp(ctx, 16), ThemePalette.dp(ctx, 11),
                ThemePalette.dp(ctx, 16), ThemePalette.dp(ctx, 11));
        float r = ThemePalette.dp(ctx, 99);
        Drawable bg = bgColor == Color.TRANSPARENT ? null : ThemePalette.rounded(bgColor, r, 0, 0);
        btn.setBackground(ThemePalette.rippleMask(bg, theme.ripple, r));
        return btn;
    }

    static LinearLayout createModalActionRow(Context ctx, ThemePalette theme,
                                             String cancelLabel, int cancelBg, int cancelFg, boolean cancelBold, Runnable onCancel,
                                             String primaryLabel, int primaryBg, int primaryFg, Runnable onPrimary) {
        LinearLayout btns = new LinearLayout(ctx);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);

        TextView cancel = pillButton(ctx, theme, cancelLabel, cancelBg, cancelFg, cancelBold);
        cancel.setOnClickListener(v -> onCancel.run());
        btns.addView(cancel);

        TextView primary = pillButton(ctx, theme, primaryLabel, primaryBg, primaryFg, true);
        primary.setOnClickListener(v -> onPrimary.run());
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLp.leftMargin = ThemePalette.dp(ctx, 8);
        btns.addView(primary, pLp);
        return btns;
    }

    static View createDivider(Context ctx, ThemePalette theme, int vMarginDp) {
        View div = new View(ctx);
        div.setBackgroundColor(theme.divider);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, ThemePalette.dp(ctx, 0.75f)));
        if (vMarginDp > 0) {
            int m = ThemePalette.dp(ctx, vMarginDp);
            dlp.topMargin = m;
            dlp.bottomMargin = m;
        }
        div.setLayoutParams(dlp);
        return div;
    }

    static void animateSheetIn(View overlay, View card, int slideDp) {
        overlay.animate().cancel();
        overlay.animate().withEndAction(null);
        card.animate().cancel();
        overlay.setAlpha(0f);
        card.setScaleX(1f);
        card.setScaleY(1f);
        card.setTranslationX(0f);
        card.setTranslationY(ThemePalette.dp(overlay.getContext(), slideDp));
        card.setAlpha(0f);
        overlay.setVisibility(View.VISIBLE);
        overlay.animate().alpha(1f).setDuration(190L).start();
        card.animate()
                .translationY(0f).alpha(1f)
                .setDuration(240L)
                .setInterpolator(EASE_OUT)
                .start();
    }

    static void animateSheetOut(View overlay, View card, int slideDp) {
        card.animate().cancel();
        overlay.animate().cancel();
        int cardDur = slideDp >= 40 ? 160 : 150;
        card.animate()
                .translationY(ThemePalette.dp(overlay.getContext(), slideDp))
                .alpha(0f)
                .setDuration(cardDur)
                .start();
        overlay.animate()
                .alpha(0f)
                .setDuration(cardDur + 10)
                .withEndAction(() -> {
                    overlay.setVisibility(View.GONE);
                    card.setTranslationX(0f);
                    card.setTranslationY(0f);
                })
                .start();
    }

    static void animateSideSheetIn(View overlay, View card, int slideDp) {
        overlay.animate().cancel();
        overlay.animate().withEndAction(null);
        card.animate().cancel();
        overlay.setAlpha(0f);
        card.setScaleX(1f);
        card.setScaleY(1f);
        card.setTranslationY(0f);
        card.setTranslationX(ThemePalette.dp(overlay.getContext(), slideDp));
        card.setAlpha(0f);
        overlay.setVisibility(View.VISIBLE);
        overlay.animate().alpha(1f).setDuration(190L).start();
        card.animate()
                .translationX(0f).alpha(1f)
                .setDuration(240L)
                .setInterpolator(EASE_OUT)
                .start();
    }

    static void animateSideSheetOut(View overlay, View card, int slideDp) {
        card.animate().cancel();
        overlay.animate().cancel();
        int cardDur = slideDp >= 40 ? 160 : 150;
        card.animate()
                .translationX(ThemePalette.dp(overlay.getContext(), slideDp))
                .alpha(0f)
                .setDuration(cardDur)
                .start();
        overlay.animate()
                .alpha(0f)
                .setDuration(cardDur + 10)
                .withEndAction(() -> {
                    overlay.setVisibility(View.GONE);
                    card.setTranslationX(0f);
                    card.setTranslationY(0f);
                })
                .start();
    }

    static void animateBubbleOpen(View overlay, View panel, Runnable pivotConfigurator) {
        overlay.animate().cancel();
        overlay.animate().withEndAction(null);
        panel.animate().cancel();
        panel.setAlpha(0f);
        panel.setScaleX(0.22f);
        panel.setScaleY(0.22f);
        overlay.setAlpha(0f);
        overlay.setVisibility(View.VISIBLE);
        overlay.animate().alpha(1f).setDuration(200L).setInterpolator(EASE_OUT).start();
        panel.post(() -> {
            pivotConfigurator.run();
            panel.animate()
                    .scaleX(1f).scaleY(1f).alpha(1f)
                    .setDuration(280L)
                    .setInterpolator(QS_SPRING)
                    .start();
        });
    }

    static void animateBubbleClose(View overlay, View panel) {
        panel.animate().cancel();
        overlay.animate().cancel();
        panel.animate()
                .scaleX(0.25f).scaleY(0.25f).alpha(0f)
                .setDuration(180L)
                .setInterpolator(EASE_OUT)
                .start();
        overlay.animate()
                .alpha(0f)
                .setDuration(190L)
                .withEndAction(() -> overlay.setVisibility(View.GONE))
                .start();
    }

    static final class MaxHeightScrollView extends ScrollView {
        private int maxHeightPx;

        MaxHeightScrollView(Context ctx, int maxHeightPx) {
            super(ctx);
            this.maxHeightPx = maxHeightPx;
        }

        void setMaxHeightPx(int maxHeightPx) {
            if (this.maxHeightPx != maxHeightPx) {
                this.maxHeightPx = maxHeightPx;
                requestLayout();
            }
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int bounded = MeasureSpec.makeMeasureSpec(maxHeightPx, MeasureSpec.AT_MOST);
            super.onMeasure(widthMeasureSpec, bounded);
        }
    }
}
