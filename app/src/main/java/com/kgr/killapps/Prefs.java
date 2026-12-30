package com.kgr.killapps;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Local on-device preferences. Preserves 100% of 1.1.0 keys for in-place upgrade.
 * No network, no account, no tracking.
 */
public final class Prefs {
    private static final String NAME = "killapps_ultra_prefs";
    private static SharedPreferences sp;
    private static Context appCtx;

    private Prefs() {}

    public static synchronized void init(Context ctx) {
        if (sp == null) {
            appCtx = ctx.getApplicationContext();
            sp = appCtx.getSharedPreferences(NAME, Context.MODE_PRIVATE);
        }
    }

    public static SharedPreferences get() { return sp; }

    // ---- package lists (exact 1.1.0 keys) ----------------------------------
    public static Set<String> exceptions() { return copy("exceptions"); }
    public static Set<String> customList() { return copy("custom_list"); }

    private static Set<String> copy(String key) {
        Set<String> s = sp.getStringSet(key, null);
        return s == null ? new LinkedHashSet<>() : new LinkedHashSet<>(s);
    }

    public static void setExceptions(Set<String> v) { sp.edit().putStringSet("exceptions", new LinkedHashSet<>(v)).apply(); }
    public static void setCustomList(Set<String> v) { sp.edit().putStringSet("custom_list", new LinkedHashSet<>(v)).apply(); }

    public static void addToExceptions(String pkg) { Set<String> s = exceptions(); s.add(pkg); setExceptions(s); }
    public static void removeFromExceptions(String pkg) { Set<String> s = exceptions(); s.remove(pkg); setExceptions(s); }
    public static void addToCustom(String pkg) { Set<String> s = customList(); s.add(pkg); setCustomList(s); }
    public static void removeFromCustom(String pkg) { Set<String> s = customList(); s.remove(pkg); setCustomList(s); }

    /** Failed list entries are stored as "pkg\tstatus\ttimestamp". */
    public static List<String[]> failedList() {
        List<String[]> out = new ArrayList<>();
        for (String e : copy("failed_list")) {
            String[] p = e.split("\t", -1);
            if (p.length >= 1 && !p[0].isEmpty()) {
                out.add(new String[]{p[0], p.length > 1 ? p[1] : "", p.length > 2 ? p[2] : "0"});
            }
        }
        out.sort((a, b) -> {
            long ta = safeLong(a[2]), tb = safeLong(b[2]);
            return Long.compare(tb, ta);
        });
        return out;
    }

    private static long safeLong(String s) {
        try { return Long.parseLong(s); } catch (Exception e) { return 0L; }
    }

    public static void putFailed(String pkg, String status) {
        Set<String> s = new LinkedHashSet<>();
        for (String e : copy("failed_list")) if (!e.startsWith(pkg + "\t")) s.add(e);
        s.add(pkg + "\t" + status + "\t" + System.currentTimeMillis());
        sp.edit().putStringSet("failed_list", s).apply();
    }

    public static void removeFailed(String pkg) {
        Set<String> s = new LinkedHashSet<>();
        for (String e : copy("failed_list")) if (!e.startsWith(pkg + "\t")) s.add(e);
        sp.edit().putStringSet("failed_list", s).apply();
    }

    public static void clearFailed() { sp.edit().remove("failed_list").apply(); }

    // ---- history (1.1.0 + 2.0.0 compatible) --------------------------------
    public static List<String> history() {
        List<String> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp.getString("history", "[]"));
            for (int i = arr.length() - 1; i >= 0; i--) out.add(arr.optString(i));
        } catch (Exception ignored) {}
        return out;
    }

    public static void addHistory(JSONObject entry) {
        try {
            JSONArray arr = new JSONArray(sp.getString("history", "[]"));
            arr.put(entry.toString());
            while (arr.length() > 100) arr.remove(0);
            sp.edit().putString("history", arr.toString()).apply();
        } catch (Exception ignored) {}
    }

    public static void clearHistory() { sp.edit().remove("history").apply(); }

    // ---- toggles & settings (exact 1.1.0 keys + 2.0.0 filter) --------------
    public static boolean closeUserApps() { return sp.getBoolean("close_user", true); }
    public static void setCloseUserApps(boolean v) { sp.edit().putBoolean("close_user", v).apply(); }
    public static boolean closeSystemApps() { return sp.getBoolean("close_system", false); }
    public static void setCloseSystemApps(boolean v) { sp.edit().putBoolean("close_system", v).apply(); }
    public static boolean modeAll() { return sp.getBoolean("mode_all", true); }
    public static void setModeAll(boolean v) { sp.edit().putBoolean("mode_all", v).apply(); }

    public static SelectionModel.Filter homeFilter() {
        String key = sp.getString("home_filter", null);
        if (key != null) return SelectionModel.Filter.fromKey(key);
        // Seamless migration from 1.1.0: respect previous modeAll / closeSystemApps.
        if (!modeAll()) return SelectionModel.Filter.CUSTOM;
        return SelectionModel.Filter.ALL_NOT_STOPPED;
    }

    public static void setHomeFilter(SelectionModel.Filter filter) {
        if (filter == null) filter = SelectionModel.Filter.ALL_NOT_STOPPED;
        sp.edit()
                .putString("home_filter", filter.key)
                .putBoolean("mode_all", filter != SelectionModel.Filter.CUSTOM)
                .apply();
    }

    public static boolean showOverlay() { return sp.getBoolean("show_overlay", true); }
    public static void setShowOverlay(boolean v) { sp.edit().putBoolean("show_overlay", v).apply(); }
    public static boolean keepRunning() { return sp.getBoolean("keep_running", false); }
    public static void setKeepRunning(boolean v) { sp.edit().putBoolean("keep_running", v).apply(); }
    public static boolean confirmBeforeKill() { return sp.getBoolean("confirm_kill", false); }
    public static void setConfirmBeforeKill(boolean v) { sp.edit().putBoolean("confirm_kill", v).apply(); }
    public static boolean autoScreenOff() { return sp.getBoolean("auto_screenoff", false); }
    public static void setAutoScreenOff(boolean v) { sp.edit().putBoolean("auto_screenoff", v).apply(); }
    public static boolean autoBoot() { return sp.getBoolean("auto_boot", false); }
    public static void setAutoBoot(boolean v) { sp.edit().putBoolean("auto_boot", v).apply(); }
    public static int autoTimerMinutes() { return sp.getInt("auto_timer_min", 0); }
    public static void setAutoTimerMinutes(int v) { sp.edit().putInt("auto_timer_min", v).apply(); }
    public static long lastAutoKillAt() { return sp.getLong("last_auto_kill", 0L); }
    public static void setLastAutoKillAt(long v) { sp.edit().putLong("last_auto_kill", v).apply(); }
    public static int ramThresholdPercent() { return sp.getInt("ram_threshold", 0); }
    public static void setRamThresholdPercent(int v) { sp.edit().putInt("ram_threshold", v).apply(); }
    public static String themeMode() { return sp.getString("theme_mode", "system"); }
    public static void setThemeMode(String v) { sp.edit().putString("theme_mode", v).apply(); }
    public static String languageMode() { return sp.getString("language_mode", "system"); }
    public static void setLanguageMode(String v) { sp.edit().putString("language_mode", v).apply(); }
    public static boolean a11yDisclosureSeen() { return sp.getBoolean("a11y_disclosure_seen", false); }
    public static void setA11yDisclosureSeen() { sp.edit().putBoolean("a11y_disclosure_seen", true).apply(); }
    public static boolean systemWarningSeen() { return sp.getBoolean("system_warning_seen", false); }
    public static void setSystemWarningSeen() { sp.edit().putBoolean("system_warning_seen", true).apply(); }

    public static boolean overlayFullScreenOk() { return sp.getBoolean("overlay_fullscreen_ok", true); }
    public static void setOverlayFullScreenOk(boolean v) { sp.edit().putBoolean("overlay_fullscreen_ok", v).apply(); }

    // ---- pending queue (interrupted-run resume) ----------------------------
    public static void savePendingQueue(List<String> pkgs) {
        sp.edit().putString("pending_queue", String.join("\n", pkgs)).apply();
    }

    public static List<String> loadPendingQueue() {
        List<String> out = new ArrayList<>();
        String v = sp.getString("pending_queue", "");
        if (v != null && !v.isEmpty()) {
            for (String x : v.split("\n")) {
                if (!x.isEmpty()) out.add(x);
            }
        }
        return out;
    }

    public static void clearPendingQueue() { sp.edit().remove("pending_queue").apply(); }

    // ---- safe suggestion rules ---------------------------------------------
    public static long lastSuggestAt() { return sp.getLong("last_suggest_at", 0L); }
    public static void setLastSuggestAt(long v) { sp.edit().putLong("last_suggest_at", v).apply(); }
    public static boolean bootSuggestPending() { return sp.getBoolean("boot_suggest_pending", false); }
    public static void setBootSuggestPending(boolean v) { sp.edit().putBoolean("boot_suggest_pending", v).apply(); }
    public static boolean pickerSuggestedDone() { return sp.getBoolean("picker_suggested_done", false); }
    public static void setPickerSuggestedDone() { sp.edit().putBoolean("picker_suggested_done", true).apply(); }
    public static String lastExitInfo() { return sp.getString("last_exit_info", ""); }
    public static void setLastExitInfo(String v) { sp.edit().putString("last_exit_info", v).apply(); }

    // ---- backup / restore (strictly validated via BackupCodec) -------------
    public static JSONObject exportJson(Context ctx) {
        BackupCodec.Data d = new BackupCodec.Data();
        d.exceptions = exceptions();
        d.customList = customList();
        d.closeUser = closeUserApps();
        d.closeSystem = closeSystemApps();
        d.modeAll = modeAll();
        d.homeFilter = homeFilter().key;
        d.showOverlay = showOverlay();
        d.keepRunning = keepRunning();
        d.confirmBeforeKill = confirmBeforeKill();
        d.autoScreenOff = autoScreenOff();
        d.autoBoot = autoBoot();
        d.autoTimerMinutes = autoTimerMinutes();
        d.ramThreshold = ramThresholdPercent();
        d.theme = themeMode();
        d.language = languageMode();
        return BackupCodec.encode(d, AppInfoUtil.versionName(ctx));
    }

    public static boolean importJsonString(String raw) {
        BackupCodec.Data d = BackupCodec.parse(raw);
        if (d == null) return false;
        sp.edit()
                .putStringSet("exceptions", new LinkedHashSet<>(d.exceptions))
                .putStringSet("custom_list", new LinkedHashSet<>(d.customList))
                .putBoolean("close_user", d.closeUser)
                .putBoolean("close_system", d.closeSystem)
                .putBoolean("mode_all", d.modeAll)
                .putString("home_filter", d.homeFilter)
                .putBoolean("show_overlay", d.showOverlay)
                .putBoolean("keep_running", d.keepRunning)
                .putBoolean("confirm_kill", d.confirmBeforeKill)
                .putBoolean("auto_screenoff", d.autoScreenOff)
                .putBoolean("auto_boot", d.autoBoot)
                .putInt("auto_timer_min", d.autoTimerMinutes)
                .putInt("ram_threshold", d.ramThreshold)
                .putString("theme_mode", d.theme)
                .putString("language_mode", d.language)
                .apply();
        return true;
    }
}
