package com.kgr.killapps;

import android.app.ActivityManager;
import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Installed-app scanner using Android's FLAG_STOPPED flag + optional UsageStats.
 * Honest: never claims an app is "running"; reports apps not marked stopped by Android.
 */
public final class AppScanner {
    public static final class Result {
        public final List<AppItem> all = new ArrayList<>();
        public final Map<String, AppItem> byPkg = new HashMap<>();
        public boolean usageGranted;
        public long scanMs;
        public long at;
    }

    public interface Callback {
        void onScanned(Result r);
    }

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final List<Callback> WAITERS = new CopyOnWriteArrayList<>();
    private static volatile Result cache;
    private static volatile boolean scanning;

    private AppScanner() {}

    public static Result cached() {
        return cache;
    }

    public static boolean hasUsageAccess(Context ctx) {
        try {
            AppOpsManager ops = (AppOpsManager) ctx.getSystemService(Context.APP_OPS_SERVICE);
            if (ops == null) return false;
            int mode;
            if (Build.VERSION.SDK_INT >= 29) {
                mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                        Process.myUid(), ctx.getPackageName());
            } else {
                mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                        Process.myUid(), ctx.getPackageName());
            }
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }

    public static void scanAsync(Context ctx, Callback cb) {
        if (cb != null) WAITERS.add(cb);
        if (scanning) return;
        scanning = true;
        Context appCtx = ctx.getApplicationContext();
        EXEC.execute(() -> {
            Result r = scan(appCtx);
            cache = r;
            scanning = false;
            List<Callback> pending = new ArrayList<>(WAITERS);
            WAITERS.clear();
            MAIN.post(() -> {
                for (Callback c : pending) {
                    try { c.onScanned(r); } catch (Exception ignored) {}
                }
            });
        });
    }

    /** Blocking scan — call off the main thread. */
    public static Result scan(Context ctx) {
        long t0 = System.currentTimeMillis();
        Result r = new Result();
        PackageManager pm = ctx.getPackageManager();

        Map<String, Long> lastResumed = new HashMap<>();
        Map<String, Long> lastUsed = new HashMap<>();
        r.usageGranted = hasUsageAccess(ctx);
        if (r.usageGranted) {
            try {
                UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
                if (usm != null) {
                    long now = System.currentTimeMillis();
                    long since = now - 7L * 24 * 3600 * 1000;
                    UsageEvents events = usm.queryEvents(since, now);
                    UsageEvents.Event e = new UsageEvents.Event();
                    while (events != null && events.hasNextEvent()) {
                        events.getNextEvent(e);
                        if (e.getEventType() == UsageEvents.Event.ACTIVITY_RESUMED) {
                            Long prev = lastResumed.get(e.getPackageName());
                            if (prev == null || e.getTimeStamp() > prev) {
                                lastResumed.put(e.getPackageName(), e.getTimeStamp());
                            }
                        }
                    }
                    List<UsageStats> stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, since, now);
                    if (stats != null) {
                        for (UsageStats s : stats) {
                            lastUsed.put(s.getPackageName(), s.getLastTimeUsed());
                        }
                    }
                }
            } catch (Exception ignored) {
                r.usageGranted = false;
            }
        }

        List<PackageInfo> pkgs;
        try {
            pkgs = pm.getInstalledPackages(0);
        } catch (Exception e) {
            pkgs = new ArrayList<>();
        }
        for (PackageInfo pi : pkgs) {
            if (pi.packageName == null || pi.applicationInfo == null) continue;
            ApplicationInfo ai = pi.applicationInfo;
            String label;
            try { label = String.valueOf(pm.getApplicationLabel(ai)); }
            catch (Exception e) { label = pi.packageName; }
            int reason = EssentialApps.reasonRes(ctx, pi.packageName);
            boolean ess = reason != 0;
            AppItem item = new AppItem(pi.packageName, label, ai, ess, reason,
                    pi.versionName, pi.firstInstallTime);
            Long lr = lastResumed.get(pi.packageName);
            if (lr != null) item.lastResumedAt = lr;
            Long lu = lastUsed.get(pi.packageName);
            if (lu != null) item.lastUsedAt = lu;
            r.all.add(item);
            r.byPkg.put(pi.packageName, item);
        }
        r.all.sort((a, b) -> a.label.compareToIgnoreCase(b.label));
        r.scanMs = System.currentTimeMillis() - t0;
        r.at = System.currentTimeMillis();
        return r;
    }

    public static int closeableCount(Context ctx) {
        return KillRunner.computeTargets(ctx).size();
    }

    public static boolean isLaunched(Context ctx, String pkg) {
        try {
            ApplicationInfo ai = ctx.getPackageManager().getApplicationInfo(pkg, 0);
            return ai.enabled && (ai.flags & ApplicationInfo.FLAG_STOPPED) == 0;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean isStopped(Context ctx, String pkg) {
        try {
            ApplicationInfo ai = ctx.getPackageManager().getApplicationInfo(pkg, 0);
            return !ai.enabled || (ai.flags & ApplicationInfo.FLAG_STOPPED) != 0;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean exists(Context ctx, String pkg) {
        try {
            ctx.getPackageManager().getApplicationInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ---- Real MemoryInfo (strictly ActivityManager.MemoryInfo) ---------------
    public static final class RamInfo {
        public long total, avail, used;
        public int percentUsed;
    }

    public static RamInfo ram(Context ctx) {
        RamInfo out = new RamInfo();
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                out.total = Math.max(0L, mi.totalMem);
                out.avail = Math.max(0L, Math.min(mi.availMem, out.total));
                out.used = Math.max(0L, out.total - out.avail);
                out.percentUsed = out.total > 0
                        ? (int) Math.round(out.used * 100.0 / out.total) : 0;
            }
        } catch (Exception ignored) {}
        return out;
    }
}
