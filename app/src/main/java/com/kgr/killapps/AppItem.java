package com.kgr.killapps;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.drawable.Drawable;

/** One installed app, classified honestly using Android's ApplicationInfo flags. */
public final class AppItem {
    public final String pkg;
    public final String label;
    public final boolean system;
    public final boolean stopped;
    public final boolean enabled;
    public final boolean essential;
    /** String resource explaining why this app is protected by the system, or 0. */
    public final int essentialReasonRes;
    public final int uid;
    public final String versionName;
    public final long firstInstallTime;

    /** From UsageStats events (requires Usage access); 0 = unknown. */
    public long lastResumedAt = 0L;
    public long lastUsedAt = 0L;

    private Drawable icon;

    AppItem(String pkg, String label, ApplicationInfo ai, boolean essential, int essentialReasonRes,
            String versionName, long firstInstallTime) {
        this.pkg = pkg;
        this.label = (label == null || label.isEmpty()) ? pkg : label;
        this.system = isSystem(ai);
        this.stopped = (ai.flags & ApplicationInfo.FLAG_STOPPED) != 0;
        this.enabled = ai.enabled;
        this.essential = essential;
        this.essentialReasonRes = essentialReasonRes;
        this.uid = ai.uid;
        this.versionName = versionName == null ? "" : versionName;
        this.firstInstallTime = firstInstallTime;
    }

    static boolean isSystem(ApplicationInfo ai) {
        if ("com.android.chrome".equals(ai.packageName)) return false;
        return (ai.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
    }

    public boolean isLaunched() {
        return enabled && !stopped;
    }

    public long lastSeenAt() {
        return Math.max(lastResumedAt, lastUsedAt);
    }

    public SelectionModel.Entry toEntry() {
        return new SelectionModel.Entry(pkg, label, system, isLaunched(), essential, lastSeenAt());
    }

    public Drawable icon(Context ctx) {
        if (icon == null) {
            try {
                icon = ctx.getPackageManager().getApplicationIcon(pkg);
            } catch (Exception e) {
                icon = ctx.getPackageManager().getDefaultActivityIcon();
            }
        }
        return icon;
    }
}
