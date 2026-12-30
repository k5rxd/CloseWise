package com.kgr.killapps;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** Reusable pure-framework UI building blocks honoring 4dp grid, >=48dp targets, and MIX tokens. */
public final class UiKit {
    private UiKit() {}

    public static ImageButton iconButton(Context ctx, ThemeTokens t, int iconRes, int tintColor,
                                         int contentDescRes, View.OnClickListener onClick) {
        ImageButton btn = new ImageButton(ctx);
        btn.setImageResource(iconRes);
        btn.setColorFilter(tintColor);
        btn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int pad = ThemeTokens.dp(ctx, 12);
        btn.setPadding(pad, pad, pad, pad);
        btn.setMinimumWidth(ThemeTokens.dp(ctx, 48));
        btn.setMinimumHeight(ThemeTokens.dp(ctx, 48));
        btn.setBackground(t.rippleRounded(ctx, t.surfaceMuted, t.surfaceStroke, 24));
        btn.setContentDescription(ctx.getString(contentDescRes));
        btn.setOnClickListener(onClick);
        return btn;
    }

    public static LinearLayout card(Context ctx, ThemeTokens t, int radiusDp) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(t.panelDrawable(ctx, radiusDp));
        int p = ThemeTokens.dp(ctx, 16);
        box.setPadding(p, p, p, p);
        return box;
    }

    public static TextView badgePill(Context ctx, ThemeTokens t, String text, int bg, int fg) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        ThemeTokens.styleText(ctx, tv, 12, fg, true);
        tv.setBackground(t.pillDrawable(ctx, bg, 0, 14));
        tv.setPadding(ThemeTokens.dp(ctx, 10), ThemeTokens.dp(ctx, 4),
                ThemeTokens.dp(ctx, 10), ThemeTokens.dp(ctx, 4));
        return tv;
    }

    public static Switch switchRow(Context ctx, ThemeTokens t, ViewGroup parent,
                                   int titleRes, int subtitleRes, boolean initial,
                                   java.util.function.Consumer<Boolean> onToggle) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(ThemeTokens.dp(ctx, 56));
        row.setPadding(0, ThemeTokens.dp(ctx, 8), 0, ThemeTokens.dp(ctx, 8));

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(ctx);
        title.setText(titleRes);
        ThemeTokens.styleText(ctx, title, 15, t.textPrimary, true);
        texts.addView(title);
        if (subtitleRes != 0) {
            TextView sub = new TextView(ctx);
            sub.setText(subtitleRes);
            ThemeTokens.styleText(ctx, sub, 12, t.textMuted, false);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = ThemeTokens.dp(ctx, 2);
            texts.addView(sub, slp);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(ctx);
        sw.setChecked(initial);
        sw.setMinimumWidth(ThemeTokens.dp(ctx, 48));
        sw.setMinimumHeight(ThemeTokens.dp(ctx, 48));
        sw.setOnCheckedChangeListener((b, isChecked) -> onToggle.accept(isChecked));
        row.addView(sw);

        row.setOnClickListener(v -> sw.toggle());
        parent.addView(row);
        return sw;
    }

    public static LinearLayout actionRow(Context ctx, ThemeTokens t, ViewGroup parent,
                                         String label, String valueText, int iconRes,
                                         int accentTint, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(ThemeTokens.dp(ctx, 52));
        row.setPadding(ThemeTokens.dp(ctx, 12), ThemeTokens.dp(ctx, 10),
                ThemeTokens.dp(ctx, 12), ThemeTokens.dp(ctx, 10));
        row.setBackground(t.rippleRounded(ctx, Color.TRANSPARENT, 0, 14));

        if (iconRes != 0) {
            ImageView iv = new ImageView(ctx);
            iv.setImageResource(iconRes);
            iv.setColorFilter(accentTint);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    ThemeTokens.dp(ctx, 22), ThemeTokens.dp(ctx, 22));
            ilp.setMarginEnd(ThemeTokens.dp(ctx, 12));
            row.addView(iv, ilp);
        }

        TextView tv = new TextView(ctx);
        tv.setText(label);
        ThemeTokens.styleText(ctx, tv, 15, t.textPrimary, false);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (valueText != null && !valueText.isEmpty()) {
            TextView val = new TextView(ctx);
            val.setText(valueText);
            ThemeTokens.styleText(ctx, val, 13, t.textMuted, true);
            val.setPadding(ThemeTokens.dp(ctx, 8), 0, 0, 0);
            row.addView(val);
        }

        row.setOnClickListener(onClick);
        parent.addView(row);
        return row;
    }

    public static View divider(Context ctx, ThemeTokens t) {
        View v = new View(ctx);
        v.setBackgroundColor(t.surfaceStroke);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, ThemeTokens.dp(ctx, 1)));
        lp.topMargin = ThemeTokens.dp(ctx, 4);
        lp.bottomMargin = ThemeTokens.dp(ctx, 4);
        v.setLayoutParams(lp);
        return v;
    }

    /** Create a clean rounded bottom-sheet dialog using pure Android framework Dialog. */
    public static Dialog bottomSheet(Context ctx, ThemeTokens t, View content) {
        Dialog dlg = new Dialog(ctx);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackground(t.elevatedDrawable(ctx, 28));
        int p = ThemeTokens.dp(ctx, 20);
        wrap.setPadding(p, ThemeTokens.dp(ctx, 12), p, ThemeTokens.dp(ctx, 24));

        // Subtle drag handle bar
        View handle = new View(ctx);
        handle.setBackground(t.pillDrawable(ctx, t.surfaceStroke, 0, 4));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ThemeTokens.dp(ctx, 40), ThemeTokens.dp(ctx, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = ThemeTokens.dp(ctx, 14);
        wrap.addView(handle, hlp);
        wrap.addView(content);

        dlg.setContentView(wrap);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
        }
        return dlg;
    }

    /** Attach a TalkBack custom long-click label so screen-reader users discover the App Sheet easily. */
    public static void attachLongPressA11y(View view, String longClickLabel) {
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                        AccessibilityNodeInfo.ACTION_LONG_CLICK, longClickLabel));
            }
        });
    }

    /** Thin rounded horizontal memory bar drawn with zero allocations in onDraw. */
    public static final class ThinBarView extends View {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();
        private final RectF fillRect = new RectF();
        private float fraction = 0f;

        public ThinBarView(Context ctx, ThemeTokens t) {
            super(ctx);
            applyTokens(t);
        }

        public void applyTokens(ThemeTokens t) {
            trackPaint.setColor(t.surfaceMuted);
            fillPaint.setColor(t.accent);
            invalidate();
        }

        public void setFraction(float f, ThemeTokens t) {
            fraction = Math.max(0f, Math.min(1f, f));
            if (fraction >= 0.88f) fillPaint.setColor(t.error);
            else if (fraction >= 0.75f) fillPaint.setColor(t.warning);
            else fillPaint.setColor(t.accent);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float r = h * 0.5f;
            trackRect.set(0f, 0f, w, h);
            canvas.drawRoundRect(trackRect, r, r, trackPaint);
            float fw = Math.max(h, w * fraction);
            if (fraction > 0.005f) {
                fillRect.set(0f, 0f, Math.min(w, fw), h);
                canvas.drawRoundRect(fillRect, r, r, fillPaint);
            }
        }
    }
}
