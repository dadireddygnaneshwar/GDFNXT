package com.focusscalpel.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusscalpel.app.core.BoredomChallengeType
import com.focusscalpel.app.core.TamperGuardConfig
import com.focusscalpel.app.core.UnlockPolicyConfig
import com.focusscalpel.app.core.UnlockPolicyEngine
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun ArmorScreen(
    strictArmed: Boolean,
    maintenanceActive: Boolean,
    tamperConfig: TamperGuardConfig,
    policy: UnlockPolicyConfig,
    persistentNotifEnabled: Boolean,
    onTamperConfigChange: (TamperGuardConfig) -> Unit,
    onPolicyChange: (UnlockPolicyConfig) -> Unit,
    onPersistentNotifChange: (Boolean) -> Unit,
    onOpenArmWizard: () -> Unit,
    onDisarmStrictMode: () -> Unit,
    onOpenBoredomGate: () -> Unit,
    onOpenRecoveryKeyUnlock: () -> Unit
) {
    val lockedOut = strictArmed && !maintenanceActive

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Strict Mode Control Card
        InstrumentCard(
            borderColor = when {
                maintenanceActive -> FocusColors.SurgicalCyan
                strictArmed -> FocusColors.TamperRed.copy(alpha = 0.7f)
                else -> FocusColors.ShieldEmerald.copy(alpha = 0.6f)
            }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        ScalpelIcons.Armor,
                        null,
                        tint = when {
                            maintenanceActive -> FocusColors.SurgicalCyan
                            strictArmed -> FocusColors.TamperRed
                            else -> FocusColors.ShieldEmerald
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = when {
                            maintenanceActive -> "Ironclad Mode • Paused"
                            strictArmed -> "Ironclad Mode Armed"
                            else -> "Ironclad Anti-Deletion Mode"
                        },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = FocusColors.TextPrimary
                    )
                }
                StatusPill(
                    label = when {
                        maintenanceActive -> "MAINT"
                        strictArmed -> "ARMED"
                        else -> "OFF"
                    },
                    color = when {
                        maintenanceActive -> FocusColors.SurgicalCyan
                        strictArmed -> FocusColors.TamperRed
                        else -> FocusColors.TextSecondary
                    }
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (strictArmed) {
                    "Guards FocusScalpel App Info, Uninstall, Accessibility, Device Admin & Date/Time while keeping Wi-Fi, Bluetooth & Display open."
                } else {
                    "Before arming, the guided wizard requires at least one Safe Unlock path and confirmation of your offline Master Recovery Key."
                },
                fontSize = 12.sp,
                color = FocusColors.TextSecondary
            )
            Spacer(Modifier.height(12.dp))
            when {
                !strictArmed -> {
                    Button(
                        onClick = onOpenArmWizard,
                        colors = ButtonDefaults.buttonColors(containerColor = FocusColors.ShieldEmerald),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Arm Strict Mode (Wizard)", color = FocusColors.OledBlack, fontWeight = FontWeight.Bold)
                    }
                }
                maintenanceActive -> {
                    Button(
                        onClick = onDisarmStrictMode,
                        colors = ButtonDefaults.buttonColors(containerColor = FocusColors.SurgicalCyan),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Disarm Strict Mode", color = FocusColors.OledBlack, fontWeight = FontWeight.Bold)
                    }
                }
                else -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (policy.boredomGateEnabled) {
                            OutlinedButton(
                                onClick = onOpenBoredomGate,
                                border = BorderStroke(1.dp, FocusColors.StrictAmber),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Boredom Gate", color = FocusColors.StrictAmber, fontSize = 12.sp)
                            }
                        }
                        OutlinedButton(
                            onClick = onOpenRecoveryKeyUnlock,
                            border = BorderStroke(1.dp, FocusColors.SurgicalCyan),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Recovery Key", color = FocusColors.SurgicalCyan, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        SectionHeader("Layer 2 — Surgical Settings & Installer Guard", FocusColors.TamperRed)
        InstrumentCard {
            ToggleRow(
                title = "Self-App Info Guard",
                subtitle = "Blocks Force Stop, Clear Storage, Uninstall & Battery Restriction for FocusScalpel only.",
                checked = tamperConfig.guardAppInfo,
                enabled = !lockedOut || !tamperConfig.guardAppInfo,
                accentColor = FocusColors.TamperRed,
                onCheckedChange = { onTamperConfigChange(tamperConfig.copy(guardAppInfo = it)) }
            )
            ToggleRow(
                title = "Uninstall Dialog Guard",
                subtitle = "Intercepts AOSP, Google, Samsung, MIUI & ColorOS package installer dialogs naming FocusScalpel.",
                checked = tamperConfig.guardUninstallDialog,
                enabled = !lockedOut || !tamperConfig.guardUninstallDialog,
                accentColor = FocusColors.TamperRed,
                onCheckedChange = { onTamperConfigChange(tamperConfig.copy(guardUninstallDialog = it)) }
            )
            ToggleRow(
                title = "Accessibility Tamper Guard",
                subtitle = "Blocks disabling FocusScalpel's accessibility service while locked.",
                checked = tamperConfig.guardAccessibility,
                enabled = !lockedOut || !tamperConfig.guardAccessibility,
                accentColor = FocusColors.TamperRed,
                onCheckedChange = { onTamperConfigChange(tamperConfig.copy(guardAccessibility = it)) }
            )
            ToggleRow(
                title = "Device Admin Guard",
                subtitle = "Blocks deactivating FocusScalpel Device Admin while locked.",
                checked = tamperConfig.guardDeviceAdmin,
                enabled = !lockedOut || !tamperConfig.guardDeviceAdmin,
                accentColor = FocusColors.TamperRed,
                onCheckedChange = { onTamperConfigChange(tamperConfig.copy(guardDeviceAdmin = it)) }
            )
            ToggleRow(
                title = "Date & Time Clock Guard",
                subtitle = "Blocks Date & Time settings to prevent advancing the clock to skip cooldowns.",
                checked = tamperConfig.guardDateTime,
                enabled = !lockedOut || !tamperConfig.guardDateTime,
                accentColor = FocusColors.TamperRed,
                onCheckedChange = { onTamperConfigChange(tamperConfig.copy(guardDateTime = it)) }
            )
            ToggleRow(
                title = "Split-Screen / Pop-Up Window Defense",
                subtitle = "Inspects ALL visible interactive windows via getWindows().",
                checked = tamperConfig.inspectAllWindows,
                enabled = !lockedOut || !tamperConfig.inspectAllWindows,
                accentColor = FocusColors.TamperRed,
                onCheckedChange = { onTamperConfigChange(tamperConfig.copy(inspectAllWindows = it)) }
            )
            ToggleRow(
                title = "Hardcore: Developer Options Guard",
                subtitle = "Optional. Blocks Developer Options while Strict Mode is armed.",
                checked = tamperConfig.guardDeveloperOptions,
                enabled = !lockedOut || !tamperConfig.guardDeveloperOptions,
                accentColor = FocusColors.StrictAmber,
                onCheckedChange = { onTamperConfigChange(tamperConfig.copy(guardDeveloperOptions = it)) }
            )
            ToggleRow(
                title = "Hardcore: App Cloner / Dual Apps Guard",
                subtitle = "Optional. Blocks Dual Apps, Parallel Apps & App Cloner menus.",
                checked = tamperConfig.guardAppCloner,
                enabled = !lockedOut || !tamperConfig.guardAppCloner,
                accentColor = FocusColors.StrictAmber,
                onCheckedChange = { onTamperConfigChange(tamperConfig.copy(guardAppCloner = it)) }
            )
        }

        SectionHeader("Layer 4 — Survival & Watchdog", FocusColors.ShieldEmerald)
        InstrumentCard {
            ToggleRow(
                title = "Persistent Silent Status Notification",
                subtitle = "Helps stop MIUI / HyperOS / ColorOS / OneUI RAM killers from terminating the service.",
                checked = persistentNotifEnabled,
                onCheckedChange = onPersistentNotifChange
            )
        }

        SectionHeader("Safe Unlock Conditions (Vice-Versa Exits)", FocusColors.SurgicalCyan)
        InstrumentCard {
            ToggleRow(
                title = "1. Time-Locked Cooldown",
                subtitle = "Non-bypassable cooling-off countdown backed by monotonic elapsedRealtime().",
                checked = policy.cooldownEnabled,
                enabled = !lockedOut,
                accentColor = FocusColors.SurgicalCyan,
                onCheckedChange = { onPolicyChange(policy.copy(cooldownEnabled = it)) }
            )
            if (policy.cooldownEnabled) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    UnlockPolicyEngine.ALLOWED_COOLDOWN_MINUTES.forEach { mins ->
                        val label = when (mins) {
                            15 -> "15m"
                            60 -> "1h"
                            360 -> "6h"
                            720 -> "12h"
                            else -> "24h"
                        }
                        FilterChip(
                            selected = policy.cooldownDurationMinutes == mins,
                            enabled = !lockedOut,
                            onClick = { onPolicyChange(policy.copy(cooldownDurationMinutes = mins)) },
                            label = { Text(label, style = TabularMonoStyle.copy(fontSize = 12.sp)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = FocusColors.SurgicalCyan.copy(alpha = 0.2f),
                                selectedLabelColor = FocusColors.SurgicalCyan
                            )
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            ToggleRow(
                title = "2. Weekly Maintenance Window",
                subtitle = "Currently: ${policy.weeklyWindow.formatSummary()} (locked against edits while armed).",
                checked = policy.weeklyWindow.enabled,
                enabled = !lockedOut,
                accentColor = FocusColors.SurgicalCyan,
                onCheckedChange = {
                    onPolicyChange(policy.copy(weeklyWindow = policy.weeklyWindow.copy(enabled = it)))
                }
            )
            if (policy.weeklyWindow.enabled && !lockedOut) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DayOfWeek.entries.forEach { dow ->
                        FilterChip(
                            selected = policy.weeklyWindow.dayOfWeek == dow.value,
                            onClick = {
                                onPolicyChange(policy.copy(weeklyWindow = policy.weeklyWindow.copy(dayOfWeek = dow.value)))
                            },
                            label = { Text(dow.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), fontSize = 11.sp) }
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "08:00–08:30" to (480 to 510),
                        "10:00–10:30" to (600 to 630),
                        "18:00–18:30" to (1080 to 1110),
                        "21:00–21:30" to (1260 to 1290)
                    ).forEach { (label, range) ->
                        FilterChip(
                            selected = policy.weeklyWindow.startMinuteOfDay == range.first,
                            onClick = {
                                onPolicyChange(
                                    policy.copy(
                                        weeklyWindow = policy.weeklyWindow.copy(
                                            startMinuteOfDay = range.first,
                                            endMinuteOfDay = range.second
                                        )
                                    )
                                )
                            },
                            label = { Text(label, style = TabularMonoStyle.copy(fontSize = 11.sp)) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            ToggleRow(
                title = "3. Cognitive Friction Boredom Gate",
                subtitle = "Instant unlock only after completing a zero-dopamine manual challenge.",
                checked = policy.boredomGateEnabled,
                enabled = !lockedOut,
                accentColor = FocusColors.StrictAmber,
                onCheckedChange = { onPolicyChange(policy.copy(boredomGateEnabled = it)) }
            )
            if (policy.boredomGateEnabled) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = policy.boredomChallengeType == BoredomChallengeType.HASH_TRANSCRIPTION,
                        enabled = !lockedOut,
                        onClick = { onPolicyChange(policy.copy(boredomChallengeType = BoredomChallengeType.HASH_TRANSCRIPTION)) },
                        label = { Text("64-Char Hash", fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = policy.boredomChallengeType == BoredomChallengeType.CONTINUOUS_HOLD,
                        enabled = !lockedOut,
                        onClick = { onPolicyChange(policy.copy(boredomChallengeType = BoredomChallengeType.CONTINUOUS_HOLD)) },
                        label = { Text("90s Hold", fontSize = 11.sp) }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "4. Offline Master Recovery Key",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = FocusColors.TextPrimary
                    )
                    Text(
                        if (policy.recoveryKeyHashHex.isNotBlank() && policy.recoveryKeyConfirmed) {
                            "Configured (salted SHA-256 hash stored locally; plaintext discarded)."
                        } else {
                            "Generated inside the Strict Mode Arming Wizard."
                        },
                        fontSize = 11.sp,
                        color = FocusColors.TextSecondary
                    )
                }
                StatusPill(
                    if (policy.recoveryKeyHashHex.isNotBlank() && policy.recoveryKeyConfirmed) "READY" else "UNSET",
                    if (policy.recoveryKeyHashHex.isNotBlank() && policy.recoveryKeyConfirmed) FocusColors.ShieldEmerald else FocusColors.StrictAmber
                )
            }
        }
        Spacer(Modifier.height(22.dp))
    }
}
