package com.localvault.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.localvault.ui.theme.ContinuousCorners
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

internal val subNight: Boolean @Composable get() = MaterialTheme.colorScheme.background.luminance() < .45f
internal val subPanel: Color @Composable get() = if (subNight) Color(0xFF1C1C1E) else Color.White
internal val subPaper: Color @Composable get() = if (subNight) Color(0xFF101012) else Color(0xFFF2F2F7)
internal val subBlue: Color @Composable get() = if (subNight) Color(0xFF409CFF) else Color(0xFF0067DB)
internal val subDim: Color @Composable get() = if (subNight) Color(0xFFB9B9BF) else Color(0xFF62626B)

internal class SheetController {
    var finish: (() -> Unit) -> Unit = { it() }
}
internal val LocalSheetFinish = staticCompositionLocalOf<(() -> Unit) -> Unit> { { it() } }

@Composable
internal fun SubSheet(
    title: String, dismiss: () -> Unit, ok: (() -> Unit)? = null,
    cancel: String = "取消", done: String = "完成", enabled: Boolean = true,
    finishOnOk: Boolean = false, confirmDiscard: Boolean = false, instant: Boolean = false, controller: SheetController? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    val rows = LocalRows.current
    val reduced = remember(rows) { rows.find { it.id == "prefs" }?.fields()?.optBoolean("reduced") == true }
    val entrance = remember { Animatable(if (reduced || instant) 1f else 0f) }
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    val finish: (() -> Unit) -> Unit = remember(entrance,reduced) { { action ->
        if (!closing) {
            closing = true
            scope.launch {
                if (!reduced) entrance.animateTo(0f,tween(205, easing=CubicBezierEasing(.4f,0f,.8f,.4f)),initialVelocity=0f)
                action()
                // Keep the layer hidden until its owner removes it, even during a slow save.
            }
        }
    } }
    // Local function references can compare equal even when they capture different
    // form values. Keep the actual callback from the last successful composition.
    val latestOk = remember { mutableStateOf(ok, referentialEqualityPolicy()) }
    SideEffect {
        latestOk.value = ok
        if (controller != null) controller.finish = finish
    }
    val cancelAction: () -> Unit = {
        if (cancel.isNotBlank() && !closing) {
            if (confirmDiscard) dismiss() else finish(dismiss)
        }
    }
    CaptureDialog(cancelAction, properties = DialogProperties(
        usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.Inherit,
        decorFitsSystemWindows = false,
    )) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            window?.setWindowAnimations(0)
            window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            onDispose { }
        }
        LaunchedEffect(Unit) {
            if (!reduced && !instant && !closing) entrance.animateTo(1f,tween(300,easing=CubicBezierEasing(.18f,.85f,.26f,1f)))
        }
        val guard = if (!closing) Modifier else Modifier.clearAndSetSemantics {}.pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
        }
        Box(Modifier.fillMaxSize().then(guard)) {
        Box(Modifier.matchParentSize().graphicsLayer { alpha = entrance.value }.background(Color.Black.copy(alpha = .38f)))
        Box(Modifier.fillMaxSize().imePadding().statusBarsPadding(),contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.matchParentSize().clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null,
                onClickLabel = cancel.ifBlank { null }, onClick = cancelAction,
            ))
            Surface(
                Modifier.widthIn(max = 620.dp).fillMaxWidth().padding(top = 8.dp).graphicsLayer {
                    translationY = size.height * (1 - entrance.value)
                },
                shape = ContinuousCorners(28.dp, topOnly = true),
                color = subPaper, contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp)) {
                    Box(Modifier.padding(top = 8.dp).width(34.dp).height(4.dp)
                        .background(subDim.copy(alpha = .36f),MaterialTheme.shapes.small).align(Alignment.CenterHorizontally))
                    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp),verticalAlignment = Alignment.CenterVertically) {
                        if (cancel.isEmpty()) Spacer(Modifier.width(64.dp)) else TextButton(onClick = cancelAction) { Text(cancel,color = subBlue,fontSize = 16.sp) }
                        Text(title,Modifier.weight(1f).semantics { heading() },fontWeight = FontWeight.SemiBold,
                            fontSize = 17.sp,textAlign = TextAlign.Center)
                        if (ok == null) Spacer(Modifier.width(64.dp)) else
                            TextButton(onClick = {
                                latestOk.value?.let { confirm -> if (finishOnOk) finish(confirm) else confirm() }
                            },enabled = enabled && !closing) {
                                Text(done,color = if (enabled) subBlue else subDim,fontSize = 16.sp,fontWeight = FontWeight.SemiBold)
                            }
                    }
                    CompositionLocalProvider(LocalSheetFinish provides finish) { body() }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
        DialogNoticeHost()
        }
    }
}

@Composable
internal fun SubGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(subPanel), content = content)
}

@Composable
internal fun SubLine() = HorizontalDivider(Modifier.padding(start = 16.dp),.5.dp,subDim.copy(alpha = .18f))

@Composable
internal fun SubSelect(label: String, value: String, tap: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().then(if (tap == null) Modifier else Modifier.clickable(onClick = tap))
        .heightIn(min = 52.dp).padding(horizontal = 16.dp,vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label,fontSize = 16.sp)
        Text(value,Modifier.weight(1f),color = subDim,fontSize = 15.sp,textAlign = TextAlign.End,
            maxLines = if (tap != null) 2 else Int.MAX_VALUE,overflow = TextOverflow.Ellipsis)
        if (tap != null) Text("›",color = subDim,fontSize = 22.sp)
    }
}

@Composable
internal fun SubToggle(label: String, checked: Boolean, enabled: Boolean = true, change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked,interactionSource=null,indication=null,enabled=enabled,
        role=Role.Switch,onValueChange=change).heightIn(min = 52.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f),fontSize = 16.sp)
        PreferenceSwitch(checked)
    }
}

@Composable
internal fun SubInput(
    label: String, value: String, hint: String = "", type: KeyboardType = KeyboardType.Text,
    length: Int = 96, multiline: Boolean = false, change:(String)->Unit,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),verticalAlignment = Alignment.CenterVertically) {
        if (label.isNotEmpty()) Text(label,fontSize = 16.sp)
        BasicTextField(
            value, { next ->
                val clean = if (type == KeyboardType.Decimal) next.replace(',','.').replace('。','.') else next
                if (clean.length <= length && when(type) {
                    KeyboardType.Decimal -> clean.all { it in '0'..'9' || it == '.' } && clean.count { it == '.' } <= 1
                    KeyboardType.Number -> clean.all { it in '0'..'9' }
                    else -> true
                }) change(clean)
            }, Modifier.weight(1f).semantics { contentDescription = label.ifEmpty { hint } }
                .padding(vertical = 14.dp),singleLine = !multiline,maxLines = if (multiline) 7 else 1,
            keyboardOptions = KeyboardOptions(keyboardType = type,autoCorrectEnabled = false),
            textStyle = TextStyle(fontSize = 16.sp,color = MaterialTheme.colorScheme.onSurface,
                textAlign = if (label.isEmpty() || multiline) TextAlign.Start else TextAlign.End),
            cursorBrush = SolidColor(subBlue),
            decorationBox = { field ->
                Box(contentAlignment = if (label.isEmpty() || multiline) Alignment.CenterStart else Alignment.CenterEnd) {
                    if (value.isEmpty()) Text(hint,color = subDim,fontSize = 15.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
                    field()
                }
            }
        )
    }
}

@Composable
internal fun ChoiceLine(text:String, selected:Boolean, pick:()->Unit) {
    val finish = LocalSheetFinish.current
    Row(Modifier.fillMaxWidth().clickable { finish(pick) }.heightIn(min = 52.dp)
        .padding(horizontal = 16.dp,vertical = 10.dp),verticalAlignment = Alignment.CenterVertically) {
        Text(text,Modifier.weight(1f),fontSize = 16.sp)
        if (selected) CompositionLocalProvider(LocalContentColor provides subBlue) {
            VaultIcon(Glyph.CHECK,"已选",Modifier.size(22.dp))
        }
    }
}

@Composable
internal fun SubscriptionChoice(
    title: String, options: List<Pair<String,String>>, value: String,
    onDismiss: () -> Unit, onPick: (String) -> Unit, searchable: Boolean = false,
) {
    var query by remember { mutableStateOf("") }
    val matches = remember(options,query) { options.filter { it.second.contains(query.trim(),true) } }
    SubSheet(title,onDismiss) {
        if (searchable) {
            SubGroup { SubInput("",query,"搜索") { query = it } }
            Spacer(Modifier.height(12.dp))
        }
        LazyColumn(Modifier.weight(1f,false).heightIn(max = 520.dp).fillMaxWidth()
            .clip(MaterialTheme.shapes.medium).background(subPanel)) {
            if (matches.isEmpty()) item { Text("没有找到匹配项",Modifier.padding(22.dp),color = subDim) }
            items(matches) { (id,text) ->
                ChoiceLine(text,id == value){onPick(id)}
                if (id != matches.last().first) SubLine()
            }
        }
    }
}

@Composable
internal fun RowScope.NumberWheel(start: Int, end: Int, value: Int, suffix: String, change: (Int) -> Unit) {
    val state = rememberLazyListState((value - start).coerceAtLeast(0))
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(change)
    LaunchedEffect(state, end) {
        snapshotFlow {
            val half = (state.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: Int.MAX_VALUE) / 2
            (start + state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > half) 1 else 0)
                .coerceIn(start,end)
        }.collect { latest(it) }
    }
    LazyColumn(
        Modifier.weight(if (suffix == "年") 1.24f else 1f).height(210.dp).semantics {
            contentDescription = suffix
            stateDescription = "$value$suffix"
        },state = state,contentPadding = PaddingValues(vertical = 84.dp),
        flingBehavior = rememberSnapFlingBehavior(state),
    ) {
        items(end - start + 1) { index ->
            val number = start + index
            Box(Modifier.fillMaxWidth().height(42.dp).clickable {
                scope.launch { state.animateScrollToItem(index) }
            },contentAlignment = Alignment.Center) {
                Text("$number$suffix",maxLines = 1,fontSize = if (number == value) 20.sp else 17.sp,
                    color = if (number == value) MaterialTheme.colorScheme.onSurface else subDim.copy(
                        alpha = if (kotlin.math.abs(number - value) <= 1) .84f else .45f))
            }
        }
    }
}

@Composable
internal fun SubscriptionDatePicker(
    title: String, initial: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate?) -> Unit,
    allowForever: Boolean = false,
) {
    var year by remember { mutableIntStateOf(initial.year) }
    var month by remember { mutableIntStateOf(initial.monthValue) }
    var day by remember { mutableIntStateOf(initial.dayOfMonth) }
    val maxDay = YearMonth.of(year,month).lengthOfMonth()
    var reset by remember { mutableIntStateOf(0) }
    val motion = remember { SheetController() }
    SubSheet(title,onDismiss,{
        // Capture a single valid date on tap, before a flinging wheel can roll into another month.
        val selected = YearMonth.of(year, month).let { it.atDay(day.coerceIn(1, it.lengthOfMonth())) }
        motion.finish { onPick(selected) }
    }, controller = motion) {
        val finish = LocalSheetFinish.current
        Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(subPanel),
            contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(42.dp)
                .background(subDim.copy(alpha = .13f),MaterialTheme.shapes.extraSmall))
            key(reset) {
                Row(Modifier.fillMaxWidth()) {
                    NumberWheel(minOf(1900,initial.year),maxOf(2200,initial.year),year,"年") { year = it }
                    NumberWheel(1,12,month,"月") { month = it }
                    NumberWheel(1,maxDay,day.coerceAtMost(maxDay),"日") { day = it }
                }
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(onClick = {
                val today = LocalDate.now()
                year = today.year; month = today.monthValue; day = today.dayOfMonth; reset++
            }) { Text("今天",color = subBlue,fontSize = 16.sp) }
            if (allowForever) TextButton(onClick = { finish { onPick(null) } }) {
                Text("长期有效",color = subBlue,fontSize = 16.sp)
            }
        }
    }
}
