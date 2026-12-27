package com.focusscalpel.app.worker

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.focusscalpel.app.data.FocusStore
import com.focusscalpel.app.util.NotificationHelper
import com.focusscalpel.app.util.ProtectionHelpers
import com.focusscalpel.app.widget.FocusStatusWidgetProvider
import java.util.concurrent.TimeUnit

/**
 * Lightweight offline WorkManager heartbeat (zero network constraints) that checkpoints
 * the MonotonicLockClock every 15 minutes and opens Safe Maintenance Mode on expiry.
 */
class ClockHeartbeatWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {

    override fun doWork(): Result {
        val store = FocusStore.get(applicationContext)
        val unlocked = store.tickMonotonicClock()
        if (unlocked) {
            NotificationHelper.postMaintenanceUnlockedNotification(applicationContext)
        }
        if (store.checkAndCompletePomodoro()) {
            FocusStatusWidgetProvider.updateAll(applicationContext)
        }
        // Detect if OEM RAM killer disabled AccessibilityService while Strict Mode is armed.
        if (store.isStrictModeArmed() && !store.isMaintenanceModeActive() &&
            !ProtectionHelpers.isAccessibilityEnabled(applicationContext)
        ) {
            NotificationHelper.postServiceKilledAlert(applicationContext)
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "focusscalpel_clock_heartbeat"

        fun schedule(context: Context) {
            try {
                val request = PeriodicWorkRequestBuilder<ClockHeartbeatWorker>(
                    15, TimeUnit.MINUTES
                ).build()
                WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                    UNIQUE_WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
            } catch (_: Exception) {
                // Guard against WorkManager init edge cases; TIME_TICK receiver also checkpoints.
            }
        }
    }
}
