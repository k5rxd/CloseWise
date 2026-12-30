package com.kgr.killapps;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import java.util.Collections;

/** Transparent trampoline for launcher shortcut, pinned shortcuts and widgets. */
public class ShortcutActivity extends Activity {
    public static final String ACTION_CLOSE_ALL = "com.kgr.killapps.ACTION_CLOSE_ALL";
    public static final String ACTION_KILL_ONE = "com.kgr.killapps.ACTION_KILL_ONE";

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(UltraApp.localize(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Prefs.init(this);
        ServiceHealth.State hs = ServiceHealth.state(this);
        if (hs != ServiceHealth.State.CONNECTED) {
            int msg = hs == ServiceHealth.State.ENABLED_NOT_CONNECTED
                    ? R.string.service_disconnected_title : R.string.kill_need_a11y;
            Toast.makeText(this, getString(msg), Toast.LENGTH_LONG).show();
            Intent open = new Intent(this, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(open);
            finish();
            return;
        }

        Intent intent = getIntent();
        String action = intent == null ? null : intent.getAction();
        if (ACTION_KILL_ONE.equals(action)) {
            String one = intent.getStringExtra("pkg");
            if (BackupCodec.isValidPackageName(one) && !EssentialApps.isHardProtected(this, one)) {
                KillRunner.startBackgroundKill(this, Collections.singletonList(one));
            }
        } else if (ACTION_CLOSE_ALL.equals(action)) {
            KillRunner.startBackgroundKill(this, null);
        }
        finish();
    }
}
