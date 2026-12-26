package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val CadenceDarkColorScheme = darkColorScheme(
    primary = MintGlow,
    onPrimary = ObsidianBase,
    primaryContainer = SlateHigher,
    onPrimaryContainer = MintGlow,
    secondary = PeriwinkleAccent,
    onSecondary = ObsidianBase,
    secondaryContainer = SlateElevated,
    onSecondaryContainer = TextPrimary,
    tertiary = AmberGold,
    onTertiary = ObsidianBase,
    tertiaryContainer = SlateElevated,
    onTertiaryContainer = AmberGold,
    background = ObsidianBase,
    onBackground = TextPrimary,
    surface = CharcoalCanvas,
    onSurface = TextPrimary,
    surfaceVariant = SlateSurface,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBase,
    surfaceContainerLow = CharcoalCanvas,
    surfaceContainer = SlateSurface,
    surfaceContainerHigh = SlateElevated,
    surfaceContainerHighest = SlateHigher,
    error = CoralMiss,
    onError = ObsidianBase,
    outline = SlateHigher,
    outlineVariant = SlateElevated,
)

private val CadenceShapes = Shapes(
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = CadenceDarkColorScheme,
        typography = AppTypography,
        shapes = CadenceShapes,
        content = content,
    )
}
