package com.pairsync.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = PetalPrimary,
    onPrimary = PetalOnPrimary,
    primaryContainer = PetalPrimaryContainer,
    onPrimaryContainer = PetalOnPrimaryContainer,
    secondary = PetalSecondary,
    onSecondary = PetalOnSecondary,
    secondaryContainer = PetalSecondaryContainer,
    onSecondaryContainer = PetalOnSecondaryContainer,
    tertiary = PetalSms,
    background = PetalBackground,
    onBackground = PetalOnBackground,
    surface = PetalSurface,
    onSurface = PetalOnSurface,
    surfaceVariant = PetalSurfaceVariant,
    onSurfaceVariant = PetalOnSurfaceVariant,
    outline = PetalOutline,
    outlineVariant = PetalOutlineVariant,
    error = PetalError,
    onError = PetalOnPrimary,
    errorContainer = PetalPrimaryContainer,
    onErrorContainer = PetalOnPrimaryContainer
)

private val LightColors = lightColorScheme(
    primary = PetalPrimary,
    onPrimary = PetalOnPrimary,
    primaryContainer = Color(0xFFFFE4E6),
    onPrimaryContainer = Color(0xFF4C1124),
    secondary = PetalRoseDeep,
    onSecondary = PetalOnPrimary,
    secondaryContainer = Color(0xFFFCE7F3),
    onSecondaryContainer = Color(0xFF4C1124),
    tertiary = PetalSms,
    background = LightBackground,
    onBackground = Color(0xFF1F1423),
    surface = LightSurface,
    onSurface = Color(0xFF1F1423),
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = Color(0xFF6B4F61),
    outline = Color(0xFFD5BECA),
    outlineVariant = Color(0xFFE9DCE3),
    error = Color(0xFFDC2626),
    onError = PetalOnPrimary,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D)
)

/**
 * PairSync is dark mode first: the dark scheme is used by default. Callers can opt into the
 * light scheme explicitly.
 */
@Composable
fun PairSyncTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = PairSyncTypography,
        content = content
    )
}
