package com.localvault.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PasswordLengthSlider(length: Int, change: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val dragged by interaction.collectIsDraggedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val size by animateFloatAsState(
        if (pressed || dragged || focused) 1.18f else 1f, spring(.72f, 650f), label = "thumbSize",
    )
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text("密码长度", style = MaterialTheme.typography.titleMedium)
            Text("$length 位", style = MaterialTheme.typography.titleMedium,
                color = colors.primary, fontWeight = FontWeight.Bold)
        }
        // Keep native discrete values for keys and TalkBack. Only the painted rail is continuous.
        Slider(
            value = length.toFloat(), onValueChange = { change(it.roundToInt()) },
            valueRange = 8f..64f, steps = 55, interactionSource = interaction,
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = "密码长度"
                stateDescription = "$length 位"
            },
            thumb = {
                Box(Modifier.size(27.dp).graphicsLayer { scaleX = size; scaleY = size }
                    .shadow(4.dp, CircleShape)
                    .background(Brush.verticalGradient(listOf(
                        lerp(colors.primary, Color.White, .36f), colors.primary,
                    )), CircleShape)
                    .border(2.dp, colors.surfaceContainerLow, CircleShape),
                    contentAlignment = Alignment.Center) {
                    Spacer(Modifier.size(7.dp).background(colors.onPrimary, CircleShape))
                }
            },
            track = { state ->
                Canvas(Modifier.fillMaxWidth().height(9.dp)) {
                    val start = if (layoutDirection == LayoutDirection.Ltr) 0f else this.size.width
                    val end = this.size.width - start
                    val from = Offset(start, center.y)
                    val fraction = (state.value - 8f) / 56f
                    drawLine(colors.surfaceContainerHigh, from, Offset(end, center.y), this.size.height, StrokeCap.Round)
                    drawLine(colors.primary, from, Offset(start + fraction * (end - start), center.y),
                        this.size.height, StrokeCap.Round)
                }
            },
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("8", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            Text("64", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        }
    }
}
