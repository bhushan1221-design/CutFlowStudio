package com.cutflow.studio.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Authentic CapCut OLED Pitch-Black Palette
val BgDark = Color(0xFF000000)
val SurfaceDark = Color(0xFF141416)
val SurfaceElevated = Color(0xFF1F1F23)
val BorderSubtle = Color(0xFF2C2C30)
val AccentTeal = Color(0xFF00D6F0)      // CapCut signature cyan
val AccentTealDim = Color(0xFF00B4CC)
val AccentPink = Color(0xFFFF375F)
val AccentPurple = Color(0xFFBF5AF2)
val AccentAmber = Color(0xFFFF9F0A)
val TextPrimary = Color(0xFFFFFFFF)
val TextSecondary = Color(0xFFB0B0B8)
val TextMuted = Color(0xFF707078)

val CapCutCyanStart = Color(0xFF00D4FF)
val CapCutCyanEnd = Color(0xFF2CE8D8)

private val CutFlowColorScheme = darkColorScheme(
    primary = AccentTeal,
    onPrimary = Color(0xFF000000),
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
