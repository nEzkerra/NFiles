package com.nfiles.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Hardware-accelerated dot-matrix progress bar rendered directly on Canvas at 120 Hz.
 * Supports multi-row layouts (default 2 rows x 16 cols = 32 dots) with active accent coloring,
 * subtle pulsing on the leading active dot, and smooth indeterminate wave mode.
 */
public class DotProgressBarView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int rows = 2;
    private int cols = 16;
    private int percent = 0;
    private boolean indeterminate = false;
    private boolean animating = false;

    private int accentColor = 0xFFE0242C;
    private int emptyColor = 0xFF2B2B2F;

    private float dotDiameter;
    private float rowGap;
    private float animPhase = 0f;
    private ValueAnimator pulseAnimator;

    public DotProgressBarView(Context ctx) {
        super(ctx);
        dotDiameter = ThemePalette.dpF(ctx, 8.5f);
        rowGap = ThemePalette.dpF(ctx, 6.5f);
        paint.setStyle(Paint.Style.FILL);
    }

    public void setGrid(int rows, int cols, float dotDp, float rowGapDp) {
        this.rows = Math.max(1, rows);
        this.cols = Math.max(4, cols);
        this.dotDiameter = ThemePalette.dpF(getContext(), dotDp);
        this.rowGap = ThemePalette.dpF(getContext(), rowGapDp);
        requestLayout();
        invalidate();
    }

    public void setColors(int accentColor, int emptyColor) {
        this.accentColor = accentColor;
        this.emptyColor = emptyColor;
        invalidate();
    }

    public void setProgress(int percent, boolean indeterminate) {
        this.percent = Math.max(0, Math.min(100, percent));
        this.indeterminate = indeterminate;
        updateAnimatorState();
        invalidate();
    }

    public void setAnimating(boolean active) {
        this.animating = active;
        updateAnimatorState();
        invalidate();
    }

    private void updateAnimatorState() {
        boolean shouldRun = animating && isAttachedToWindow() && (indeterminate || percent < 100);
        if (shouldRun) {
            if (pulseAnimator == null) {
                pulseAnimator = ValueAnimator.ofFloat(0f, 1f);
                pulseAnimator.setDuration(900L);
                pulseAnimator.setRepeatCount(ValueAnimator.INFINITE);
                pulseAnimator.setInterpolator(new LinearInterpolator());
                pulseAnimator.addUpdateListener(a -> {
                    animPhase = (float) a.getAnimatedValue();
                    invalidate();
                });
            }
            if (!pulseAnimator.isStarted()) {
                pulseAnimator.start();
            }
        } else {
            if (pulseAnimator != null && pulseAnimator.isStarted()) {
                pulseAnimator.cancel();
            }
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateAnimatorState();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (pulseAnimator != null) {
            pulseAnimator.cancel();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        float pulseMargin = dotDiameter * 0.35f;
        int desiredH = Math.round(rows * dotDiameter + (rows - 1) * rowGap + pulseMargin)
                + getPaddingTop() + getPaddingBottom();
        int w = MeasureSpec.getSize(widthMeasureSpec);
        setMeasuredDimension(w, resolveSize(desiredH, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float availW = getWidth() - getPaddingLeft() - getPaddingRight();
        if (availW <= 0f) return;

        float baseR = dotDiameter * 0.5f;
        float padExtra = dotDiameter * 0.175f;
        float colStep = cols > 1 ? (availW - dotDiameter - padExtra * 2f) / (cols - 1) : 0f;
        float rowStep = dotDiameter + rowGap;

        int totalDots = rows * cols;
        int filledDots = Math.round((percent / 100f) * totalDots);
        float waveCenter = animPhase * (totalDots + 4) - 2f;

        int idx = 0;
        for (int row = 0; row < rows; row++) {
            float cy = getPaddingTop() + padExtra + row * rowStep + baseR;
            for (int col = 0; col < cols; col++) {
                float cx = getPaddingLeft() + padExtra + col * colStep + baseR;
                float r = baseR;

                if (indeterminate) {
                    float dist = Math.abs(idx - waveCenter);
                    if (dist < 2.2f) {
                        float t = 1f - (dist / 2.2f);
                        paint.setColor(accentColor);
                        paint.setAlpha((int) (130 + 125 * t));
                        r = baseR * (0.95f + 0.22f * t);
                    } else {
                        paint.setColor(emptyColor);
                        paint.setAlpha(255);
                    }
                } else {
                    if (idx < filledDots) {
                        paint.setColor(accentColor);
                        if (animating && percent < 100 && idx == filledDots - 1) {
                            float wave = (float) Math.sin(animPhase * Math.PI * 2.0);
                            float scale = 1.0f + 0.22f * (0.5f + 0.5f * wave);
                            r = baseR * scale;
                            paint.setAlpha((int) (190 + 65 * (0.5f + 0.5f * wave)));
                        } else {
                            paint.setAlpha(255);
                        }
                    } else {
                        paint.setColor(emptyColor);
                        paint.setAlpha(255);
                    }
                }

                canvas.drawCircle(cx, cy, r, paint);
                idx++;
            }
        }
        paint.setAlpha(255);
    }
}
