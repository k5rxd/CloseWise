# KillApps Ultra 2.0: framework-only app.
# Keep manifest-declared components and custom views inflated from XML.
-keep public class com.kgr.killapps.UltraApp
-keep public class com.kgr.killapps.MainActivity
-keep public class com.kgr.killapps.PickerActivity
-keep public class com.kgr.killapps.ShortcutActivity
-keep public class com.kgr.killapps.KillAccessibilityService
-keep public class com.kgr.killapps.KillService
-keep public class com.kgr.killapps.KillTileService
-keep public class com.kgr.killapps.KillWidgetProvider
-keep public class com.kgr.killapps.KillWidget2Provider
-keep public class com.kgr.killapps.BootReceiver
-keep public class * extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}
# Keep enum names used for serialization in history & failed lists.
-keepclassmembers enum com.kgr.killapps.EngineStateMachine$Status {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
