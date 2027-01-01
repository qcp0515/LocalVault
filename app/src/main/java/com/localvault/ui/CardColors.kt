package com.localvault.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.localvault.ui.theme.ContinuousCorners
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal val defaultCardColor = Color(0xFF3962BD)

internal data class CardColorDraft(val background: String?,val ink: CardInk) {
    fun resetBackground() = copy(background = null)
}

internal enum class CardInk(val label: String, val color: Color?) {
    AUTO("自动",null), WHITE("白字",Color.White), BLACK("黑字",Color.Black)
}

internal fun JSONObject?.cardInk(): CardInk {
    val name = this?.optString("cardInk")
    return CardInk.entries.firstOrNull { it.name == name } ?: CardInk.AUTO
}

internal fun JSONObject.putCardInk(value: CardInk) {
    if (value == CardInk.AUTO) remove("cardInk") else put("cardInk",value.name)
}

// Use the same green for the installed WeChat icon and the bundled one.
internal fun Catalog.cardBackground(title: String, icon: String, sampled: Color?): Color {
    if (icon == "pkg:com.tencent.mm") resolve("","wechat")?.let { return it.color }
    return sampled ?: resolve(title,icon)?.color ?: defaultCardColor
}

private val cardSwatches = listOf(
    "钴蓝" to Color(0xFF135CF0), "湖蓝" to Color(0xFF0079AB), "青绿" to Color(0xFF007C76),
    "松绿" to Color(0xFF008051), "琥珀" to Color(0xFFAD6312), "赤橙" to Color(0xFFC44B21),
    "朱红" to Color(0xFFCC203A), "莓红" to Color(0xFFAB285F), "紫罗兰" to Color(0xFF7043BD),
    "石墨" to Color(0xFF282931), "薄荷" to Color(0xFF8AE7C6), "雾紫" to Color(0xFFC6BEFF),
)

@Composable
internal fun CardColorRow(value: String, ink: CardInk, title: String, icon: String, change: (String,CardInk) -> Unit) {
    val books = LocalBooks.current
    val context = LocalContext.current
    val appColor by key(icon) {
        produceState<Color?>(null) {
            if (icon.startsWith("pkg:")) this.value = withContext(Dispatchers.IO) {
                runCatching {
                    sampledColor(context.packageManager.getApplicationIcon(icon.drop(4)).toBitmap(48,48))
                }.getOrNull()
            }
        }
    }
    val automatic = books.cardBackground(title,icon,appColor)
    ColorChooser(value,ink,automatic,title.ifBlank { "卡片预览" },icon,null,change)
}

@Composable
internal fun DocumentColorRow(value: String, ink: CardInk, title: String, type: String, change: (String,CardInk) -> Unit) =
    ColorChooser(value,ink,documentColor(type),title.ifBlank { type },"",type,change)

@Composable
private fun ColorChip(color: Color, modifier: Modifier) {
    val shape = ContinuousCorners(8.dp)
    val palette = remember(color) { cardPalette(color) }
    Box(modifier.background(palette.brush,shape).border(.5.dp,subDim.copy(alpha=.2f),shape))
}

@Composable
private fun ColorChooser(
    value: String, ink: CardInk, automatic: Color, title: String, icon: String, document: String?,
    change: (String,CardInk) -> Unit,
) {
    var choosing by remember { mutableStateOf(false) }
    val selected = value.rgbColor()
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { choosing = true }
        .heightIn(min = 53.dp).padding(horizontal = 16.dp,vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),verticalAlignment = Alignment.CenterVertically) {
        Text("卡片颜色",Modifier.weight(1f),fontSize = 16.sp)
        Text(if (selected == null && ink == CardInk.AUTO) "默认" else "自定义",color = subDim,fontSize = 15.sp)
        ColorChip(selected ?: automatic,Modifier.size(38.dp,25.dp))
        Text("›",color = subDim,fontSize = 22.sp)
    }
    if (!choosing) return

    // A null edit follows changes to the service or document type. Even an explicit
    // RGB matching today's default stays pinned until the user resets it.
    var draft by remember { mutableStateOf(CardColorDraft(selected?.rgb(),ink)) }
    val edit = draft.background
    var lastValid by remember { mutableStateOf(selected) }
    val draftInk = draft.ink
    val hex = edit ?: automatic.rgb()
    val preview = lastValid ?: automatic
    fun pick(next: String?) {
        draft = if (next == null) draft.resetBackground() else draft.copy(background = next)
        if (next == null) lastValid = null else next.rgbColor()?.let { lastValid = it }
    }
    SubSheet("卡片颜色",{ choosing = false },{
        if (edit.orEmpty() != value || draftInk != ink) change(edit.orEmpty(),draftInk)
        choosing = false
    },enabled = hex.rgbColor() != null,finishOnOk = true) {
        Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()).padding(vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val sample = WalletCard("",title,"",document.orEmpty(),"••••  ••••","","",preview,draftInk)
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            WalletFace(sample,document != null,Modifier.fillMaxWidth().height(124.dp * scale)
                .clearAndSetSemantics { contentDescription = "卡片预览，色号 ${preview.rgb()}，字体${draftInk.label}" },
                logo = { _, modifier -> ServiceLogo(title,icon,modifier) })
            CardInkPicker(draftInk) { draft = draft.copy(ink = it) }
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).selectableGroup().horizontalScroll(rememberScrollState())) {
                    cardSwatches.forEach { (name,color) ->
                        val active = edit == color.rgb()
                        val shape = ContinuousCorners(12.dp)
                        Box(Modifier.size(50.dp,48.dp).clip(shape)
                            .selectable(active,role = Role.RadioButton,onClick = { pick(color.rgb()) })
                            .semantics { contentDescription = name }
                            .then(if (active) Modifier.border(2.dp,subBlue,shape) else Modifier),
                            contentAlignment = Alignment.Center) {
                            ColorChip(color,Modifier.size(40.dp,30.dp))
                        }
                    }
                }
                val custom = edit != null
                TextButton({ pick(null) },enabled = custom) {
                    Text("恢复默认底色",color = if (custom) subBlue else subDim,fontSize = 14.sp)
                }
            }
            ColorControls(preview,hex) { pick(it) }
            if (hex.rgbColor() != null && draftInk != CardInk.AUTO && cardPalette(preview,draftInk).lowContrast()) {
                Text("文字与背景对比度较低",color = subDim,fontSize = 13.sp,modifier = Modifier.padding(start = 12.dp))
            }
        }
    }
}

internal fun CardPalette.lowContrast(): Boolean {
    val text = ink.luminance() + .05f
    return listOf(start,middle,end).any { stop ->
        val paper = stop.luminance() + .05f
        maxOf(text,paper) / minOf(text,paper) < 4.5f
    }
}

@Composable
private fun CardInkPicker(value: CardInk, change: (CardInk) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start=12.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(16.dp)) {
        Text("字体颜色",fontSize=16.sp)
        ColorSegments(CardInk.entries,value,{ it.label },Modifier.weight(1f),change)
    }
}

@Composable
internal fun TwoWayPicker(left: String, right: String, second: Boolean, change: (Boolean) -> Unit) {
    ColorSegments(listOf(false,true),second,{ if (it) right else left },Modifier.fillMaxWidth(),change)
}

internal val segmentMinHeight = 48.dp
internal fun segmentTick(enabled:Boolean,attached:Boolean,resumed:Boolean,sdk:Int): Int? =
    if (enabled && attached && resumed) Cue.TAB.effect(sdk) else null

@Composable
private fun <T> ColorSegments(options: List<T>, value: T, label: (T) -> String, modifier: Modifier, change: (T) -> Unit) {
    val feedback = LocalContent.current.feedback
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val rows = LocalRows.current
    val reduced = remember(rows) { rows.find { it.id == "prefs" }?.fields()?.optBoolean("reduced") == true }
    Row(modifier.selectableGroup().background(subPanel,CircleShape).padding(3.dp)) {
        options.forEach { mode ->
            val active = mode == value
            val shade by animateColorAsState(if (active) subDim.copy(alpha=.17f) else Color.Transparent,
                tween(if (reduced) 0 else 140),label = "调色选项")
            Box(Modifier.weight(1f).clip(CircleShape).background(shade)
                .selectable(active,role = Role.RadioButton,onClick = {
                    if (!active) {
                        segmentTick(feedback.enabled,view.isAttachedToWindow,
                            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),android.os.Build.VERSION.SDK_INT)
                            ?.let { view.performHapticFeedback(it) }
                        change(mode)
                    }
                }).heightIn(min=segmentMinHeight).padding(vertical=6.dp),contentAlignment=Alignment.Center) {
                Text(label(mode),fontSize=15.sp,fontWeight=if (active) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}
