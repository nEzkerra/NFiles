package com.nfiles.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

import java.util.Arrays;

/**
 * Hardware-accelerated 16x8 DotMatrix audio spectrum visualizer rendered at up to 120 Hz.
 * Classic left-to-right frequency spectrum (bass -> mids -> treble) with fast attack,
 * smooth exponential decay, and a falling peak dot per column driven by real PCM FFT bands.
 */
public final class DotEqualizerView extends View {

    private static final int COLS = 16;
    private static final int ROWS = 8;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] target = new float[COLS];
    private final float[] level = new float[COLS];
    private final float[] peak = new float[COLS];
    private final float[] peakHoldSec = new float[COLS];

    private int accentColor = 0xFFE0242C;
    private int inactiveColor = 0x20FFFFFF;
    private int preferredHeightDp = 92;
    private boolean playing = false;
    private boolean loopScheduled = false;
    private long lastFrameMs = 0L;

    private final Runnable frameRunnable = new Runnable() {
        @Override
        public void run() {
            loopScheduled = false;
            if (!isAttachedToWindow()) return;

            long now = SystemClock.uptimeMillis();
            float dt = lastFrameMs > 0L ? Math.min(0.05f, Math.max(0.001f, (now - lastFrameMs) / 1000f)) : 0.016f;
            lastFrameMs = now;

            boolean stillMoving = false;
            float attackRate = Math.min(1f, dt * 30f);
            float decayRate = Math.min(1f, dt * 8.5f);
            float peakFall = dt * 0.95f;

            for (int c = 0; c < COLS; c++) {
                float tgt = playing ? target[c] : 0f;
                float cur = level[c];
                if (tgt > cur) {
                    cur += (tgt - cur) * attackRate;
                } else {
                    cur += (tgt - cur) * decayRate;
                }
                if (cur < 0.004f) cur = 0f;
                level[c] = cur;

                if (cur >= peak[c]) {
                    peak[c] = cur;
                    peakHoldSec[c] = 0.22f;
                } else if (peakHoldSec[c] > 0f) {
                    peakHoldSec[c] = Math.max(0f, peakHoldSec[c] - dt);
                } else {
                    peak[c] = Math.max(cur, peak[c] - peakFall);
                }
                if (peak[c] < 0.004f) peak[c] = 0f;

                if (cur > 0.004f || peak[c] > 0.004f || tgt > 0.004f) {
                    stillMoving = true;
                }
            }

            invalidate();
            if (playing || stillMoving) {
                scheduleNextFrame();
            } else {
                lastFrameMs = 0L;
            }
        }
    };

    public DotEqualizerView(Context ctx) {
        super(ctx);
        paint.setStyle(Paint.Style.FILL);
    }

    public void setColors(int accentColor, int inactiveColor) {
        this.accentColor = accentColor;
        this.inactiveColor = inactiveColor;
        invalidate();
    }

    public void setPreferredHeightDp(int heightDp) {
        int clamped = Math.max(40, heightDp);
        if (this.preferredHeightDp != clamped) {
            this.preferredHeightDp = clamped;
            requestLayout();
        }
    }

    public void setPlaying(boolean playing) {
        this.playing = playing;
        if (!playing) {
            Arrays.fill(target, 0f);
        }
        lastFrameMs = SystemClock.uptimeMillis();
        scheduleNextFrame();
    }

    public void updateSpectrum(float[] bands16) {
        if (bands16 == null) return;
        int n = Math.min(COLS, bands16.length);
        for (int i = 0; i < n; i++) {
            target[i] = Math.max(0f, Math.min(1f, bands16[i]));
        }
        if (!loopScheduled) {
            lastFrameMs = SystemClock.uptimeMillis();
            scheduleNextFrame();
        }
    }

    public void reset() {
        playing = false;
        Arrays.fill(target, 0f);
        Arrays.fill(level, 0f);
        Arrays.fill(peak, 0f);
        Arrays.fill(peakHoldSec, 0f);
        removeCallbacks(frameRunnable);
        loopScheduled = false;
        lastFrameMs = 0L;
        invalidate();
    }

    private void scheduleNextFrame() {
        if (loopScheduled || !isAttachedToWindow()) return;
        loopScheduled = true;
        postOnAnimation(frameRunnable);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (playing) scheduleNextFrame();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(frameRunnable);
        loopScheduled = false;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredH = ThemePalette.dp(getContext(), preferredHeightDp);
        int w = MeasureSpec.getSize(widthMeasureSpec);
        setMeasuredDimension(w, resolveSize(desiredH, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float availW = getWidth() - getPaddingLeft() - getPaddingRight();
        float availH = getHeight() - getPaddingTop() - getPaddingBottom();
        if (availW <= 0f || availH <= 0f) return;

        float cellW = availW / COLS;
        float cellH = availH / ROWS;
        float r = Math.min(ThemePalette.dpF(getContext(), 3.3f), Math.min(cellW, cellH) * 0.34f);

        for (int c = 0; c < COLS; c++) {
            float lv = level[c];
            int activeRows = lv <= 0.01f ? 0 : Math.min(ROWS, Math.max(1, Math.round(lv * ROWS)));
            int peakRow = peak[c] <= 0.03f ? -1 : Math.min(ROWS - 1, Math.max(0, Math.round(peak[c] * ROWS) - 1));
            float cx = getPaddingLeft() + c * cellW + cellW * 0.5f;

            for (int row = 0; row < ROWS; row++) {
                int fromBottom = (ROWS - 1) - row;
                float cy = getPaddingTop() + row * cellH + cellH * 0.5f;
                float dotR = r;

                if (fromBottom < activeRows) {
                    paint.setColor(accentColor);
                    paint.setAlpha(fromBottom == activeRows - 1 ? 255 : 190);
                } else if (fromBottom == peakRow) {
                    paint.setColor(accentColor);
                    paint.setAlpha(255);
                    dotR = r * 1.12f;
                } else {
                    paint.setColor(inactiveColor);
                    paint.setAlpha(255);
                }
                canvas.drawCircle(cx, cy, dotR, paint);
            }
        }
        paint.setAlpha(255);
    }
}
