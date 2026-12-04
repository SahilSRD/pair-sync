package com.pairsync.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val DarkColors = darkColorScheme(
    primary = PairSyncPurple,
    onPrimary = androidx.compose.ui.graphics.Color.White,
    primaryContainer = PairSyncPurpleDark,
    onPrimaryContainer = androidx.compose.ui.graphics.Color.White,
    secondary = PairSyncTeal,
    onSecondary = androidx.compose.ui.graphics.Color(0xFF00201A),
    secondaryContainer = PairSyncTealDark,
    onSecondaryContainer = androidx.compose.ui.graphics.Color.White,
    tertiary = SmsViolet,
    background = DarkBackground,
    onBackground = androidx.compose.ui.graphics.Color(0xFFE7EAF2),
    surface = DarkSurface,
    onSurface = androidx.compose.ui.graphics.Color(0xFFE7EAF2),
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFFA9B2C5),
    outline = DarkOutline,
    outlineVariant = androidx.compose.ui.graphics.Color(0xFF232A38),
    error = ErrorRed,
    onError = androidx.compose.ui.graphics.Color.White,
    errorContainer = androidx.compose.ui.graphics.Color(0xFF5A1C25),
    onErrorContainer = androidx.compose.ui.graphics.Color(0xFFFFD9DC)
)

private val LightColors = lightColorScheme(
    primary = PairSyncPurpleDark,
    onPrimary = androidx.compose.ui.graphics.Color.White,
    primaryContainer = androidx.compose.ui.graphics.Color(0xFFE6DEFF),
    onPrimaryContainer = PairSyncPurpleDark,
    secondary = PairSyncTealDark,
    onSecondary = androidx.compose.ui.graphics.Color.White,
    secondaryContainer = androidx.compose.ui.graphics.Color(0xFFBCF5E9),
    onSecondaryContainer = androidx.compose.ui.graphics.Color(0xFF00201A),
    tertiary = androidx.compose.ui.graphics.Color(0xFF6B4EA8),
    background = LightBackground,
    onBackground = androidx.compose.ui.graphics.Color(0xFF15171F),
    surface = LightSurface,
    onSurface = androidx.compose.ui.graphics.Color(0xFF15171F),
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFF46464F),
    outline = androidx.compose.ui.graphics.Color(0xFF757680),
    error = androidx.compose.ui.graphics.Color(0xFFBA1A1A),
    onError = androidx.compose.ui.graphics.Color.White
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
