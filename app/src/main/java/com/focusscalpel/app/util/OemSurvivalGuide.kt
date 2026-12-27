package com.focusscalpel.app.util

/**
 * OEM-specific background survival guidance derived locally from Build.MANUFACTURER.
 */
data class OemGuide(
    val brandTitle: String,
    val riskLevel: String,
    val steps: List<String>
)

object OemSurvivalGuide {

    fun forManufacturer(manufacturer: String): OemGuide {
        val m = manufacturer.trim().lowercase()
        return when {
            m.contains("oppo") || m.contains("realme") || m.contains("oneplus") -> OemGuide(
                brandTitle = "OPPO / Realme / OnePlus (ColorOS / OxygenOS / Realme UI)",
                riskLevel = "HIGH",
                steps = listOf(
                    "Settings → Apps → App Management → FocusScalpel → Battery Usage → Enable 'Allow foreground & background activity'.",
                    "Turn ON 'Auto-launch' / 'Allow auto-startup' for FocusScalpel.",
                    "Open Recents → tap ⋮ on FocusScalpel → tap 'Lock' so Clear All never kills it.",
                    "Note: ColorOS 15 / Realme UI 6 'App Quick Freeze' can disable apps — exempt FocusScalpel inside Battery / Phone Manager."
                )
            )
            m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") -> OemGuide(
                brandTitle = "Xiaomi / Redmi / POCO (MIUI / HyperOS)",
                riskLevel = "HIGH",
                steps = listOf(
                    "Settings → Apps → Manage Apps → FocusScalpel → Enable 'Autostart'.",
                    "Battery Saver → choose 'No restrictions'.",
                    "Other Permissions → enable 'Display pop-up windows while running in background'.",
                    "Lock FocusScalpel in Recents (long-press card → padlock icon)."
                )
            )
            m.contains("samsung") -> OemGuide(
                brandTitle = "Samsung (One UI)",
                riskLevel = "MEDIUM",
                steps = listOf(
                    "Settings → Apps → FocusScalpel → Battery → select 'Unrestricted'.",
                    "Settings → Device Care → Battery → Background usage limits → add FocusScalpel to 'Never auto sleeping apps'.",
                    "Keep 'Remove permissions if app is unused' switched OFF."
                )
            )
            m.contains("vivo") || m.contains("iqoo") -> OemGuide(
                brandTitle = "Vivo / iQOO (Funtouch OS / OriginOS)",
                riskLevel = "HIGH",
                steps = listOf(
                    "Settings → Battery → Background power consumption management → FocusScalpel → 'High background power usage'.",
                    "iManager → App Manager → Autostart Manager → enable FocusScalpel.",
                    "Lock FocusScalpel in the Recents tray."
                )
            )
            else -> OemGuide(
                brandTitle = "Standard Android / Pixel",
                riskLevel = "LOW",
                steps = listOf(
                    "Ensure Battery Optimization is set to 'Unrestricted' for FocusScalpel.",
                    "Enable Accessibility Guard & Device Admin Lock on the Shield tab.",
                    "If sideloaded on Android 13+, open App Info → ⋮ → 'Allow restricted settings' before toggling Accessibility."
                )
            )
        }
    }
}
