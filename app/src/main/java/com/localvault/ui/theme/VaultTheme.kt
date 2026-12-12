package com.localvault.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.localvault.data.settings.ThemeAccent
import com.localvault.data.settings.ThemeMode

internal fun ThemeAccent.swatch(): Color = Color(when (this) {
    ThemeAccent.GREEN -> 0xFF136A56
    ThemeAccent.INDIGO -> 0xFF4653B7
    ThemeAccent.VIOLET -> 0xFF7845AB
    ThemeAccent.AMBER -> 0xFF855400
    ThemeAccent.GRAPHITE -> 0xFF4C5664
})

@Composable
fun VaultTheme(mode: ThemeMode, accent: ThemeAccent, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val tint = accent.swatch()
    val ink = Color(0xFF191C2A)
    val night = Color(0xFF12141C)
    val paper = Color(0xFFF6F6FB)
    val colors = if (dark) darkColorScheme(
        primary = lerp(tint, Color.White, .64f), onPrimary = night,
        primaryContainer = lerp(night, tint, .46f), onPrimaryContainer = lerp(tint, Color.White, .85f),
        secondary = lerp(tint, Color.White, .73f), onSecondary = night,
        secondaryContainer = lerp(night, tint, .32f), onSecondaryContainer = Color(0xFFEEEAF4),
        background = night, onBackground = Color(0xFFF1EEF6),
        surface = night, onSurface = Color(0xFFF1EEF6),
        surfaceContainer = lerp(Color(0xFF23232C), tint, .12f),
        surfaceContainerLow = lerp(Color(0xFF1B1C24), tint, .09f),
        surfaceContainerHigh = lerp(Color(0xFF2D2D38), tint, .13f),
        onSurfaceVariant = Color(0xFFC7C5D0), outline = Color(0xFF9795A2),
        outlineVariant = Color(0xFF42414F),
    ) else lightColorScheme(
        primary = tint, onPrimary = Color.White,
        primaryContainer = lerp(tint, Color.White, .85f), onPrimaryContainer = lerp(ink, tint, .28f),
        secondary = lerp(tint, Color(0xFF484951), .44f), onSecondary = Color.White,
        secondaryContainer = lerp(tint, paper, .90f), onSecondaryContainer = ink,
        background = paper, onBackground = ink, surface = paper, onSurface = ink,
        surfaceContainer = lerp(paper, tint, .065f), surfaceContainerLow = Color.White,
        surfaceContainerHigh = lerp(paper, tint, .11f),
        onSurfaceVariant = Color(0xFF555564), outline = Color(0xFF777886),
        outlineVariant = Color(0xFFDADAE5),
    )
    MaterialTheme(colorScheme = colors, shapes = vaultShapes, content = content)
}
