package com.focusscalpel.app.core

/**
 * OEM-aware surgical anti-tamper guard.
 *
 * CRITICAL USABILITY CONTRACT:
 * Never block general Settings screens (Wi-Fi, Bluetooth, Display, Battery, or
 * other apps' App Info). Intercept ONLY high-risk screens targeting FocusScalpel,
 * clock manipulation, or explicitly armed hardcore toggles.
 */
class SettingsTamperDetector(
    private val appLabel: String = DEFAULT_APP_LABEL,
    private val appPackage: String = DEFAULT_APP_PACKAGE
) {
    private val labelLower = appLabel.lowercase()
    private val packageLower = appPackage.lowercase()

    /**
     * Evaluates ALL visible interactive windows to defeat split-screen and floating-window bypasses.
     */
    fun evaluateWindows(
        windows: List<UiNodeSnapshot>,
        config: TamperGuardConfig,
        isDeviceAdminActive: Boolean = true
    ): TamperDecision? {
        if (windows.isEmpty()) return null
        val targetWindows = if (config.inspectAllWindows) windows else listOf(windows.first())
        for (window in targetWindows) {
            evaluateWindow(window, config, isDeviceAdminActive)?.let { return it }
        }
        return null
    }

    fun evaluateWindow(
        root: UiNodeSnapshot,
        config: TamperGuardConfig,
        isDeviceAdminActive: Boolean = true
    ): TamperDecision? {
        val pkg = root.packageName
        if (pkg !in MONITORED_PACKAGES) return null

        val nodes = root.flatten()
        if (nodes.isEmpty()) return null

        val textBlob = buildString(512) {
            for (n in nodes) {
                if (n.text.isNotEmpty()) {
                    append(n.text).append('\n')
                }
                if (n.contentDescription.isNotEmpty()) {
                    append(n.contentDescription).append('\n')
                }
            }
        }.lowercase()

        val idBlob = buildString(256) {
            for (n in nodes) {
                val shortId = n.shortIdLower
                if (shortId.isNotEmpty()) {
                    append(shortId).append(' ')
                }
            }
        }

        val mentionsSelf = textBlob.contains(labelLower) ||
            textBlob.contains(packageLower) ||
            textBlob.contains("focus scalpel")

        val isInstaller = pkg in INSTALLER_PACKAGES

        // 1. Uninstall Dialog Guard (Package Installer / OEM app detail)
        if (config.guardUninstallDialog && mentionsSelf && isInstaller) {
            val hasUninstallPrompt = UNINSTALL_KEYWORDS.any { textBlob.contains(it) } ||
                idBlob.contains("uninstall") ||
                idBlob.contains("button1")
            if (hasUninstallPrompt) {
                return TamperDecision(
                    category = TamperCategory.UNINSTALL_DIALOG,
                    reason = "Uninstall dialog blocked while Strict Mode is armed",
                    matchedPackage = pkg
                )
            }
        }

        // 2. Device Admin Guard — CRITICAL FIX:
        // Never block the activation screen when Device Admin is NOT yet granted!
        // Only block deactivation/removal or when Device Admin is already active.
        if (config.guardDeviceAdmin && mentionsSelf) {
            val isActivationOnly = !isDeviceAdminActive &&
                (textBlob.contains("activate this device admin") ||
                    textBlob.contains("activate device admin") ||
                    textBlob.contains("enable device admin")) &&
                !textBlob.contains("deactivate") &&
                !textBlob.contains("uninstall")

            if (!isActivationOnly) {
                val hasDeviceAdminContext = DEVICE_ADMIN_KEYWORDS.any { textBlob.contains(it) } ||
                    idBlob.contains("admin") ||
                    idBlob.contains("active_button")
                if (hasDeviceAdminContext) {
                    return TamperDecision(
                        category = TamperCategory.DEVICE_ADMIN_SETTINGS,
                        reason = "Device Admin deactivation blocked while locked",
                        matchedPackage = pkg
                    )
                }
            }
        }

        // 3. Accessibility Tamper Guard (only when FocusScalpel's entry/detail is visible)
        if (config.guardAccessibility && mentionsSelf) {
            val hasAccessibilityContext = ACCESSIBILITY_KEYWORDS.any { textBlob.contains(it) } ||
                idBlob.contains("accessibility")
            if (hasAccessibilityContext) {
                return TamperDecision(
                    category = TamperCategory.ACCESSIBILITY_SETTINGS,
                    reason = "Accessibility toggle blocked while Strict Mode is armed",
                    matchedPackage = pkg
                )
            }
        }

        // 4. Self-App Info Guard (Force Stop / Clear Storage / Permissions / Uninstall)
        if (config.guardAppInfo && mentionsSelf) {
            val hasAppInfoContext = APP_INFO_KEYWORDS.any { textBlob.contains(it) } ||
                idBlob.contains("app_info") ||
                idBlob.contains("force_stop") ||
                idBlob.contains("entity_header") ||
                idBlob.contains("left_button")
            if (hasAppInfoContext) {
                return TamperDecision(
                    category = TamperCategory.SELF_APP_INFO,
                    reason = "FocusScalpel App Info screen blocked",
                    matchedPackage = pkg
                )
            }
        }

        // 5. Date & Time / Clock Tamper Guard
        if (config.guardDateTime && !isInstaller) {
            val hitCount = DATE_TIME_KEYWORDS.count { textBlob.contains(it) }
            val hasTitleMatch = textBlob.contains("date & time") ||
                textBlob.contains("date and time") ||
                textBlob.contains("set time") && textBlob.contains("set date") ||
                textBlob.contains("use network-provided time") ||
                textBlob.contains("automatic date & time")
            if (hasTitleMatch || hitCount >= 2) {
                return TamperDecision(
                    category = TamperCategory.DATE_TIME_SETTINGS,
                    reason = "Date & Time settings blocked to prevent clock tampering",
                    matchedPackage = pkg
                )
            }
        }

        // 6. Optional Hardcore: Developer Options Guard
        if (config.guardDeveloperOptions && !isInstaller) {
            val hasDevOptions = textBlob.contains("developer options") &&
                DEV_OPTIONS_SECONDARY_KEYWORDS.any { textBlob.contains(it) }
            if (hasDevOptions) {
                return TamperDecision(
                    category = TamperCategory.DEVELOPER_OPTIONS,
                    reason = "Developer Options blocked while Hardcore Guard is armed",
                    matchedPackage = pkg
                )
            }
        }

        // 7. Optional Hardcore: App Cloner / Dual Apps Guard
        if (config.guardAppCloner && !isInstaller) {
            val hasCloner = APP_CLONER_KEYWORDS.any { textBlob.contains(it) }
            if (hasCloner) {
                return TamperDecision(
                    category = TamperCategory.APP_CLONER,
                    reason = "App Cloner / Dual Apps blocked while Hardcore Guard is armed",
                    matchedPackage = pkg
                )
            }
        }

        return null
    }

    companion object {
        const val DEFAULT_APP_LABEL = "FocusScalpel"
        const val DEFAULT_APP_PACKAGE = "com.focusscalpel.app"

        val INSTALLER_PACKAGES: Set<String> = setOf(
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.miui.packageinstaller",
            "com.oplus.appdetail",
            "com.vivo.appstore"
        )

        val MONITORED_PACKAGES: Set<String> = setOf(
            "com.android.settings",
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.miui.packageinstaller",
            "com.miui.securitycenter",
            "com.oplus.appdetail",
            "com.coloros.safecenter",
            "com.vivo.appstore"
        )

        private val UNINSTALL_KEYWORDS = listOf(
            "uninstall",
            "do you want to uninstall",
            "remove this app",
            "delete this app"
        )

        private val DEVICE_ADMIN_KEYWORDS = listOf(
            "device admin",
            "device administrator",
            "deactivate this device admin",
            "activate this device admin",
            "deactivate"
        )

        private val ACCESSIBILITY_KEYWORDS = listOf(
            "accessibility",
            "use focusscalpel",
            "downloaded apps",
            "installed services",
            "turn off",
            "stop focusscalpel"
        )

        private val APP_INFO_KEYWORDS = listOf(
            "app info",
            "force stop",
            "clear storage",
            "clear data",
            "uninstall",
            "disable",
            "storage & cache",
            "app permissions",
            "battery usage",
            "restrict background",
            "manage space",
            "display over other apps"
        )

        private val DATE_TIME_KEYWORDS = listOf(
            "date & time",
            "date and time",
            "set time",
            "set date",
            "use network-provided time",
            "automatic date & time",
            "automatic time zone",
            "set time automatically",
            "select time zone"
        )

        private val DEV_OPTIONS_SECONDARY_KEYWORDS = listOf(
            "usb debugging",
            "stay awake",
            "oem unlocking",
            "running services",
            "wireless debugging"
        )

        private val APP_CLONER_KEYWORDS = listOf(
            "dual apps",
            "app cloner",
            "dual messenger",
            "parallel apps",
            "clone apps"
        )
    }
}
