package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ClarityDarkColorScheme = darkColorScheme(
    primary = OpticalCyan,
    onPrimary = StudioObsidian,
    primaryContainer = OpticalCyanContainer,
    onPrimaryContainer = OnOpticalCyanContainer,
    secondary = IdentityEmerald,
    onSecondary = StudioObsidian,
    secondaryContainer = IdentityEmeraldContainer,
    onSecondaryContainer = OnIdentityEmeraldContainer,
    tertiary = ResolutionAmber,
    onTertiary = StudioObsidian,
    tertiaryContainer = ResolutionAmberContainer,
    onTertiaryContainer = ResolutionAmber,
    background = StudioObsidian,
    onBackground = StudioTextPrimary,
    surface = StudioSurface,
    onSurface = StudioTextPrimary,
    surfaceVariant = StudioSurfaceElevated,
    onSurfaceVariant = StudioTextSecondary,
    surfaceContainerLowest = StudioObsidian,
    surfaceContainerLow = StudioSurface,
    surfaceContainer = StudioSurfaceElevated,
    surfaceContainerHigh = StudioSurfaceHigh,
    surfaceContainerHighest = StudioSurfaceHigh,
    outline = StudioOutline,
    outlineVariant = StudioOutlineVariant,
    error = StudioError,
    onError = StudioObsidian,
    errorContainer = StudioErrorContainer,
    onErrorContainer = OnStudioErrorContainer,
)

private val ClarityShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun ClarityHDTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ClarityDarkColorScheme,
        typography = ClarityTypography,
        shapes = ClarityShapes,
        content = content
    )
}
