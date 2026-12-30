package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import com.example.data.model.ThemePreference
import com.example.data.model.UiLanguage

private val LightColors = lightColorScheme(
    primary = IndigoInk,
    onPrimary = ParchmentBg,
    primaryContainer = IndigoInkContainer,
    onPrimaryContainer = OnIndigoInkContainer,
    secondary = OchreGold,
    onSecondary = ParchmentBg,
    secondaryContainer = OchreGoldContainer,
    onSecondaryContainer = OnOchreGoldContainer,
    tertiary = SlateTeal,
    onTertiary = ParchmentBg,
    tertiaryContainer = SlateTealContainer,
    onTertiaryContainer = OnSlateTealContainer,
    background = ParchmentBg,
    onBackground = InkText,
    surface = ParchmentSurface,
    onSurface = InkText,
    surfaceVariant = ParchmentSurfaceLow,
    onSurfaceVariant = InkTextMuted,
    surfaceContainerLow = ParchmentSurfaceLow,
    surfaceContainerHigh = ParchmentSurfaceHigh,
    outline = ParchmentOutline,
    outlineVariant = ParchmentOutline,
    error = ErrorLight
)

private val DarkColors = darkColorScheme(
    primary = DarkIndigoPrimary,
    onPrimary = DarkIndigoOnPrimary,
    primaryContainer = DarkIndigoContainer,
    onPrimaryContainer = DarkIndigoOnContainer,
    secondary = DarkGoldSecondary,
    onSecondary = DarkGoldOnSecondary,
    secondaryContainer = DarkGoldContainer,
    onSecondaryContainer = DarkGoldOnContainer,
    tertiary = DarkTealTertiary,
    onTertiary = NightBg,
    tertiaryContainer = DarkTealContainer,
    onTertiaryContainer = NightText,
    background = NightBg,
    onBackground = NightText,
    surface = NightSurface,
    onSurface = NightText,
    surfaceVariant = NightSurfaceLow,
    onSurfaceVariant = NightTextMuted,
    surfaceContainerLow = NightSurfaceLow,
    surfaceContainerHigh = NightSurfaceHigh,
    outline = NightOutline,
    outlineVariant = NightOutline,
    error = ErrorDark
)

val LocalTextScale = staticCompositionLocalOf { 1.0f }

@Composable
fun OldUyghurDictionaryTheme(
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    uiLanguage: UiLanguage = UiLanguage.PERSIAN,
    textScale: Float = 1.0f,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themePreference) {
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
    }
    val colors = if (darkTheme) DarkColors else LightColors
    val typography = buildAppTypography(
        isPersian = uiLanguage == UiLanguage.PERSIAN,
        scale = textScale
    )

    CompositionLocalProvider(LocalTextScale provides textScale) {
        MaterialTheme(
            colorScheme = colors,
            typography = typography,
            content = content
        )
    }
}
