package com.focusscalpel.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusscalpel.app.core.AnalyticsSummary
import com.focusscalpel.app.data.AuditEventType
import com.focusscalpel.app.data.AuditLogEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class LogFilter(val label: String) {
    ALL("All"),
    BLOCKED("Blocked"),
    TAMPER("Tamper"),
    SYSTEM("Events")
}

@Composable
fun AuditLogScreen(
    logs: List<AuditLogEntry>,
    analytics: AnalyticsSummary,
    canSafeUninstall: Boolean,
    strictArmed: Boolean,
    onClearLogs: () -> Unit,
    onSafeUninstall: () -> Unit
) {
    var filter by remember { mutableStateOf(LogFilter.ALL) }
    val formatter = remember { SimpleDateFormat("MMM d • HH:mm:ss", Locale.getDefault()) }

    val filteredLogs = remember(logs, filter) {
        when (filter) {
            LogFilter.ALL -> logs
            LogFilter.BLOCKED -> logs.filter { it.type == AuditEventType.BLOCKED_FEED }
            LogFilter.TAMPER -> logs.filter {
                it.type == AuditEventType.TAMPER_BLOCKED || it.type == AuditEventType.CLOCK_TAMPER
            }
            LogFilter.SYSTEM -> logs.filter {
                it.type == AuditEventType.UNLOCK_EVENT || it.type == AuditEventType.SYSTEM
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Spacer(Modifier.height(10.dp))
            // Impulse Pattern 7x24 Heatmap (Canvas, zero charting library!)
            InstrumentCard(borderColor = FocusColors.Border) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Impulse Pattern Heatmap (7×24)", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = FocusColors.TextPrimary)
                    StatusPill("${analytics.minutesSavedTotal}m saved", FocusColors.ShieldEmerald)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Streak: ${analytics.urgeSurvivalStreakDays} clean days • ${analytics.totalBlocked} total redirects • 100% local SQLite",
                    fontSize = 11.sp,
                    color = FocusColors.TextSecondary
                )
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        listOf("M", "T", "W", "T", "F", "S", "S").forEach { d ->
                            Text(
                                d,
                                style = TabularMonoStyle.copy(fontSize = 8.sp, color = FocusColors.TextMuted),
                                modifier = Modifier.height(11.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(92.dp)
                    ) {
                        val cols = 24
                        val rows = 7
                        val gap = 2.dp.toPx()
                        val cellW = (size.width - gap * (cols - 1)) / cols
                        val cellH = (size.height - gap * (rows - 1)) / rows
                        val maxVal = analytics.heatmap.maxCellCount.coerceAtLeast(1)
                        for (r in 0 until rows) {
                            for (c in 0 until cols) {
                                val count = analytics.heatmap.matrix[r][c]
                                val intensity = if (count == 0) 0f else (0.25f + 0.75f * (count.toFloat() / maxVal))
                                val cellColor = when {
                                    count == 0 -> Color(0xFF141B24)
                                    intensity > 0.72f -> FocusColors.TamperRed.copy(alpha = intensity)
                                    intensity > 0.45f -> FocusColors.StrictAmber.copy(alpha = intensity)
                                    else -> FocusColors.ShieldEmerald.copy(alpha = intensity)
                                }
                                drawRoundRect(
                                    color = cellColor,
                                    topLeft = Offset(c * (cellW + gap), r * (cellH + gap)),
                                    size = Size(cellW, cellH),
                                    cornerRadius = CornerRadius(2.dp.toPx())
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(modifier = Modifier.fillMaxWidth().padding(start = 14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("00:00", style = TabularMonoStyle.copy(fontSize = 9.sp, color = FocusColors.TextMuted))
                    Text("06:00", style = TabularMonoStyle.copy(fontSize = 9.sp, color = FocusColors.TextMuted))
                    Text("12:00", style = TabularMonoStyle.copy(fontSize = 9.sp, color = FocusColors.TextMuted))
                    Text("18:00", style = TabularMonoStyle.copy(fontSize = 9.sp, color = FocusColors.TextMuted))
                    Text("23:00", style = TabularMonoStyle.copy(fontSize = 9.sp, color = FocusColors.TextMuted))
                }
                Spacer(Modifier.height(6.dp))
                Text(analytics.peakSuggestion, fontSize = 11.sp, color = FocusColors.SurgicalCyan)
            }
        }
        item {
            // Safe Uninstall Card
            InstrumentCard(
                borderColor = if (canSafeUninstall) FocusColors.SurgicalCyan else FocusColors.Border
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Clean Safe Uninstall",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = FocusColors.TextPrimary
                    )
                    StatusPill(
                        if (canSafeUninstall) "READY" else "LOCKED",
                        if (canSafeUninstall) FocusColors.SurgicalCyan else FocusColors.TamperRed
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    if (canSafeUninstall) {
                        "1-tap removal: pauses Settings Guard → revokes Device Admin → launches Android's native uninstall confirmation."
                    } else {
                        "Locked while Strict Mode is armed. Complete any configured Safe Unlock path to enter Maintenance Mode first."
                    },
                    fontSize = 12.sp,
                    color = FocusColors.TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onSafeUninstall,
                    enabled = canSafeUninstall,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = FocusColors.TamperRed,
                        disabledContainerColor = FocusColors.SlateHover
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (canSafeUninstall) "Run Safe Uninstall Wizard" else "Enter Maintenance Mode to Uninstall",
                        color = if (canSafeUninstall) Color.White else FocusColors.TextMuted,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
            }
        }

        item {
            // Emergency Recovery Info Card
            InstrumentCard(borderColor = FocusColors.Border) {
                Text(
                    "Emergency Hardware-Level Failsafe",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = FocusColors.StrictAmber
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "You are never permanently locked out. If you lose your Recovery Key, either:\n• Boot Android into Safe Mode to disable Device Admin & uninstall normally, or\n• Run: adb uninstall com.focusscalpel.app",
                    style = TabularMonoStyle.copy(
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = FocusColors.TextSecondary
                    )
                )
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionHeader("Local Audit Feed (${filteredLogs.size})", FocusColors.ShieldEmerald)
                if (logs.isNotEmpty() && (!strictArmed || canSafeUninstall)) {
                    OutlinedButton(
                        onClick = onClearLogs,
                        border = BorderStroke(1.dp, FocusColors.Border)
                    ) {
                        Text("Clear", fontSize = 11.sp, color = FocusColors.TextSecondary)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LogFilter.entries.forEach { option ->
                    FilterChip(
                        selected = filter == option,
                        onClick = { filter = option },
                        label = { Text(option.label, fontSize = 11.sp) }
                    )
                }
            }
        }

        if (filteredLogs.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = FocusColors.ElevatedSlate,
                    border = BorderStroke(1.dp, FocusColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "No local events logged for this filter yet.",
                        fontSize = 12.sp,
                        color = FocusColors.TextMuted,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        } else {
            items(filteredLogs, key = { it.id }) { entry ->
                val accent = when (entry.type) {
                    AuditEventType.BLOCKED_FEED -> FocusColors.ShieldEmerald
                    AuditEventType.TAMPER_BLOCKED, AuditEventType.CLOCK_TAMPER -> FocusColors.TamperRed
                    AuditEventType.UNLOCK_EVENT -> FocusColors.StrictAmber
                    AuditEventType.SYSTEM -> FocusColors.SurgicalCyan
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = FocusColors.ElevatedSlate,
                    border = BorderStroke(1.dp, FocusColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .size(9.dp)
                                .background(accent, CircleShape)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    entry.target,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = FocusColors.TextPrimary
                                )
                                Text(
                                    formatter.format(Date(entry.timestampWallMs)),
                                    style = TabularMonoStyle.copy(
                                        fontSize = 10.sp,
                                        color = FocusColors.TextMuted
                                    )
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                entry.detail,
                                fontSize = 12.sp,
                                color = FocusColors.TextSecondary
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}
