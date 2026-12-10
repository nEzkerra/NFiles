package com.nfiles.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;

/**
 * Interactive 24-dot Canvas playback scrubber for Quick Peek Audio Player.
 * Avoids sliders cleanly while supporting crisp tap and horizontal drag seeking at 120 Hz.
 */
public final class DotScrubberView extends View {

    public interface Listener {
        void onScrubPreview(float ratio);
        void onSeekCommit(float ratio);
    }

    private static final int DOT_COUNT = 24;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int accentColor = 0xFFE0242C;
    private int inactiveColor = 0x2EFFFFFF;

    private float progress = 0f; // 0f..1f
    private boolean dragging = false;
    private boolean scrubEnabled = true;
    private Listener listener;

    public DotScrubberView(Context ctx) {
        super(ctx);
        paint.setStyle(Paint.Style.FILL);
    }

    public void setColors(int accentColor, int inactiveColor) {
        this.accentColor = accentColor;
        this.inactiveColor = inactiveColor;
        invalidate();
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setScrubEnabled(boolean enabled) {
        this.scrubEnabled = enabled;
    }

    public void setProgress(float ratio) {
        if (dragging) return;
        this.progress = clamp(ratio);
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredH = ThemePalette.dp(getContext(), 28);
        int w = MeasureSpec.getSize(widthMeasureSpec);
        setMeasuredDimension(w, resolveSize(desiredH, heightMeasureSpec));
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!scrubEnabled) return false;
        int action = event.getActionMasked();
        float ratio = computeRatio(event.getX());
        ViewParent parent = getParent();

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
                progress = ratio;
                invalidate();
                if (listener != null) listener.onScrubPreview(ratio);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) {
                    progress = ratio;
                    invalidate();
                    if (listener != null) listener.onScrubPreview(ratio);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    dragging = false;
                    if (parent != null) parent.requestDisallowInterceptTouchEvent(false);
                    progress = ratio;
                    invalidate();
                    if (listener != null) listener.onSeekCommit(ratio);
                }
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    private float computeRatio(float x) {
        float padL = getPaddingLeft();
        float availW = Math.max(1f, getWidth() - padL - getPaddingRight());
        return clamp((x - padL) / availW);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float availW = getWidth() - getPaddingLeft() - getPaddingRight();
        if (availW <= 0f) return;

        float cellW = availW / DOT_COUNT;
        float cy = getHeight() * 0.5f;
        int activeIdx = Math.min(DOT_COUNT - 1, Math.max(0, Math.round(progress * (DOT_COUNT - 1))));

        float playedR = ThemePalette.dpF(getContext(), 3.0f);
        float headR = ThemePalette.dpF(getContext(), dragging ? 6.0f : 4.9f);
        float idleR = ThemePalette.dpF(getContext(), 2.55f);

        for (int i = 0; i < DOT_COUNT; i++) {
            float cx = getPaddingLeft() + i * cellW + cellW * 0.5f;
            if (i < activeIdx) {
                paint.setColor(accentColor);
                canvas.drawCircle(cx, cy, playedR, paint);
            } else if (i == activeIdx) {
                paint.setColor(accentColor);
                canvas.drawCircle(cx, cy, headR, paint);
            } else {
                paint.setColor(inactiveColor);
                canvas.drawCircle(cx, cy, idleR, paint);
            }
        }
    }

    private static float clamp(float v) {
        return Math.max(0f, Math.min(1f, v));
    }
}
