package com.cutflow.studio.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgDark = Color(0xFF0A0A0D)
val SurfaceDark = Color(0xFF14151C)
val SurfaceElevated = Color(0xFF1E202A)
val BorderSubtle = Color(0xFF2B2E3C)
val AccentTeal = Color(0xFF00E5CC)
val AccentTealDim = Color(0xFF00B8A3)
val AccentPink = Color(0xFFFF3B6B)
val AccentPurple = Color(0xFF8B5CF6)
val AccentAmber = Color(0xFFFFB020)
val TextPrimary = Color(0xFFF5F6FA)
val TextSecondary = Color(0xFF9AA0B4)
val TextMuted = Color(0xFF6B7085)

private val CutFlowColorScheme = darkColorScheme(
    primary = AccentTeal,
    onPrimary = Color(0xFF041A17),
    secondary = AccentPink,
    onSecondary = Color.White,
    tertiary = AccentPurple,
    background = BgDark,
    onBackground = TextPrimary,
    surface = SurfaceDark,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = BorderSubtle
)

@Composable
fun CutFlowTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CutFlowColorScheme,
        content = content
    )
}
