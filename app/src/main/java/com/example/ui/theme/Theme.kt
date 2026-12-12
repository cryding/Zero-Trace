package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

private val ColorOutlineSubtle = HairlineBorder.copy(alpha = 0.55f)

private val ZeroTraceDarkColorScheme = darkColorScheme(
    primary = CyberEmerald,
    onPrimary = ObsidianVoid,
    primaryContainer = CyberEmeraldDark,
    onPrimaryContainer = CyberEmerald,
    secondary = DirectCyan,
    onSecondary = ObsidianVoid,
    secondaryContainer = DirectCyanDark,
    onSecondaryContainer = DirectCyan,
    tertiary = CautionAmber,
    onTertiary = ObsidianVoid,
    tertiaryContainer = CautionAmberDark,
    onTertiaryContainer = CautionAmber,
    error = AlertCrimson,
    onError = InkPrimary,
    errorContainer = AlertCrimsonDark,
    onErrorContainer = AlertCrimson,
    background = ObsidianVoid,
    onBackground = InkPrimary,
    surface = ObsidianSurface,
    onSurface = InkPrimary,
    surfaceVariant = ObsidianElevated,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = ObsidianVoid,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianElevated,
    surfaceContainerHigh = ObsidianContainerHigh,
    outline = HairlineBorder,
    outlineVariant = ColorOutlineSubtle
)

val ZeroTraceShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun ZeroTraceTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ZeroTraceDarkColorScheme,
        typography = Typography,
        shapes = ZeroTraceShapes,
        content = content
    )
}
