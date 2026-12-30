package com.kgr.killapps;

import android.content.Context;
import android.provider.Settings;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Three-state accessibility health:
 * CONNECTED (service instance alive in this process),
 * ENABLED_NOT_CONNECTED (listed in secure settings but not bound — crashed,
 * being restarted by the system, or blocked e.g. by Advanced Protection),
 * DISABLED (not listed at all).
 */
public final class ServiceHealth {
    public enum State { CONNECTED, ENABLED_NOT_CONNECTED, DISABLED }

    private ServiceHealth() {}

    public static State state(Context ctx) {
        if (KillAccessibilityService.isEnabled()) return State.CONNECTED;
        return enabledPackages(ctx).contains(ctx.getPackageName())
                ? State.ENABLED_NOT_CONNECTED : State.DISABLED;
    }

    public static boolean isConnected(Context ctx) { return state(ctx) == State.CONNECTED; }

    /** Packages with an enabled accessibility service (from secure settings). */
    public static Set<String> enabledPackages(Context ctx) {
        Set<String> out = new LinkedHashSet<>();
        try {
            String v = Settings.Secure.getString(ctx.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (v != null && !v.trim().isEmpty() && !"null".equals(v)) {
                for (String entry : v.split(":")) {
                    int slash = entry.indexOf('/');
                    String pkg = slash >= 0 ? entry.substring(0, slash) : entry;
                    if (!pkg.isEmpty()) out.add(pkg.trim());
                }
            }
        } catch (Exception ignored) {}
        return out;
    }
}
