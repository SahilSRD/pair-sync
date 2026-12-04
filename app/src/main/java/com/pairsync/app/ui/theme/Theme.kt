package com.pairsync.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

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
    primaryContainer = PetalPrimaryContainer,
    onPrimaryContainer = PetalOnPrimaryContainer,
    secondary = PetalSecondary,
    onSecondary = PetalOnSecondary,
    secondaryContainer = PetalSecondaryContainer,
    onSecondaryContainer = PetalOnSecondaryContainer,
    tertiary = PetalSms,
    background = LightBackground,
    onBackground = PetalOnBackground,
    surface = LightSurface,
    onSurface = PetalOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = PetalOnSurfaceVariant,
    outline = PetalOutline,
    error = PetalError,
    onError = PetalOnPrimary,
    errorContainer = PetalPrimaryContainer,
    onErrorContainer = PetalOnPrimaryContainer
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
