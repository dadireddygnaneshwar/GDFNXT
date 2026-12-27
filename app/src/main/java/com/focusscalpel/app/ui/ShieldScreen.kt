package com.focusscalpel.app.ui

import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusscalpel.app.core.FocusProfile
import com.focusscalpel.app.core.FocusScheduleConfig
import com.focusscalpel.app.core.LockClockState
import com.focusscalpel.app.core.MonotonicLockClock
import com.focusscalpel.app.core.UnlockPolicyConfig
import com.focusscalpel.app.util.OemSurvivalGuide
import com.focusscalpel.app.util.ProtectionHealth
import com.focusscalpel.app.util.ProtectionHelpers

@Composable
fun ShieldScreen(
    health: ProtectionHealth,
    guardMasterEnabled: Boolean,
    strictArmed: Boolean,
    maintenanceActive: Boolean,
    maintenanceRemainingMs: Long,
    clockState: LockClockState,
    policy: UnlockPolicyConfig,
    schedule: FocusScheduleConfig,
    pomodoroEndWallMs: Long,
    earnedBreakMinutes: Int,
    todayBlocked: Int,
    weekBlocked: Int,
    tamperBlocked: Int,
    minutesSavedTotal: Int,
    streakDays: Int,
    onToggleMasterGuard: (Boolean) -> Unit,
    onSelectProfile: (FocusProfile) -> Unit,
    onStartPomodoro: (Int) -> Unit,
    onCancelPomodoro: () -> Unit,
    onRequestDeviceAdmin: () -> Unit,
    onOpenDeviceAdminHelp: () -> Unit,
    onRequestCooldown: () -> Unit,
    onCancelCooldown: () -> Unit,
    onOpenBoredomGate: () -> Unit,
    onOpenTotpUnlock: () -> Unit,
    onOpenRecoveryKeyDialog: () -> Unit,
    onCloseMaintenance: () -> Unit,
    onGoToUninstallTab: () -> Unit,
    onGoToArmorTab: () -> Unit
) {
    val context = LocalContext.current
    val clock = remember { MonotonicLockClock() }
    val oemGuide = remember { OemSurvivalGuide.forManufacturer(Build.MANUFACTURER) }
    val pomodoroRemMs = (pomodoroEndWallMs - System.currentTimeMillis()).coerceAtLeast(0L)
    val masterSwitchLocked = strictArmed && !maintenanceActive

    val statusColor: Color
    val statusHeadline: String
    val statusSub: String
    when {
        maintenanceActive -> {
            statusColor = FocusColors.SurgicalCyan
            statusHeadline = "MAINTENANCE"
            statusSub = if (maintenanceRemainingMs > 0L) {
                "Settings Guard paused • ${clock.formatRemaining(maintenanceRemainingMs)}"
            } else {
                "Weekly scheduled window active"
            }
        }
        !guardMasterEnabled -> {
            statusColor = FocusColors.StrictAmber
            statusHeadline = "PAUSED"
            statusSub = "All blocking, intent pauses & lockouts are OFF"
        }
        !health.accessibilityEnabled -> {
            statusColor = FocusColors.StrictAmber
            statusHeadline = "SETUP NEEDED"
            statusSub = "Enable Accessibility Service to start blocking"
        }
        strictArmed -> {
            statusColor = FocusColors.ShieldEmerald
            statusHeadline = "IRONCLAD"
            statusSub = "Feeds + Anti-Tamper Armor armed offline"
        }
        else -> {
            statusColor = FocusColors.ShieldEmerald
            statusHeadline = "PROTECTED"
            statusSub = "${schedule.activeProfile.label} profile active offline"
        }
    }

    val pulse = rememberInfiniteTransition(label = "ringPulse")
    val pulseAlpha by pulse.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.72f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Live Status Ring
        Box(
            modifier = Modifier
                .size(196.dp)
                .padding(top = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = 11.dp.toPx()
                val inset = stroke / 2f + 12.dp.toPx()
                val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                val topLeft = Offset(inset, inset)
                drawArc(
                    color = statusColor.copy(alpha = pulseAlpha * 0.22f),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(6.dp.toPx(), 6.dp.toPx()),
                    size = Size(size.width - 12.dp.toPx(), size.height - 12.dp.toPx()),
                    style = Stroke(width = 3.dp.toPx())
                )
                drawArc(
                    color = FocusColors.Border,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke)
                )
                val sweep = when {
                    !guardMasterEnabled -> 90f
                    !health.accessibilityEnabled -> 110f
                    maintenanceActive -> 230f
                    else -> 360f
                }
                drawArc(
                    color = statusColor,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = if (strictArmed && !maintenanceActive && guardMasterEnabled) ScalpelIcons.Armor else ScalpelIcons.Shield,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = statusHeadline,
                    style = TabularMonoStyle.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.5.sp,
                        color = statusColor
                    )
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = statusSub,
                    fontSize = 11.sp,
                    color = FocusColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Master Protection Guard Switch
        InstrumentCard(
            borderColor = if (guardMasterEnabled) FocusColors.ShieldEmerald.copy(alpha = 0.5f) else FocusColors.StrictAmber.copy(alpha = 0.7f)
        ) {
            ToggleRow(
                title = "Master Protection Guard",
                subtitle = if (masterSwitchLocked) {
                    "Locked ON while Strict Mode is armed. Enter Safe Maintenance Mode to pause."
                } else if (guardMasterEnabled) {
                    "Turn OFF to pause all feed blocking, intent pauses & active lockouts immediately."
                } else {
                    "PAUSED — Accessibility stays installed, zero events are blocked."
                },
                checked = guardMasterEnabled,
                enabled = !masterSwitchLocked,
                accentColor = if (guardMasterEnabled) FocusColors.ShieldEmerald else FocusColors.StrictAmber,
                onCheckedChange = onToggleMasterGuard
            )
        }

        Spacer(Modifier.height(10.dp))

        // Counters Strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MetricTile("TODAY", todayBlocked.toString(), FocusColors.ShieldEmerald, Modifier.weight(1f))
            MetricTile("7 DAYS", weekBlocked.toString(), FocusColors.SurgicalCyan, Modifier.weight(1f))
            MetricTile("SAVED", "${minutesSavedTotal}m", FocusColors.StrictAmber, Modifier.weight(1f))
            MetricTile("STREAK", "${streakDays}d", if (tamperBlocked > 0) FocusColors.TamperRed else FocusColors.ShieldEmerald, Modifier.weight(1f))
        }

        Spacer(Modifier.height(10.dp))

        // Context-Aware Focus Profile Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FocusProfile.entries.forEach { profile ->
                FilterChip(
                    selected = schedule.activeProfile == profile,
                    onClick = { onSelectProfile(profile) },
                    label = { Text(profile.label, fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = FocusColors.ShieldEmerald.copy(alpha = 0.18f),
                        selectedLabelColor = FocusColors.ShieldEmerald
                    )
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Pomodoro Study-First Timer Card
        InstrumentCard(borderColor = if (pomodoroRemMs > 0L) FocusColors.SurgicalCyan else FocusColors.Border) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Pomodoro Focus Timer", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FocusColors.TextPrimary)
                    Text(
                        if (pomodoroRemMs > 0L) "Deep work session running • ${clock.formatRemaining(pomodoroRemMs)}"
                        else "Earned break credit today: ${earnedBreakMinutes}m",
                        style = TabularMonoStyle.copy(fontSize = 11.sp, color = FocusColors.TextSecondary)
                    )
                }
                if (pomodoroRemMs > 0L) {
                    OutlinedButton(onClick = onCancelPomodoro, border = BorderStroke(1.dp, FocusColors.TamperRed)) {
                        Text("Stop", color = FocusColors.TamperRed, fontSize = 11.sp)
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { onStartPomodoro(15) }, border = BorderStroke(1.dp, FocusColors.Border)) {
                            Text("15m", color = FocusColors.TextPrimary, fontSize = 11.sp)
                        }
                        Button(
                            onClick = { onStartPomodoro(25) },
                            colors = ButtonDefaults.buttonColors(containerColor = FocusColors.SurgicalCyan)
                        ) {
                            Text("25m", color = FocusColors.OledBlack, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Active Maintenance / Cooldown / Unlock Card
        when {
            maintenanceActive -> {
                InstrumentCard(borderColor = FocusColors.SurgicalCyan.copy(alpha = 0.7f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Safe Maintenance Mode Open", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = FocusColors.SurgicalCyan)
                        StatusPill("UNLOCKED", FocusColors.SurgicalCyan)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Settings Guard is paused. Adjust Strict Mode rules or run Safe Uninstall cleanly.", fontSize = 12.sp, color = FocusColors.TextSecondary)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onGoToUninstallTab,
                            colors = ButtonDefaults.buttonColors(containerColor = FocusColors.TamperRed),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Safe Uninstall", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = onCloseMaintenance,
                            border = BorderStroke(1.dp, FocusColors.ShieldEmerald),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Re-Lock Now", color = FocusColors.ShieldEmerald, fontSize = 12.sp)
                        }
                    }
                }
            }

            clockState.isCooldownActive -> {
                InstrumentCard(borderColor = FocusColors.StrictAmber.copy(alpha = 0.7f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Cooling-Off Protocol", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FocusColors.StrictAmber)
                        StatusPill("GUARD ARMED", FocusColors.TamperRed)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = clock.formatRemaining(clockState.remainingDurationMs),
                        style = TabularMonoStyle.copy(fontSize = 30.sp, fontWeight = FontWeight.Bold, color = FocusColors.TextPrimary),
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Monotonic timer • ${clockState.tamperEventsCount} clock jumps blocked",
                        fontSize = 11.sp,
                        color = FocusColors.TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onCancelCooldown,
                        colors = ButtonDefaults.buttonColors(containerColor = FocusColors.ShieldEmerald),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Cancel Unlock (Keep Guarding)", color = FocusColors.OledBlack, fontWeight = FontWeight.Bold)
                    }
                }
            }

            strictArmed -> {
                InstrumentCard(borderColor = FocusColors.Border) {
                    Text("Safe Unlock Paths", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FocusColors.TextPrimary)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (policy.cooldownEnabled) {
                            Button(
                                onClick = onRequestCooldown,
                                colors = ButtonDefaults.buttonColors(containerColor = FocusColors.StrictAmber),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Cooldown", color = FocusColors.OledBlack, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        if (policy.recoveryKeyHashHex.isNotBlank()) {
                            OutlinedButton(
                                onClick = onOpenRecoveryKeyDialog,
                                border = BorderStroke(1.dp, FocusColors.SurgicalCyan),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Recovery Key", color = FocusColors.SurgicalCyan, fontSize = 12.sp)
                            }
                        }
                    }
                    if (policy.totpEnabled && policy.totpSecretBase32.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = onOpenTotpUnlock,
                            border = BorderStroke(1.dp, FocusColors.ShieldEmerald),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Enter Accountability TOTP Code", color = FocusColors.ShieldEmerald, fontSize = 12.sp)
                        }
                    }
                    if (policy.boredomGateEnabled) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = onOpenBoredomGate,
                            border = BorderStroke(1.dp, FocusColors.Border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Open Boredom Gate Challenge", color = FocusColors.TextPrimary, fontSize = 12.sp)
                        }
                    }
                }
            }

            else -> {
                InstrumentCard(borderColor = FocusColors.Border) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Anti-Deletion Armor Standby", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FocusColors.TextPrimary)
                            Text("Arm Strict Mode in Armor tab to lock uninstalls & settings.", fontSize = 11.sp, color = FocusColors.TextSecondary)
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = onGoToArmorTab, border = BorderStroke(1.dp, FocusColors.ShieldEmerald)) {
                            Text("Armor", color = FocusColors.ShieldEmerald, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // Permission Health Strip
        Spacer(Modifier.height(10.dp))
        SectionHeader("Permission & OEM Survival Health")
        InstrumentCard {
            HealthRow(
                label = "Accessibility Guard",
                detail = if (health.accessibilityEnabled) "Active • fast-path BFS filtering" else "Tap to enable FocusScalpel Guard",
                ok = health.accessibilityEnabled,
                onClick = { ProtectionHelpers.openAccessibilitySettings(context) }
            )
            HealthDivider()
            HealthRow(
                label = "Device Admin Lock",
                detail = if (health.deviceAdminActive) "Active • zero wipe policies" else "Tap to grant (opens Settings prompt)",
                ok = health.deviceAdminActive,
                onClick = onRequestDeviceAdmin
            )
            if (!health.deviceAdminActive) {
                Text(
                    "Trouble opening Device Admin? Tap here for manual fallback →",
                    fontSize = 11.sp,
                    color = FocusColors.SurgicalCyan,
                    modifier = Modifier
                        .clickable { onOpenDeviceAdminHelp() }
                        .padding(start = 36.dp, bottom = 6.dp)
                )
            }
            HealthDivider()
            HealthRow(
                label = "Overlay Permission",
                detail = if (health.overlayGranted) "Granted • fallback shield ready" else "Optional fallback banner layer",
                ok = health.overlayGranted,
                onClick = { ProtectionHelpers.openOverlaySettings(context) }
            )
            HealthDivider()
            HealthRow(
                label = "Battery Optimization",
                detail = if (health.ignoringBatteryOptimizations) "Unrestricted • RAM-killer safe" else "Tap to exempt from Doze/OEM kill",
                ok = health.ignoringBatteryOptimizations,
                onClick = { ProtectionHelpers.requestIgnoreBatteryOptimizations(context) }
            )
        }

        // OEM-Specific Survival Assistant Card
        Spacer(Modifier.height(10.dp))
        SectionHeader("OEM Survival Guide • ${oemGuide.riskLevel} KILL RISK", FocusColors.StrictAmber)
        InstrumentCard(borderColor = FocusColors.Border) {
            Text(oemGuide.brandTitle, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = FocusColors.TextPrimary)
            Spacer(Modifier.height(6.dp))
            oemGuide.steps.forEachIndexed { idx, step ->
                Text(
                    "${idx + 1}. $step",
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = FocusColors.TextSecondary,
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { ProtectionHelpers.openAppInfoSettings(context) },
                border = BorderStroke(1.dp, FocusColors.SurgicalCyan),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Open FocusScalpel App Info", color = FocusColors.SurgicalCyan, fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(12.dp))
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = FocusColors.OledBlack,
            border = BorderStroke(1.dp, FocusColors.Border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "v1.2.1 • 100% OFFLINE • ZERO INTERNET PERMISSION",
                style = TabularMonoStyle.copy(fontSize = 10.sp, letterSpacing = 0.8.sp, color = FocusColors.ShieldEmerald),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp)
            )
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun MetricTile(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = FocusColors.ElevatedSlate,
        border = BorderStroke(1.dp, FocusColors.Border)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, style = TabularMonoStyle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold, color = color))
            Spacer(Modifier.height(2.dp))
            Text(label, fontSize = 9.sp, letterSpacing = 0.6.sp, fontWeight = FontWeight.SemiBold, color = FocusColors.TextSecondary)
        }
    }
}

@Composable
private fun HealthRow(label: String, detail: String, ok: Boolean, onClick: () -> Unit) {
    val badgeColor = if (ok) FocusColors.ShieldEmerald else FocusColors.StrictAmber
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .background(badgeColor.copy(alpha = 0.14f), RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (ok) ScalpelIcons.Check else ScalpelIcons.Warning,
                    contentDescription = null,
                    tint = badgeColor,
                    modifier = Modifier.size(15.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FocusColors.TextPrimary)
                Text(detail, fontSize = 11.sp, color = FocusColors.TextSecondary)
            }
        }
        StatusPill(if (ok) "OK" else "FIX", badgeColor)
    }
}

@Composable
private fun HealthDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(FocusColors.Border.copy(alpha = 0.65f))
    )
}
