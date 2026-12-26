package com.focusscalpel.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object FocusColors {
    val OledBlack = Color(0xFF07090C)
    val ElevatedSlate = Color(0xFF11161D)
    val SlateHover = Color(0xFF18202B)
    val Border = Color(0xFF1F2A38)
    val ShieldEmerald = Color(0xFF00E676)
    val SurgicalCyan = Color(0xFF00E5FF)
    val StrictAmber = Color(0xFFFFB300)
    val TamperRed = Color(0xFFFF3D57)
    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)
}

private val FocusColorScheme = darkColorScheme(
    primary = FocusColors.ShieldEmerald,
    onPrimary = FocusColors.OledBlack,
    secondary = FocusColors.SurgicalCyan,
    onSecondary = FocusColors.OledBlack,
    tertiary = FocusColors.StrictAmber,
    onTertiary = FocusColors.OledBlack,
    error = FocusColors.TamperRed,
    onError = Color.White,
    background = FocusColors.OledBlack,
    onBackground = FocusColors.TextPrimary,
    surface = FocusColors.ElevatedSlate,
    onSurface = FocusColors.TextPrimary,
    surfaceVariant = FocusColors.SlateHover,
    onSurfaceVariant = FocusColors.TextSecondary,
    outline = FocusColors.Border
)

val TabularMonoStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontFeatureSettings = "tnum"
)

private val FocusTypography = Typography(
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        color = FocusColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        color = FocusColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = FocusColors.TextSecondary
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.5.sp,
        color = FocusColors.TextSecondary
    )
)

@Composable
fun FocusScalpelTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = FocusColorScheme,
        typography = FocusTypography,
        content = content
    )
}
