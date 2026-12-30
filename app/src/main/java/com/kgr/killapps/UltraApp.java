package com.kgr.killapps;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.os.Build;
import android.os.LocaleList;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;

import java.util.List;
import java.util.Locale;

public class UltraApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Prefs.init(this);
        recordLastExit();
    }

    private void recordLastExit() {
        if (Build.VERSION.SDK_INT < 30) return;
        try {
            ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            if (am == null) return;
            List<ApplicationExitInfo> infos = am.getHistoricalProcessExitReasons(getPackageName(), 0, 1);
            if (infos != null && !infos.isEmpty()) {
                ApplicationExitInfo info = infos.get(0);
                Prefs.setLastExitInfo("reason=" + info.getReason()
                        + " status=" + info.getStatus()
                        + " ts=" + info.getTimestamp());
            }
        } catch (Exception ignored) {}
    }

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(localize(base));
    }

    /** Wrap a context with the user's chosen language (system / en / bn). */
    public static Context localize(Context ctx) {
        try {
            android.content.SharedPreferences sp =
                    ctx.getSharedPreferences("killapps_ultra_prefs", Context.MODE_PRIVATE);
            String lang = sp.getString("language_mode", "system");
            if (lang == null || "system".equals(lang)) return ctx;
            Locale loc = new Locale(lang);
            Configuration cfg = new Configuration(ctx.getResources().getConfiguration());
            cfg.setLocale(loc);
            cfg.setLocales(new LocaleList(loc));
            return ctx.createConfigurationContext(cfg);
        } catch (Exception e) {
            return ctx;
        }
    }

    /** Apply edge-to-edge transparent system bars and proper light/dark icon appearance on API 26-36. */
    @SuppressWarnings("deprecation")
    public static void enableEdgeToEdge(Activity activity, boolean isDark) {
        Window w = activity.getWindow();
        if (w == null) return;
        // Ensure DecorView is installed before accessing WindowInsetsController on API 30-36.
        View decor = w.getDecorView();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            if (Build.VERSION.SDK_INT >= 29) {
                w.setNavigationBarContrastEnforced(false);
            }
            try {
                WindowInsetsController ic = w.getInsetsController();
                if (ic != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    ic.setSystemBarsAppearance(isDark ? 0 : mask, mask);
                }
            } catch (Exception ignored) {}
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if (!isDark) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= 27) {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
            }
            decor.setSystemUiVisibility(flags);
        }
    }

    /** Pad a root view for system bars + IME cleanly across API 26-36. */
    public static void padForSystemBars(View root, int baseHorizontalPx, int baseTopPx, int baseBottomPx) {
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets sys = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                Insets ime = insets.getInsets(WindowInsets.Type.ime());
                int bottom = Math.max(sys.bottom, ime.bottom);
                v.setPadding(baseHorizontalPx + sys.left,
                        baseTopPx + sys.top,
                        baseHorizontalPx + sys.right,
                        baseBottomPx + bottom);
                return WindowInsets.CONSUMED;
            });
            root.post(root::requestApplyInsets);
        } else {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                @SuppressWarnings("deprecation")
                int left = insets.getSystemWindowInsetLeft();
                @SuppressWarnings("deprecation")
                int top = insets.getSystemWindowInsetTop();
                @SuppressWarnings("deprecation")
                int right = insets.getSystemWindowInsetRight();
                @SuppressWarnings("deprecation")
                int bottom = insets.getSystemWindowInsetBottom();
                v.setPadding(baseHorizontalPx + left,
                        baseTopPx + top,
                        baseHorizontalPx + right,
                        baseBottomPx + bottom);
                return insets;
            });
            root.post(root::requestApplyInsets);
        }
    }

    public static boolean isDarkTheme(Context ctx) {
        String mode = "system";
        try { mode = Prefs.themeMode(); } catch (Exception ignored) {}
        if ("dark".equals(mode)) return true;
        if ("light".equals(mode)) return false;
        return (ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    public static void applyTheme(Activity activity) {
        String mode = "system";
        try { mode = Prefs.themeMode(); } catch (Exception ignored) {}
        if ("light".equals(mode)) activity.setTheme(R.style.AppThemeLight);
        else if ("dark".equals(mode)) activity.setTheme(R.style.AppThemeDark);
        else activity.setTheme(R.style.AppTheme);
    }
}
