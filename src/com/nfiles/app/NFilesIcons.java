package com.nfiles.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Resolution-independent minimal line icons with clean geometric iconography.
 * Rendered natively via Canvas — zero bitmap scaling artifacts and zero external deps.
 */
public final class NFilesIcons {

    public static final int BACK = 1;
    public static final int SEARCH = 2;
    public static final int CLOSE = 3;
    public static final int SLIDERS = 4;
    public static final int FOLDER = 5;
    public static final int IMAGE = 6;
    public static final int VIDEO = 7;
    public static final int AUDIO = 8;
    public static final int ARCHIVE = 9;
    public static final int DOC = 10;
    public static final int EYE = 11;
    public static final int LIST = 12;
    public static final int GRID = 13;
    public static final int PLUS = 14;
    public static final int COPY = 15;
    public static final int MOVE = 16;
    public static final int SHARE = 17;
    public static final int TRASH = 18;
    public static final int SETTINGS = 19;
    public static final int CHECK = 20;
    public static final int CHEVRON_RIGHT = 21;
    public static final int PLAY = 22;
    public static final int STAR_OUTLINE = 23;
    public static final int STAR_FILLED = 24;
    public static final int PASTE = 25;
    public static final int EXPAND = 26;
    public static final int THREE_DOTS = 27;
    public static final int PIN_SHORTCUT = 28;
    public static final int DOWNLOAD = 29;
    public static final int ARROW_DOWN = 30;
    public static final int PAUSE = 31;
    public static final int EDIT = 32;

    private NFilesIcons() {}

    public static int iconForType(String type) {
        if ("folder".equals(type)) return FOLDER;
        if ("image".equals(type)) return IMAGE;
        if ("video".equals(type)) return VIDEO;
        if ("audio".equals(type)) return AUDIO;
        if ("archive".equals(type)) return ARCHIVE;
        return DOC;
    }

    public static Drawable of(Context ctx, int type, int color, float sizeDp) {
        return new IconDrawable(type, color, ThemePalette.dp(ctx, sizeDp));
    }

    private static final class IconDrawable extends Drawable {
        private final int type;
        private final int sizePx;
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rf = new RectF();

        IconDrawable(int type, int color, int sizePx) {
            this.type = type;
            this.sizePx = Math.max(12, sizePx);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setColor(color);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(color);
        }

        @Override
        public int getIntrinsicWidth() { return sizePx; }

        @Override
        public int getIntrinsicHeight() { return sizePx; }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            float w = b.width() > 0 ? b.width() : sizePx;
            float h = b.height() > 0 ? b.height() : sizePx;
            float s = Math.min(w, h) / 24f;
            float ox = b.left + (w - 24f * s) * 0.5f;
            float oy = b.top + (h - 24f * s) * 0.5f;

            c.save();
            c.translate(ox, oy);
            c.scale(s, s);
            stroke.setStrokeWidth(type == CHECK ? 2.6f : 1.95f);
            path.reset();

            switch (type) {
                case BACK:
                    path.moveTo(15f, 18f);
                    path.lineTo(9f, 12f);
                    path.lineTo(15f, 6f);
                    c.drawPath(path, stroke);
                    break;
                case CHEVRON_RIGHT:
                    path.moveTo(9f, 18f);
                    path.lineTo(15f, 12f);
                    path.lineTo(9f, 6f);
                    c.drawPath(path, stroke);
                    break;
                case SEARCH:
                    c.drawCircle(11f, 11f, 6.8f, stroke);
                    c.drawLine(16.2f, 16.2f, 20.2f, 20.2f, stroke);
                    break;
                case CLOSE:
                    c.drawLine(6.5f, 6.5f, 17.5f, 17.5f, stroke);
                    c.drawLine(17.5f, 6.5f, 6.5f, 17.5f, stroke);
                    break;
                case SLIDERS:
                    c.drawLine(4f, 7.5f, 20f, 7.5f, stroke);
                    c.drawCircle(9f, 7.5f, 2.2f, fill);
                    c.drawLine(4f, 16.5f, 20f, 16.5f, stroke);
                    c.drawCircle(15f, 16.5f, 2.2f, fill);
                    break;
                case FOLDER:
                case MOVE:
                    path.moveTo(3f, 6.5f);
                    path.lineTo(9.2f, 6.5f);
                    path.lineTo(11.3f, 9f);
                    path.lineTo(20.2f, 9f);
                    path.quadTo(21.5f, 9f, 21.5f, 10.5f);
                    path.lineTo(21.5f, 18f);
                    path.quadTo(21.5f, 19.5f, 20f, 19.5f);
                    path.lineTo(4f, 19.5f);
                    path.quadTo(2.5f, 19.5f, 2.5f, 18f);
                    path.lineTo(2.5f, 7.8f);
                    path.quadTo(2.5f, 6.5f, 3.8f, 6.5f);
                    c.drawPath(path, stroke);
                    break;
                case IMAGE:
                    rf.set(3.5f, 3.5f, 20.5f, 20.5f);
                    c.drawRoundRect(rf, 3.8f, 3.8f, stroke);
                    c.drawCircle(9f, 9f, 1.5f, stroke);
                    path.moveTo(20.2f, 15.2f);
                    path.lineTo(15.2f, 10.4f);
                    path.lineTo(5.8f, 20.2f);
                    c.drawPath(path, stroke);
                    break;
                case VIDEO:
                    rf.set(2.5f, 5.5f, 16.5f, 18.5f);
                    c.drawRoundRect(rf, 3f, 3f, stroke);
                    path.moveTo(16.5f, 10.2f);
                    path.lineTo(21.5f, 7.3f);
                    path.lineTo(21.5f, 16.7f);
                    path.lineTo(16.5f, 13.8f);
                    c.drawPath(path, stroke);
                    break;
                case AUDIO:
                    path.moveTo(9f, 17.5f);
                    path.lineTo(9f, 5.5f);
                    path.lineTo(20f, 3.5f);
                    path.lineTo(20f, 15.5f);
                    c.drawPath(path, stroke);
                    c.drawCircle(6.5f, 17.8f, 2.5f, stroke);
                    c.drawCircle(17.5f, 15.8f, 2.5f, stroke);
                    break;
                case ARCHIVE:
                    rf.set(2.5f, 3.5f, 21.5f, 8.2f);
                    c.drawRoundRect(rf, 1.5f, 1.5f, stroke);
                    path.moveTo(4f, 8.2f);
                    path.lineTo(4f, 18.5f);
                    path.quadTo(4f, 20.2f, 5.8f, 20.2f);
                    path.lineTo(18.2f, 20.2f);
                    path.quadTo(20f, 20.2f, 20f, 18.5f);
                    path.lineTo(20f, 8.2f);
                    c.drawPath(path, stroke);
                    c.drawLine(9.5f, 12.8f, 14.5f, 12.8f, stroke);
                    break;
                case DOC:
                    path.moveTo(14f, 2.8f);
                    path.lineTo(6.5f, 2.8f);
                    path.quadTo(4.8f, 2.8f, 4.8f, 4.5f);
                    path.lineTo(4.8f, 19.5f);
                    path.quadTo(4.8f, 21.2f, 6.5f, 21.2f);
                    path.lineTo(17.5f, 21.2f);
                    path.quadTo(19.2f, 21.2f, 19.2f, 19.5f);
                    path.lineTo(19.2f, 8.2f);
                    path.close();
                    c.drawPath(path, stroke);
                    path.reset();
                    path.moveTo(14f, 2.8f);
                    path.lineTo(14f, 8.2f);
                    path.lineTo(19.2f, 8.2f);
                    c.drawPath(path, stroke);
                    c.drawLine(8.5f, 13.2f, 15.5f, 13.2f, stroke);
                    c.drawLine(8.5f, 16.8f, 13.5f, 16.8f, stroke);
                    break;
                case EYE:
                    path.moveTo(2.5f, 12f);
                    path.quadTo(12f, 4f, 21.5f, 12f);
                    path.quadTo(12f, 20f, 2.5f, 12f);
                    c.drawPath(path, stroke);
                    c.drawCircle(12f, 12f, 2.8f, stroke);
                    break;
                case LIST:
                    c.drawLine(8.5f, 6.5f, 20.5f, 6.5f, stroke);
                    c.drawLine(8.5f, 12f, 20.5f, 12f, stroke);
                    c.drawLine(8.5f, 17.5f, 20.5f, 17.5f, stroke);
                    c.drawCircle(4f, 6.5f, 1.2f, fill);
                    c.drawCircle(4f, 12f, 1.2f, fill);
                    c.drawCircle(4f, 17.5f, 1.2f, fill);
                    break;
                case GRID:
                    rf.set(3.5f, 3.5f, 10.2f, 10.2f);
                    c.drawRoundRect(rf, 2f, 2f, stroke);
                    rf.set(13.8f, 3.5f, 20.5f, 10.2f);
                    c.drawRoundRect(rf, 2f, 2f, stroke);
                    rf.set(3.5f, 13.8f, 10.2f, 20.5f);
                    c.drawRoundRect(rf, 2f, 2f, stroke);
                    rf.set(13.8f, 13.8f, 20.5f, 20.5f);
                    c.drawRoundRect(rf, 2f, 2f, stroke);
                    break;
                case PLUS:
                    c.drawLine(12f, 5f, 12f, 19f, stroke);
                    c.drawLine(5f, 12f, 19f, 12f, stroke);
                    break;
                case COPY:
                    rf.set(9f, 9f, 20.5f, 20.5f);
                    c.drawRoundRect(rf, 2.6f, 2.6f, stroke);
                    path.moveTo(5.8f, 15f);
                    path.lineTo(5f, 15f);
                    path.quadTo(3.5f, 15f, 3.5f, 13.5f);
                    path.lineTo(3.5f, 5f);
                    path.quadTo(3.5f, 3.5f, 5f, 3.5f);
                    path.lineTo(13.5f, 3.5f);
                    path.quadTo(15f, 3.5f, 15f, 5f);
                    path.lineTo(15f, 5.8f);
                    c.drawPath(path, stroke);
                    break;
                case SHARE:
                    c.drawCircle(18f, 5.5f, 2.5f, stroke);
                    c.drawCircle(6f, 12f, 2.5f, stroke);
                    c.drawCircle(18f, 18.5f, 2.5f, stroke);
                    c.drawLine(8.3f, 10.8f, 15.7f, 6.7f, stroke);
                    c.drawLine(8.3f, 13.2f, 15.7f, 17.3f, stroke);
                    break;
                case TRASH:
                    c.drawLine(3.8f, 6.5f, 20.2f, 6.5f, stroke);
                    path.moveTo(8.5f, 6.5f);
                    path.lineTo(8.5f, 4.5f);
                    path.quadTo(8.5f, 3.5f, 9.8f, 3.5f);
                    path.lineTo(14.2f, 3.5f);
                    path.quadTo(15.5f, 3.5f, 15.5f, 4.5f);
                    path.lineTo(15.5f, 6.5f);
                    c.drawPath(path, stroke);
                    path.reset();
                    path.moveTo(6f, 6.5f);
                    path.lineTo(6.8f, 19.2f);
                    path.quadTo(7f, 20.5f, 8.5f, 20.5f);
                    path.lineTo(15.5f, 20.5f);
                    path.quadTo(17f, 20.5f, 17.2f, 19.2f);
                    path.lineTo(18f, 6.5f);
                    c.drawPath(path, stroke);
                    break;
                case SETTINGS:
                    c.drawCircle(12f, 12f, 3.2f, stroke);
                    c.drawCircle(12f, 12f, 7.6f, stroke);
                    for (int i = 0; i < 8; i++) {
                        double a = i * Math.PI / 4.0;
                        float x1 = (float) (12.0 + Math.cos(a) * 7.6);
                        float y1 = (float) (12.0 + Math.sin(a) * 7.6);
                        float x2 = (float) (12.0 + Math.cos(a) * 10.2);
                        float y2 = (float) (12.0 + Math.sin(a) * 10.2);
                        c.drawLine(x1, y1, x2, y2, stroke);
                    }
                    break;
                case CHECK:
                    path.moveTo(5.5f, 12.2f);
                    path.lineTo(10.2f, 16.8f);
                    path.lineTo(18.8f, 7.5f);
                    c.drawPath(path, stroke);
                    break;
                case PLAY:
                    path.moveTo(8.5f, 5.8f);
                    path.lineTo(19.2f, 12f);
                    path.lineTo(8.5f, 18.2f);
                    path.close();
                    c.drawPath(path, fill);
                    break;
                case STAR_OUTLINE:
                case STAR_FILLED:
                    buildStarPath(path, 12f, 12.2f, 9.0f, 4.1f);
                    if (type == STAR_FILLED) {
                        c.drawPath(path, fill);
                    } else {
                        c.drawPath(path, stroke);
                    }
                    break;
                case PASTE:
                    // Clipboard top clip
                    rf.set(8.5f, 2.8f, 15.5f, 6.4f);
                    c.drawRoundRect(rf, 1.4f, 1.4f, stroke);
                    // Clipboard body
                    path.moveTo(15.5f, 4.8f);
                    path.lineTo(17.8f, 4.8f);
                    path.quadTo(19.5f, 4.8f, 19.5f, 6.5f);
                    path.lineTo(19.5f, 19.5f);
                    path.quadTo(19.5f, 21.2f, 17.8f, 21.2f);
                    path.lineTo(6.2f, 21.2f);
                    path.quadTo(4.5f, 21.2f, 4.5f, 19.5f);
                    path.lineTo(4.5f, 6.5f);
                    path.quadTo(4.5f, 4.8f, 6.2f, 4.8f);
                    path.lineTo(8.5f, 4.8f);
                    c.drawPath(path, stroke);
                    // Inner check/paste lines
                    c.drawLine(8.5f, 11.5f, 15.5f, 11.5f, stroke);
                    c.drawLine(8.5f, 15.5f, 13.5f, 15.5f, stroke);
                    break;
                case EXPAND:
                    // Top-left corner
                    path.moveTo(4f, 9f);
                    path.lineTo(4f, 4f);
                    path.lineTo(9f, 4f);
                    // Top-right corner
                    path.moveTo(15f, 4f);
                    path.lineTo(20f, 4f);
                    path.lineTo(20f, 9f);
                    // Bottom-right corner
                    path.moveTo(20f, 15f);
                    path.lineTo(20f, 20f);
                    path.lineTo(15f, 20f);
                    // Bottom-left corner
                    path.moveTo(9f, 20f);
                    path.lineTo(4f, 20f);
                    path.lineTo(4f, 15f);
                    c.drawPath(path, stroke);
                    break;
                case THREE_DOTS:
                    // Three vertical filled circles centered on 24x24 viewBox
                    c.drawCircle(12f, 5.5f, 1.9f, fill);
                    c.drawCircle(12f, 12f, 1.9f, fill);
                    c.drawCircle(12f, 18.5f, 1.9f, fill);
                    break;
                case PIN_SHORTCUT:
                    // External shortcut box + diagonal launch arrow
                    path.moveTo(15f, 3.5f);
                    path.lineTo(20.5f, 3.5f);
                    path.lineTo(20.5f, 9f);
                    c.drawPath(path, stroke);
                    c.drawLine(10.5f, 13.5f, 20.5f, 3.5f, stroke);
                    path.reset();
                    path.moveTo(18f, 13.2f);
                    path.lineTo(18f, 18.8f);
                    path.quadTo(18f, 20.5f, 16.3f, 20.5f);
                    path.lineTo(5.2f, 20.5f);
                    path.quadTo(3.5f, 20.5f, 3.5f, 18.8f);
                    path.lineTo(3.5f, 7.7f);
                    path.quadTo(3.5f, 6f, 5.2f, 6f);
                    path.lineTo(10.8f, 6f);
                    c.drawPath(path, stroke);
                    break;
                case DOWNLOAD:
                    // Downward arrow above minimal tray line
                    c.drawLine(12f, 4f, 12f, 15.5f, stroke);
                    path.moveTo(7.5f, 11f);
                    path.lineTo(12f, 15.8f);
                    path.lineTo(16.5f, 11f);
                    c.drawPath(path, stroke);
                    path.reset();
                    path.moveTo(5f, 16.8f);
                    path.lineTo(5f, 18.8f);
                    path.quadTo(5f, 20f, 6.2f, 20f);
                    path.lineTo(17.8f, 20f);
                    path.quadTo(19f, 20f, 19f, 18.8f);
                    path.lineTo(19f, 16.8f);
                    c.drawPath(path, stroke);
                    break;
                case ARROW_DOWN:
                    // Crisp downward arrow for guided update badge
                    stroke.setStrokeWidth(2.65f);
                    c.drawLine(12f, 4.5f, 12f, 18.5f, stroke);
                    path.moveTo(6.5f, 13f);
                    path.lineTo(12f, 18.8f);
                    path.lineTo(17.5f, 13f);
                    c.drawPath(path, stroke);
                    break;
                case PAUSE:
                    rf.set(6.5f, 5f, 10.2f, 19f);
                    c.drawRoundRect(rf, 1.4f, 1.4f, fill);
                    rf.set(13.8f, 5f, 17.5f, 19f);
                    c.drawRoundRect(rf, 1.4f, 1.4f, fill);
                    break;
                case EDIT:
                    path.moveTo(15.2f, 4.4f);
                    path.lineTo(19.6f, 8.8f);
                    path.lineTo(9.2f, 19.2f);
                    path.lineTo(4.2f, 20.2f);
                    path.lineTo(5.2f, 15.2f);
                    path.close();
                    c.drawPath(path, stroke);
                    c.drawLine(13.2f, 6.4f, 17.6f, 10.8f, stroke);
                    break;
                default:
                    break;
            }
            c.restore();
        }

        private void buildStarPath(Path p, float cx, float cy, float outerR, float innerR) {
            p.reset();
            for (int i = 0; i < 10; i++) {
                double angle = Math.toRadians(-90.0 + i * 36.0);
                float r = (i % 2 == 0) ? outerR : innerR;
                float x = cx + (float) (Math.cos(angle) * r);
                float y = cy + (float) (Math.sin(angle) * r);
                if (i == 0) p.moveTo(x, y);
                else p.lineTo(x, y);
            }
            p.close();
        }

        @Override public void setAlpha(int alpha) { stroke.setAlpha(alpha); fill.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { stroke.setColorFilter(cf); fill.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
