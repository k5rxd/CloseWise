package com.kgr.killapps;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Boot never runs a kill (the screen is locked and the user has not asked yet).
 * It only marks a pending suggestion (surfaced on first unlock) and restores
 * the keep-alive service if that preference is on.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        Prefs.init(context);
        if (Prefs.autoBoot()) Prefs.setBootSuggestPending(true);
        if (Prefs.keepRunning()) KillRunner.startKeepAlive(context);
    }
}
