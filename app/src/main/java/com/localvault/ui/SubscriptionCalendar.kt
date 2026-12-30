package com.localvault.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localvault.data.local.WalletRow
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

private const val monthCount = 9999 * 12
private val YearMonth.page get() = (year - 1) * 12 + monthValue - 1
private fun monthAt(page: Int) = YearMonth.of(page / 12 + 1, page % 12 + 1)

internal class CalendarNavigation(
    visible: Boolean = false, page: Int = -1, day: Int = 0,
) {
    val list = LazyListState()
    var visible by mutableStateOf(visible)
        private set
    var page by mutableIntStateOf(page)
        private set
    var day by mutableIntStateOf(day)

    fun toggle() {
        // The vault may have remained open across the end of a month.
        if (page < 0) show(YearMonth.now().page)
        visible = !visible
    }

    fun show(target: Int, selection: Int = 0) {
        page = target
        day = selection
    }

    companion object {
        val Saver = androidx.compose.runtime.saveable.Saver<CalendarNavigation, IntArray>(
            save = { intArrayOf(if (it.visible) 1 else 0, it.page, it.day) },
            restore = { CalendarNavigation(it[0] == 1, it[1], it[2]) },
        )
    }
}

@Composable
private fun SubHeading(text: String,modifier: Modifier = Modifier) {
    Text(text,modifier.semantics { heading() },fontSize = 19.sp,fontWeight = FontWeight.Bold,
        letterSpacing = (-.4).sp)
}

@Composable
internal fun SubDateButton(label: String, glyph: String, onTap: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onTap)
        .clearAndSetSemantics { contentDescription = label; onClick { onTap(); true } },
        contentAlignment = Alignment.Center) {
        Text(glyph,color = subBlue,fontSize = if (glyph.length == 1) 30.sp else 15.sp,maxLines = 1)
    }
}

@Composable
private fun SubCalendarDay(
    date: LocalDate, today: LocalDate, selected: Boolean, events: List<SubEvent>, tap: () -> Unit,
) {
    val fill by animateColorAsState(if (selected) Color(0xFF0878ED) else Color.Transparent,label = "选中日期")
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
        .clickable(remember { MutableInteractionSource() }, indication = null, onClick = tap)
        .heightIn(min = 49.dp).semantics { contentDescription = "${date.stamp()}，${events.size} 项"; this.selected = selected },
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.sizeIn(minWidth = 27.dp,minHeight = 27.dp).background(fill,CircleShape)
            .then(if (today == date && !selected) Modifier.border(1.dp,subBlue,CircleShape) else Modifier),
            contentAlignment = Alignment.Center) {
            Text(date.dayOfMonth.toString(),color = when {
                selected -> Color.White
                today == date -> subBlue
                else -> MaterialTheme.colorScheme.onSurface
            },fontSize = 16.sp,fontWeight = if (selected || today == date) FontWeight.Bold else FontWeight.Normal)
        }
        Row(Modifier.height(20.dp),horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically) {
            events.take(if (events.size > 2) 1 else 2).forEach { event ->
                ServiceLogo(event.sub.title,event.sub.icon,Modifier.size(16.dp))
            }
            if (events.size > 2) Text("+${events.size-1}",fontSize = 10.sp,color = subDim,maxLines = 1)
        }
    }
}

private class CalendarMonth(val month: YearMonth, subscriptions: List<Pair<String, Sub>>) {
    val events = subscriptions.events(month)
    val grouped = events.groupBy { it.day.dayOfMonth }
    val upcoming = events.filter { it.sub.schedule.recurring }
    val totals = upcoming.groupBy { it.sub.currency }.mapValues { (_, list) ->
        list.sumOf { it.sub.amount ?: BigDecimal.ZERO }
    }
}

@Composable
internal fun SubscriptionCalendar(
    rows: List<WalletRow>, state: CalendarNavigation, today: LocalDate, reduced: Boolean,
    onLongPress: (String) -> Unit, open: (String) -> Unit,
) {
    val subscriptions = remember(rows, today) { rows.map { it.id to it.subscription() } }
    val pager = remember(state) { PagerState(currentPage = state.page) { monthCount } }
    val scope = rememberCoroutineScope()
    // A partial swipe that springs back must keep the selected day and agenda intact.
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { page ->
            if (state.page != page) state.show(page)
        }
    }
    fun move(target: YearMonth, selection: Int = 0) {
        if (target.year !in 1..9999) return
        scope.launch {
            val distance = kotlin.math.abs(target.page - pager.currentPage)
            if (!reduced && (distance == 1 || pager.isScrollInProgress && distance <= 2)) {
                pager.animateScrollToPage(target.page, animationSpec = tween(260))
            } else pager.scrollToPage(target.page)
            if (pager.settledPage == target.page) state.show(target.page, selection)
        }
    }
    val current = remember(subscriptions, state.page) { CalendarMonth(monthAt(state.page), subscriptions) }
    val month = current.month
    val chosen = state.day
    val agenda = if (chosen == 0) current.events else current.grouped[chosen].orEmpty()
    Column(Modifier.fillMaxWidth()) {
        SubPeriodNavigator(month, annual = false, currentLabel = "今天",
            onCurrent = { move(YearMonth.from(today), today.dayOfMonth) },
            // A second tap before the first animation ends steps from its destination.
            stepBase = { monthAt(pager.targetPage) },
        ) { move(it) }
        HorizontalPager(
            state = pager, pageSpacing = 10.dp, verticalAlignment = Alignment.Top,
            modifier = Modifier.fillMaxWidth().then(if (reduced) Modifier else Modifier.animateContentSize(tween(180))),
        ) { page ->
            val visible = page == state.page
            val data = if (visible) current else remember(page, subscriptions) { CalendarMonth(monthAt(page), subscriptions) }
            MonthGrid(data, today, if (visible) chosen else 0) { day ->
                if (pager.settledPage == page && !pager.isScrollInProgress) {
                    state.show(page, if (visible && chosen == day) 0 else day)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 13.dp).heightIn(min = 48.dp),verticalAlignment = Alignment.CenterVertically) {
            SubHeading(if (chosen == 0) "续费安排" else "${month.monthValue}月${chosen}日",Modifier.weight(1f))
            if (chosen != 0) TextButton({ state.day = 0 }) { Text("查看全月",color = subBlue) }
        }
        CalendarAgenda(agenda, chosen, onLongPress, open)
    }
}

@Composable
private fun MonthGrid(data: CalendarMonth, today: LocalDate, chosen: Int, select: (Int) -> Unit) {
    val month = data.month
    val totals = data.totals
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(subPanel)
        .background(Brush.verticalGradient(listOf(Color(0x277869D5),Color.Transparent),endY = 690f))
        .background(Brush.linearGradient(listOf(Color(0x202D73D6),Color.Transparent),end = androidx.compose.ui.geometry.Offset(480f,490f)))
        .padding(horizontal = 9.dp,vertical = 14.dp)) {
        Text("全月预计续费 · ${data.upcoming.size} 笔",Modifier.padding(start = 10.dp,top = 4.dp,bottom = 3.dp),
            fontSize = 13.sp,color = subDim)
        if (totals.isEmpty()) Text("—",Modifier.padding(start = 10.dp),fontSize = 28.sp)
        totals.forEach { (code,cost) ->
            Text(cost.money(code),Modifier.padding(start = 10.dp),fontSize = if (totals.size == 1) 32.sp else 21.sp,
                fontWeight = FontWeight.SemiBold,letterSpacing = (-.9).sp)
        }
        Row(Modifier.fillMaxWidth().padding(top = 13.dp,bottom = 6.dp)) {
            "一二三四五六日".forEach { day ->
                Box(Modifier.weight(1f),contentAlignment = Alignment.Center) {
                    Text(day.toString(),color = subDim,fontSize = 12.sp)
                }
            }
        }
        val offset = month.atDay(1).dayOfWeek.value - 1
        repeat((month.lengthOfMonth() + offset + 6) / 7) { week ->
            Row(Modifier.fillMaxWidth()) {
                repeat(7) { column ->
                    val day = week * 7 + column - offset + 1
                    Box(Modifier.weight(1f)) {
                        if (day in 1..month.lengthOfMonth()) {
                            SubCalendarDay(month.atDay(day),today,chosen == day,data.grouped[day].orEmpty()) {
                                select(day)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarAgenda(
    agenda: List<SubEvent>, chosen: Int, onLongPress: (String) -> Unit, open: (String) -> Unit,
) {
    if (agenda.isEmpty()) SubGroup {
        Text(if (chosen == 0) "本月暂无续费" else "当天暂无续费",Modifier.padding(20.dp),fontSize = 14.sp,color = subDim)
    }
    agenda.forEach { event ->
        val s = event.sub
        val date = event.day
        val label = when {
            !s.schedule.recurring -> s.dueLabel
            date != s.due -> "周期预计"
            s.renewal.trial -> "试用转付费"
            else -> "下次续费"
        }
        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(subPanel)
            .combinedClickable(onClick = { open(event.id) }, onLongClickLabel = "订阅快捷操作",
                onLongClick = { onLongPress(event.id) }, hapticFeedbackEnabled = false)
            .heightIn(min = 70.dp).padding(horizontal = 14.dp,vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(11.dp),verticalAlignment = Alignment.CenterVertically) {
            ServiceLogo(s.title,s.icon,Modifier.size(38.dp))
            Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(s.title,fontSize = 16.sp,fontWeight = FontWeight.SemiBold,maxLines = 1,overflow = TextOverflow.Ellipsis)
                Text("${date.monthValue}月${date.dayOfMonth}日 · $label",color = subDim,fontSize = 13.sp)
            }
            Column(horizontalAlignment = Alignment.End,verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (s.schedule.recurring) s.payment else "—",fontSize = 16.sp,fontWeight = FontWeight.SemiBold)
                Text(if (s.schedule.recurring) s.period else "到期不续",fontSize = 13.sp,color = subDim)
            }
        }
        Spacer(Modifier.height(9.dp))
    }
}

