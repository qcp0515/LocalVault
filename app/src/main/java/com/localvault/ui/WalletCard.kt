package com.localvault.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localvault.ui.theme.ContinuousCorners

@Immutable
internal data class WalletCard(
    val id: String,
    val name: String,
    val subtitle: String,
    val leftLabel: String,
    val leftValue: String,
    val rightLabel: String,
    val rightValue: String,
    val color: Color,
) {
    override fun toString() = "WalletCard(REDACTED)"
}

// These are the approved prototype gradients for the corresponding catalogue swatches.
// New, imported and user-defined colours use the luminance-based ramp below.
private fun cardBrush(base: Color, dark: Boolean, document: Boolean): Brush {
    val source = base.copy(alpha = 1f)
    fun ramp(a: Long, b: Long, c: Long) =
        Brush.linearGradient(0f to Color(a), .61f to Color(b), 1f to Color(c))
    if (!document) when (source) {
        Color(0xFF00BC69) -> return ramp(0xFF008F43, 0xFF00B967, 0xFF61DA9D)
        Color(0xFF117C87) -> return ramp(0xFF004152, 0xFF008997, 0xFF46C3CB)
        Color(0xFF386AC1), Color(0xFF386DC6) -> return ramp(0xFF163770, 0xFF275492, 0xFF547ACE)
        Color(0xFF494850), Color(0xFF464953) -> return ramp(0xFF141616, 0xFF454646, 0xFF777879)
        Color(0xFFCB1333) -> return ramp(0xFF77000E, 0xFFC12135, 0xFFE85567)
        Color(0xFF51428D) -> return ramp(0xFF252539, 0xFF52468B, 0xFF9588DC)
        Color(0xFF00BC67) -> return ramp(0xFF007D36, 0xFF06AD57, 0xFF5EE39E)
        Color(0xFF333439) -> return ramp(0xFF232328, 0xFF34364A, 0xFF777879)
        Color(0xFF2185EF) -> return ramp(0xFF1061AE, 0xFF1280E4, 0xFF65C2FF)
    }
    val light = source.luminance()
    val amount = when {
        light > .55f -> .46f
        light > .35f -> .21f
        light > .20f -> .09f
        else -> .04f
    }
    val middle = lerp(source, Color.Black, amount)
    val front = lerp(middle, Color.Black, if (dark) .28f else .30f)
    val edge = lerp(middle, Color.White, when {
        light < .035f -> .37f
        light < .12f -> .25f
        else -> if (dark) .20f else .16f
    })
    return Brush.linearGradient(0f to front, .58f to middle, 1f to edge)
}

@Composable
internal fun WalletFace(
    card: WalletCard,
    document: Boolean,
    modifier: Modifier,
    logo: @Composable (WalletCard, Modifier) -> Unit,
    infoAlpha: () -> Float = { 1f },
    held: Boolean = false,
    reveal: (() -> Float)? = null,
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val background = remember(card.color, dark, document) { cardBrush(card.color, dark, document) }
    val shape = MaterialTheme.shapes.extraLarge
    // Only the edge immediately below the moving card yields. Its own continuous
    // outline is redrawn from the new top, leaving the held face completely intact.
    val edge = if (reveal == null) Modifier else Modifier.drawWithContent {
        val inset = reveal().coerceAtMost(size.height)
        if (inset <= 0f) drawContent() else {
            val area = Size(size.width, size.height - inset)
            val outline = shape.createOutline(area, layoutDirection, this)
            if (outline is Outline.Generic) {
                outline.path.translate(Offset(0f, inset))
                clipPath(outline.path) { this@drawWithContent.drawContent() }
            } else drawContent()
        }
    }
    BoxWithConstraints(modifier.then(edge).graphicsLayer {
        this.shape = shape
        clip = true
        shadowElevation = if (held) 10.dp.toPx() else 0f
    }.background(background)
        .then(if (document) Modifier.certificateTexture(card.leftLabel) else Modifier)
        .then(if (held) Modifier.background(Color.White.copy(alpha = .075f)) else Modifier)) {
        val compact = maxWidth < 324.dp
        val side = if (document) 22.dp else if (compact) 14.dp else 19.dp
        val scale = LocalDensity.current.fontScale
        val isAmount = !document && (card.rightLabel.isNotBlank() || card.rightValue.isNotBlank())
        Column(Modifier.fillMaxSize().padding(horizontal = side)
            .padding(top = if (compact) 9.dp else 12.dp,
                bottom = if (document) 20.dp else if (compact) 13.dp else 18.dp)) {
            Row(if (reveal == null) Modifier else Modifier.graphicsLayer {
                val overlap = reveal() / size.height.coerceAtLeast(1f)
                transformOrigin = TransformOrigin(.08f, .5f)
                translationY = reveal() * .52f
                scaleX = (1f - overlap * .36f).coerceAtLeast(.64f)
                scaleY = scaleX
                alpha = (1.2f - overlap * .98f).coerceIn(0f, 1f)
            }, verticalAlignment = Alignment.CenterVertically) {
                val badge = Modifier.size(if (compact) 33.dp else 36.dp).clip(ContinuousCorners(9.dp))
                if (document) {
                    Box(badge.background(Color.White.copy(alpha = .18f)), contentAlignment = Alignment.Center) {
                        CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Color.White) {
                            VaultIcon(documentGlyph(card.leftLabel), modifier = Modifier.size(24.dp))
                        }
                    }
                } else logo(card, badge)
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(card.name, fontSize = if (compact) 17.sp else 20.sp,
                        lineHeight = if (compact) 21.sp else 23.sp,
                        letterSpacing = (-.42).sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (card.subtitle.isNotEmpty()) {
                        Text(card.subtitle, fontSize = 13.sp, lineHeight = 17.sp,
                            color = Color.White.copy(alpha = .89f), softWrap = false,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (document) {
                Spacer(Modifier.weight(1f))
                Text(card.leftValue, Modifier.graphicsLayer { alpha = infoAlpha() }, fontSize = if (compact) 17.sp else 20.sp, lineHeight = 26.sp,
                    fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
                    color = Color.White, maxLines = 1, letterSpacing = 1.sp,
                    overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.weight(1f))
                Row(Modifier.graphicsLayer { alpha = infoAlpha() }, verticalAlignment = Alignment.CenterVertically) {
                    Text(listOf(card.rightLabel, card.rightValue).filter { it.isNotBlank() }.joinToString(" "),
                        Modifier.weight(1f), fontSize = 14.sp, lineHeight = 20.sp, color = Color.White,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)

                }
            } else {
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth().graphicsLayer { alpha = infoAlpha() },
                    verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Column(Modifier.weight(if (isAmount) 1.25f else 1f)) {
                        if (card.leftLabel.isNotEmpty()) CardLabel(card.leftLabel)
                        val valueSize = when {
                            !isAmount -> 17
                            card.leftValue.length > 10 -> 16
                            card.leftValue.length > 7 || scale > 1.23f -> 21
                            compact -> 27
                            else -> 33
                        }
                        Text(card.leftValue, fontWeight = FontWeight.SemiBold, fontSize = valueSize.sp,
                            lineHeight = (valueSize + 4).sp, letterSpacing = (if (isAmount) -.8 else -.2).sp,
                            color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (isAmount) {
                        Column(Modifier.weight(1f).padding(bottom = 3.dp), horizontalAlignment = Alignment.End) {
                            CardLabel(card.rightLabel)
                            if (card.rightValue.isNotEmpty()) Text(card.rightValue, fontSize = if (compact) 14.sp else 16.sp,
                                lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End,
                                color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CardLabel(label: String) {
    Text(label, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        color = Color.White.copy(alpha = .87f))
}

// Keep the pattern geometry independent of the animated height. A handful of
// broad bands avoids tessellating hundreds of intersecting curves on each frame.
private fun Modifier.certificateTexture(type: String) = drawWithCache {
    val w = size.width
    val h = size.height
    val bands = Path()
    val pattern = when (type) {
        "护照", "港澳通行证", "保单" -> 1
        "银行卡", "信用卡", "行驶证", "驾驶证" -> 2
        "学生证", "毕业证", "资格证" -> 3
        else -> 0
    }
    for (i in 0..6) {
        val y = h * .52f + w * .023f * i
        when (pattern) {
            1 -> {
                val r = w * (.25f + i * .036f)
                bands.addOval(androidx.compose.ui.geometry.Rect(Offset(w * 1.01f, h * .68f), r))
            }
            2 -> { bands.moveTo(w * (.35f + i * .046f), h); bands.lineTo(w * (.8f + i * .046f), 0f) }
            3 -> {
                bands.moveTo(0f, y)
                bands.quadraticTo(.65f*w, h*1.35f, w, y-h*.37f)
            }
            else -> {
                bands.moveTo(0f, y)
                bands.cubicTo(w*.43f, y+h*.45f, w*.68f, y-h*.56f, w, y-h*.36f)
            }
        }
    }
    val stroke = Stroke(if (pattern == 2) 6.dp.toPx() else 1.1.dp.toPx())
    onDrawBehind { drawPath(bands, Color.White.copy(alpha = if (pattern == 2) .065f else .15f), style = stroke) }
}
