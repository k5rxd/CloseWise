package com.kgr.killapps;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.os.LocaleList;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Helpers for PackageInfo metadata and locale-safe app labels. */
public final class AppInfoUtil {
    private AppInfoUtil() {}

    public static String versionName(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            if (pi != null && pi.versionName != null && !pi.versionName.isEmpty()) {
                return pi.versionName;
            }
        } catch (Exception ignored) {}
        return "2.0.0";
    }

    public static long versionCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            if (pi != null) {
                return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
            }
        } catch (Exception ignored) {}
        return 3L;
    }

    /** Human-readable app label in the current UI locale (falls back to package name only if uninstalled). */
    public static String displayLabel(Context ctx, String pkg) {
        if (pkg == null) return "";
        AppScanner.Result r = AppScanner.cached();
        if (r != null) {
            AppItem it = r.byPkg.get(pkg);
            if (it != null && it.label != null && !it.label.isEmpty()) return it.label;
        }
        try {
            PackageManager pm = ctx.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence cs = pm.getApplicationLabel(ai);
            if (cs != null && cs.length() > 0) return cs.toString();
        } catch (Exception ignored) {}
        return pkg;
    }

    /**
     * All valid labels Android Settings might render on the App info page for {@code pkg}:
     *  - Application label in the SYSTEM locale (crucial when KillApps is Bengali & OS is English!)
     *  - Application label in the current app locale
     *  - Raw nonLocalizedLabel if present
     *  - Launcher activity label if different
     */
    public static List<String> settingsMatchLabels(Context ctx, String pkg) {
        Set<String> out = new LinkedHashSet<>();
        if (pkg == null || pkg.isEmpty()) return new ArrayList<>();
        try {
            PackageManager pm = ctx.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            if (ai.nonLocalizedLabel != null && ai.nonLocalizedLabel.length() > 0) {
                out.add(ai.nonLocalizedLabel.toString());
            } else {
                if (ai.labelRes != 0) {
                    String sysLbl = loadStringInSystemLocale(pm, pkg, ai.labelRes);
                    if (sysLbl != null && !sysLbl.isEmpty()) out.add(sysLbl);
                }
                CharSequence cur = pm.getApplicationLabel(ai);
                if (cur != null && cur.length() > 0) out.add(cur.toString());
                // Only query launcher activity label when application label is resource-based.
                android.content.Intent launch = pm.getLaunchIntentForPackage(pkg);
                if (launch != null && launch.getComponent() != null) {
                    android.content.pm.ActivityInfo actInfo = pm.getActivityInfo(launch.getComponent(), 0);
                    if (actInfo != null) {
                        if (actInfo.labelRes != 0 && actInfo.labelRes != ai.labelRes) {
                            String actSys = loadStringInSystemLocale(pm, pkg, actInfo.labelRes);
                            if (actSys != null && !actSys.isEmpty()) out.add(actSys);
                        }
                        CharSequence actCur = actInfo.loadLabel(pm);
                        if (actCur != null && actCur.length() > 0) out.add(actCur.toString());
                    }
                }
            }
        } catch (Exception ignored) {}
        if (out.isEmpty()) out.add(pkg);
        return new ArrayList<>(out);
    }

    @SuppressWarnings("deprecation")
    public static String loadStringInSystemLocale(PackageManager pm, String targetPkg, int resId) {
        if (resId == 0) return null;
        try {
            Resources res = pm.getResourcesForApplication(targetPkg);
            LocaleList sysLocales = Resources.getSystem().getConfiguration().getLocales();
            Configuration orig = new Configuration(res.getConfiguration());
            Configuration cfg = new Configuration(orig);
            cfg.setLocales(sysLocales);
            if (!sysLocales.isEmpty()) cfg.setLocale(sysLocales.get(0));
            res.updateConfiguration(cfg, res.getDisplayMetrics());
            try {
                String s = res.getString(resId);
                return (s == null || s.isEmpty()) ? null : s;
            } finally {
                res.updateConfiguration(orig, res.getDisplayMetrics());
            }
        } catch (Exception e) {
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    public static String loadNamedStringInSystemLocale(PackageManager pm, String targetPkg, String name) {
        try {
            Resources res = pm.getResourcesForApplication(targetPkg);
            int id = res.getIdentifier(name, "string", targetPkg);
            if (id == 0) return null;
            return loadStringInSystemLocale(pm, targetPkg, id);
        } catch (Exception e) {
            return null;
        }
    }
}
