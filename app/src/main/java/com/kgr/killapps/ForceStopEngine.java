package com.kgr.killapps;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Android runtime adapter wrapping the pure-Java {@link EngineStateMachine}.
 *  - Launches Settings App info using the BAL-exempt AccessibilityService context with NO_ANIMATION.
 *  - Resolves target labels and Settings button text in the SYSTEM locale (fixes Bengali/English mismatch).
 *  - Drives the Orbit overlay strictly from real state machine callbacks.
 */
public final class ForceStopEngine {
    static final String TAG = "KGR_ENGINE";
    private static final long TICK_MS = 25L;
    private static final int NODE_BUDGET = 1200;

    public interface Listener {
        void onRunStarted(List<String> queue);
        void onStepStarted(int done, int total, String pkg, String label);
        void onPageVerified(String pkg, String label);
        void onItemDone(EngineStateMachine.ItemResult result, int done, int total);
        void onAllDone(List<EngineStateMachine.ItemResult> results, long totalDurationMs);
    }

    private static volatile ForceStopEngine instance;

    public static ForceStopEngine get() {
        if (instance == null) {
            synchronized (ForceStopEngine.class) {
                if (instance == null) instance = new ForceStopEngine();
            }
        }
        return instance;
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Context appCtx;
    private EngineStateMachine machine;
    private Runnable ticker;
    private int activeSessionToken = -1;
    private boolean returnToApp;
    private int keptAppsCount;

    private ForceStopEngine() {}

    public synchronized boolean isRunning() {
        return machine != null && machine.isRunning();
    }

    public synchronized int doneCount() {
        return machine == null ? 0 : machine.doneCount();
    }

    public synchronized int totalCount() {
        return machine == null ? 0 : machine.totalCount();
    }

    public synchronized boolean start(Context ctx, List<String> pkgs, Listener uiListener,
                                      boolean returnToApp, int keptCount) {
        if (isRunning()) return false;
        this.appCtx = ctx.getApplicationContext();
        this.returnToApp = returnToApp;
        this.keptAppsCount = Math.max(0, keptCount);

        AndroidPlatform platform = new AndroidPlatform(this.appCtx);
        machine = new EngineStateMachine(platform);

        EngineStateMachine.Listener bridge = new EngineStateMachine.Listener() {
            @Override
            public void onRunStarted(List<String> queue) {
                KillAccessibilityService svc = KillAccessibilityService.instance();
                if (svc != null) svc.startOverlayRun(queue, keptAppsCount);
                if (uiListener != null) uiListener.onRunStarted(queue);
            }

            @Override
            public void onStepStarted(int done, int total, String pkg, String label) {
                KillAccessibilityService svc = KillAccessibilityService.instance();
                if (svc != null) svc.updateOverlayStep(done, total, pkg, label, false);
                if (uiListener != null) uiListener.onStepStarted(done, total, pkg, label);
            }

            @Override
            public void onPageVerified(String pkg, String label) {
                KillAccessibilityService svc = KillAccessibilityService.instance();
                if (svc != null && machine != null) {
                    svc.updateOverlayStep(machine.doneCount(), machine.totalCount(), pkg, label, true);
                }
                if (uiListener != null) uiListener.onPageVerified(pkg, label);
            }

            @Override
            public void onItemDone(EngineStateMachine.ItemResult result, int done, int total) {
                KillAccessibilityService svc = KillAccessibilityService.instance();
                if (svc != null) svc.notifyOverlayItemDone(result.pkg, result.status, done, total);
                if (uiListener != null) uiListener.onItemDone(result, done, total);
            }

            @Override
            public void onAllDone(List<EngineStateMachine.ItemResult> results, long totalDurationMs) {
                stopTicker();
                KillAccessibilityService svc = KillAccessibilityService.instance();
                if (svc != null) {
                    svc.hideOverlay();
                    if (ForceStopEngine.this.returnToApp && appCtx != null) {
                        try {
                            Intent back = new Intent(appCtx, MainActivity.class);
                            back.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                            appCtx.startActivity(back);
                        } catch (Exception ignored) {}
                    } else if (svc.isInSettingsWindow(EssentialApps.settingsPackages(appCtx))) {
                        svc.performGlobalHome();
                    }
                }
                if (uiListener != null) uiListener.onAllDone(results, totalDurationMs);
            }
        };

        boolean ok = machine.start(pkgs, bridge);
        if (ok && machine.isRunning()) {
            final int mySession = machine.sessionId();
            activeSessionToken = mySession;
            ticker = new Runnable() {
                @Override
                public void run() {
                    EngineStateMachine m = machine;
                    if (m == null || mySession != activeSessionToken || !m.isRunning()) return;
                    m.onTick(mySession);
                    if (mySession == activeSessionToken && m.isRunning()) {
                        handler.postDelayed(this, TICK_MS);
                    }
                }
            };
            handler.postDelayed(ticker, TICK_MS);
        }
        return ok;
    }

    public synchronized void cancel() {
        stopTicker();
        if (machine != null && machine.isRunning()) {
            machine.cancel();
        }
        KillAccessibilityService svc = KillAccessibilityService.instance();
        if (svc != null) svc.hideOverlay();
    }

    public void onAccessibilityEvent() {
        final EngineStateMachine m = machine;
        final int token = activeSessionToken;
        if (m == null || !m.isRunning()) return;
        handler.post(() -> {
            if (token != activeSessionToken || !m.isRunning()) return;
            m.onTick(token);
        });
    }

    private void stopTicker() {
        activeSessionToken = -1;
        if (ticker != null) {
            handler.removeCallbacks(ticker);
            ticker = null;
        }
    }

    // ---- Android Platform implementation -----------------------------------

    private static final class AndroidPlatform implements EngineStateMachine.Platform {
        private final Context ctx;
        private final Set<String> settingsPkgs;
        private final List<String> forceStopTexts;
        private final List<String> okTexts;
        private final List<String> cancelTexts;

        AndroidPlatform(Context ctx) {
            this.ctx = ctx;
            this.settingsPkgs = EssentialApps.settingsPackages(ctx);
            this.forceStopTexts = resolveForceStopTexts(ctx, settingsPkgs);
            this.okTexts = resolveDialogTexts(ctx, settingsPkgs,
                    new String[]{"dlg_ok", "okay", "ok"},
                    new String[]{"OK", "Ok", "Force stop"});
            this.cancelTexts = resolveDialogTexts(ctx, settingsPkgs,
                    new String[]{"cancel", "dlg_cancel"},
                    new String[]{"Cancel", "CANCEL"});
        }

        private static List<String> resolveForceStopTexts(Context ctx, Set<String> settingsPkgs) {
            Set<String> out = new LinkedHashSet<>();
            PackageManager pm = ctx.getPackageManager();
            String[] names = {"force_stop", "force_stop_button", "app_info_force_stop"};
            for (String sp : settingsPkgs) {
                for (String n : names) {
                    String s = AppInfoUtil.loadNamedStringInSystemLocale(pm, sp, n);
                    if (s != null && !s.isEmpty()) out.add(s);
                }
            }
            out.add("Force stop");
            try { out.add(ctx.getString(R.string.force_stop)); } catch (Exception ignored) {}
            return new ArrayList<>(out);
        }

        private static List<String> resolveDialogTexts(Context ctx, Set<String> settingsPkgs,
                                                       String[] resNames, String[] fallbacks) {
            Set<String> out = new LinkedHashSet<>();
            PackageManager pm = ctx.getPackageManager();
            // Android framework standard OK / Cancel in SYSTEM locale
            String sysOk = AppInfoUtil.loadStringInSystemLocale(pm, "android",
                    resNames[0].contains("cancel") ? android.R.string.cancel : android.R.string.ok);
            if (sysOk != null && !sysOk.isEmpty()) out.add(sysOk);
            for (String sp : settingsPkgs) {
                for (String n : resNames) {
                    String s = AppInfoUtil.loadNamedStringInSystemLocale(pm, sp, n);
                    if (s != null && !s.isEmpty()) out.add(s);
                }
            }
            for (String fb : fallbacks) out.add(fb);
            return new ArrayList<>(out);
        }

        @Override public long nowMs() { return SystemClock.elapsedRealtime(); }

        @Override
        public boolean isLockedOrScreenOff() {
            try {
                PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
                if (pm != null && !pm.isInteractive()) return true;
                KeyguardManager km = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
                return km != null && km.isKeyguardLocked();
            } catch (Exception e) {
                return false;
            }
        }

        @Override public boolean isAccessibilityConnected() { return KillAccessibilityService.isEnabled(); }
        @Override public boolean exists(String pkg) { return AppScanner.exists(ctx, pkg); }
        @Override public boolean isStopped(String pkg) { return AppScanner.isStopped(ctx, pkg); }
        @Override public boolean isHardProtected(String pkg) { return EssentialApps.isHardProtected(ctx, pkg); }
        @Override public String displayLabel(String pkg) { return AppInfoUtil.displayLabel(ctx, pkg); }
        @Override public List<String> matchLabels(String pkg) { return AppInfoUtil.settingsMatchLabels(ctx, pkg); }
        @Override public Set<String> settingsPackages() { return settingsPkgs; }
        @Override public String ownPackage() { return ctx.getPackageName(); }
        @Override public List<String> forceStopTexts() { return forceStopTexts; }
        @Override public List<String> okTexts() { return okTexts; }
        @Override public List<String> cancelTexts() { return cancelTexts; }

        @Override
        public int screenAreaPx() {
            try {
                DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
                return dm.widthPixels * dm.heightPixels;
            } catch (Exception e) {
                return 0;
            }
        }

        @Override
        public long windowEventSeq() {
            KillAccessibilityService svc = KillAccessibilityService.instance();
            return svc == null ? -1L : svc.windowEventSeq();
        }

        @Override
        public int activeSettingsWindowId(Set<String> pkgs) {
            KillAccessibilityService svc = KillAccessibilityService.instance();
            return svc == null ? -1 : svc.settingsWindowId(pkgs);
        }

        @Override
        public String activeWindowPkg() {
            KillAccessibilityService svc = KillAccessibilityService.instance();
            return svc == null ? "" : svc.activeWindowPkg();
        }

        @Override
        public List<NodeSnapshot> captureWindows() {
            List<NodeSnapshot> out = new ArrayList<>();
            KillAccessibilityService svc = KillAccessibilityService.instance();
            if (svc == null) return out;
            Set<Integer> seenWinIds = new LinkedHashSet<>();

            try {
                AccessibilityNodeInfo active = svc.getRootInActiveWindow();
                if (active != null) {
                    String pkg = active.getPackageName() == null ? "" : active.getPackageName().toString();
                    if ("android".equals(pkg) || settingsPkgs.contains(pkg)) {
                        int wid = active.getWindowId();
                        Rect wb = new Rect();
                        try { active.getBoundsInScreen(wb); } catch (Exception ignored) {}
                        NodeSnapshot s = buildSnapshot(active, pkg, wid, wb, null, true, 0, new int[]{NODE_BUDGET});
                        if (s != null) {
                            out.add(s);
                            seenWinIds.add(wid);
                        }
                    }
                }
            } catch (Exception ignored) {}

            try {
                List<AccessibilityWindowInfo> wins = svc.getWindows();
                if (wins != null) {
                    for (AccessibilityWindowInfo w : wins) {
                        AccessibilityNodeInfo r = null;
                        try { r = w.getRoot(); } catch (Exception ignored) {}
                        if (r == null) continue;
                        String pkg = r.getPackageName() == null ? "" : r.getPackageName().toString();
                        if (!"android".equals(pkg) && !settingsPkgs.contains(pkg)) continue;
                        int wid;
                        try { wid = w.getId(); } catch (Exception e) { wid = r.getWindowId(); }
                        if (seenWinIds.contains(wid)) continue;
                        Rect wb = new Rect();
                        try { w.getBoundsInScreen(wb); } catch (Exception ignored) {}
                        NodeSnapshot s = buildSnapshot(r, pkg, wid, wb, null, true, 0, new int[]{NODE_BUDGET});
                        if (s != null) {
                            out.add(s);
                            seenWinIds.add(wid);
                        }
                    }
                }
            } catch (Exception ignored) {}

            return out;
        }

        private NodeSnapshot buildSnapshot(AccessibilityNodeInfo node, String rootPkg, int rootWindowId,
                                           Rect winBounds, Object inheritedClickable, boolean inheritedEnabled,
                                           int depth, int[] budget) {
            if (node == null || depth > 42 || budget[0]-- <= 0) return null;
            NodeSnapshot s = new NodeSnapshot();
            s.rootPkg = rootPkg;
            s.rootWindowId = rootWindowId;
            s.winX1 = winBounds.left; s.winY1 = winBounds.top;
            s.winX2 = winBounds.right; s.winY2 = winBounds.bottom;

            String raw = null;
            try {
                CharSequence t = node.getText();
                if (t != null && t.length() > 0) raw = t.toString();
                if (raw == null) {
                    CharSequence cd = node.getContentDescription();
                    if (cd != null && cd.length() > 0) raw = cd.toString();
                }
            } catch (Exception ignored) {}
            s.text = NodeSnapshot.normalize(raw);

            try {
                String vid = node.getViewIdResourceName();
                s.viewId = vid == null ? "" : vid;
            } catch (Exception ignored) {}

            boolean en = inheritedEnabled;
            try { en = en && node.isEnabled(); } catch (Exception ignored) {}
            Object live = inheritedClickable;
            try { if (node.isClickable()) live = node; } catch (Exception ignored) {}
            s.clickable = live != null;
            s.liveClickable = live;
            s.enabled = en;

            try {
                Rect r = new Rect();
                node.getBoundsInScreen(r);
                s.x1 = r.left; s.y1 = r.top; s.x2 = r.right; s.y2 = r.bottom;
            } catch (Exception ignored) {}

            try {
                int count = node.getChildCount();
                for (int i = 0; i < count; i++) {
                    AccessibilityNodeInfo child = null;
                    try { child = node.getChild(i); } catch (Exception ignored) {}
                    if (child == null) continue;
                    NodeSnapshot cs = buildSnapshot(child, rootPkg, rootWindowId, winBounds, live, en, depth + 1, budget);
                    if (cs != null) s.children.add(cs);
                    if (budget[0] <= 0) break;
                }
            } catch (Exception ignored) {}
            return s;
        }

        @Override
        public boolean openAppDetails(String pkg) {
            try {
                Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                i.setData(Uri.parse("package:" + pkg));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_NO_HISTORY
                        | Intent.FLAG_ACTIVITY_NO_ANIMATION
                        | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
                // Prefer AccessibilityService context (BAL-exempt on Android 14-16!).
                KillAccessibilityService svc = KillAccessibilityService.instance();
                Context launcher = svc != null ? svc : ctx;
                launcher.startActivity(i);
                return true;
            } catch (Exception e) {
                Log.e(TAG, "openAppDetails failed pkg=" + pkg, e);
                return false;
            }
        }

        @Override
        public boolean clickNode(NodeSnapshot node) {
            if (node == null || !(node.liveClickable instanceof AccessibilityNodeInfo)) return false;
            try {
                return ((AccessibilityNodeInfo) node.liveClickable)
                        .performAction(AccessibilityNodeInfo.ACTION_CLICK);
            } catch (Exception e) {
                return false;
            }
        }

        @Override public void savePendingQueue(List<String> remaining) { Prefs.savePendingQueue(remaining); }
        @Override public void clearPendingQueue() { Prefs.clearPendingQueue(); }
        @Override public void log(String msg) { Log.i(TAG, msg); }
    }
}
