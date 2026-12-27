package com.focusscalpel.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.focusscalpel.app.MainActivity
import com.focusscalpel.app.R
import com.focusscalpel.app.data.FocusStore
import com.focusscalpel.app.util.ProtectionHelpers

/**
 * Ultra-lean XML RemoteViews home screen widget displaying today's blocked count,
 * urge survival streak, and active shield status.
 */
class FocusStatusWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (id in appWidgetIds) {
            updateOne(context, appWidgetManager, id)
        }
    }

    companion object {
        fun updateAll(context: Context) {
            val mgr = AppWidgetManager.getInstance(context) ?: return
            val ids = mgr.getAppWidgetIds(ComponentName(context, FocusStatusWidgetProvider::class.java))
            for (id in ids) {
                updateOne(context, mgr, id)
            }
        }

        private fun updateOne(
            context: Context,
            mgr: AppWidgetManager,
            appWidgetId: Int
        ) {
            val store = FocusStore.get(context)
            val blocked = store.getTodayBlockedCount()
            val streak = store.getUrgeSurvivalStreakDays()
            val strict = store.isStrictModeArmed() && !store.isMaintenanceModeActive()
            val masterOn = store.isGuardMasterEnabled()
            val a11yOk = ProtectionHelpers.isAccessibilityEnabled(context)

            val statusLabel = when {
                !a11yOk -> "FOCUSSCALPEL • SETUP"
                !masterOn -> "FOCUSSCALPEL • PAUSED"
                strict -> "FOCUSSCALPEL • IRONCLAD"
                else -> "FOCUSSCALPEL • ACTIVE"
            }

            val views = RemoteViews(context.packageName, R.layout.widget_focus_status).apply {
                setTextViewText(R.id.widget_status, statusLabel)
                setTextViewText(R.id.widget_blocked_count, blocked.toString())
                setTextViewText(R.id.widget_subtitle, "blocked today • ${streak}d streak")
                val openIntent = PendingIntent.getActivity(
                    context,
                    0,
                    Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                setOnClickPendingIntent(R.id.widget_root, openIntent)
            }
            mgr.updateAppWidget(appWidgetId, views)
        }
    }
}
