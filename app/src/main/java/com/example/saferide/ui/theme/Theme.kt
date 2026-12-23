package com.example.saferide.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val SafeRideLightColorScheme = lightColorScheme(
    primary = SafeRideNavy,
    onPrimary = Color.White,
    primaryContainer = SafeRideDarkNavy,
    onPrimaryContainer = Color.White,
    secondary = SafeRideGold,
    onSecondary = SafeRideDarkNavy,
    secondaryContainer = SafeRideGoldSoft,
    onSecondaryContainer = SafeRideDarkNavy,
    tertiary = SafeRideSecondaryText,
    onTertiary = Color.White,
    background = SafeRideBackground,
    onBackground = SafeRideDarkNavy,
    surface = SafeRideSurface,
    onSurface = SafeRideDarkNavy,
    surfaceVariant = SafeRideSurfaceVariant,
    onSurfaceVariant = SafeRideSecondaryText,
    outline = SafeRideOutline,
    error = SafeRideError,
    onError = Color.White,
    errorContainer = SafeRideErrorContainer,
    onErrorContainer = SafeRideError
)

private val SafeRideDarkColorScheme = darkColorScheme(
    primary = SafeRideGold,
    onPrimary = SafeRideDarkNavy,
    primaryContainer = SafeRideNavy,
    onPrimaryContainer = Color.White,
    secondary = SafeRideGold,
    onSecondary = SafeRideDarkNavy,
    secondaryContainer = SafeRideNavy,
    onSecondaryContainer = SafeRideGold,
    tertiary = SafeRideSecondaryText,
    onTertiary = Color.White,
    background = SafeRideDarkNavy,
    onBackground = SafeRideBackground,
    surface = SafeRideNavy,
    onSurface = Color.White,
    surfaceVariant = Color(0xFF23456B),
    onSurfaceVariant = Color(0xFFB7C5D8),
    outline = Color(0xFF34567D),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005)
)

/**
 * Applies SafeRide's consistent Navy, Dark Navy, Gold, and soft light-blue branding.
 * Dynamic system wallpaper colors are disabled by default so the brand palette remains intact.
 */
@Composable
fun SafeRideTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) SafeRideDarkColorScheme else SafeRideLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
