package com.kgr.killapps;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Minimal, privacy-first Accessibility service.
 *  - Dynamically restricted to resolved Settings packages + "android" dialogs.
 *  - Completely idle when no user-initiated closing run is active.
 *  - Hosts the A · Orbit TYPE_ACCESSIBILITY_OVERLAY (full-screen or compact bottom-card fallback).
 */
public class KillAccessibilityService extends AccessibilityService {
    private static volatile KillAccessibilityService instance;

    public static KillAccessibilityService instance() { return instance; }
    public static boolean isEnabled() { return instance != null; }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicLong windowEventSeq = new AtomicLong(0L);

    private WindowManager wm;
    private View overlayRoot;
    private OrbitClosingView orbitView;
    private TextView overlayTitle;
    private TextView overlaySub;
    private boolean overlayShowingFullScreen;

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Prefs.init(getApplicationContext());
        restrictToSettingsPackages();
    }

    /** Restrict the accessibility service strictly to resolved Settings packages + android dialogs. */
    private void restrictToSettingsPackages() {
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info == null) return;
            Set<String> pkgs = new LinkedHashSet<>(EssentialApps.settingsPackages(this));
            pkgs.add("android");
            info.packageNames = pkgs.toArray(new String[0]);
            info.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                    | AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            setServiceInfo(info);
        } catch (Exception ignored) {}
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (!ForceStopEngine.get().isRunning()) return;
        if (event == null || event.getPackageName() == null) return;
        String pkg = event.getPackageName().toString();
        if (pkg.equals(getPackageName())) return;
        windowEventSeq.incrementAndGet();
        ForceStopEngine.get().onAccessibilityEvent();
    }

    @Override
    public void onInterrupt() {}

    @Override
    public void onDestroy() {
        instance = null;
        hideOverlay();
        super.onDestroy();
    }

    public long windowEventSeq() {
        return windowEventSeq.get();
    }

    public String activeWindowPkg() {
        try {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r != null && r.getPackageName() != null) return r.getPackageName().toString();
        } catch (Exception ignored) {}
        return "";
    }

    public int settingsWindowId(Set<String> settingsPkgs) {
        try {
            List<AccessibilityWindowInfo> wins = getWindows();
            if (wins != null) {
                for (AccessibilityWindowInfo win : wins) {
                    AccessibilityNodeInfo r = null;
                    try { r = win.getRoot(); } catch (Exception ignored) {}
                    if (r != null && r.getPackageName() != null
                            && settingsPkgs.contains(r.getPackageName().toString())) {
                        try { return win.getId(); } catch (Exception e) { return r.getWindowId(); }
                    }
                }
            }
        } catch (Exception ignored) {}
        try {
            AccessibilityNodeInfo active = getRootInActiveWindow();
            if (active != null && active.getPackageName() != null
                    && settingsPkgs.contains(active.getPackageName().toString())) {
                return active.getWindowId();
            }
        } catch (Exception ignored) {}
        return -1;
    }

    public boolean isInSettingsWindow(Set<String> settingsPkgs) {
        return settingsWindowId(settingsPkgs) != -1;
    }

    public void performGlobalHome() {
        try { performGlobalAction(GLOBAL_ACTION_HOME); } catch (Exception ignored) {}
    }

    // ---- A · Orbit Accessibility Overlay (full-screen + compact fallback) ----

    public void startOverlayRun(List<String> queue, int keptCount) {
        if (!Prefs.showOverlay()) return;
        final List<String> copy = new ArrayList<>(queue);
        main.post(() -> {
            if (!ForceStopEngine.get().isRunning()) return;
            ensureOverlayAttached();
            if (orbitView != null) {
                orbitView.startRun(copy, keptCount);
            }
        });
    }

    public void updateOverlayStep(int done, int total, String pkg, String label, boolean verified) {
        if (!Prefs.showOverlay()) return;
        main.post(() -> {
            if (!ForceStopEngine.get().isRunning()) return;
            ensureOverlayAttached();
            Context uiCtx = UltraApp.localize(this);
            if (overlayTitle != null) {
                int res = verified ? R.string.closing_app : R.string.closing_opening;
                overlayTitle.setText(uiCtx.getString(res, label == null ? "" : label));
            }
            if (overlaySub != null) {
                int cur = Math.min(done + 1, Math.max(1, total));
                overlaySub.setText(uiCtx.getString(R.string.closing_step_of,
                        LocaleFormat.integer(uiCtx, cur),
                        LocaleFormat.integer(uiCtx, total)));
            }
            if (orbitView != null) {
                orbitView.onStepStarted(done, total, pkg);
            }
        });
    }

    public void notifyOverlayItemDone(String pkg, EngineStateMachine.Status status, int done, int total) {
        if (!Prefs.showOverlay()) return;
        main.post(() -> {
            if (orbitView != null) {
                orbitView.onItemDone(pkg, status, done, total);
            }
        });
    }

    public void hideOverlay() {
        main.post(() -> {
            try {
                if (overlayRoot != null && wm != null) {
                    wm.removeViewImmediate(overlayRoot);
                }
            } catch (Exception ignored) {}
            overlayRoot = null;
            orbitView = null;
            overlayTitle = null;
            overlaySub = null;
        });
    }

    private void ensureOverlayAttached() {
        if (overlayRoot != null) return;
        try {
            wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            if (wm == null) return;
            Context uiCtx = UltraApp.localize(this);
            ThemeTokens t = ThemeTokens.of(uiCtx);
            boolean fullScreen = Prefs.overlayFullScreenOk();
            overlayShowingFullScreen = fullScreen;

            if (fullScreen) {
                overlayRoot = buildFullScreenOverlay(uiCtx, t);
            } else {
                overlayRoot = buildCompactOverlay(uiCtx, t);
            }

            int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    fullScreen ? WindowManager.LayoutParams.MATCH_PARENT : WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    flags,
                    PixelFormat.TRANSLUCENT);
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                lp.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            }
            lp.gravity = fullScreen ? Gravity.FILL : Gravity.BOTTOM;
            wm.addView(overlayRoot, lp);
        } catch (Exception e) {
            overlayRoot = null;
            orbitView = null;
        }
    }

    private View buildFullScreenOverlay(Context ctx, ThemeTokens t) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackground(t.backgroundDrawable());
        int padH = ThemeTokens.dp(ctx, 24);
        root.setPadding(padH, ThemeTokens.dp(ctx, 56), padH, ThemeTokens.dp(ctx, 40));

        // Top app title bar
        TextView brand = new TextView(ctx);
        brand.setText(R.string.app_name);
        ThemeTokens.styleText(ctx, brand, 16, t.textMuted, true);
        brand.setGravity(Gravity.CENTER);
        root.addView(brand);

        // Headline (Closing App / Opening App)
        overlayTitle = new TextView(ctx);
        ThemeTokens.styleText(ctx, overlayTitle, 26, t.textPrimary, true);
        overlayTitle.setGravity(Gravity.CENTER);
        overlayTitle.setMaxLines(2);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = ThemeTokens.dp(ctx, 16);
        root.addView(overlayTitle, titleLp);

        overlaySub = new TextView(ctx);
        ThemeTokens.styleText(ctx, overlaySub, 14, t.textMuted, false);
        overlaySub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = ThemeTokens.dp(ctx, 6);
        root.addView(overlaySub, subLp);

        // Central Orbit canvas
        orbitView = new OrbitClosingView(ctx, OrbitClosingView.Mode.CLOSING);
        orbitView.setThemeTokens(t);
        LinearLayout.LayoutParams orbitLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        orbitLp.topMargin = ThemeTokens.dp(ctx, 8);
        orbitLp.bottomMargin = ThemeTokens.dp(ctx, 8);
        root.addView(orbitView, orbitLp);

        // Large 66dp Stop pill button
        Button stopBtn = new Button(ctx);
        stopBtn.setText(R.string.stop);
        ThemeTokens.styleText(ctx, stopBtn, 18, Color.WHITE, true);
        stopBtn.setBackground(t.primaryCtaDrawable(ctx, true, true));
        stopBtn.setMinHeight(ThemeTokens.dp(ctx, 66));
        stopBtn.setStateListAnimator(null);
        stopBtn.setOnClickListener(v -> ForceStopEngine.get().cancel());
        LinearLayout.LayoutParams stopLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ThemeTokens.dp(ctx, 66));
        root.addView(stopBtn, stopLp);

        return root;
    }

    private View buildCompactOverlay(Context ctx, ThemeTokens t) {
        LinearLayout outer = new LinearLayout(ctx);
        outer.setOrientation(LinearLayout.VERTICAL);
        int pad = ThemeTokens.dp(ctx, 16);
        outer.setPadding(pad, pad, pad, ThemeTokens.dp(ctx, 28));

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(t.elevatedDrawable(ctx, 24));
        card.setPadding(ThemeTokens.dp(ctx, 14), ThemeTokens.dp(ctx, 12),
                ThemeTokens.dp(ctx, 14), ThemeTokens.dp(ctx, 12));

        orbitView = new OrbitClosingView(ctx, OrbitClosingView.Mode.COMPACT);
        orbitView.setThemeTokens(t);
        card.addView(orbitView, new LinearLayout.LayoutParams(
                ThemeTokens.dp(ctx, 56), ThemeTokens.dp(ctx, 56)));

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(ThemeTokens.dp(ctx, 12), 0, ThemeTokens.dp(ctx, 12), 0);
        overlayTitle = new TextView(ctx);
        ThemeTokens.styleText(ctx, overlayTitle, 15, t.textPrimary, true);
        overlayTitle.setMaxLines(1);
        overlaySub = new TextView(ctx);
        ThemeTokens.styleText(ctx, overlaySub, 13, t.textMuted, false);
        texts.addView(overlayTitle);
        texts.addView(overlaySub);
        card.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button stopBtn = new Button(ctx);
        stopBtn.setText(R.string.stop);
        ThemeTokens.styleText(ctx, stopBtn, 14, Color.WHITE, true);
        stopBtn.setBackground(t.primaryCtaDrawable(ctx, true, true));
        stopBtn.setPadding(ThemeTokens.dp(ctx, 18), 0, ThemeTokens.dp(ctx, 18), 0);
        stopBtn.setMinHeight(ThemeTokens.dp(ctx, 48));
        stopBtn.setStateListAnimator(null);
        stopBtn.setOnClickListener(v -> ForceStopEngine.get().cancel());
        card.addView(stopBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ThemeTokens.dp(ctx, 48)));

        outer.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return outer;
    }

    public boolean isShowingFullScreenOverlay() {
        return overlayRoot != null && overlayShowingFullScreen;
    }
}
