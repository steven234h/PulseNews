package com.pulse.news.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val PulseRed = Color(0xFFF85959)
val PulseRedDark = Color(0xFFD9383A)
val PulseRedSoft = Color(0xFFFFECEC)
val PulseSurfaceLight = Color(0xFFF6F7F9)
val PulseCardLight = Color(0xFFFFFFFF)
val PulseDividerLight = Color(0xFFECEEF2)
val PulseTextPrimaryLight = Color(0xFF1A1C1E)
val PulseTextSecondaryLight = Color(0xFF6B7280)

private val LightColors = lightColorScheme(
    primary = PulseRed,
    onPrimary = Color.White,
    primaryContainer = PulseRedSoft,
    onPrimaryContainer = PulseRedDark,
    secondary = Color(0xFF2563EB),
    background = PulseSurfaceLight,
    onBackground = PulseTextPrimaryLight,
    surface = PulseCardLight,
    onSurface = PulseTextPrimaryLight,
    surfaceVariant = Color(0xFFF1F3F6),
    onSurfaceVariant = PulseTextSecondaryLight,
    outlineVariant = PulseDividerLight
)

private val DarkColors = darkColorScheme(
    primary = PulseRed,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF4A1919),
    onPrimaryContainer = Color(0xFFFFB4B4),
    secondary = Color(0xFF60A5FA),
    background = Color(0xFF101214),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF1A1D21),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF24282E),
    onSurfaceVariant = Color(0xFF94A3B8),
    outlineVariant = Color(0xFF2C3138)
)

private val PulseTypography = Typography(
    titleLarge = TextStyle(
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 28.sp
    ),
    titleMedium = TextStyle(
        fontSize = 17.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 24.sp
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 14.sp
    )
)

@Composable
fun PulseNewsTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = PulseTypography,
        content = content
    )
}
