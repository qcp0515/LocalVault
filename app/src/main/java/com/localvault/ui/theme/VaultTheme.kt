package com.localvault.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.localvault.data.settings.ThemeAccent
import com.localvault.data.settings.ThemeMode

// Retain the persisted 1.x preference for upgrade compatibility. It does not tint the interface.
internal fun ThemeAccent.swatch(): Color = Color(0xFF007AFF)

private val darkPalette = darkColorScheme(
    primary = Color(0xFF1682F8), onPrimary = Color.White,
    primaryContainer = Color(0xFF102842), onPrimaryContainer = Color(0xFF9BD0FF),
    secondary = Color(0xFF69B8FF), onSecondary = Color.White,
    secondaryContainer = Color(0xFF313134), onSecondaryContainer = Color.White,
    background = Color.Black, onBackground = Color.White,
    surface = Color.Black, onSurface = Color.White, surfaceTint = Color.Transparent,
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF1C1C1E),
    surfaceContainer = Color(0xFF1C1C1E), surfaceContainerHigh = Color(0xFF2C2C2E),
    surfaceContainerHighest = Color(0xFF38383A), surfaceVariant = Color(0xFF2C2C2E),
    onSurfaceVariant = Color(0xFFAEAEB2), outline = Color(0xFF858589),
    outlineVariant = Color(0xFF38383A),
    error = Color(0xFFFF615A), onError = Color.White,
)

private val ink = Color(0xFF111113)
private val paper = Color(0xFFF2F2F7)
private val lightPalette = lightColorScheme(
    primary = Color(0xFF006FE8), onPrimary = Color.White,
    primaryContainer = Color(0xFFE2F0FF), onPrimaryContainer = Color(0xFF004EAA),
    secondary = Color(0xFF075FBA), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE7E7EC), onSecondaryContainer = ink,
    background = paper, onBackground = ink, surface = paper, onSurface = ink,
    surfaceTint = Color.Transparent, surfaceContainerLowest = Color.White,
    surfaceContainer = Color.White, surfaceContainerLow = Color.White,
    surfaceContainerHigh = Color(0xFFEDEDF2), surfaceContainerHighest = Color(0xFFE4E4EA),
    surfaceVariant = Color(0xFFEDEDF2), onSurfaceVariant = Color(0xFF696970),
    outline = Color(0xFF85858B), outlineVariant = Color(0xFFDDDDE2),
    error = Color(0xFFD92622), onError = Color.White,
)

@Composable
@Suppress("UNUSED_PARAMETER")
fun VaultTheme(mode: ThemeMode, accent: ThemeAccent, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    MaterialTheme(colorScheme = if (dark) darkPalette else lightPalette, shapes = vaultShapes, content = content)
}
