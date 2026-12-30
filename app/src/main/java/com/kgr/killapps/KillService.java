package com.kgr.killapps;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Foreground service for:
 *  (a) persistent quick-close notification,
 *  (b) user-initiated closing runs (widget / QS tile / notification / shortcut),
 *  (c) suggestion-only rule notifications (NEVER starts closing without a user tap).
 */
public class KillService extends Service {
    public static final String ACTION_KEEP = "com.kgr.killapps.KEEP";
    public static final String ACTION_KILL = "com.kgr.killapps.KILL";
    public static final String ACTION_CANCEL = "com.kgr.killapps.CANCEL";
    public static final String ACTION_HIDE = "com.kgr.killapps.HIDE";
    public static final String ACTION_SNOOZE = "com.kgr.killapps.SNOOZE";
    public static final String EXTRA_PKGS = "pkgs";

    private static final String CH_KEEP = "keep_alive";
    private static final String CH_PROG = "closing";
    private static final String CH_SUGGEST = "suggestions";
    private static final int NOTIF_ID = 1001;
    private static final int NOTIF_SUGGEST_ID = 1002;

    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean ruleReceiverRegistered;

    private final BroadcastReceiver ruleReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (i == null) return;
            String a = i.getAction();
            if (Intent.ACTION_USER_PRESENT.equals(a)) maybePostSuggestion(true, false);
            else if (Intent.ACTION_POWER_CONNECTED.equals(a)) maybePostSuggestion(false, true);
        }
    };

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(UltraApp.localize(newBase));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Prefs.init(this);
        createChannels();
        if (!ruleReceiverRegistered) {
            try {
                IntentFilter f = new IntentFilter();
                f.addAction(Intent.ACTION_USER_PRESENT);
                f.addAction(Intent.ACTION_POWER_CONNECTED);
                if (Build.VERSION.SDK_INT >= 33) {
                    registerReceiver(ruleReceiver, f, RECEIVER_NOT_EXPORTED);
                } else {
                    registerReceiver(ruleReceiver, f);
                }
                ruleReceiverRegistered = true;
            } catch (Exception ignored) {}
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_HIDE.equals(action)) {
            ForceStopEngine.get().cancel();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_SNOOZE.equals(action)) {
            cancelSuggestion();
            Prefs.setLastSuggestAt(System.currentTimeMillis());
        }
        if (ACTION_CANCEL.equals(action)) {
            ForceStopEngine.get().cancel();
            return START_STICKY;
        }
        startForegroundCompat(buildKeepNotification());

        if (ACTION_KILL.equals(action)) {
            cancelSuggestion();
            List<String> pkgs = intent.hasExtra(EXTRA_PKGS)
                    ? intent.getStringArrayListExtra(EXTRA_PKGS) : null;
            startKillRun(pkgs);
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (ruleReceiverRegistered) {
            try { unregisterReceiver(ruleReceiver); } catch (Exception ignored) {}
        }
        bg.shutdownNow();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    private void maybePostSuggestion(boolean unlockEvent, boolean powerEvent) {
        bg.execute(() -> {
            try {
                RuleEvaluator.Input in = new RuleEvaluator.Input();
                in.engineRunning = ForceStopEngine.get().isRunning();
                in.serviceConnected = ServiceHealth.isConnected(KillService.this);
                in.unlockEvent = unlockEvent;
                in.powerEvent = powerEvent;
                in.bootPending = Prefs.bootSuggestPending();
                in.ruleUnlock = Prefs.autoScreenOff();
                in.timerMinutes = Prefs.autoTimerMinutes();
                in.ramThresholdPercent = Prefs.ramThresholdPercent();
                in.currentRamPercent = AppScanner.ram(KillService.this).percentUsed;
                in.nowMs = System.currentTimeMillis();
                in.lastSuggestAtMs = Prefs.lastSuggestAt();
                in.lastTimerAtMs = Prefs.lastAutoKillAt();

                List<String> targets = KillRunner.computeTargets(KillService.this);
                in.targetCount = targets.size();

                RuleEvaluator.Decision d = RuleEvaluator.evaluate(in);
                if (!d.shouldSuggest) {
                    if (d.triggeredByTimer) Prefs.setLastAutoKillAt(in.nowMs);
                    if (d.triggeredByBoot) Prefs.setBootSuggestPending(false);
                    return;
                }
                postSuggestionNotification(targets.size());
                Prefs.setLastSuggestAt(in.nowMs);
                if (d.triggeredByTimer) Prefs.setLastAutoKillAt(in.nowMs);
                if (d.triggeredByBoot) Prefs.setBootSuggestPending(false);
            } catch (Exception ignored) {}
        });
    }

    private void postSuggestionNotification(int count) {
        Intent kill = new Intent(this, KillService.class).setAction(ACTION_KILL);
        PendingIntent killPi = PendingIntent.getForegroundService(this, 5, kill,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent snooze = new Intent(this, KillService.class).setAction(ACTION_SNOOZE);
        PendingIntent snoozePi = PendingIntent.getForegroundService(this, 6, snooze,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 7, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        String countStr = LocaleFormat.integer(this, count);
        String text = getResources().getQuantityString(R.plurals.notif_suggest_text, count, countStr);
        Notification n = new Notification.Builder(this, CH_SUGGEST)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(getString(R.string.notif_suggest_title))
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(openPi)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .addAction(new Notification.Action.Builder(R.drawable.ic_notif,
                        getString(R.string.suggest_close_now), killPi).build())
                .addAction(new Notification.Action.Builder(R.drawable.ic_notif,
                        getString(R.string.suggest_snooze), snoozePi).build())
                .build();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIF_SUGGEST_ID, n);
    }

    private void cancelSuggestion() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIF_SUGGEST_ID);
        } catch (Exception ignored) {}
    }

    private void startKillRun(List<String> explicit) {
        if (ForceStopEngine.get().isRunning()) return;
        if (!KillAccessibilityService.isEnabled()) {
            revertToKeepOrStop();
            return;
        }
        updateProgressNotification(getString(R.string.notif_close_all), 0, 0, true);
        bg.execute(() -> {
            SelectionModel.Computed sel = KillRunner.computeSelection(KillService.this, "");
            List<String> targets = explicit != null ? explicit : sel.closeTargets;
            int kept = explicit != null ? 0 : sel.keptCount;
            long startedAt = System.currentTimeMillis();
            main.post(() -> {
                if (targets.isEmpty()) {
                    revertToKeepOrStop();
                    return;
                }
                ForceStopEngine.get().start(KillService.this, targets, new ForceStopEngine.Listener() {
                    @Override public void onRunStarted(List<String> queue) {}

                    @Override
                    public void onStepStarted(int done, int total, String pkg, String label) {
                        updateProgressNotification(
                                getString(R.string.closing_n_of_m,
                                        LocaleFormat.integer(KillService.this, Math.min(done + 1, total)),
                                        LocaleFormat.integer(KillService.this, total),
                                        label),
                                done, total, false);
                    }

                    @Override public void onPageVerified(String pkg, String label) {}
                    @Override public void onItemDone(EngineStateMachine.ItemResult r, int done, int total) {}

                    @Override
                    public void onAllDone(List<EngineStateMachine.ItemResult> results, long totalDurMs) {
                        KillRunner.recordResults(KillService.this, results, kept, startedAt, totalDurMs);
                        AppScanner.scanAsync(KillService.this, r -> WidgetHelper.updateAll(KillService.this));
                        revertToKeepOrStop();
                    }
                }, false, kept);
            });
        });
    }

    private void revertToKeepOrStop() {
        if (Prefs.keepRunning()) {
            startForegroundCompat(buildKeepNotification());
        } else {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    private void createChannels() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        nm.createNotificationChannel(new NotificationChannel(
                CH_KEEP, getString(R.string.notif_channel_keep), NotificationManager.IMPORTANCE_LOW));
        nm.createNotificationChannel(new NotificationChannel(
                CH_PROG, getString(R.string.notif_channel_kill), NotificationManager.IMPORTANCE_LOW));
        nm.createNotificationChannel(new NotificationChannel(
                CH_SUGGEST, getString(R.string.notif_channel_suggest), NotificationManager.IMPORTANCE_DEFAULT));
    }

    private Notification buildKeepNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent kill = new Intent(this, KillService.class).setAction(ACTION_KILL);
        PendingIntent killPi = PendingIntent.getForegroundService(this, 2, kill,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent hide = new Intent(this, KillService.class).setAction(ACTION_HIDE);
        PendingIntent hidePi = PendingIntent.getService(this, 3, hide,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        int n = AppScanner.closeableCount(this);
        int pct = AppScanner.ram(this).percentUsed;
        String text = getString(R.string.notif_keep_text,
                LocaleFormat.integer(this, n), LocaleFormat.integer(this, pct));

        return new Notification.Builder(this, CH_KEEP)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(getString(R.string.notif_title))
                .setContentText(text)
                .setContentIntent(openPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(R.drawable.ic_notif,
                        getString(R.string.notif_close_all), killPi).build())
                .addAction(new Notification.Action.Builder(R.drawable.ic_notif,
                        getString(R.string.notif_hide), hidePi).build())
                .build();
    }

    private void updateProgressNotification(String title, int done, int total, boolean indeterminate) {
        Intent cancel = new Intent(this, KillService.class).setAction(ACTION_CANCEL);
        PendingIntent cancelPi = PendingIntent.getForegroundService(this, 4, cancel,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, CH_PROG)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(getString(R.string.notif_title))
                .setContentText(title)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(R.drawable.ic_notif,
                        getString(R.string.notif_cancel), cancelPi).build());
        if (total > 0 && !indeterminate) {
            b.setProgress(total, done, false);
        } else {
            b.setProgress(0, 0, true);
        }
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIF_ID, b.build());
    }

    private void startForegroundCompat(Notification n) {
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, 0);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Exception e) {
            try { startForeground(NOTIF_ID, n); } catch (Exception ignored) {}
        }
    }
}
