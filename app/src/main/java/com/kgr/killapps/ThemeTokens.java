package com.kgr.killapps;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.widget.TextView;

/**
 * Design tokens for KillApps Ultra 2.0 (MIX: B · Daylight layout + A · Orbit orb & dark palette).
 * All warning/error/text/button pairs have >= 4.5:1 WCAG AA contrast.
 */
public final class ThemeTokens {
    public final boolean dark;

    // Surface & background
    public final int bgTop;
    public final int bgBottom;
    public final int surface;
    public final int surfaceElevated;
    public final int surfaceStroke;
    public final int surfaceMuted;

    // Text
    public final int textPrimary;
    public final int textMuted;
    public final int onAccent;

    // Brand & semantic (>= 4.5:1 contrast)
    public final int accent;
    public final int accentText;
    public final int accentTop;
    public final int accentBottom;
    public final int accentSoft;
    public final int success;
    public final int successText;
    public final int successSoft;
    public final int warning;
    public final int warningSoft;
    public final int error;
    public final int errorSoft;

    // Orb & lock badge
    public final int orbHi;
    public final int orbMid;
    public final int orbLo;
    public final int orbDoneHi;
    public final int orbDoneMid;
    public final int orbDoneLo;
    public final int orbArc;
    public final int orbArcDone;
    public final int orbTrack;
    public final int lockBg;
    public final int lockFg;

    private ThemeTokens(boolean dark) {
        this.dark = dark;
        if (dark) {
            bgTop = 0xFF262A78;
            bgBottom = 0xFF05061A;
            surface = 0x14FFFFFF;         // 8% white over dark background
            surfaceElevated = 0xFF171A47; // opaque elevated sheet / nav surface
            surfaceStroke = 0x24FFFFFF;   // 14% white specular stroke
            surfaceMuted = 0x1EFFFFFF;    // 12% white pill / track

            textPrimary = 0xFFF4F5FF;
            textMuted = 0xFFB7BBE6;
            onAccent = 0xFFFFFFFF;

            accent = 0xFF6A52F0;
            accentText = 0xFFB8AEFF;      // contrast on dark > 8.5:1
            accentTop = 0xFF7B66F8;
            accentBottom = 0xFF5339E3;    // contrast with white > 5.5:1
            accentSoft = 0x2E8E7CFF;

            success = 0xFF8CFFD2;
            successText = 0xFF8CFFD2;     // contrast on dark > 13:1
            successSoft = 0x248CFFD2;

            warning = 0xFFFCD34D;         // contrast on dark > 11:1
            warningSoft = 0x26FCD34D;

            error = 0xFFFCA5A5;           // contrast on dark > 8.5:1
            errorSoft = 0x29F87171;

            orbHi = 0xFFC9BEFF;
            orbMid = 0xFF6A52F0;
            orbLo = 0xFF231678;
            orbDoneHi = 0xFF8FE8C4;
            orbDoneMid = 0xFF0E7A55;
            orbDoneLo = 0xFF043526;
            orbArc = 0xFF8FF3FF;
            orbArcDone = 0xFF8CFFD2;
            orbTrack = 0x22FFFFFF;

            lockBg = 0xFF8FF3FF;
            lockFg = 0xFF0A0C24;
        } else {
            bgTop = 0xFFFBFBFD;
            bgBottom = 0xFFEEF0F6;
            surface = 0xFFFFFFFF;
            surfaceElevated = 0xFFFFFFFF;
            surfaceStroke = 0xFFE2E6F0;
            surfaceMuted = 0xFFE9ECF5;

            textPrimary = 0xFF0D1120;
            textMuted = 0xFF5E6478;       // contrast on #FFFFFF = 5.8:1
            onAccent = 0xFFFFFFFF;

            accent = 0xFF2143F5;          // contrast with white = 6.7:1
            accentText = 0xFF2143F5;      // contrast on #FFFFFF = 6.7:1
            accentTop = 0xFF2E50FF;
            accentBottom = 0xFF1A38D8;
            accentSoft = 0xFFE9EDFF;

            success = 0xFF0F9F6E;
            successText = 0xFF0B7A54;     // contrast on #FFFFFF = 5.4:1
            successSoft = 0xFFE4F7EF;

            warning = 0xFF9A4506;         // contrast on #FFFFFF = 6.2:1
            warningSoft = 0xFFFEF3C7;

            error = 0xFFB91C1C;           // contrast on #FFFFFF = 6.5:1
            errorSoft = 0xFFFEE2E2;

            orbHi = 0xFFB9C6FF;
            orbMid = 0xFF2143F5;
            orbLo = 0xFF0B1C7A;
            orbDoneHi = 0xFF7CEBC2;
            orbDoneMid = 0xFF0F9F6E;
            orbDoneLo = 0xFF064E3B;
            orbArc = 0xFF2143F5;
            orbArcDone = 0xFF0F9F6E;
            orbTrack = 0x1F0D1120;

            lockBg = 0xFF2143F5;
            lockFg = 0xFFFFFFFF;
        }
    }

    public static ThemeTokens of(Context ctx) {
        return new ThemeTokens(UltraApp.isDarkTheme(ctx));
    }

    public static ThemeTokens of(boolean dark) {
        return new ThemeTokens(dark);
    }

    public static int dp(Context ctx, int dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }

    public static float dpf(Context ctx, float dp) {
        return dp * ctx.getResources().getDisplayMetrics().density;
    }

    /** Apply typography safely: never use all-caps or letter-spacing in Bengali. */
    public static void styleText(Context ctx, TextView tv, float sp, int color, boolean bold) {
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setAllCaps(false);
        tv.setTypeface(bold ? android.graphics.Typeface.DEFAULT_BOLD : android.graphics.Typeface.DEFAULT);
        if (LocaleFormat.isBengali(ctx)) {
            tv.setLetterSpacing(0f);
        }
    }

    public Drawable backgroundDrawable() {
        return new BackdropDrawable(dark);
    }

    public Drawable panelDrawable(Context ctx, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dpf(ctx, radiusDp));
        gd.setColor(surface);
        gd.setStroke(Math.max(1, dp(ctx, 1)), surfaceStroke);
        return gd;
    }

    public Drawable elevatedDrawable(Context ctx, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dpf(ctx, radiusDp));
        gd.setColor(surfaceElevated);
        gd.setStroke(Math.max(1, dp(ctx, 1)), surfaceStroke);
        return gd;
    }

    public Drawable pillDrawable(Context ctx, int fillColor, int strokeColor, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dpf(ctx, radiusDp));
        gd.setColor(fillColor);
        if (strokeColor != 0) gd.setStroke(Math.max(1, dp(ctx, 1)), strokeColor);
        return gd;
    }

    public Drawable primaryCtaDrawable(Context ctx, boolean enabled, boolean destructive) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dpf(ctx, 33));
        if (!enabled) {
            gd.setColor(surfaceMuted);
        } else if (destructive) {
            int cTop = dark ? 0xFFE11D48 : 0xFFDC2626;
            int cBot = dark ? 0xFFBE123C : 0xFFB91C1C;
            gd.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
            gd.setColors(new int[]{cTop, cBot});
        } else {
            gd.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
            gd.setColors(new int[]{accentTop, accentBottom});
        }
        int rippleColor = dark ? 0x33FFFFFF : 0x26FFFFFF;
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), gd, null);
    }

    public Drawable rippleRounded(Context ctx, int fillColor, int strokeColor, int radiusDp) {
        Drawable base = pillDrawable(ctx, fillColor, strokeColor, radiusDp);
        int rippleColor = dark ? 0x26FFFFFF : 0x1A0D1120;
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), base, null);
    }

    /** Custom zero-allocation Canvas backdrop: Daylight linear (Light) or Orbit cosmic radial (Dark). */
    private static final class BackdropDrawable extends Drawable {
        private final boolean dark;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int lastW = -1, lastH = -1;

        BackdropDrawable(boolean dark) {
            this.dark = dark;
        }

        @Override
        public void draw(Canvas canvas) {
            int w = getBounds().width();
            int h = getBounds().height();
            if (w <= 0 || h <= 0) return;
            if (w != lastW || h != lastH) {
                lastW = w;
                lastH = h;
                if (dark) {
                    float cx = w * 0.5f;
                    float cy = h * 0.38f;
                    float r = Math.max(w, h) * 0.78f;
                    paint.setShader(new RadialGradient(
                            cx, cy, Math.max(1f, r),
                            new int[]{0xFF262A78, 0xFF121445, 0xFF080920, 0xFF05061A},
                            new float[]{0f, 0.40f, 0.75f, 1f},
                            Shader.TileMode.CLAMP));
                } else {
                    paint.setShader(new LinearGradient(
                            0f, 0f, 0f, h,
                            0xFFFBFBFD, 0xFFEEF0F6,
                            Shader.TileMode.CLAMP));
                }
            }
            canvas.drawRect(getBounds(), paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter colorFilter) { paint.setColorFilter(colorFilter); }
        @Override @SuppressWarnings("deprecation") public int getOpacity() { return PixelFormat.OPAQUE; }
    }
}
