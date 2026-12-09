package com.nfiles.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import java.text.Normalizer;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Hardware-accelerated 5x5 DotMatrix typography View.
 * Draws crisp circles directly on Canvas at 120 Hz without SVG/WebView overhead.
 */
public class DotMatrixView extends View {

    private static final Map<Character, String[]> FONT = new HashMap<>();

    static {
        FONT.put('0', new String[]{"01110", "10011", "10101", "11001", "01110"});
        FONT.put('1', new String[]{"00100", "01100", "00100", "00100", "01110"});
        FONT.put('2', new String[]{"01110", "10001", "00110", "01000", "11111"});
        FONT.put('3', new String[]{"11110", "00001", "01110", "00001", "11110"});
        FONT.put('4', new String[]{"10010", "10010", "11111", "00010", "00010"});
        FONT.put('5', new String[]{"11111", "10000", "11110", "00001", "11110"});
        FONT.put('6', new String[]{"01110", "10000", "11110", "10001", "01110"});
        FONT.put('7', new String[]{"11111", "00010", "00100", "01000", "01000"});
        FONT.put('8', new String[]{"01110", "10001", "01110", "10001", "01110"});
        FONT.put('9', new String[]{"01110", "10001", "01111", "00001", "01110"});
        FONT.put('.', new String[]{"00000", "00000", "00000", "00000", "00100"});
        FONT.put('%', new String[]{"10001", "00010", "00100", "01000", "10001"});
        FONT.put('-', new String[]{"00000", "00000", "01110", "00000", "00000"});
        FONT.put(' ', new String[]{"000", "000", "000", "000", "000"});
        FONT.put('A', new String[]{"01110", "10001", "11111", "10001", "10001"});
        FONT.put('B', new String[]{"11110", "10001", "11110", "10001", "11110"});
        FONT.put('C', new String[]{"01111", "10000", "10000", "10000", "01111"});
        FONT.put('D', new String[]{"11110", "10001", "10001", "10001", "11110"});
        FONT.put('E', new String[]{"11111", "10000", "11110", "10000", "11111"});
        FONT.put('F', new String[]{"11111", "10000", "11110", "10000", "10000"});
        FONT.put('G', new String[]{"01111", "10000", "10111", "10001", "01111"});
        FONT.put('H', new String[]{"10001", "10001", "11111", "10001", "10001"});
        FONT.put('I', new String[]{"111", "010", "010", "010", "111"});
        FONT.put('J', new String[]{"00111", "00010", "00010", "10010", "01100"});
        FONT.put('K', new String[]{"10001", "10010", "11100", "10010", "10001"});
        FONT.put('L', new String[]{"10000", "10000", "10000", "10000", "11111"});
        FONT.put('M', new String[]{"10001", "11011", "10101", "10001", "10001"});
        FONT.put('N', new String[]{"10001", "11001", "10101", "10011", "10001"});
        FONT.put('O', new String[]{"01110", "10001", "10001", "10001", "01110"});
        FONT.put('P', new String[]{"11110", "10001", "11110", "10000", "10000"});
        FONT.put('Q', new String[]{"01110", "10001", "10101", "10010", "01101"});
        FONT.put('R', new String[]{"11110", "10001", "11110", "10100", "10010"});
        FONT.put('S', new String[]{"01111", "10000", "01110", "00001", "11110"});
        FONT.put('T', new String[]{"11111", "00100", "00100", "00100", "00100"});
        FONT.put('U', new String[]{"10001", "10001", "10001", "10001", "01110"});
        FONT.put('V', new String[]{"10001", "10001", "10001", "01010", "00100"});
        FONT.put('W', new String[]{"10001", "10001", "10101", "11011", "10001"});
        FONT.put('X', new String[]{"10001", "01010", "00100", "01010", "10001"});
        FONT.put('Y', new String[]{"10001", "01010", "00100", "00100", "00100"});
        FONT.put('Z', new String[]{"11111", "00010", "00100", "01000", "11111"});
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String text = "";
    private float dotPx;
    private float gapPx;

    public DotMatrixView(Context ctx) {
        super(ctx);
        dotPx = ThemePalette.dpF(ctx, 4.2f);
        gapPx = ThemePalette.dpF(ctx, 1.6f);
        paint.setStyle(Paint.Style.FILL);
    }

    public void setConfig(String rawText, int color, float dotDp, float gapDp) {
        String normalized = rawText == null ? "" : rawText;
        normalized = Normalizer.normalize(normalized, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .toUpperCase(Locale.ROOT);
        if (normalized.length() > 12) normalized = normalized.substring(0, 12);
        this.text = normalized;
        this.paint.setColor(color);
        this.dotPx = ThemePalette.dpF(getContext(), dotDp);
        this.gapPx = ThemePalette.dpF(getContext(), gapDp);
        requestLayout();
        invalidate();
    }

    private float computeIntrinsicWidth() {
        float step = dotPx + gapPx;
        float cx = 0f;
        for (int i = 0; i < text.length(); i++) {
            String[] g = FONT.get(text.charAt(i));
            if (g == null) g = FONT.get(' ');
            cx += (g[0].length() + 1) * step;
        }
        return Math.max(dotPx * 2f, cx - step);
    }

    private float computeIntrinsicHeight() {
        return 5f * (dotPx + gapPx) - gapPx;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredW = Math.round(computeIntrinsicWidth()) + getPaddingLeft() + getPaddingRight();
        int desiredH = Math.round(computeIntrinsicHeight()) + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(
                resolveSize(desiredW, widthMeasureSpec),
                resolveSize(desiredH, heightMeasureSpec)
        );
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (text.isEmpty()) return;
        float availW = getWidth() - getPaddingLeft() - getPaddingRight();
        float intrinsicW = computeIntrinsicWidth();
        float scale = (availW > 0 && intrinsicW > availW) ? (availW / intrinsicW) : 1f;

        canvas.save();
        canvas.translate(getPaddingLeft(), getPaddingTop());
        if (scale < 1f) {
            float dy = (computeIntrinsicHeight() * (1f - scale)) * 0.5f;
            canvas.translate(0f, dy);
            canvas.scale(scale, scale);
        }

        float step = dotPx + gapPx;
        float r = dotPx * 0.5f;
        float cx = 0f;
        for (int i = 0; i < text.length(); i++) {
            String[] g = FONT.get(text.charAt(i));
            if (g == null) g = FONT.get(' ');
            int cols = g[0].length();
            for (int row = 0; row < 5; row++) {
                String line = g[row];
                for (int col = 0; col < cols; col++) {
                    if (line.charAt(col) == '1') {
                        canvas.drawCircle(cx + col * step + r, row * step + r, r, paint);
                    }
                }
            }
            cx += (cols + 1) * step;
        }
        canvas.restore();
    }
}
