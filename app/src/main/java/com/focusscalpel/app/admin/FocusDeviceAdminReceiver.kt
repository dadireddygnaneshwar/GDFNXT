package com.focusscalpel.app.admin

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import com.focusscalpel.app.data.AuditEventType
import com.focusscalpel.app.data.FocusStore

/**
 * Minimal Device Administrator receiver with zero invasive enterprise policies.
 * Sole purpose: native OS block against impulsive uninstallation while Strict Mode is armed.
 */
class FocusDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        FocusStore.get(context).logEvent(
            AuditEventType.SYSTEM,
            "Device Admin Enabled",
            "OS-level uninstall lock is now active."
        )
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        val store = FocusStore.get(context)
        return if (store.isTamperGuardCurrentlyEnforced()) {
            "Strict Mode is armed. ${store.describeAvailableSafeUnlock()}."
        } else {
            "Disabling removes FocusScalpel's uninstall protection."
        }
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        FocusStore.get(context).logEvent(
            AuditEventType.UNLOCK_EVENT,
            "Device Admin Disabled",
            "OS-level uninstall lock was removed."
        )
    }
}
