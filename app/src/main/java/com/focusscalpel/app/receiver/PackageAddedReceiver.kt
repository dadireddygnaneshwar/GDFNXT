package com.focusscalpel.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.focusscalpel.app.data.AuditEventType
import com.focusscalpel.app.data.FocusStore
import com.focusscalpel.app.util.NotificationHelper

/**
 * Local-only receiver detecting newly installed browsers while Strict Mode is armed,
 * preventing the "install a new browser to bypass Shorts/Reels blocking" loophole.
 * Uses scoped ACTION_VIEW resolution (no QUERY_ALL_PACKAGES or INTERNET needed).
 */
class PackageAddedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_PACKAGE_ADDED) return
        if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return

        val pkg = intent.data?.schemeSpecificPart ?: return
        if (pkg == context.packageName) return

        val store = FocusStore.get(context)
        val ruleConfig = store.loadRuleConfig()
        if (!ruleConfig.blockNewBrowsersWhileLocked) return

        if (isBrowserCapable(context, pkg)) {
            if (pkg !in ruleConfig.extraBrowserPackages) {
                store.saveRuleConfig(
                    ruleConfig.copy(extraBrowserPackages = ruleConfig.extraBrowserPackages + pkg)
                )
            }
            store.logEvent(
                AuditEventType.TAMPER_BLOCKED,
                "New Browser Detected",
                "Auto-added $pkg to URL Shorts/Reels guard."
            )
            NotificationHelper.postNewBrowserAlert(context, pkg)
        }
    }

    private fun isBrowserCapable(context: Context, pkg: String): Boolean {
        return try {
            val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                `package` = pkg
            }
            val pm = context.packageManager
            val matches = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(probe, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(probe, 0)
            }
            matches.isNotEmpty()
        } catch (_: Exception) {
            false
        }
    }
}
