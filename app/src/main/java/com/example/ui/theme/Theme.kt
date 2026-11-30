package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = BrightSilver,
    onPrimary = PureBlack,
    primaryContainer = ElevateGrey,
    onPrimaryContainer = HighContrastWhite,
    secondary = CoolGreyText,
    onSecondary = PureBlack,
    tertiary = WarningAmber,
    background = PureBlack,
    onBackground = HighContrastWhite,
    surface = CharcoalGrey,
    onSurface = HighContrastWhite,
    surfaceVariant = ElevateGrey,
    onSurfaceVariant = CoolGreyText,
    error = ErrorDarkRed,
    onError = Color.White,
    outline = BorderGrey
)

private val LightColorScheme = lightColorScheme(
    primary = CharcoalGrey,
    onPrimary = Color.White,
    secondary = CoolGreyText,
    background = Color(0xFFF4F4F5),
    onBackground = PureBlack,
    surface = Color.White,
    onSurface = PureBlack,
    surfaceVariant = Color(0xFFE4E4E7),
    onSurfaceVariant = Color(0xFF52525B),
    outline = Color(0xFFD4D4D8)
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true, // Force Dark Theme by default for a tech black/grey ROM customizer vibe!
    dynamicColor: Boolean = false, // Keep consistent cyber theme
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
