package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val DarkColors = darkColorScheme(
    primary = SignalTealLight,
    onPrimary = OnSignalTealDark,
    primaryContainer = SignalTealContainerDark,
    onPrimaryContainer = OnSignalTealContainerDark,
    secondary = SlateBlueLight,
    onSecondary = OnSlateBlueDark,
    secondaryContainer = SlateBlueContainerDark,
    onSecondaryContainer = OnSlateBlueContainerDark,
    tertiary = AmberSignalDark,
    onTertiary = OnAmberSignalDark,
    tertiaryContainer = AmberContainerDark,
    onTertiaryContainer = OnAmberContainerDark,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLow = DarkSurfaceContainerLow,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant
)

private val LightColors = lightColorScheme(
    primary = SignalTealPrimary,
    onPrimary = OnSignalTealLight,
    primaryContainer = SignalTealContainerLight,
    onPrimaryContainer = OnSignalTealContainerLight,
    secondary = SlateBluePrimary,
    onSecondary = OnSlateBlueLight,
    secondaryContainer = SlateBlueContainerLight,
    onSecondaryContainer = OnSlateBlueContainerLight,
    tertiary = AmberSignalLight,
    onTertiary = OnAmberSignalLight,
    tertiaryContainer = AmberContainerLight,
    onTertiaryContainer = OnAmberContainerLight,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLow = LightSurfaceContainerLow,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant
)

@Composable
fun W8GGScannerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
