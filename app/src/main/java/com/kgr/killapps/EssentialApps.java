package com.kgr.killapps;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.provider.AlarmClock;
import android.provider.Settings;
import android.provider.Telephony;
import android.telecom.TelecomManager;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Hard-protected apps that must NEVER be targeted:
 * our own app, launcher, active/enabled keyboards, SystemUI, phone/dialer,
 * resolved Settings packages, enabled accessibility services, and core Android.
 */
public final class EssentialApps {
    private static final Set<String> EXACT = new HashSet<>(Arrays.asList(
            "android", "system_process",
            "com.android.systemui",
            "com.android.phone", "com.android.telephony", "com.android.server.telecom",
            "com.android.settings", "com.android.settings.intelligence",
            "com.android.bluetooth", "com.android.nfc",
            "com.android.providers.settings", "com.android.providers.media.module",
            "com.android.externalstorage",
            "com.android.packageinstaller", "com.google.android.packageinstaller",
            "com.google.android.permissioncontroller",
            "com.android.permissioncontroller",
            "com.google.android.gms", "com.google.android.gsf",
            "com.google.android.webview",
            "com.google.android.captiveportallogin",
            "com.google.mainline.adservices", "com.google.android.adservices.api",
            "com.google.android.documentsui",
            "com.android.connectivity.resources",
            "com.android.networkstack", "com.android.networkstack.tethering",
            "com.motorola.android.providers.settings"
    ));

    private static final String[] SUFFIXES = {
            ".android.gms", "android.inputmethod.latin", "android.inputmethod",
            "android.providers.downloads", "android.providers.contacts",
            "android.systemui", "android.phone", "android.settings",
            "android.process.media", "android.process.acore", "android.mms",
            "android.permissioncontroller", "android.cellbroadcastreceiver",
            "android.defcontainer"
    };

    private static volatile Set<String> cachedA11yPkgs;
    private static volatile long cachedA11yAt;
    private static volatile Set<String> cachedImePkgs;
    private static volatile long cachedImeAt;
    private static volatile String cachedHomePkg;
    private static volatile long cachedHomeAt;
    private static volatile String cachedDialerPkg;
    private static volatile long cachedDialerAt;
    private static volatile Set<String> cachedSettingsPkgs;
    private static volatile long cachedSettingsAt;

    private EssentialApps() {}

    public static boolean isEssential(Context ctx, String pkg) {
        return reasonRes(ctx, pkg) != 0;
    }

    /** Hard protection that can never be overridden (even for single-app close or intents). */
    public static boolean isHardProtected(Context ctx, String pkg) {
        if (pkg == null || pkg.isEmpty()) return true;
        if (pkg.equals(ctx.getPackageName())
                || "com.kgr.killapps".equals(pkg)
                || "com.kgr.killapps.debug".equals(pkg)) return true;
        if (pkg.equals(homePackage(ctx))) return true;
        if (pkg.equals(dialerPackage(ctx))) return true;
        if (isKeyboardPackage(ctx, pkg)) return true;
        if (settingsPackages(ctx).contains(pkg)) return true;
        if (enabledA11yPackages(ctx).contains(pkg)) return true;
        if ("android".equals(pkg) || "system_process".equals(pkg)
                || "com.android.systemui".equals(pkg)
                || "com.android.phone".equals(pkg)
                || "com.android.telephony".equals(pkg)
                || "com.android.server.telecom".equals(pkg)) return true;
        return false;
    }

    /** Why this package is protected (string resource), or 0 if not protected by system rules. */
    public static int reasonRes(Context ctx, String pkg) {
        if (pkg == null) return R.string.reason_system_core;
        if (pkg.equals(ctx.getPackageName())
                || "com.kgr.killapps".equals(pkg)
                || "com.kgr.killapps.debug".equals(pkg)) return R.string.reason_our_app;
        if (pkg.equals(homePackage(ctx))) return R.string.reason_launcher;
        if (isKeyboardPackage(ctx, pkg)) return R.string.reason_keyboard;
        if (enabledA11yPackages(ctx).contains(pkg)) return R.string.reason_accessibility;
        if (pkg.equals(dialerPackage(ctx))) return R.string.suggest_dialer;
        if (settingsPackages(ctx).contains(pkg)) return R.string.reason_system_core;
        if (EXACT.contains(pkg)) return R.string.reason_system_core;
        for (String s : SUFFIXES) if (pkg.endsWith(s)) return R.string.reason_system_core;
        return 0;
    }

    public static boolean isKeyboardPackage(Context ctx, String pkg) {
        if (pkg == null) return false;
        if (pkg.contains(".inputmethod") || pkg.endsWith("android.inputmethod")
                || pkg.endsWith("android.inputmethod.latin")) return true;
        return enabledImePackages(ctx).contains(pkg);
    }

    public static Set<String> enabledImePackages(Context ctx) {
        long now = System.currentTimeMillis();
        Set<String> c = cachedImePkgs;
        if (c != null && now - cachedImeAt < 15_000) return c;
        Set<String> out = new LinkedHashSet<>();
        try {
            InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                List<InputMethodInfo> list = imm.getEnabledInputMethodList();
                if (list != null) {
                    for (InputMethodInfo info : list) {
                        if (info.getPackageName() != null) out.add(info.getPackageName());
                    }
                }
            }
        } catch (Exception ignored) {}
        cachedImePkgs = out;
        cachedImeAt = now;
        return out;
    }

    public static Set<String> enabledA11yPackages(Context ctx) {
        long now = System.currentTimeMillis();
        Set<String> c = cachedA11yPkgs;
        if (c != null && now - cachedA11yAt < 10_000) return c;
        cachedA11yPkgs = ServiceHealth.enabledPackages(ctx);
        cachedA11yAt = now;
        return cachedA11yPkgs;
    }

    public static String homePackage(Context ctx) {
        long now = System.currentTimeMillis();
        if (cachedHomePkg != null && now - cachedHomeAt < 30_000) return cachedHomePkg;
        String found = "";
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = ctx.getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null && ri.activityInfo.packageName != null) {
                found = ri.activityInfo.packageName;
            }
        } catch (Exception ignored) {}
        cachedHomePkg = found;
        cachedHomeAt = now;
        return found;
    }

    public static String dialerPackage(Context ctx) {
        long now = System.currentTimeMillis();
        if (cachedDialerPkg != null && now - cachedDialerAt < 30_000) return cachedDialerPkg;
        String found = "";
        try {
            TelecomManager tm = (TelecomManager) ctx.getSystemService(Context.TELECOM_SERVICE);
            if (tm != null && tm.getDefaultDialerPackage() != null) {
                found = tm.getDefaultDialerPackage();
            }
        } catch (Exception ignored) {}
        cachedDialerPkg = found;
        cachedDialerAt = now;
        return found;
    }

    /**
     * Resolve ALL Settings packages that handle App Info or System Settings on this device.
     * Crucially resolves ACTION_APPLICATION_DETAILS_SETTINGS (which on some OEMs differs from ACTION_SETTINGS).
     */
    public static Set<String> settingsPackages(Context ctx) {
        long now = System.currentTimeMillis();
        Set<String> c = cachedSettingsPkgs;
        if (c != null && !c.isEmpty() && now - cachedSettingsAt < 60_000) return c;
        Set<String> out = new LinkedHashSet<>();
        PackageManager pm = ctx.getPackageManager();
        try {
            Intent details = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + ctx.getPackageName()));
            ResolveInfo ri = pm.resolveActivity(details, PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null && ri.activityInfo.packageName != null) {
                out.add(ri.activityInfo.packageName);
            }
            List<ResolveInfo> allDetails = pm.queryIntentActivities(details, PackageManager.MATCH_DEFAULT_ONLY);
            if (allDetails != null) {
                for (ResolveInfo r : allDetails) {
                    if (r.activityInfo != null && r.activityInfo.packageName != null) {
                        out.add(r.activityInfo.packageName);
                    }
                }
            }
        } catch (Exception ignored) {}
        try {
            Intent settings = new Intent(Settings.ACTION_SETTINGS);
            ResolveInfo ri = pm.resolveActivity(settings, PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null && ri.activityInfo.packageName != null) {
                out.add(ri.activityInfo.packageName);
            }
        } catch (Exception ignored) {}
        if (out.isEmpty()) out.add("com.android.settings");
        cachedSettingsPkgs = out;
        cachedSettingsAt = now;
        return out;
    }

    public static String primarySettingsPackage(Context ctx) {
        Set<String> pkgs = settingsPackages(ctx);
        return pkgs.isEmpty() ? "com.android.settings" : pkgs.iterator().next();
    }

    /** Recommended user apps to keep open (pkg -> reason string resource). */
    public static Map<String, Integer> suggestedProtection(Context ctx) {
        Map<String, Integer> candidates = new LinkedHashMap<>();
        try {
            String sms = Telephony.Sms.getDefaultSmsPackage(ctx);
            if (sms != null) candidates.put(sms, R.string.suggest_sms);
        } catch (Exception ignored) {}
        String dialer = dialerPackage(ctx);
        if (!dialer.isEmpty()) candidates.put(dialer, R.string.suggest_dialer);
        try {
            Intent clock = new Intent(AlarmClock.ACTION_SHOW_ALARMS);
            ResolveInfo ri = ctx.getPackageManager().resolveActivity(clock, 0);
            if (ri != null && ri.activityInfo != null) {
                candidates.put(ri.activityInfo.packageName, R.string.suggest_clock);
            }
        } catch (Exception ignored) {}
        String[] authenticators = {
                "com.google.android.apps.authenticator2",
                "com.azure.authenticator",
                "com.microsoft.authenticator",
                "org.liberty.android.freeotpandroid",
                "com.beemdevelopment.aegis",
                "com.authy.authy"
        };
        for (String p : authenticators) candidates.put(p, R.string.suggest_authenticator);
        try {
            Intent vpn = new Intent("android.net.VpnService");
            for (ResolveInfo ri : ctx.getPackageManager().queryIntentServices(vpn, 0)) {
                if (ri.serviceInfo != null) candidates.put(ri.serviceInfo.packageName, R.string.suggest_vpn);
            }
        } catch (Exception ignored) {}

        Map<String, Integer> installed = new LinkedHashMap<>();
        String self = ctx.getPackageName();
        for (Map.Entry<String, Integer> e : candidates.entrySet()) {
            String pkg = e.getKey();
            if (pkg == null || pkg.equals(self)) continue;
            try {
                ctx.getPackageManager().getApplicationInfo(pkg, 0);
                installed.put(pkg, e.getValue());
            } catch (Exception ignored) {}
        }
        for (String p : enabledA11yPackages(ctx)) {
            if (!p.equals(self)) installed.put(p, R.string.reason_accessibility);
        }
        return installed;
    }
}
