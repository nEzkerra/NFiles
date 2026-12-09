package com.nfiles.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;

import java.util.ArrayList;
import java.util.List;

/**
 * Interactive NFiles Storage Pie Chart drawn in tonal shades of the active accent color.
 * Features smooth 120 Hz pull-out animation and direct wedge tap hit-testing.
 */
public class PieChartView extends View {

    public static final class Slice {
        public final String label;
        public final String subtitle;
        public final long sizeBytes;
        public final int color;

        public Slice(String label, String subtitle, long sizeBytes, int color) {
            this.label = label;
            this.subtitle = subtitle;
            this.sizeBytes = sizeBytes;
            this.color = color;
        }
    }

    public interface OnSliceSelectedListener {
        void onSliceSelected(int index);
    }

    private final Paint slicePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint emptyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcBounds = new RectF();

    private final List<Slice> slices = new ArrayList<>();
    private long totalBytes = 0L;
    private int activeIndex = 0;
    private float pullProgress = 1f;
    private OnSliceSelectedListener listener;
    private ValueAnimator pullAnim;

    public PieChartView(Context ctx) {
        super(ctx);
        slicePaint.setStyle(Paint.Style.FILL);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(ThemePalette.dpF(ctx, 2f));
        emptyPaint.setStyle(Paint.Style.FILL);
    }

    public void setOnSliceSelectedListener(OnSliceSelectedListener listener) {
        this.listener = listener;
    }

    public void setData(List<Slice> newSlices, long totalBytes, int activeIndex, int surfaceColor, int emptyColor, boolean animate) {
        this.slices.clear();
        if (newSlices != null) this.slices.addAll(newSlices);
        this.totalBytes = Math.max(0L, totalBytes);
        boolean changed = this.activeIndex != activeIndex;
        this.activeIndex = Math.max(0, Math.min(activeIndex, Math.max(0, this.slices.size() - 1)));
        borderPaint.setColor(surfaceColor);
        emptyPaint.setColor(emptyColor);

        if (animate && changed) {
            if (pullAnim != null) pullAnim.cancel();
            pullAnim = ValueAnimator.ofFloat(0f, 1f);
            pullAnim.setDuration(220);
            pullAnim.setInterpolator(new PathInterpolator(0.2f, 0.9f, 0.3f, 1.0f));
            pullAnim.addUpdateListener(a -> {
                pullProgress = (float) a.getAnimatedValue();
                invalidate();
            });
            pullAnim.start();
        } else {
            pullProgress = 1f;
            invalidate();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int size = ThemePalette.dp(getContext(), 210);
        setMeasuredDimension(resolveSize(size, widthMeasureSpec), resolveSize(size, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float pullMax = ThemePalette.dpF(getContext(), 7f);
        float r = Math.min(w, h) * 0.5f - pullMax - ThemePalette.dpF(getContext(), 4f);
        if (r <= 0) return;

        if (slices.isEmpty() || totalBytes <= 0L) {
            canvas.drawCircle(cx, cy, r, emptyPaint);
            return;
        }

        if (slices.size() == 1) {
            slicePaint.setColor(slices.get(0).color);
            slicePaint.setAlpha(255);
            canvas.drawCircle(cx, cy, r, slicePaint);
            return;
        }

        float startDeg = -90f;
        for (int i = 0; i < slices.size(); i++) {
            Slice sl = slices.get(i);
            float sweep = (float) ((sl.sizeBytes * 360.0) / totalBytes);
            if (sweep < 0.25f) continue;

            boolean isActive = (i == activeIndex);
            float midRad = (float) Math.toRadians(startDeg + sweep * 0.5f);
            float offset = isActive ? pullMax * pullProgress : 0f;
            float ox = (float) Math.cos(midRad) * offset;
            float oy = (float) Math.sin(midRad) * offset;

            arcBounds.set(cx - r + ox, cy - r + oy, cx + r + ox, cy + r + oy);
            slicePaint.setColor(sl.color);
            slicePaint.setAlpha(isActive ? 255 : 228);
            canvas.drawArc(arcBounds, startDeg, sweep, true, slicePaint);
            canvas.drawArc(arcBounds, startDeg, sweep, true, borderPaint);

            startDeg += sweep;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_UP && !slices.isEmpty() && totalBytes > 0L) {
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float dx = event.getX() - cx;
            float dy = event.getY() - cy;
            float dist = (float) Math.hypot(dx, dy);
            float maxR = Math.min(getWidth(), getHeight()) * 0.5f;
            if (dist <= maxR) {
                double deg = Math.toDegrees(Math.atan2(dy, dx)) + 90.0;
                if (deg < 0) deg += 360.0;
                double acc = 0.0;
                for (int i = 0; i < slices.size(); i++) {
                    double sweep = (slices.get(i).sizeBytes * 360.0) / totalBytes;
                    if (deg >= acc && deg <= acc + sweep) {
                        if (listener != null) listener.onSliceSelected(i);
                        performClick();
                        return true;
                    }
                    acc += sweep;
                }
            }
        }
        return event.getAction() == MotionEvent.ACTION_DOWN || super.onTouchEvent(event);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
