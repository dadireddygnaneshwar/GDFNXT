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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusscalpel.app.core.BoredomChallengeType
import com.focusscalpel.app.core.FocusScheduleConfig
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
    schedule: FocusScheduleConfig,
    persistentNotifEnabled: Boolean,
    onTamperConfigChange: (TamperGuardConfig) -> Unit,
    onPolicyChange: (UnlockPolicyConfig) -> Unit,
    onScheduleChange: (FocusScheduleConfig) -> Unit,
    onPersistentNotifChange: (Boolean) -> Unit,
    onOpenArmWizard: () -> Unit,
    onDisarmStrictMode: () -> Unit,
    onOpenBoredomGate: () -> Unit,
    onOpenTotpSetup: () -> Unit,
    onOpenTotpUnlock: () -> Unit,
    onOpenRecoveryKeyUnlock: () -> Unit
) {
    val lockedOut = strictArmed && !maintenanceActive

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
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
                    "Guards App Info, Uninstall, Accessibility, Device Admin deactivation (activation stays allowed), & Date/Time."
                } else {
                    "Asymmetric protection: tightening rules is instant; loosening requires Safe Maintenance Mode."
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
                        if (policy.totpEnabled && policy.totpSecretBase32.isNotBlank()) {
                            OutlinedButton(
                                onClick = onOpenTotpUnlock,
                                border = BorderStroke(1.dp, FocusColors.ShieldEmerald),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("TOTP Unlock", color = FocusColors.ShieldEmerald, fontSize = 12.sp)
                            }
                        } else if (policy.boredomGateEnabled) {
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

        SectionHeader("Evening Wind-Down Schedule", FocusColors.StrictAmber)
        InstrumentCard {
            ToggleRow(
                title = "Bedtime Wind-Down Shield",
                subtitle = "Automatically enters Evening Wind-Down during your bedtime window.",
                checked = schedule.windDownEnabled,
                enabled = !lockedOut || !schedule.windDownEnabled,
                accentColor = FocusColors.StrictAmber,
                onCheckedChange = { onScheduleChange(schedule.copy(windDownEnabled = it)) }
            )
            if (schedule.windDownEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "22:00–06:00" to (1320 to 360),
                        "22:30–06:30" to (1350 to 390),
                        "23:00–07:00" to (1380 to 420),
                        "23:30–07:30" to (1410 to 450)
                    ).forEach { (label, range) ->
                        FilterChip(
                            selected = schedule.windDownStartMin == range.first,
                            enabled = !lockedOut,
                            onClick = {
                                onScheduleChange(
                                    schedule.copy(windDownStartMin = range.first, windDownEndMin = range.second)
                                )
                            },
                            label = { Text(label, style = TabularMonoStyle.copy(fontSize = 11.sp)) }
                        )
                    }
                }
                ToggleRow(
                    title = "Dim / Wind-Down Veil Cue",
                    subtitle = "Touch-through gentle dark tint overlay reminding you it's bedtime.",
                    checked = schedule.windDownDimCue,
                    enabled = !lockedOut || !schedule.windDownDimCue,
                    accentColor = FocusColors.StrictAmber,
                    onCheckedChange = { onScheduleChange(schedule.copy(windDownDimCue = it)) }
                )
            }
        }

        SectionHeader("Layer 2 — Surgical Settings & Installer Guard", FocusColors.TamperRed)
        InstrumentCard {
            ToggleRow("Self-App Info Guard", "Blocks Force Stop, Clear Storage, Uninstall & Battery limits for FocusScalpel.", tamperConfig.guardAppInfo, !lockedOut || !tamperConfig.guardAppInfo, FocusColors.TamperRed) { onTamperConfigChange(tamperConfig.copy(guardAppInfo = it)) }
            ToggleRow("Uninstall Dialog Guard", "Intercepts AOSP, Google, Samsung, MIUI & ColorOS package installer dialogs.", tamperConfig.guardUninstallDialog, !lockedOut || !tamperConfig.guardUninstallDialog, FocusColors.TamperRed) { onTamperConfigChange(tamperConfig.copy(guardUninstallDialog = it)) }
            ToggleRow("Accessibility Tamper Guard", "Blocks turning off FocusScalpel Accessibility while locked.", tamperConfig.guardAccessibility, !lockedOut || !tamperConfig.guardAccessibility, FocusColors.TamperRed) { onTamperConfigChange(tamperConfig.copy(guardAccessibility = it)) }
            ToggleRow("Device Admin Deactivation Guard", "Blocks revoking Device Admin once active (never blocks initial activation!).", tamperConfig.guardDeviceAdmin, !lockedOut || !tamperConfig.guardDeviceAdmin, FocusColors.TamperRed) { onTamperConfigChange(tamperConfig.copy(guardDeviceAdmin = it)) }
            ToggleRow("Date & Time Clock Guard", "Blocks Date & Time settings to defeat cooldown skipping.", tamperConfig.guardDateTime, !lockedOut || !tamperConfig.guardDateTime, FocusColors.TamperRed) { onTamperConfigChange(tamperConfig.copy(guardDateTime = it)) }
            ToggleRow("Split-Screen / Freeform Defense", "Inspects ALL visible interactive windows via getWindows().", tamperConfig.inspectAllWindows, !lockedOut || !tamperConfig.inspectAllWindows, FocusColors.TamperRed) { onTamperConfigChange(tamperConfig.copy(inspectAllWindows = it)) }
            ToggleRow("Hardcore: Developer Options Guard", "Blocks Developer Options while armed.", tamperConfig.guardDeveloperOptions, !lockedOut || !tamperConfig.guardDeveloperOptions, FocusColors.StrictAmber) { onTamperConfigChange(tamperConfig.copy(guardDeveloperOptions = it)) }
            ToggleRow("Hardcore: App Cloner / Dual Apps Guard", "Blocks Dual Apps, Parallel Apps & App Cloner menus.", tamperConfig.guardAppCloner, !lockedOut || !tamperConfig.guardAppCloner, FocusColors.StrictAmber) { onTamperConfigChange(tamperConfig.copy(guardAppCloner = it)) }
        }

        SectionHeader("Layer 4 — Survival & Watchdog", FocusColors.ShieldEmerald)
        InstrumentCard {
            ToggleRow("Persistent Silent Status Notification", "Reduces kills by MIUI / HyperOS / ColorOS / OneUI RAM managers.", persistentNotifEnabled, true, FocusColors.ShieldEmerald, onPersistentNotifChange)
        }

        SectionHeader("Safe Unlock Conditions (Vice-Versa Exits)", FocusColors.SurgicalCyan)
        InstrumentCard {
            ToggleRow("1. Time-Locked Cooldown", "Non-bypassable countdown backed by monotonic elapsedRealtime().", policy.cooldownEnabled, !lockedOut, FocusColors.SurgicalCyan) { onPolicyChange(policy.copy(cooldownEnabled = it)) }
            if (policy.cooldownEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    UnlockPolicyEngine.ALLOWED_COOLDOWN_MINUTES.forEach { mins ->
                        val label = when (mins) { 15 -> "15m"; 60 -> "1h"; 360 -> "6h"; 720 -> "12h"; else -> "24h" }
                        // Asymmetric rule editing: lengthening cooldown is always allowed; shortening requires Maintenance Mode!
                        val canSelect = !lockedOut || mins >= policy.cooldownDurationMinutes
                        FilterChip(
                            selected = policy.cooldownDurationMinutes == mins,
                            enabled = canSelect,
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
            ToggleRow("2. Weekly Maintenance Window", "Currently: ${policy.weeklyWindow.formatSummary()}.", policy.weeklyWindow.enabled, !lockedOut, FocusColors.SurgicalCyan) {
                onPolicyChange(policy.copy(weeklyWindow = policy.weeklyWindow.copy(enabled = it)))
            }
            if (policy.weeklyWindow.enabled && !lockedOut) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DayOfWeek.entries.forEach { dow ->
                        FilterChip(
                            selected = policy.weeklyWindow.dayOfWeek == dow.value,
                            onClick = { onPolicyChange(policy.copy(weeklyWindow = policy.weeklyWindow.copy(dayOfWeek = dow.value))) },
                            label = { Text(dow.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), fontSize = 11.sp) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            ToggleRow("3. Cognitive Friction Boredom Gate", "Instant unlock only after a zero-dopamine manual challenge.", policy.boredomGateEnabled, !lockedOut, FocusColors.StrictAmber) {
                onPolicyChange(policy.copy(boredomGateEnabled = it))
            }
            if (policy.boredomGateEnabled) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = policy.boredomChallengeType == BoredomChallengeType.HASH_TRANSCRIPTION, enabled = !lockedOut, onClick = { onPolicyChange(policy.copy(boredomChallengeType = BoredomChallengeType.HASH_TRANSCRIPTION)) }, label = { Text("64-Char Hash", fontSize = 11.sp) })
                    FilterChip(selected = policy.boredomChallengeType == BoredomChallengeType.CONTINUOUS_HOLD, enabled = !lockedOut, onClick = { onPolicyChange(policy.copy(boredomChallengeType = BoredomChallengeType.CONTINUOUS_HOLD)) }, label = { Text("90s Hold", fontSize = 11.sp) })
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("4. Offline TOTP Accountability Code", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = FocusColors.TextPrimary)
                    Text(
                        if (policy.totpEnabled && policy.totpSecretBase32.isNotBlank()) "RFC 6238 6-digit code active (100% offline)."
                        else "Share secret with a friend's authenticator app offline.",
                        fontSize = 11.sp,
                        color = FocusColors.TextSecondary
                    )
                }
                OutlinedButton(
                    onClick = onOpenTotpSetup,
                    enabled = !lockedOut,
                    border = BorderStroke(1.dp, FocusColors.ShieldEmerald)
                ) {
                    Text(if (policy.totpEnabled) "Reset" else "Setup", color = FocusColors.ShieldEmerald, fontSize = 11.sp)
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("5. Offline Master Recovery Key", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = FocusColors.TextPrimary)
                    Text(
                        if (policy.recoveryKeyHashHex.isNotBlank() && policy.recoveryKeyConfirmed) "Salted SHA-256 hash stored locally."
                        else "Generated inside the Strict Mode Arming Wizard.",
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
