package com.focusscalpel.app.util

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import com.focusscalpel.app.MainActivity
import com.focusscalpel.app.R
import com.focusscalpel.app.admin.FocusDeviceAdminReceiver
import com.focusscalpel.app.data.FocusStore
import com.focusscalpel.app.service.ScalpelAccessibilityService

data class ProtectionHealth(
    val accessibilityEnabled: Boolean,
    val deviceAdminActive: Boolean,
    val overlayGranted: Boolean,
    val ignoringBatteryOptimizations: Boolean
) {
    val allHealthy: Boolean
        get() = accessibilityEnabled && deviceAdminActive && overlayGranted && ignoringBatteryOptimizations
}

object ProtectionHelpers {

    fun adminComponent(context: Context): ComponentName =
        ComponentName(context, FocusDeviceAdminReceiver::class.java)

    fun checkHealth(context: Context): ProtectionHealth {
        return ProtectionHealth(
            accessibilityEnabled = isAccessibilityEnabled(context),
            deviceAdminActive = isDeviceAdminActive(context),
            overlayGranted = Settings.canDrawOverlays(context),
            ignoringBatteryOptimizations = isIgnoringBatteryOptimizations(context)
        )
    }

    fun isAccessibilityEnabled(context: Context): Boolean {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            ?: return false
        val enabledServices = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        val expected = ComponentName(context, ScalpelAccessibilityService::class.java)
        return enabledServices.any {
            val info = it.resolveInfo?.serviceInfo ?: return@any false
            info.packageName == expected.packageName && info.name == expected.className
        }
    }

    fun isDeviceAdminActive(context: Context): Boolean {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            ?: return false
        return dpm.isAdminActive(adminComponent(context))
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        safeStart(context, intent)
    }

    fun buildDeviceAdminIntent(context: Context): Intent {
        return Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent(context))
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Enables native Android uninstall blocking while Strict Mode is armed. Zero data-wipe permissions are requested."
            )
            // IMPORTANT: Do NOT set FLAG_ACTIVITY_NEW_TASK when launched from an Activity / ActivityResultLauncher!
        }
    }

    /**
     * Multi-step OEM-safe Device Admin launcher (handles Pixel, Samsung OneUI, Xiaomi HyperOS,
     * OPPO/Realme/OnePlus ColorOS/OxygenOS, and Vivo FuntouchOS). Returns diagnostic status text.
     */
    fun requestDeviceAdmin(context: Context, launchForResult: ((Intent) -> Unit)? = null): String {
        if (isDeviceAdminActive(context)) {
            return "Device Admin is already active."
        }
        val primary = buildDeviceAdminIntent(context)
        if (launchForResult != null) {
            try {
                launchForResult(primary)
                return "Opened Device Admin prompt."
            } catch (_: Exception) {
            }
            // Explicit Settings DeviceAdminAdd fallback
            try {
                val explicit = Intent().apply {
                    component = ComponentName("com.android.settings", "com.android.settings.DeviceAdminAdd")
                    putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent(context))
                    putExtra(
                        DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        "Enables native Android uninstall blocking while Strict Mode is armed."
                    )
                }
                launchForResult(explicit)
                return "Opened Device Admin screen (explicit)."
            } catch (_: Exception) {
            }
        }
        // Fallback when called outside ActivityResultLauncher or primary intent failed
        if (safeStart(context, Intent(primary).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
            return "Opened Device Admin prompt."
        }
        return openDeviceAdminSettingsFallback(context)
    }

    fun openDeviceAdminSettingsFallback(context: Context): String {
        val candidates = listOf(
            Intent().setComponent(
                ComponentName("com.android.settings", "com.android.settings.Settings\$DeviceAdminSettingsActivity")
            ),
            Intent().setComponent(
                ComponentName("com.android.settings", "com.android.settings.DeviceAdminSettings")
            ),
            Intent("android.settings.DEVICE_ADMIN_SETTINGS"),
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        )
        for (intent in candidates) {
            if (safeStart(context, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
                return "Open 'Device admin apps' → select FocusScalpel."
            }
        }
        return "Could not open Device Admin settings automatically. Open Settings → Security → Device admin apps."
    }

    fun openAppInfoSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        safeStart(context, intent)
    }

    fun openOverlaySettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        safeStart(context, intent)
    }

    fun requestIgnoreBatteryOptimizations(context: Context) {
        val intent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!safeStart(context, intent)) {
            safeStart(
                context,
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /**
     * Clean 3-step Safe Uninstall flow (called only when Strict Mode is off or Maintenance Mode is active):
     * 1. Disables Settings Guard and clears active lock timers.
     * 2. Revokes its own Device Admin rights programmatically.
     * 3. Fires Android's native ACTION_DELETE uninstall confirmation.
     */
    fun uninstallSelf(context: Context, store: FocusStore = FocusStore.get(context)) {
        store.clearAllForUninstall()
        try {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            val admin = adminComponent(context)
            if (dpm != null && dpm.isAdminActive(admin)) {
                dpm.removeActiveAdmin(admin)
            }
        } catch (_: Exception) {
            // Proceed to native delete dialog regardless.
        }
        val deleteIntent = Intent(Intent.ACTION_DELETE, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        safeStart(context, deleteIntent)
    }

    private fun safeStart(context: Context, intent: Intent): Boolean {
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}

object NotificationHelper {
    const val CHANNEL_GUARD = "focusscalpel_guard_silent"
    const val CHANNEL_UNLOCK = "focusscalpel_unlock_alert"
    const val NOTIF_ID_GUARD = 1001
    const val NOTIF_ID_MAINTENANCE = 1002

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val guardChannel = NotificationChannel(
            CHANNEL_GUARD,
            "Protection Status (Silent)",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps FocusScalpel alive on aggressive OEM battery managers."
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
        }
        val unlockChannel = NotificationChannel(
            CHANNEL_UNLOCK,
            "Safe Maintenance Alerts",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Alerts when a cooldown timer expires and Safe Maintenance Mode opens."
        }
        nm.createNotificationChannel(guardChannel)
        nm.createNotificationChannel(unlockChannel)
    }

    fun buildGuardNotification(context: Context, strictArmed: Boolean, paused: Boolean = false): Notification {
        ensureChannels(context)
        val openIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val title = when {
            paused -> "FocusScalpel • Guard Paused"
            strictArmed -> "FocusScalpel • Strict Armor Active"
            else -> "FocusScalpel • Guard Ready"
        }
        val text = when {
            paused -> "All surgical blocking is paused until resumed."
            strictArmed -> "Short-form feeds & tamper settings are protected offline."
            else -> "Surgical short-form feed guard is running offline."
        }
        return Notification.Builder(context, CHANNEL_GUARD)
            .setSmallIcon(R.drawable.ic_stat_scalpel)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                }
            }
            .build()
    }

    fun postMaintenanceUnlockedNotification(context: Context) {
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val openIntent = PendingIntent.getActivity(
            context,
            1,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = Notification.Builder(context, CHANNEL_UNLOCK)
            .setSmallIcon(R.drawable.ic_stat_scalpel)
            .setContentTitle("Safe Maintenance Mode Open")
            .setContentText("Cooldown finished. Settings Guard is paused for 15 minutes.")
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        try {
            nm.notify(NOTIF_ID_MAINTENANCE, notification)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted on Android 13+; UI still reflects Maintenance Mode.
        }
    }

    fun updatePersistentGuardNotification(
        context: Context,
        enabled: Boolean,
        strictArmed: Boolean,
        paused: Boolean = false
    ) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (enabled) {
            try {
                nm.notify(NOTIF_ID_GUARD, buildGuardNotification(context, strictArmed, paused))
            } catch (_: SecurityException) {
            }
        } else {
            nm.cancel(NOTIF_ID_GUARD)
        }
    }

    fun postServiceKilledAlert(context: Context) {
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val openIntent = PendingIntent.getActivity(
            context,
            2,
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = Notification.Builder(context, CHANNEL_UNLOCK)
            .setSmallIcon(R.drawable.ic_stat_scalpel)
            .setContentTitle("FocusScalpel Guard Stopped")
            .setContentText("Your phone stopped AccessibilityService. Tap to re-enable FocusScalpel.")
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        try {
            nm.notify(1003, notification)
        } catch (_: SecurityException) {
        }
    }

    fun postNewBrowserAlert(context: Context, pkg: String) {
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val openIntent = PendingIntent.getActivity(
            context,
            3,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = Notification.Builder(context, CHANNEL_UNLOCK)
            .setSmallIcon(R.drawable.ic_stat_scalpel)
            .setContentTitle("New Browser Guarded")
            .setContentText("Auto-added $pkg to Shorts/Reels URL blocking.")
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        try {
            nm.notify(1004, notification)
        } catch (_: SecurityException) {
        }
    }
}
