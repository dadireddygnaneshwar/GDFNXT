package com.focusscalpel.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.focusscalpel.app.data.AuditEventType
import com.focusscalpel.app.data.FocusStore
import com.focusscalpel.app.util.NotificationHelper
import com.focusscalpel.app.worker.ClockHeartbeatWorker

/**
 * Re-arms monotonic cooldown checkpoints on boot and catches manual wall-clock or
 * timezone changes to defeat time-travel bypass attempts.
 */
class BootAndTimeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val store = FocusStore.get(context)

        when (action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED -> {
                val unlocked = store.tickMonotonicClock()
                if (unlocked) {
                    NotificationHelper.postMaintenanceUnlockedNotification(context)
                }
                if (store.isPersistentNotificationEnabled()) {
                    NotificationHelper.updatePersistentGuardNotification(
                        context,
                        enabled = true,
                        strictArmed = store.isStrictModeArmed()
                    )
                }
                if (store.isStrictModeArmed()) {
                    store.logEvent(
                        AuditEventType.SYSTEM,
                        "Device Rebooted",
                        "Strict Armor & monotonic clock baseline preserved."
                    )
                }
                ClockHeartbeatWorker.schedule(context)
            }

            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                val unlocked = store.tickMonotonicClock()
                if (unlocked) {
                    NotificationHelper.postMaintenanceUnlockedNotification(context)
                }
            }
        }
    }
}
