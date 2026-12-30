package com.kgr.killapps;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Debug-benchmark entry point (debug builds ONLY — src/debug, never in release).
 * Protected by android.permission.DUMP so only shell/adb can trigger it.
 */
public class DebugKillReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Prefs.init(context);
        String raw = intent == null ? null : intent.getStringExtra("pkgs");
        List<String> pkgs = new ArrayList<>();
        if (raw != null && !raw.trim().isEmpty()) {
            for (String p : raw.split(",")) if (!p.trim().isEmpty()) pkgs.add(p.trim());
        }
        if (pkgs.isEmpty()) pkgs = KillRunner.computeTargets(context);
        if (pkgs.isEmpty()) {
            Log.i(ForceStopEngine.TAG, "debug_kill no_targets");
            return;
        }
        if (ServiceHealth.state(context) != ServiceHealth.State.CONNECTED) {
            Log.i(ForceStopEngine.TAG, "debug_kill service_not_connected state="
                    + ServiceHealth.state(context));
            Toast.makeText(context, "Accessibility not connected", Toast.LENGTH_LONG).show();
            return;
        }
        final long startedAt = System.currentTimeMillis();
        Log.i(ForceStopEngine.TAG, "debug_kill targets=" + pkgs);
        ForceStopEngine.get().start(context.getApplicationContext(), pkgs,
                new ForceStopEngine.Listener() {
                    @Override public void onRunStarted(List<String> queue) {}
                    @Override public void onStepStarted(int done, int total, String pkg, String label) {}
                    @Override public void onPageVerified(String pkg, String label) {}
                    @Override public void onItemDone(EngineStateMachine.ItemResult r, int done, int total) {
                        Log.i(ForceStopEngine.TAG, "debug_kill item pkg=" + r.pkg
                                + " status=" + r.status + " ms=" + r.durationMs);
                    }
                    @Override public void onAllDone(List<EngineStateMachine.ItemResult> results, long totalDurMs) {
                        KillRunner.RunSummary s = KillRunner.recordResults(context, results, 0, startedAt, totalDurMs);
                        Log.i(ForceStopEngine.TAG, "debug_kill done ok=" + s.closed
                                + " fail=" + s.failed + " deferred=" + s.deferred
                                + " totalMs=" + s.durationMs);
                    }
                }, false, 0);
    }
}
