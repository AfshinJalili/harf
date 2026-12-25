package com.afshinjalili.harf.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import com.afshinjalili.harf.settings.ThemeMode

/**
 * Harf's theme: Ink, Paper, and Firuzeh in light and dark, Vazirmatn variable typography, and
 * shapes, all generated from `mobile/design/tokens/tokens.json` (`DesignTokens.kt`).
 *
 * Material roles come from [MaterialTheme]; Harf's own colours (the Bubble, the Card, the brand
 * palette) from [HarfTheme.colors]. Spacing, sizes, elevation, shapes, opacity and motion come
 * from HarfSpacing, HarfSize, HarfElevation, HarfShape, HarfOpacity, HarfDuration and HarfEasing.
 */
@Composable
fun HarfTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val harfColors = if (darkTheme) DarkHarfColors else LightHarfColors
    CompositionLocalProvider(LocalHarfColors provides harfColors) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
            typography = HarfTypography,
            shapes = HarfShapes,
            content = content,
        )
    }
}

@Composable
fun HarfTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    HarfTheme(darkTheme = dark, content = content)
}

object HarfTheme {
    /** Harf's colours outside the Material 3 roles, for the current light or dark theme. */
    val colors: HarfColors
        @Composable @ReadOnlyComposable
        get() = LocalHarfColors.current
}

private val LocalHarfColors = staticCompositionLocalOf { LightHarfColors }
