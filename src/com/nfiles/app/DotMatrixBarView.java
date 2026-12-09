package com.nfiles.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/**
 * 30-dot NFiles storage usage matrix (3 rows x 10 columns),
 * drawn directly on Canvas for crisp 120 Hz rendering.
 */
public class DotMatrixBarView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int percent = 0;
    private int accentColor = 0xFFD71921;
    private int filledColor = 0xFF0C0C0C;
    private int emptyColor = 0xFFE3E3E3;
    private final float dotDiameter;
    private final float rowGap;

    public DotMatrixBarView(Context ctx) {
        super(ctx);
        dotDiameter = ThemePalette.dpF(ctx, 8f);
        rowGap = ThemePalette.dpF(ctx, 6f);
        paint.setStyle(Paint.Style.FILL);
    }

    public void setData(int percent, int accentColor, int filledColor, int emptyColor) {
        this.percent = Math.max(0, Math.min(100, percent));
        this.accentColor = accentColor;
        this.filledColor = filledColor;
        this.emptyColor = emptyColor;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredH = Math.round(3f * dotDiameter + 2f * rowGap) + getPaddingTop() + getPaddingBottom();
        int w = MeasureSpec.getSize(widthMeasureSpec);
        setMeasuredDimension(w, resolveSize(desiredH, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int cols = 10;
        int rows = 3;
        float availW = getWidth() - getPaddingLeft() - getPaddingRight();
        if (availW <= 0) return;

        float r = dotDiameter * 0.5f;
        float colStep = cols > 1 ? (availW - dotDiameter) / (cols - 1) : 0f;
        float rowStep = dotDiameter + rowGap;

        int filledDots = Math.round((percent / 100f) * 30f);
        int accentDots = Math.round(filledDots * 0.45f);

        int idx = 0;
        for (int row = 0; row < rows; row++) {
            float cy = getPaddingTop() + row * rowStep + r;
            for (int col = 0; col < cols; col++) {
                float cx = getPaddingLeft() + col * colStep + r;
                if (idx < accentDots) {
                    paint.setColor(accentColor);
                } else if (idx < filledDots) {
                    paint.setColor(filledColor);
                } else {
                    paint.setColor(emptyColor);
                }
                canvas.drawCircle(cx, cy, r, paint);
                idx++;
            }
        }
    }
}
