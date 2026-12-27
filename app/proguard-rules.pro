# Keep AccessibilityService, QuickSettings Tile, DeviceAdminReceiver, BroadcastReceivers, Widget, and WorkManager Worker
-keep public class com.focusscalpel.app.service.ScalpelAccessibilityService { *; }
-keep public class com.focusscalpel.app.service.FocusQuickTileService { *; }
-keep public class com.focusscalpel.app.admin.FocusDeviceAdminReceiver { *; }
-keep public class com.focusscalpel.app.receiver.BootAndTimeReceiver { *; }
-keep public class com.focusscalpel.app.receiver.PackageAddedReceiver { *; }
-keep public class com.focusscalpel.app.widget.FocusStatusWidgetProvider { *; }
-keep public class com.focusscalpel.app.worker.ClockHeartbeatWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Preserve core data models referenced cleanly (no reflection needed, minimal keep)
-dontwarn androidx.work.**
-dontwarn javax.annotation.**

# Strip verbose Android logging in release builds for size and privacy
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
    public static int i(...);
}
