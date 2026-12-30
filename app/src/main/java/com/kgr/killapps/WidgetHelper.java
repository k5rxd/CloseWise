package com.kgr.killapps;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** Shared widget updating with localized counts and safe immutable PendingIntents. */
public final class WidgetHelper {
    private WidgetHelper() {}

    public static void updateAll(Context ctx) {
        try {
            Context uiCtx = UltraApp.localize(ctx);
            Prefs.init(uiCtx);
            AppWidgetManager mgr = AppWidgetManager.getInstance(uiCtx);
            if (mgr == null) return;
            update(uiCtx, mgr, mgr.getAppWidgetIds(new ComponentName(uiCtx, KillWidgetProvider.class)), true);
            update(uiCtx, mgr, mgr.getAppWidgetIds(new ComponentName(uiCtx, KillWidget2Provider.class)), false);
        } catch (Exception ignored) {}
    }

    static void update(Context ctx, AppWidgetManager mgr, int[] ids, boolean withOpen) {
        if (ids == null || ids.length == 0) return;
        int n = AppScanner.closeableCount(ctx);
        int pct = AppScanner.ram(ctx).percentUsed;
        String info = ctx.getString(R.string.widget_info,
                LocaleFormat.integer(ctx, n), LocaleFormat.integer(ctx, pct));
        for (int id : ids) {
            RemoteViews views = new RemoteViews(ctx.getPackageName(),
                    withOpen ? R.layout.widget_open : R.layout.widget_kill);
            views.setTextViewText(R.id.widget_info, info);

            int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;

            Intent kill = new Intent(ctx, ShortcutActivity.class);
            kill.setAction("com.kgr.killapps.ACTION_CLOSE_ALL");
            PendingIntent killPi = PendingIntent.getActivity(ctx, 12, kill, flags);
            views.setOnClickPendingIntent(R.id.widget_root, killPi);
            if (withOpen) {
                views.setOnClickPendingIntent(R.id.close_apps, killPi);
                Intent open = new Intent(ctx, MainActivity.class);
                open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                PendingIntent openPi = PendingIntent.getActivity(ctx, 11, open, flags);
                views.setOnClickPendingIntent(R.id.open_app, openPi);
            }
            mgr.updateAppWidget(id, views);
        }
    }
}
