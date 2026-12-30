package com.localvault.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy

internal class DialogAction(
    val label: String,
    val enabled: Boolean = true,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
internal fun VaultDialog(
    title: String,
    glyph: Glyph,
    dismiss: () -> Unit,
    confirm: DialogAction,
    description: String? = null,
    secondary: DialogAction? = DialogAction("取消", onClick = dismiss),
    extra: DialogAction? = null,
    busy: Boolean = false,
    alwaysSecure: Boolean = false,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val actions = listOfNotNull(extra, secondary, confirm)
    CaptureDialog(
        onDismissRequest = { if (!busy) dismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false,
            securePolicy = if (alwaysSecure) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit),
    ) {
        Surface(
            modifier = Modifier.widthIn(max = if (content == null) 336.dp else 396.dp).fillMaxWidth(.89f),
            shape = MaterialTheme.shapes.extraLarge,
            color = colors.surfaceContainer,
        ) {
            BoxWithConstraints(Modifier.padding(18.dp)) {
                val labelWidth = with(LocalDensity.current) { 16.sp.toDp() } * actions.maxOf { it.label.length }
                val stacked = actions.size >= 3 || (maxWidth - 10.dp * (actions.size - 1)) / actions.size < labelWidth + 16.dp
                // On very short windows let the entire dialog scroll instead of hiding the header.
                val short = maxHeight < (if (stacked) 60.dp * actions.size else 60.dp) + 116.dp
                val scroll = Modifier.verticalScroll(rememberScrollState())
                Column(if (short) scroll else Modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(
                        if (short) Modifier else Modifier.weight(1f, fill = false).then(scroll),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (content != null) {
                                Surface(modifier = Modifier.size(42.dp), shape = CircleShape,
                                    color = colors.primaryContainer, contentColor = colors.primary) {
                                    Box(contentAlignment = Alignment.Center) { VaultIcon(glyph, modifier = Modifier.size(23.dp)) }
                                }
                            }
                            Text(title, Modifier.semantics { heading() }, textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 18.sp, fontWeight = FontWeight.SemiBold, lineBreak = LineBreak.Heading,
                                ))
                            if (description != null) Text(description, style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
                        }
                        content?.invoke(this)
                    }
                    if (stacked) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOfNotNull(confirm, extra, secondary).forEach {
                                ActionButton(it, it === confirm, busy, Modifier.fillMaxWidth())
                            }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            actions.forEach { ActionButton(it, it === confirm, busy, Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionButton(action: DialogAction, primary: Boolean, busy: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val palette = when {
        primary && action.destructive -> ButtonDefaults.buttonColors(
            androidx.compose.ui.graphics.Color(0xFFD3272E), colors.onError)
        primary -> ButtonDefaults.buttonColors()
        action.destructive -> ButtonDefaults.buttonColors(colors.error.copy(alpha = .09f), colors.error)
        else -> ButtonDefaults.buttonColors(colors.surfaceContainerHigh, colors.onSurface)
    }
    Button(
        onClick = action.onClick,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = !busy && action.enabled,
        shape = CircleShape,
        colors = palette,
        contentPadding = PaddingValues(8.dp),
    ) { Text(action.label, fontSize = 16.sp, fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium) }
}
