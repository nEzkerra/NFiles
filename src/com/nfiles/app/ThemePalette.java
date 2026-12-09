package com.nfiles.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Monochrome Matte + WCAG AA Adaptive Accent Theme Engine for NFiles
 * and hardware-friendly Drawable builders.
 */
public final class ThemePalette {

    public static final class AccentConfig {
        public final String key;
        public final int lightAccent;
        public final int lightOn;
        public final int lightText;
        public final int[] lightShades;
        public final int darkAccent;
        public final int darkOn;
        public final int darkText;
        public final int[] darkShades;

        public AccentConfig(String key,
                            int lightAccent, int lightOn, int lightText, int[] lightShades,
                            int darkAccent, int darkOn, int darkText, int[] darkShades) {
            this.key = key;
            this.lightAccent = lightAccent;
            this.lightOn = lightOn;
            this.lightText = lightText;
            this.lightShades = lightShades;
            this.darkAccent = darkAccent;
            this.darkOn = darkOn;
            this.darkText = darkText;
            this.darkShades = darkShades;
        }
    }

    public static final Map<String, AccentConfig> ACCENTS = new LinkedHashMap<>();

    static {
        ACCENTS.put("red", new AccentConfig(
                "red",
                0xFFD71921, 0xFFFFFFFF, 0xFFC8141B,
                new int[]{0xFFD71921, 0xFFB2131A, 0xFF8D0E14, 0xFF690A0F, 0xFF48060A, 0xFF2B1416},
                0xFFE0242C, 0xFFFFFFFF, 0xFFFF5C63,
                new int[]{0xFFE0242C, 0xFFBA1B22, 0xFF94141A, 0xFF6F0E13, 0xFF4E0A0D, 0xFF321416}
        ));
        ACCENTS.put("blue", new AccentConfig(
                "blue",
                0xFF0057E7, 0xFFFFFFFF, 0xFF0050D4,
                new int[]{0xFF0057E7, 0xFF0045B8, 0xFF00358F, 0xFF002669, 0xFF001947, 0xFF132038},
                0xFF3B82F6, 0xFF060A12, 0xFF60A5FA,
                new int[]{0xFF3B82F6, 0xFF2563EB, 0xFF1D4ED8, 0xFF1E40AF, 0xFF1E3A8A, 0xFF172554}
        ));
        ACCENTS.put("yellow", new AccentConfig(
                "yellow",
                0xFFB37B00, 0xFF0C0C0C, 0xFF8A5A00,
                new int[]{0xFFC48A00, 0xFFA37000, 0xFF845900, 0xFF664400, 0xFF4A3100, 0xFF2E2009},
                0xFFFACC15, 0xFF0B0B0B, 0xFFFDE047,
                new int[]{0xFFFACC15, 0xFFEAB308, 0xFFCA8A04, 0xFFA16207, 0xFF713F12, 0xFF422006}
        ));
        ACCENTS.put("green", new AccentConfig(
                "green",
                0xFF15803D, 0xFFFFFFFF, 0xFF146C34,
                new int[]{0xFF15803D, 0xFF116932, 0xFF0E5428, 0xFF0A3F1E, 0xFF072B15, 0xFF102418},
                0xFF22C55E, 0xFF06130A, 0xFF4ADE80,
                new int[]{0xFF22C55E, 0xFF16A34A, 0xFF15803D, 0xFF166534, 0xFF14532D, 0xFF0D331D}
        ));
        ACCENTS.put("purple", new AccentConfig(
                "purple",
                0xFF7C3AED, 0xFFFFFFFF, 0xFF6D28D9,
                new int[]{0xFF7C3AED, 0xFF6528CB, 0xFF501EA3, 0xFF3C157D, 0xFF2A0E59, 0xFF1D1236},
                0xFFA855F7, 0xFF0C0614, 0xFFC084FC,
                new int[]{0xFFA855F7, 0xFF9333EA, 0xFF7E22CE, 0xFF6B21A8, 0xFF581C87, 0xFF3B0764}
        ));
    }

    // Active resolved tokens
    public boolean dark;
    public String bgMode = "matte"; // matte, dots, amoled
    public String titleFont = "serif"; // serif, dotmatrix

    public int bg;
    public int surface;
    public int surface2;
    public int border;
    public int divider;
    public int text;
    public int muted;
    public int invBg;
    public int invText;
    public int accent;
    public int accentOn;
    public int accentText;
    public int[] accentShades;
    public int dotBg;
    public int scrim;
    public int ripple;
    public int danger = 0xFFEF4444;

    public void resolve(boolean isDark, String accentKey, String bgMode, String titleFont) {
        this.dark = isDark;
        String resolvedKey = ACCENTS.containsKey(accentKey) ? accentKey : "red";
        this.titleFont = "dotmatrix".equals(titleFont) ? "dotmatrix" : "serif";
        // AMOLED strictly dark-only
        if (!isDark && "amoled".equals(bgMode)) {
            this.bgMode = "matte";
        } else if ("dots".equals(bgMode) || "amoled".equals(bgMode)) {
            this.bgMode = bgMode;
        } else {
            this.bgMode = "matte";
        }

        AccentConfig cfg = ACCENTS.get(resolvedKey);
        if (cfg == null) cfg = ACCENTS.get("red");

        if (isDark) {
            bg = 0xFF000000;
            surface = "amoled".equals(this.bgMode) ? 0xFF101012 : 0xFF161618;
            surface2 = 0xFF232326;
            border = 0x1AFFFFFF;
            divider = 0x14FFFFFF;
            text = 0xFFF5F5F5;
            muted = 0xFF8E8E93;
            invBg = 0xFFFFFFFF;
            invText = 0xFF0B0B0B;
            accent = cfg.darkAccent;
            accentOn = cfg.darkOn;
            accentText = cfg.darkText;
            accentShades = cfg.darkShades;
            dotBg = 0x22FFFFFF;
            scrim = 0xA8000000;
            ripple = 0x26FFFFFF;
        } else {
            bg = 0xFFEFEFEF;
            surface = 0xFFFFFFFF;
            surface2 = 0xFFE3E3E3;
            border = 0x14000000;
            divider = 0x14000000;
            text = 0xFF0C0C0C;
            muted = 0xFF666666;
            invBg = 0xFF111111;
            invText = 0xFFFFFFFF;
            accent = cfg.lightAccent;
            accentOn = cfg.lightOn;
            accentText = cfg.lightText;
            accentShades = cfg.lightShades;
            dotBg = 0x1F000000;
            scrim = 0x9CEBEBEB;
            ripple = 0x1C000000;
        }
    }

    public Drawable createRootBackground(Context ctx) {
        if ("dots".equals(bgMode)) {
            return new DotGridDrawable(bg, dotBg, dp(ctx, 16), dpF(ctx, 1.15f));
        }
        GradientDrawable gd = new GradientDrawable();
        gd.setColor("amoled".equals(bgMode) && dark ? Color.BLACK : bg);
        return gd;
    }

    public static int dp(Context ctx, float dp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics()));
    }

    public static float dpF(Context ctx, float dp) {
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics());
    }

    public static GradientDrawable rounded(int fill, float radiusPx, int strokeWidthPx, int strokeColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(fill);
        gd.setCornerRadius(radiusPx);
        if (strokeWidthPx > 0) gd.setStroke(strokeWidthPx, strokeColor);
        return gd;
    }

    public static GradientDrawable roundedCorners(int fill, float topRadius, float bottomRadius, int strokeWidthPx, int strokeColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(fill);
        gd.setCornerRadii(new float[]{
                topRadius, topRadius,
                topRadius, topRadius,
                bottomRadius, bottomRadius,
                bottomRadius, bottomRadius
        });
        if (strokeWidthPx > 0) gd.setStroke(strokeWidthPx, strokeColor);
        return gd;
    }

    public static GradientDrawable oval(int fill, int strokeWidthPx, int strokeColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(fill);
        if (strokeWidthPx > 0) gd.setStroke(strokeWidthPx, strokeColor);
        return gd;
    }

    public static Drawable rippleMask(Drawable content, int rippleColor, float radiusPx) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(radiusPx);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    public static Drawable rippleMaskCorners(Drawable content, int rippleColor, float topRadius, float bottomRadius) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadii(new float[]{
                topRadius, topRadius,
                topRadius, topRadius,
                bottomRadius, bottomRadius,
                bottomRadius, bottomRadius
        });
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    public static Drawable rippleOval(Drawable content, int rippleColor) {
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(Color.WHITE);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    /**
     * Lightweight GPU-friendly dot grid background texture.
     */
    public static final class DotGridDrawable extends Drawable {
        private final Paint bgPaint = new Paint();
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int step;
        private final float radius;

        public DotGridDrawable(int bgColor, int dotColor, int stepPx, float radiusPx) {
            bgPaint.setColor(bgColor);
            dotPaint.setColor(dotColor);
            this.step = Math.max(8, stepPx);
            this.radius = radiusPx;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            canvas.drawRect(b, bgPaint);
            int startX = b.left + step / 2;
            int startY = b.top + step / 2;
            for (int y = startY; y < b.bottom; y += step) {
                for (int x = startX; x < b.right; x += step) {
                    canvas.drawCircle(x, y, radius, dotPaint);
                }
            }
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter colorFilter) {}
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    /**
     * Persistent preferences helper compatible with v0.2.x settings.
     */
    public static final class Prefs {
        private final SharedPreferences sp;

        public Prefs(Context ctx) {
            this.sp = ctx.getSharedPreferences("nfiles_prefs", Context.MODE_PRIVATE);
        }

        public String getThemeMode() { return sp.getString("themeMode", "system"); }
        public void setThemeMode(String v) { sp.edit().putString("themeMode", v).apply(); }

        public String getAccentKey() { return sp.getString("accentKey", "red"); }
        public void setAccentKey(String v) { sp.edit().putString("accentKey", v).apply(); }

        public String getTitleFont() { return sp.getString("titleFont", "serif"); }
        public void setTitleFont(String v) { sp.edit().putString("titleFont", v).apply(); }

        public String getBgMode() { return sp.getString("bgMode", "matte"); }
        public void setBgMode(String v) { sp.edit().putString("bgMode", v).apply(); }

        public String getViewMode() { return sp.getString("viewMode", "list"); }
        public void setViewMode(String v) { sp.edit().putString("viewMode", v).apply(); }

        public String getSortBy() { return sp.getString("sortBy", "name"); }
        public void setSortBy(String v) { sp.edit().putString("sortBy", v).apply(); }

        public String getSortDir() { return sp.getString("sortDir", "asc"); }
        public void setSortDir(String v) { sp.edit().putString("sortDir", v).apply(); }

        public boolean isShowHidden() { return sp.getBoolean("showHidden", false); }
        public void setShowHidden(boolean v) { sp.edit().putBoolean("showHidden", v).apply(); }

        public String getLanguageMode() { return sp.getString("languageMode", "system"); }
        public void setLanguageMode(String v) { sp.edit().putString("languageMode", v).apply(); }

        public Set<String> getFavoritePaths() {
            Set<String> set = sp.getStringSet("favoritePathsSet", null);
            return set != null ? new HashSet<>(set) : new HashSet<>();
        }

        public void setFavoritePaths(Set<String> paths) {
            sp.edit().putStringSet("favoritePathsSet", new HashSet<>(paths)).apply();
        }

        public long getLastUpdateCheckMs() { return sp.getLong("lastUpdateCheckMs", 0L); }
        public void setLastUpdateCheckMs(long v) { sp.edit().putLong("lastUpdateCheckMs", v).apply(); }

        public String getCachedUpdateTag() { return sp.getString("cachedUpdateTag", ""); }
        public String getCachedUpdateVersion() { return sp.getString("cachedUpdateVersion", ""); }
        public String getCachedUpdateNotes() { return sp.getString("cachedUpdateNotes", ""); }
        public String getCachedUpdateApkUrl() { return sp.getString("cachedUpdateApkUrl", ""); }
        public String getCachedUpdateApkName() { return sp.getString("cachedUpdateApkName", ""); }
        public long getCachedUpdateApkSize() { return sp.getLong("cachedUpdateApkSize", 0L); }

        public void saveCachedUpdate(String tag, String version, String notes,
                                     String apkUrl, String apkName, long apkSize) {
            sp.edit()
                    .putString("cachedUpdateTag", tag != null ? tag : "")
                    .putString("cachedUpdateVersion", version != null ? version : "")
                    .putString("cachedUpdateNotes", notes != null ? notes : "")
                    .putString("cachedUpdateApkUrl", apkUrl != null ? apkUrl : "")
                    .putString("cachedUpdateApkName", apkName != null ? apkName : "")
                    .putLong("cachedUpdateApkSize", Math.max(0L, apkSize))
                    .apply();
        }

        public void clearCachedUpdate() {
            sp.edit()
                    .remove("cachedUpdateTag")
                    .remove("cachedUpdateVersion")
                    .remove("cachedUpdateNotes")
                    .remove("cachedUpdateApkUrl")
                    .remove("cachedUpdateApkName")
                    .remove("cachedUpdateApkSize")
                    .apply();
        }
    }
}
