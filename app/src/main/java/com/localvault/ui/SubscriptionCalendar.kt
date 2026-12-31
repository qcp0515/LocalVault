package com.localvault.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import com.localvault.ui.theme.ContinuousCorners
import androidx.compose.ui.text.style.TextAlign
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

    val month get() = if (page < 0) YearMonth.now() else monthAt(page)
    var openStats by mutableStateOf(false)
    var request by mutableIntStateOf(0)
        private set
    fun goTo(date: LocalDate, select: Boolean = true) {
        request++
        visible = true
        show(YearMonth.from(date).page,if (select) date.dayOfMonth else 0)
    }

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
    val blue = subBlue
    val todayCell = today == date
    val text = date.dayOfMonth.toString()
    val shape = ContinuousCorners(14.dp)
    val tint by animateColorAsState(if (selected) blue.copy(alpha=.16f) else Color.Transparent,label="选中日期")
    val label = when {
        selected || todayCell -> blue
        else -> MaterialTheme.colorScheme.onSurface
    }
    Box(Modifier.fillMaxWidth().padding(1.dp).heightIn(min=50.dp).clip(shape).background(tint)
        .then(if (selected || todayCell) Modifier.border(if(selected) 1.6.dp else 1.dp,blue,shape) else Modifier)
        .clickable(remember { MutableInteractionSource() },indication=null,onClick=tap)
        .clearAndSetSemantics {
            contentDescription = date.stamp() + (if (todayCell) "，今天" else "") + "，${events.size} 项"
            this.selected = selected
            onClick { tap(); true }
        },contentAlignment=Alignment.Center) {
        if (events.isEmpty()) Text(text,color=label,fontSize=16.sp,fontWeight=if(selected||todayCell) FontWeight.Bold else FontWeight.Normal)
        else {
            val shown = if (events.size > 3) 2 else events.size
            val size = when(shown) { 1 -> 32.dp; 2 -> 26.dp; else -> 23.dp }
            val gap = if (shown == 2) 9.dp else 6.dp
            for (i in 0 until shown) {
                val event = events[shown-1-i]
                val offset = gap*((shown-1)*.5f-i)
                ServiceLogo(event.sub.title,event.sub.icon,Modifier.offset(x = offset-1.dp, y = -offset-2.dp)
                    .size(size).border(1.dp,subPanel,ContinuousCorners(10.dp)))
            }
            if (events.size>3) Text("+" + (events.size-2),Modifier.align(Alignment.TopEnd)
                .background(subPanel,CircleShape).padding(horizontal=3.dp),color=subDim,
                fontWeight=FontWeight.Bold,fontSize=10.sp,lineHeight=13.sp,maxLines=1)
            Text(text,Modifier.align(Alignment.BottomEnd).padding(2.dp)
                .background(if(selected||todayCell) blue else subPanel, CircleShape)
                .padding(horizontal=3.dp,vertical=1.dp),color=if(selected||todayCell) Color.White else label,
                fontSize=13.sp,lineHeight=15.sp,fontWeight=FontWeight.Bold,maxLines=1)
        }
    }
}

private class CalendarMonth(val month: YearMonth, subscriptions: List<Pair<String, Sub>>,today: LocalDate) {
    val events = subscriptions.events(month.atDay(1),month.atEndOfMonth(),today)
    val grouped = events.groupBy { it.day.dayOfMonth }.mapValues { (_,items)->items.sortedBy { it.type.ordinal } }
    val totals = events.moneyPeriods()
    val linked = subscriptions.flatMap { (id,s) -> s.payments.flatMap { p ->
        p.bills.filter { it != p.date && YearMonth.from(it) == month }.map { day ->
            day.dayOfMonth to Triple(id,s.title,CalendarFocus(p.date,paymentId=p.id))
        }
    } }.groupBy({it.first},{it.second})
}

@Composable
internal fun SubscriptionCalendar(
    rows: List<WalletRow>, state: CalendarNavigation, today: LocalDate, reduced: Boolean,
    onLongPress: (String) -> Unit, open: (String, CalendarFocus) -> Unit,
) {
    val subscriptions = remember(rows, today) { rows.map { it.id to it.subscription() } }
    val feedback = LocalContent.current.feedback
    val pager = remember(state,state.request) { PagerState(currentPage = state.page) { monthCount } }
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
    val current = remember(subscriptions, state.page, today) { CalendarMonth(monthAt(state.page), subscriptions,today) }
    val month = current.month
    val chosen = state.day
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
            val data = if (visible) current else remember(page, subscriptions, today) { CalendarMonth(monthAt(page), subscriptions,today) }
            MonthGrid(data, today, if (visible) chosen else 0) { day ->
                if (pager.settledPage == page && !pager.isScrollInProgress) {
                    feedback.tick()
                    state.show(page, if (visible && chosen == day) 0 else day)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 13.dp).heightIn(min = 48.dp),verticalAlignment = Alignment.CenterVertically) {
            SubHeading(if (chosen == 0) "本月明细" else "${month.monthValue}月${chosen}日",Modifier.weight(1f))
            if (chosen != 0) TextButton({ state.day = 0 }) { Text("查看全月",color = subBlue) }
        }
        // Keep each outgoing agenda bound to its own month. Editing a payment in
        // place must not replay the transition or reset the expanded list.
        AnimatedContent(
            targetState = current to chosen,
            contentKey = { (data,day) -> data.month to day },
            modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopStart,
            label = "日历明细",
            transitionSpec = {
                val direction = targetState.first.month.compareTo(initialState.first.month).coerceIn(-1,1)
                val duration = if (reduced) 0 else 210
                val enter = fadeIn(tween(duration * 4 / 5, delayMillis = duration / 5)) +
                    slideInHorizontally(tween(duration)) { direction * it / 12 }
                val exit = fadeOut(tween(duration / 2)) +
                    slideOutHorizontally(tween(duration / 2)) { -direction * it / 16 }
                (enter togetherWith exit).using(SizeTransform { _,_ -> tween(duration) })
            },
        ) { (data,day) ->
            val active = data.month.page == state.page && day == state.day && !pager.isScrollInProgress
            val linked = data.linked[day].orEmpty()
            val agenda = if (day == 0) data.events else data.grouped[day].orEmpty()
            Column(if (active) Modifier else Modifier.clearAndSetSemantics {}) {
                linked.forEach { (id,name,paid) ->
                    SubSelect(name,"已于 " + paid.day.stamp() + " 支付") { if (active) open(id,paid) }
                }
                if (linked.isEmpty() || agenda.isNotEmpty()) {
                    CalendarAgenda(agenda,day,active,onLongPress,open)
                }
            }
        }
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
        var code by remember { mutableStateOf("") }
        val money = totals.find { it.code == code } ?: totals.firstOrNull()
        if (totals.size>1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(start=5.dp,bottom=8.dp)) {
            totals.forEach { total ->
                Text(total.code,Modifier.clip(CircleShape).background(if(total==money) subBlue.copy(alpha=.14f) else Color.Transparent)
                    .clickable { code = total.code }.padding(horizontal=12.dp,vertical=8.dp),
                    color=if(total==money) subBlue else subDim,fontWeight=FontWeight.Medium,fontSize=14.sp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=7.dp,vertical=3.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            val parts = listOf(
                (if(money!=null && money.refunds.signum()>0) "净支出" else "已付") to money?.net?.money(money.code),
                "待确认" to money?.amountText(money.pending),
                "预计" to money?.amountText(money.expected))
            parts.forEach { (name,value) ->
                Column(Modifier.weight(1f)) {
                    Text(name,fontSize=13.sp,color=subDim)
                    Text(value ?: "—",fontSize=if((value?.length ?: 0)>8) 14.sp else 17.sp,
                        fontWeight=FontWeight.SemiBold,letterSpacing=(-.25).sp)
                }
            }
        }
        if (money!=null && (money.refunds.signum()>0 || money.unknown>0)) Text(
            buildList {
                if(money.refunds.signum()>0) add("已退款 " + money.refunds.money(money.code))
                if(money.unknown>0) add("${money.unknown} 笔金额待补")
            }.joinToString(" · "),Modifier.padding(start=7.dp),color=subDim,fontSize=12.sp)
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
    agenda: List<SubEvent>, chosen: Int, active: Boolean,
    onLongPress: (String) -> Unit, open: (String, CalendarFocus) -> Unit,
) {
    if (agenda.isEmpty()) SubGroup {
        Text(if (chosen == 0) "本月暂无记录" else "当天暂无记录",Modifier.padding(20.dp),fontSize = 14.sp,color = subDim)
    }
    var limit by remember { mutableIntStateOf(24) }
    agenda.take(limit).forEach { event ->
        val s = event.sub
        val date = event.day
        val label = event.label
        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(subPanel)
            .combinedClickable(enabled = active, onClick = { open(event.id,event.focus()) }, onLongClickLabel = "订阅快捷操作",
                onLongClick = { onLongPress(event.id) }, hapticFeedbackEnabled = false)
            .heightIn(min = 70.dp).padding(horizontal = 14.dp,vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(11.dp),verticalAlignment = Alignment.CenterVertically) {
            ServiceLogo(s.title,s.icon,Modifier.size(38.dp))
            Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(listOf(s.title,event.plan).filter(String::isNotBlank).joinToString(" · "),fontSize = 16.sp,fontWeight = FontWeight.SemiBold,maxLines = 1,overflow = TextOverflow.Ellipsis)
                Text("${date.monthValue}月${date.dayOfMonth}日 · $label",color = subDim,fontSize = 13.sp)
            }
            Column(horizontalAlignment = Alignment.End,verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(event.text,fontSize = 16.sp,fontWeight = FontWeight.SemiBold)
                Text(if(s.archived) "已归档" else s.period,fontSize = 13.sp,color = subDim)
            }
        }
        Spacer(Modifier.height(9.dp))
    }
    if (agenda.size>limit) TextButton({limit+=24},Modifier.fillMaxWidth(),enabled = active) { Text("查看更多（剩余 ${agenda.size-limit} 项）") }
}
