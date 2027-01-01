package com.localvault.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localvault.ui.theme.ContinuousCorners
import kotlin.math.roundToInt

internal fun Color.rgb() = (toArgb() and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()
internal fun String.rgbColor(): Color? = takeIf { it.length == 6 && it.all { c -> c in "0123456789abcdefABCDEF" } }
    ?.toInt(16)?.let { Color(it or 0xFF000000.toInt()) }

// The record's encrypted icon key carries both opaque RGB values, including in drafts and backups.
internal data class InitialColors(val paper: Color, val ink: Color) {
    val key get() = "initial:${paper.rgb()}:${ink.rgb()}"
    companion object {
        val default = InitialColors(Color(0xFF4778C8), Color.White)
        fun parse(key: String): InitialColors? {
            if (key == "-") return default
            if (key.length != 21 || !key.startsWith("initial:") || key[14] != ':') return null
            return InitialColors(key.substring(8,14).rgbColor() ?: return null,
                key.substring(15).rgbColor() ?: return null)
        }
    }
}

private val presets = listOf(
    InitialColors.default,
    InitialColors(Color(0xFFD7E8FF), Color(0xFF1B4D9C)),
    InitialColors(Color(0xFF33374D), Color(0xFFEAE9FF)),
    InitialColors(Color(0xFF664FB7), Color(0xFFF8F5FF)),
    InitialColors(Color(0xFFF3DBF5), Color(0xFF813880)),
    InitialColors(Color(0xFF9B3254), Color(0xFFFFE2EB)),
    InitialColors(Color(0xFFFFE2D5), Color(0xFF9C4024)),
    InitialColors(Color(0xFFFFDE91), Color(0xFF674109)),
    InitialColors(Color(0xFFCCF2DE), Color(0xFF146447)),
    InitialColors(Color(0xFF096869), Color(0xFFE6FFFD)),
    InitialColors(Color(0xFF222326), Color.White),
    InitialColors(Color.White, Color(0xFF25262A)),
)

internal fun firstLetter(title: String): String {
    val text = title.trimStart().ifEmpty { "?" }
    // Keep surrogate pairs, combining marks and joined emoji intact.
    val boundary = android.icu.text.BreakIterator.getCharacterInstance()
    boundary.setText(text)
    return text.substring(0, boundary.next()).uppercase()
}

@Composable
private fun Sample(letter: String, colors: InitialColors, size: Int) {
    val shape = ContinuousCorners((size * .26f).dp)
    Box(Modifier.size(size.dp).background(colors.paper, shape)
        .border(.5.dp, subDim.copy(alpha = .22f), shape).clip(shape),contentAlignment=Alignment.Center) {
        Text(letter, fontWeight = FontWeight.Bold, color = colors.ink, maxLines = 1,
            fontSize = (size * .47f).sp, lineHeight = (size * .58f).sp)
    }
}

@Composable
internal fun InitialEditor(title: String, colors: InitialColors, used: List<InitialColors>,
                           update: (InitialColors) -> Unit, modifier: Modifier) {
    val letter = remember(title) { firstLetter(title.ifBlank { "A" }) }
    var editPaper by remember { mutableStateOf<Boolean?>(null) }
    Column(modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) { Sample(letter, colors, 68) }
        PaletteRow("推荐搭配", letter, presets, colors, update)
        if (used.isNotEmpty()) PaletteRow("用过的配色", letter, used, colors, update)
        SubGroup {
            ColorLine("背景颜色", colors.paper) { editPaper = true }
            SubLine()
            ColorLine("字体颜色", colors.ink) { editPaper = false }
        }
        val light = colors.paper.luminance()
        val dark = colors.ink.luminance()
        if ((maxOf(light,dark)+.05f)/(minOf(light,dark)+.05f) < 3f) {
            Text("两色对比度较低",color=subDim,fontSize=13.sp,modifier=Modifier.padding(start=12.dp))
        }
    }
    editPaper?.let { paper ->
        ColorSheet(paper, letter, colors, { editPaper = null }) { update(it); editPaper = null }
    }
}

@Composable
private fun PaletteRow(label: String, letter: String, options: List<InitialColors>,
                       colors: InitialColors, pick: (InitialColors) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label,color = subDim,fontSize = 14.sp, modifier = Modifier.padding(start=4.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { option ->
                val shape = ContinuousCorners(14.dp)
                Box(Modifier.size(50.dp).clip(shape).selectable(option == colors, role = Role.RadioButton,
                    onClick = { pick(option) }).semantics {
                    contentDescription = "背景 ${option.paper.rgb()}，字体 ${option.ink.rgb()}"
                }.then(if (option == colors) Modifier.border(2.dp, subBlue, shape) else Modifier),
                    contentAlignment = Alignment.Center) { Sample(letter,option,40) }
            }
        }
    }
}

@Composable
private fun ColorLine(label: String, color: Color, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 53.dp)
        .padding(horizontal=16.dp,vertical=10.dp), verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.weight(1f), fontSize=16.sp)
        Text("#" + color.rgb(),color=subDim,fontSize=14.sp)
        Box(Modifier.size(24.dp).background(color,CircleShape).border(.5.dp,subDim.copy(alpha=.28f),CircleShape))
        Text("›",color=subDim,fontSize=22.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColorSheet(paper: Boolean, letter: String, source: InitialColors, close: () -> Unit,
                       pick: (InitialColors) -> Unit) {
    var color by remember { mutableStateOf(if (paper) source.paper else source.ink) }
    var hex by remember { mutableStateOf(color.rgb()) }
    val preview = if (paper) source.copy(paper=color) else source.copy(ink=color)
    SubSheet(if (paper) "背景颜色" else "字体颜色", close, { pick(preview) },
        enabled = hex.rgbColor() != null, finishOnOk = true) {
        Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) { Sample(letter,preview,64) }
            ColorControls(color,hex) {
                hex = it
                it.rgbColor()?.let { parsed -> color = parsed }
            }
        }
    }
}

// Keep invalid edits visible. A seventh character is enough to signal overflow.
internal fun hexEdit(input: String): String = input.removePrefix("#").take(7)
    .map { if (it in 'a'..'f') it.uppercaseChar() else it }.joinToString("")

internal fun hexIssue(hex: String): String? = when {
    hex.any { it !in "0123456789ABCDEFabcdef" } -> "色号只能包含 0–9 和 A–F，# 仅可放在开头"
    hex.length != 6 -> "请输入六位色号"
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ColorControls(color: Color, hex: String, change: (String) -> Unit) {
    var rgb by remember { mutableStateOf(false) }
    var last by remember { mutableStateOf(PickerHsv.from(color)) }
    val hsv = last.matching(color)
    SideEffect { last = hsv }
    TwoWayPicker("色板","RGB",rgb) { rgb = it }
    SubGroup {
        if (!rgb) {
            Spectrum(hsv) { next ->
                val changed = next.color != last.color
                last = next
                if (changed || hex.rgbColor() == null) change(next.color.rgb())
            }
        } else listOf("红","绿","蓝").forEachIndexed { index,label ->
            val shift = (2-index)*8
            val channel = (color.toArgb() ushr shift) and 255
            fun replace(value: Int) = Color((color.toArgb() and (255 shl shift).inv()) or (value shl shift))
            Row(Modifier.fillMaxWidth().heightIn(min=60.dp).padding(horizontal=16.dp),
                horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(label,fontSize=15.sp,color=subDim)
                Slider(value=channel.toFloat(), valueRange=0f..255f,
                    interactionSource=remember { MutableInteractionSource() }, onValueChange = {
                    change(replace(it.roundToInt()).rgb())
                }, modifier = Modifier.weight(1f).semantics {
                    contentDescription = label + "色"
                    stateDescription = channel.toString()
                }, thumb = {
                    Box(Modifier.size(26.dp).shadow(3.dp,CircleShape)
                        .background(Color.White,CircleShape).border(.5.dp,Color.Black.copy(alpha=.1f),CircleShape))
                }, track = {
                    Box(Modifier.fillMaxWidth().height(9.dp)
                        .background(Brush.horizontalGradient(listOf(replace(0),replace(255))),CircleShape)
                        .border(.5.dp,subDim.copy(alpha=.18f),CircleShape))
                })
                Text(channel.toString(),Modifier.widthIn(min=30.dp),fontSize=14.sp)
            }
        }
        SubLine()
        SubInput("色号  #",hex,"六位色号",KeyboardType.Ascii,Int.MAX_VALUE) { change(hexEdit(it)) }
    }
    hexIssue(hex)?.let { Text(it,Modifier.padding(start = 12.dp),color = subDim,fontSize = 14.sp) }
}
