package com.kgr.killapps;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure-Java backup JSON encoder and strict validator.
 * Rejects oversized, malformed, or hostile restore payloads without mutating user prefs.
 */
public final class BackupCodec {
    public static final int MAX_BYTES = 512 * 1024;
    public static final int MAX_LIST_ENTRIES = 2000;
    private static final Pattern PKG_PATTERN =
            Pattern.compile("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$");

    private static final Set<String> VALID_THEMES = new HashSet<>(Arrays.asList("system", "light", "dark"));
    private static final Set<String> VALID_LANGS = new HashSet<>(Arrays.asList("system", "en", "bn"));
    private static final Set<Integer> VALID_TIMERS = new HashSet<>(Arrays.asList(0, 5, 15, 30, 60));
    private static final Set<Integer> VALID_RAM = new HashSet<>(Arrays.asList(0, 80, 85, 90, 95));
    private static final Set<String> VALID_FILTERS = new HashSet<>(Arrays.asList(
            "recent", "all", "custom", "protected", "system"));

    public static final class Data {
        public Set<String> exceptions = new LinkedHashSet<>();
        public Set<String> customList = new LinkedHashSet<>();
        public boolean closeUser = true;
        public boolean closeSystem = false;
        public boolean modeAll = true;
        public String homeFilter = "all";
        public boolean showOverlay = true;
        public boolean keepRunning = false;
        public boolean confirmBeforeKill = false;
        public boolean autoScreenOff = false;
        public boolean autoBoot = false;
        public int autoTimerMinutes = 0;
        public int ramThreshold = 0;
        public String theme = "system";
        public String language = "system";
    }

    private BackupCodec() {}

    public static boolean isValidPackageName(String pkg) {
        return pkg != null && pkg.length() >= 3 && pkg.length() <= 200
                && PKG_PATTERN.matcher(pkg).matches();
    }

    public static JSONObject encode(Data d, String versionName) {
        JSONObject o = new JSONObject();
        try {
            o.put("format", 2);
            o.put("app", "KillAppsUltra");
            o.put("version", versionName == null ? "" : versionName);
            o.put("package", "com.kgr.killapps");
            o.put("exceptions", new JSONArray(new ArrayList<>(d.exceptions)));
            o.put("customList", new JSONArray(new ArrayList<>(d.customList)));
            JSONObject s = new JSONObject();
            s.put("closeUser", d.closeUser);
            s.put("closeSystem", d.closeSystem);
            s.put("modeAll", d.modeAll);
            s.put("homeFilter", VALID_FILTERS.contains(d.homeFilter) ? d.homeFilter : "all");
            s.put("showOverlay", d.showOverlay);
            s.put("keepRunning", d.keepRunning);
            s.put("confirmBeforeKill", d.confirmBeforeKill);
            s.put("autoScreenOff", d.autoScreenOff);
            s.put("autoBoot", d.autoBoot);
            s.put("autoTimerMinutes", VALID_TIMERS.contains(d.autoTimerMinutes) ? d.autoTimerMinutes : 0);
            s.put("ramThreshold", VALID_RAM.contains(d.ramThreshold) ? d.ramThreshold : 0);
            s.put("theme", VALID_THEMES.contains(d.theme) ? d.theme : "system");
            s.put("language", VALID_LANGS.contains(d.language) ? d.language : "system");
            o.put("settings", s);
        } catch (Exception ignored) {}
        return o;
    }

    /** Parse and strictly validate JSON text. Returns null if invalid or hostile. */
    public static Data parse(String rawJson) {
        if (rawJson == null || rawJson.isEmpty() || rawJson.length() > MAX_BYTES) return null;
        try {
            JSONObject o = new JSONObject(rawJson);
            if (!"KillAppsUltra".equals(o.optString("app", ""))) return null;
            int fmt = o.optInt("format", -1);
            if (fmt != 1 && fmt != 2) return null;
            String pkg = o.optString("package", "com.kgr.killapps");
            if (!"com.kgr.killapps".equals(pkg)) return null;

            Data d = new Data();
            Set<String> exc = parsePkgArray(o.opt("exceptions"));
            Set<String> cust = parsePkgArray(o.opt("customList"));
            if (exc == null || cust == null) return null;
            d.exceptions = exc;
            d.customList = cust;

            Object sObj = o.opt("settings");
            if (sObj != null) {
                if (!(sObj instanceof JSONObject)) return null;
                JSONObject s = (JSONObject) sObj;
                d.closeUser = strictBool(s, "closeUser", true);
                d.closeSystem = strictBool(s, "closeSystem", false);
                d.modeAll = strictBool(s, "modeAll", true);
                String hf = s.optString("homeFilter", d.modeAll ? "all" : "custom");
                d.homeFilter = VALID_FILTERS.contains(hf) ? hf : "all";
                d.showOverlay = strictBool(s, "showOverlay", true);
                d.keepRunning = strictBool(s, "keepRunning", false);
                d.confirmBeforeKill = strictBool(s, "confirmBeforeKill", false);
                d.autoScreenOff = strictBool(s, "autoScreenOff", false);
                d.autoBoot = strictBool(s, "autoBoot", false);
                int timer = s.optInt("autoTimerMinutes", 0);
                d.autoTimerMinutes = VALID_TIMERS.contains(timer) ? timer : 0;
                int ram = s.optInt("ramThreshold", 0);
                d.ramThreshold = VALID_RAM.contains(ram) ? ram : 0;
                String th = s.optString("theme", "system");
                d.theme = VALID_THEMES.contains(th) ? th : "system";
                String la = s.optString("language", "system");
                d.language = VALID_LANGS.contains(la) ? la : "system";
            }
            return d;
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean strictBool(JSONObject s, String key, boolean def) {
        if (!s.has(key)) return def;
        Object v = s.opt(key);
        return v instanceof Boolean ? (Boolean) v : def;
    }

    private static Set<String> parsePkgArray(Object raw) {
        Set<String> out = new LinkedHashSet<>();
        if (raw == null || raw == JSONObject.NULL) return out;
        if (!(raw instanceof JSONArray)) return null;
        JSONArray a = (JSONArray) raw;
        if (a.length() > MAX_LIST_ENTRIES) return null;
        for (int i = 0; i < a.length(); i++) {
            Object elem = a.opt(i);
            if (!(elem instanceof String)) return null;
            String s = ((String) elem).trim();
            if (!isValidPackageName(s)) return null;
            out.add(s);
        }
        return out;
    }
}
