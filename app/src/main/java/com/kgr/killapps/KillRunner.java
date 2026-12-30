package com.kgr.killapps;

import android.content.Context;
import android.content.Intent;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Shared target computation + result bookkeeping for Home, Service, Tile, Widgets.
 * Properly separates closed, kept, failed, and deferred counts (fixing 1.1.0 bug #3).
 */
public final class KillRunner {
    public static final class RunSummary {
        public final int closed;
        public final int kept;
        public final int failed;
        public final int deferred;
        public final long durationMs;

        public RunSummary(int closed, int kept, int failed, int deferred, long durationMs) {
            this.closed = closed;
            this.kept = kept;
            this.failed = failed;
            this.deferred = deferred;
            this.durationMs = Math.max(0L, durationMs);
        }
    }

    private KillRunner() {}

    public static SelectionModel.Computed computeSelection(Context ctx, String searchQuery) {
        AppScanner.Result r = AppScanner.cached();
        List<AppItem> items = (r != null) ? r.all : AppScanner.scan(ctx).all;
        List<SelectionModel.Entry> entries = new ArrayList<>(items.size());
        for (AppItem it : items) entries.add(it.toEntry());
        return SelectionModel.compute(
                entries,
                ctx.getPackageName(),
                Prefs.homeFilter(),
                Prefs.exceptions(),
                Prefs.customList(),
                searchQuery);
    }

    public static List<String> computeTargets(Context ctx) {
        return computeSelection(ctx, "").closeTargets;
    }

    public static int computeKeptCount(Context ctx) {
        return computeSelection(ctx, "").keptCount;
    }

    /** Record verified results into Failed list, History JSON (v2 schema, v1-compatible), and Widgets. */
    public static RunSummary recordResults(Context ctx,
                                           List<EngineStateMachine.ItemResult> results,
                                           int keptCount,
                                           long startedAtMs,
                                           long measuredDurationMs) {
        int closed = 0, failed = 0, deferred = 0;
        JSONArray failItems = new JSONArray();
        JSONArray deferredItems = new JSONArray();

        for (EngineStateMachine.ItemResult r : results) {
            if (r.ok()) {
                closed++;
                Prefs.removeFailed(r.pkg);
            } else if (r.isDeferred()) {
                deferred++;
                // Deferred (screen off / lock / focus lost / cancelled) is NEVER added to Failed list.
                try {
                    JSONObject item = new JSONObject();
                    item.put("pkg", r.pkg);
                    item.put("label", r.label);
                    item.put("status", r.status.name());
                    deferredItems.put(item);
                } catch (Exception ignored) {}
            } else {
                failed++;
                Prefs.putFailed(r.pkg, r.status.name());
                try {
                    JSONObject item = new JSONObject();
                    item.put("pkg", r.pkg);
                    item.put("label", r.label);
                    item.put("status", r.status.name());
                    failItems.put(item);
                } catch (Exception ignored) {}
            }
        }

        long dur = measuredDurationMs > 0 ? measuredDurationMs
                : Math.max(0L, System.currentTimeMillis() - startedAtMs);
        try {
            JSONObject h = new JSONObject();
            h.put("v", 2);
            h.put("t", startedAtMs);
            h.put("ok", closed);
            h.put("kept", Math.max(0, keptCount));
            h.put("fail", failed);
            h.put("deferred", deferred);
            h.put("durMs", dur);
            h.put("failItems", failItems);
            h.put("deferredItems", deferredItems);
            Prefs.addHistory(h);
        } catch (Exception ignored) {}
        WidgetHelper.updateAll(ctx);
        return new RunSummary(closed, keptCount, failed, deferred, dur);
    }

    public static void startBackgroundKill(Context ctx, List<String> explicitPkgs) {
        Intent i = new Intent(ctx, KillService.class);
        i.setAction(KillService.ACTION_KILL);
        if (explicitPkgs != null) {
            i.putStringArrayListExtra(KillService.EXTRA_PKGS, new ArrayList<>(explicitPkgs));
        }
        try {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
        } catch (Exception e) {
            Intent open = new Intent(ctx, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { ctx.startActivity(open); } catch (Exception ignored) {}
        }
    }

    public static void startKeepAlive(Context ctx) {
        if (!Prefs.keepRunning()) return;
        Intent i = new Intent(ctx, KillService.class);
        i.setAction(KillService.ACTION_KEEP);
        try {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
        } catch (Exception ignored) {}
    }

    public static String reasonText(Context ctx, String rawStatus) {
        if (rawStatus == null) return "";
        try {
            EngineStateMachine.Status s = EngineStateMachine.Status.valueOf(rawStatus);
            switch (s) {
                case SUCCESS: return ctx.getString(R.string.status_success);
                case ALREADY_STOPPED: return ctx.getString(R.string.status_already_stopped);
                case FAILED_TIMEOUT: return ctx.getString(R.string.reason_timeout);
                case FAILED_DISABLED: return ctx.getString(R.string.reason_disabled);
                case FAILED_NOT_FOUND: return ctx.getString(R.string.reason_notfound);
                case FAILED_SETTINGS: return ctx.getString(R.string.reason_settings);
                case FAILED_RESTARTED: return ctx.getString(R.string.reason_restarted);
                case DEFERRED_LOCKED: return ctx.getString(R.string.reason_locked);
                case DEFERRED_FOCUS_LOST: return ctx.getString(R.string.reason_focus_lost);
                case DEFERRED_SERVICE_LOST: return ctx.getString(R.string.reason_service_lost);
                case CANCELLED: return ctx.getString(R.string.reason_cancelled);
                default: return rawStatus;
            }
        } catch (Exception e) {
            return rawStatus;
        }
    }
}
