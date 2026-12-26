package com.focusscalpel.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsTamperDetectorTest {

    private val detector = SettingsTamperDetector(
        appLabel = "FocusScalpel",
        appPackage = "com.focusscalpel.app"
    )
    private val defaultConfig = TamperGuardConfig()

    @Test
    fun `benign settings screens remain completely usable`() {
        val wifi = UiNodeSnapshot(
            packageName = "com.android.settings",
            children = listOf(
                UiNodeSnapshot(packageName = "com.android.settings", text = "Internet"),
                UiNodeSnapshot(packageName = "com.android.settings", text = "Wi-Fi"),
                UiNodeSnapshot(packageName = "com.android.settings", text = "Saved networks")
            )
        )
        val bluetooth = UiNodeSnapshot(
            packageName = "com.android.settings",
            children = listOf(
                UiNodeSnapshot(packageName = "com.android.settings", text = "Connected devices"),
                UiNodeSnapshot(packageName = "com.android.settings", text = "Bluetooth")
            )
        )
        val display = UiNodeSnapshot(
            packageName = "com.android.settings",
            children = listOf(
                UiNodeSnapshot(packageName = "com.android.settings", text = "Display"),
                UiNodeSnapshot(packageName = "com.android.settings", text = "Brightness level")
            )
        )
        val otherAppInfo = UiNodeSnapshot(
            packageName = "com.android.settings",
            children = listOf(
                UiNodeSnapshot(packageName = "com.android.settings", text = "App info"),
                UiNodeSnapshot(packageName = "com.android.settings", text = "Spotify"),
                UiNodeSnapshot(packageName = "com.android.settings", text = "Force stop"),
                UiNodeSnapshot(packageName = "com.android.settings", text = "Uninstall")
            )
        )
        assertNull(detector.evaluateWindow(wifi, defaultConfig))
        assertNull(detector.evaluateWindow(bluetooth, defaultConfig))
        assertNull(detector.evaluateWindow(display, defaultConfig))
        assertNull(detector.evaluateWindow(otherAppInfo, defaultConfig))
    }

    @Test
    fun `blocks self app info across aosp and oem security center`() {
        for (pkg in listOf("com.android.settings", "com.miui.securitycenter", "com.coloros.safecenter", "com.oplus.appdetail")) {
            val root = UiNodeSnapshot(
                packageName = pkg,
                children = listOf(
                    UiNodeSnapshot(packageName = pkg, text = "App info"),
                    UiNodeSnapshot(packageName = pkg, text = "FocusScalpel"),
                    UiNodeSnapshot(packageName = pkg, text = "Force stop"),
                    UiNodeSnapshot(packageName = pkg, text = "Clear storage")
                )
            )
            val result = detector.evaluateWindow(root, defaultConfig)
            assertNotNull("Expected block for $pkg", result)
            assertEquals(TamperCategory.SELF_APP_INFO, result?.category)
        }
    }

    @Test
    fun `blocks uninstall dialog for self only`() {
        val selfUninstall = UiNodeSnapshot(
            packageName = "com.google.android.packageinstaller",
            children = listOf(
                UiNodeSnapshot(packageName = "com.google.android.packageinstaller", text = "FocusScalpel"),
                UiNodeSnapshot(packageName = "com.google.android.packageinstaller", text = "Do you want to uninstall this app?"),
                UiNodeSnapshot(packageName = "com.google.android.packageinstaller", text = "Uninstall")
            )
        )
        val res = detector.evaluateWindow(selfUninstall, defaultConfig)
        assertNotNull(res)
        assertEquals(TamperCategory.UNINSTALL_DIALOG, res?.category)

        val otherUninstall = UiNodeSnapshot(
            packageName = "com.google.android.packageinstaller",
            children = listOf(
                UiNodeSnapshot(packageName = "com.google.android.packageinstaller", text = "RandomGame"),
                UiNodeSnapshot(packageName = "com.google.android.packageinstaller", text = "Do you want to uninstall this app?")
            )
        )
        assertNull(detector.evaluateWindow(otherUninstall, defaultConfig))
    }

    @Test
    fun `blocks accessibility device admin and date time screens`() {
        val a11y = UiNodeSnapshot(
            packageName = "com.android.settings",
            children = listOf(
                UiNodeSnapshot(packageName = "com.android.settings", text = "Accessibility"),
                UiNodeSnapshot(packageName = "com.android.settings", text = "FocusScalpel"),
                UiNodeSnapshot(packageName = "com.android.settings", text = "Use FocusScalpel")
            )
        )
        assertEquals(TamperCategory.ACCESSIBILITY_SETTINGS, detector.evaluateWindow(a11y, defaultConfig)?.category)

        val admin = UiNodeSnapshot(
            packageName = "com.android.settings",
            children = listOf(
                UiNodeSnapshot(packageName = "com.android.settings", text = "Device admin app"),
                UiNodeSnapshot(packageName = "com.android.settings", text = "FocusScalpel"),
                UiNodeSnapshot(packageName = "com.android.settings", text = "Deactivate this device admin app")
            )
        )
        assertEquals(TamperCategory.DEVICE_ADMIN_SETTINGS, detector.evaluateWindow(admin, defaultConfig)?.category)

        val dateTime = UiNodeSnapshot(
            packageName = "com.android.settings",
            children = listOf(
                UiNodeSnapshot(packageName = "com.android.settings", text = "Date & time"),
                UiNodeSnapshot(packageName = "com.android.settings", text = "Set time automatically"),
                UiNodeSnapshot(packageName = "com.android.settings", text = "Set date")
            )
        )
        assertEquals(TamperCategory.DATE_TIME_SETTINGS, detector.evaluateWindow(dateTime, defaultConfig)?.category)
    }

    @Test
    fun `split screen multi window inspection catches hidden settings window`() {
        val topBenign = UiNodeSnapshot(
            packageName = "com.android.chrome",
            children = listOf(UiNodeSnapshot(packageName = "com.android.chrome", text = "Wikipedia"))
        )
        val bottomSettings = UiNodeSnapshot(
            packageName = "com.android.settings",
            children = listOf(
                UiNodeSnapshot(packageName = "com.android.settings", text = "Date & time"),
                UiNodeSnapshot(packageName = "com.android.settings", text = "Use network-provided time")
            )
        )
        val result = detector.evaluateWindows(listOf(topBenign, bottomSettings), defaultConfig)
        assertNotNull(result)
        assertEquals(TamperCategory.DATE_TIME_SETTINGS, result?.category)

        val singleOnly = detector.evaluateWindows(
            listOf(topBenign, bottomSettings),
            defaultConfig.copy(inspectAllWindows = false)
        )
        assertNull(singleOnly)
    }

    @Test
    fun `hardcore toggles guard developer options and app cloner only when enabled`() {
        val devOpts = UiNodeSnapshot(
            packageName = "com.android.settings",
            children = listOf(
                UiNodeSnapshot(packageName = "com.android.settings", text = "Developer options"),
                UiNodeSnapshot(packageName = "com.android.settings", text = "USB debugging")
            )
        )
        assertNull(detector.evaluateWindow(devOpts, defaultConfig))
        assertEquals(
            TamperCategory.DEVELOPER_OPTIONS,
            detector.evaluateWindow(devOpts, defaultConfig.copy(guardDeveloperOptions = true))?.category
        )

        val cloner = UiNodeSnapshot(
            packageName = "com.miui.securitycenter",
            children = listOf(
                UiNodeSnapshot(packageName = "com.miui.securitycenter", text = "Dual apps")
            )
        )
        assertNull(detector.evaluateWindow(cloner, defaultConfig))
        assertEquals(
            TamperCategory.APP_CLONER,
            detector.evaluateWindow(cloner, defaultConfig.copy(guardAppCloner = true))?.category
        )
    }
}
