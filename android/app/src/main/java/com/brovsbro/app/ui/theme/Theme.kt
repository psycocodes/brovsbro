package com.brovsbro.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

// Dynamic color is deliberately off: the app follows the design system, not the wallpaper.
private val LightColors = lightColorScheme(
    primary = Ink,
    onPrimary = Paper,
    secondary = Sunny,
    onSecondary = Ink,
    tertiary = Mint,
    error = Coral,
    background = Paper,
    surface = Paper,
)

private val DarkColors = darkColorScheme(
    primary = Sunny,
    onPrimary = Ink,
    secondary = Mint,
    onSecondary = Ink,
    tertiary = Sunny,
    error = Coral,
    background = Ink,
    surface = Ink,
)

@Composable
fun BroVsBroTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = BroVsBroTypography,
        content = content,
    )
}
