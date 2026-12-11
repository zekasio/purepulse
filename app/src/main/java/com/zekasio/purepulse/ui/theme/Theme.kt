package com.zekasio.purepulse.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgObsidian = Color(0xFF090B10)
val SurfaceCard = Color(0xFF121620)
val SurfaceElevated = Color(0xFF1A202E)
val PulseCrimson = Color(0xFFFF3B5C)
val PulseCoral = Color(0xFFFF6B81)
val HrvTeal = Color(0xFF2DD4BF)
val CalmBlue = Color(0xFF60A5FA)
val WarnAmber = Color(0xFFFBBF24)
val TextPrimary = Color(0xFFF3F4F6)
val TextSecondary = Color(0xFF9CA3AF)
val BorderSubtle = Color(0xFF232A3B)

private val DarkScheme = darkColorScheme(
    primary = PulseCrimson,
    onPrimary = Color.White,
    secondary = HrvTeal,
    onSecondary = Color(0xFF062622),
    tertiary = CalmBlue,
    background = BgObsidian,
    onBackground = TextPrimary,
    surface = SurfaceCard,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = BorderSubtle
)

@Composable
fun PurePulseTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkScheme,
        content = content
    )
}
