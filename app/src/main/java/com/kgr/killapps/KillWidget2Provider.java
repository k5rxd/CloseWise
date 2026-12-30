package com.kgr.killapps;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;

public class KillWidget2Provider extends AppWidgetProvider {
    @Override
    public void onUpdate(Context context, AppWidgetManager mgr, int[] ids) {
        super.onUpdate(context, mgr, ids);
        WidgetHelper.update(context, mgr, ids, false);
    }
}
