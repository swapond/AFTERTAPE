package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val AftertapeDarkColorScheme = darkColorScheme(
    primary = AftertapeAccent,
    onPrimary = AftertapeBackground,
    primaryContainer = AftertapeSurfaceRaised,
    onPrimaryContainer = AftertapePrimaryText,
    secondary = AftertapeSecondaryText,
    onSecondary = AftertapeBackground,
    secondaryContainer = AftertapeSurface,
    onSecondaryContainer = AftertapePrimaryText,
    tertiary = AftertapeRecordingRed,
    onTertiary = AftertapePrimaryText,
    background = AftertapeBackground,
    onBackground = AftertapePrimaryText,
    surface = AftertapeSurface,
    onSurface = AftertapePrimaryText,
    surfaceVariant = AftertapeSurfaceRaised,
    onSurfaceVariant = AftertapeSecondaryText,
    outline = AftertapeBorder,
    outlineVariant = AftertapeBorder,
    error = AftertapeRecordingRed,
    onError = AftertapePrimaryText,
)

private val AftertapeShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(10.dp),
    extraLarge = RoundedCornerShape(16.dp),
)

object AftertapeDimens {
    val SpaceXs = 4.dp
    val SpaceSm = 8.dp
    val SpaceMd = 12.dp
    val SpaceLg = 16.dp
    val SpaceXl = 24.dp
    val SpaceXxl = 32.dp
    val Hairline = 1.dp
    val TouchTarget = 48.dp
}

@Composable
fun AftertapeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AftertapeDarkColorScheme,
        typography = AftertapeTypography,
        shapes = AftertapeShapes,
        content = content,
    )
}
