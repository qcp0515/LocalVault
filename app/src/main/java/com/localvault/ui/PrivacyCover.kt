package com.localvault.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp

// Only a tab index enters this layer. Never capture pixels, labels or record counts.
@Composable
internal fun PrivacyCover(tab: Int) {
    val colors = MaterialTheme.colorScheme
    val glass = if (subNight) Color(0xFF121E31) else Color(0xFFDDE6F4)
    val accent = when (tab) {
        1 -> Color(0xFF598AC7)
        2 -> Color(0xFF42B299)
        else -> Color(0xFF4F79C4)
    }
    Box(Modifier.fillMaxSize().background(glass).clearAndSetSemantics {},
        contentAlignment = Alignment.Center) {
        // Prior to API 31 blur is ignored, so even the unblurred shapes are anonymous.
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize().blur(24.dp)
            .padding(horizontal = 18.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Spacer(Modifier.fillMaxWidth(.27f).height(32.dp).background(colors.onSurface.copy(.16f), CircleShape))
            if (tab != 3) Spacer(Modifier.fillMaxWidth().height(210.dp).background(
                Brush.linearGradient(listOf(accent.copy(.48f), colors.primary.copy(.12f))), MaterialTheme.shapes.extraLarge))
            repeat(6) {
                Row(Modifier.fillMaxWidth().height(72.dp).background(colors.surfaceContainer.copy(.8f),
                    MaterialTheme.shapes.medium).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.size(38.dp).background(accent.copy(.22f), MaterialTheme.shapes.small))
                    Spacer(Modifier.width(16.dp))
                    Spacer(Modifier.fillMaxWidth(.46f).height(16.dp).background(colors.onSurface.copy(.15f), CircleShape))
                }
            }
        }
        Box(Modifier.size(84.dp).background(colors.surfaceContainer.copy(.86f), MaterialTheme.shapes.extraLarge),
            contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalContentColor provides colors.primary) {
                VaultIcon(Glyph.LOCK, modifier = Modifier.size(38.dp))
            }
        }
    }
}
