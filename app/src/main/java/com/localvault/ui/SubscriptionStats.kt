package com.localvault.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localvault.data.local.WalletRow
import com.localvault.ui.theme.ContinuousCorners
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.launch

private enum class StatPeriod(val title: String, val current: String, val empty: String) {
    MONTH("月度", "本月", "该月暂无支出"),
    YEAR("年度", "本年", "该年暂无支出"),
}

private data class StatRange(val period: StatPeriod, val month: YearMonth) {
    val annual get() = period == StatPeriod.YEAR
    val months get() = if (annual) 1..12 else month.monthValue..month.monthValue
}

private class Expense(val sub: Sub, val payments: List<Paid>, val color: Color) {
    val total = payments.sumOf { it.amount }
}

private class Summary(val totals: MoneyPeriod, val expenses: List<Expense>) {
    val code get() = totals.code
    val total get() = totals.paid
    val count get() = expenses.sumOf { it.payments.size }
}

// Assign each record (not just each title) its own color across months and currencies.
private val chartPalette = listOf(
    Color(0xFF418AF8), Color(0xFFFF9431), Color(0xFFAB78FA), Color(0xFF16B7AE),
    Color(0xFFFC627D), Color(0xFFE6B32C), Color(0xFF6671E9), Color(0xFF51BCE8),
)
private fun chartColor(index: Int) = chartPalette.getOrNull(index)
    ?: Color.hsv((index * 137.508f) % 360f, .58f + (index % 3) * .1f, .86f)

private fun summarize(items: List<Pair<String,Sub>>, today: LocalDate, range: StatRange): List<Summary> {
    val from = range.month.withMonth(range.months.first).atDay(1)
    val to = range.month.withMonth(range.months.last).atEndOfMonth()
    val expenses = mutableMapOf<String, MutableList<Expense>>()
    items.forEachIndexed { index, (_, s) ->
        s.payments.filter { it.amount.signum() > 0 && it.date in from..to }.groupBy { it.code }
            .forEach { (code, records) ->
                expenses.getOrPut(code) { mutableListOf() }.add(Expense(s, records, chartColor(index)))
            }
    }
    return items.events(from,to,today).moneyPeriods().map {
        Summary(it,expenses[it.code].orEmpty().sortedByDescending { expense -> expense.total })
    }
}

@Composable
private fun PeriodPicker(value: StatPeriod, reduced: Boolean, change: (StatPeriod) -> Unit) {
    val position = animateFloatAsState(value.ordinal.toFloat(), if (reduced) tween(0) else spring(.84f,420f),label = "统计周期")
    val options = StatPeriod.entries
    val active = if (subNight) Color(0xFF606064) else Color.White
    val track = if (subNight) Color(0xFF2A2A2D) else Color(0xFFE2E2E9)
    Box(Modifier.fillMaxWidth().clip(CircleShape).background(track).padding(3.dp)) {
        Box(Modifier.matchParentSize()) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(1f / options.size)
                .graphicsLayer { translationX = position.value * size.width }
                .shadow(2.dp,CircleShape).background(active,CircleShape))
        }
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            options.forEach { period ->
                val selected = value == period
                val tint by animateColorAsState(
                    if (selected) MaterialTheme.colorScheme.onSurface else subDim, tween(if (reduced) 0 else 170),label = "周期文字")
                Box(Modifier.weight(1f).selectable(
                    selected = selected, interactionSource = remember { MutableInteractionSource() },
                    indication = null, role = Role.Tab, onClick = { if (!selected) change(period) },
                ).heightIn(min = 37.dp).padding(vertical = 6.dp),contentAlignment = Alignment.Center) {
                    Text(period.title,color = tint,fontSize = 15.sp,fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
internal fun SubPeriodNavigator(
    value: YearMonth, annual: Boolean, currentLabel: String, onCurrent: () -> Unit,
    stepBase: () -> YearMonth = { value }, change: (YearMonth) -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    val label = if (annual) "${value.year}年" else "${value.year}年${value.monthValue}月"
    fun shift(step: Long) {
        val from = stepBase()
        val next = if (annual) from.plusYears(step) else from.plusMonths(step)
        if (next.year in 1..9999) change(next)
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clip(MaterialTheme.shapes.small)
            .clickable(onClickLabel = if (annual) "选择年份" else "选择月份") { picking = true }
            .heightIn(min = 44.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f, false), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(6.dp))
            Canvas(Modifier.size(12.dp)) {
                val a = Offset(size.width * .1f, size.height * .35f)
                val b = Offset(size.width * .5f, size.height * .75f)
                val c = Offset(size.width * .9f, size.height * .35f)
                drawLine(Color.Gray, a, b, 1.8.dp.toPx(), StrokeCap.Round)
                drawLine(Color.Gray, b, c, 1.8.dp.toPx(), StrokeCap.Round)
            }
        }
        SubDateButton(if (annual) "上一年" else "上个月", "‹") { shift(-1) }
        SubDateButton(currentLabel, currentLabel, onCurrent)
        SubDateButton(if (annual) "下一年" else "下个月", "›") { shift(1) }
    }
    if (picking) {
        var year by remember { mutableIntStateOf(value.year) }
        var month by remember { mutableIntStateOf(value.monthValue) }
        val motion = remember { SheetController() }
        SubSheet(if (annual) "选择年份" else "选择月份", { picking = false }, {
            val selected = YearMonth.of(year, month)
            motion.finish {
                picking = false
                change(selected)
            }
        }, controller = motion) {
            Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(subPanel),
                contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(42.dp)
                    .background(subDim.copy(alpha = .13f), MaterialTheme.shapes.extraSmall))
                Row(Modifier.fillMaxWidth()) {
                    NumberWheel(1, 9999, year, "年") { year = it }
                    if (!annual) NumberWheel(1, 12, month, "月") { month = it }
                }
            }
        }
    }
}

private class MonthBar(expenses: List<Expense>, month: Int) {
    val pieces = expenses.mapNotNull { expense ->
        val total = expense.payments.filter { it.date.monthValue == month }.sumOf { it.amount }
        if (total.signum() > 0) expense.color to total else null
    }
    val total = pieces.sumOf { it.second }
}

@Composable
private fun AnnualChart(summary: Summary?, year: Int, today: LocalDate, select: (Int) -> Unit) {
    val bars = remember(summary) { (1..12).map { MonthBar(summary?.expenses.orEmpty(), it) } }
    val highest = bars.maxOf { it.total }
    val peak = maxOf(highest, summary?.totals?.lines?.filter { it.type == EventType.REFUND }?.groupBy { it.day.monthValue }
        ?.values?.maxOfOrNull { entries -> entries.sumOf { it.amount ?: BigDecimal.ZERO } } ?: BigDecimal.ZERO).toFloat()
    // Retain the build 15 year-to-date denominator for the current year.
    val months = if (year == today.year) today.monthValue else 12
    val mean = summary?.totals?.net?.divide(months.toBigDecimal(), 9, RoundingMode.HALF_UP) ?: BigDecimal.ZERO
    val green = if (subNight) Color(0xFF48DD88) else Color(0xFF007A41)
    val grid = subDim.copy(alpha = .13f)
    val column = subDim.copy(alpha = .09f)
    val monthlyRange = if (months == 1) "1月" else "1–${months}月"
    val barShape = remember { ContinuousCorners(4.dp, topOnly = true) }
    val dash = with(LocalDensity.current) {
        PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
    }
    Spacer(Modifier.height(16.dp))
    if (summary != null && year <= today.year) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.width(24.dp).height(8.dp)) {
                drawLine(green, Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx(), pathEffect = dash)
            }
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Text("$monthlyRange 月均净支出", color = subDim, fontSize = 12.sp)
                Text(mean.money(summary.code), color = green, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            if (peak > 0f) Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text("最高实付", color = subDim, fontSize = 12.sp)
                Text(highest.money(summary.code), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Box(Modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(132.dp)) {
            repeat(5) { index ->
                val y = size.height * index / 4
                drawLine(grid, Offset(0f, y), Offset(size.width, y), .5.dp.toPx())
            }
        }
        Row(Modifier.fillMaxWidth()) {
            bars.forEachIndexed { index, bar ->
                val month = index + 1
                val refund = summary?.totals?.lines?.filter { it.type == EventType.REFUND && it.day.monthValue == month }?.sumOf { it.amount ?: BigDecimal.ZERO } ?: BigDecimal.ZERO
                val amount = if (summary == null) "暂无支出" else "实付 " + bar.total.money(summary.code) + "，退款 " + refund.money(summary.code)
                Column(Modifier.weight(1f).clip(barShape)
                    .semantics { contentDescription = "${month}月，$amount" }
                    .clickable(onClickLabel = "查看月度明细") { select(month) },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth(.70f).height(132.dp).background(column, barShape),
                        contentAlignment = Alignment.BottomCenter) {
                        if (refund.signum() > 0 && peak > 0f) {
                            Box(Modifier.align(Alignment.BottomEnd).fillMaxHeight((refund.toFloat()/peak).coerceIn(0f,1f))
                                .fillMaxWidth(.26f).background(Color(0xFFE37C5A),barShape))
                        }
                        if (bar.total.signum() > 0 && peak > 0f) {
                            Canvas(Modifier.align(Alignment.BottomStart).fillMaxWidth(if (refund.signum()>0) .68f else 1f).fillMaxHeight((bar.total.toFloat() / peak).coerceIn(0f, 1f))
                                .clip(barShape)) {
                                var bottom = size.height
                                bar.pieces.forEach { (color, value) ->
                                    val height = size.height * (value.toFloat() / bar.total.toFloat())
                                    bottom -= height
                                    drawRect(color, Offset(0f, bottom), Size(size.width, height))
                                }
                            }
                        }
                    }
                    Text(month.toString(), Modifier.padding(top = 5.dp).clearAndSetSemantics {},
                        color = subDim, fontSize = 11.sp, maxLines = 1)
                }
            }
        }
        if (peak > 0f && mean.signum()>0 && mean.toFloat()<=peak) Canvas(Modifier.fillMaxWidth().height(132.dp)) {
            val level = (size.height * (1f - mean.toFloat() / peak)).coerceIn(0f, size.height)
            drawLine(green, Offset(0f, level), Offset(size.width, level), 1.7.dp.toPx(), pathEffect = dash)
        }
    }
}

@Composable
private fun SummaryHeader(
    summary: Summary, range: StatRange, today: LocalDate, select: (Int) -> Unit,
) {
    val start = lerp(subPanel, Color(0xFF7851B2), if (subNight) .48f else .18f)
    val end = lerp(subPanel, Color(0xFF5579CE), if (subNight) .14f else .06f)
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
        .background(Brush.linearGradient(listOf(start, end))).padding(18.dp)) {
        val money = summary.totals
        val label = (if (range.annual) "年度" else "月度") + (if (money.refunds.signum()>0) "净支出" else "已付")
        Text("$label  ·  ${summary.code}",fontSize = 14.sp,color = subDim)
        val text = money.net.money(summary.code)
        Text(text,Modifier.padding(vertical = 5.dp),fontSize = if (text.length > 13) 24.sp else 32.sp,
            fontWeight = FontWeight.SemiBold,letterSpacing = (-.9).sp)
        Text(buildList {
            add("${summary.count} 笔支付")
            if (money.unknown > 0) add("${money.unknown} 笔待补金额")
            if (money.refunds.signum()>0) add("已付 " + money.paid.money(summary.code))
        }.joinToString("  ·  "),fontSize = 14.sp,color = subDim)
        if (money.refunds.signum()>0) Text("已退款 " + money.refunds.money(summary.code),
            color = Color(0xFFE37C5A),fontSize = 14.sp)
        if (money.pending.isNotEmpty() || money.expected.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top=14.dp)) {
            for ((title,lines) in listOf("待确认" to money.pending,"预计" to money.expected)) {
                if (lines.isNotEmpty()) Column(Modifier.weight(1f)) {
                    Text("$title · ${lines.size} 笔",color=subDim,fontSize=13.sp)
                    Text(money.amountText(lines),fontSize=16.sp,fontWeight=FontWeight.SemiBold)
                }
            }
        }
        if (range.annual) AnnualChart(summary, range.month.year, today, select)
    }
}

@Composable
private fun ExpenseRow(expense: Expense, total: BigDecimal) {
    val sub = expense.sub
    val share = expense.total.divide(total, 6, RoundingMode.HALF_UP)
    val percent = share.movePointRight(2).setScale(1, RoundingMode.HALF_UP).quantity()
    val detail = expense.payments.singleOrNull()?.date?.stamp() ?: "${expense.payments.size} 笔支付"
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp,horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),verticalAlignment = Alignment.CenterVertically) {
        ServiceLogo(sub.title, sub.icon, Modifier.size(38.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(expense.color, CircleShape))
                Spacer(Modifier.width(6.dp))
                Text(listOf(sub.title,sub.planName).filter { it.isNotBlank() }.joinToString(" · "), Modifier.weight(1f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(expense.total.money(expense.payments.first().code), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            Box(Modifier.fillMaxWidth().height(5.dp).background(subDim.copy(alpha = .14f), CircleShape)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(share.toFloat().coerceIn(0f,1f))
                    .background(expense.color, CircleShape))
            }
            Text("$detail  ·  占 $percent%", fontSize = 12.sp, color = subDim)
        }
    }
}

@Composable
internal fun SubscriptionStats(rows: List<WalletRow>, today: LocalDate, initial: YearMonth,
    goTo: (LocalDate) -> Unit, close: () -> Unit) {
    val feedback = LocalContent.current.feedback
    var selected by remember { mutableStateOf<MoneyPeriod?>(null) }
    var purchase by remember { mutableStateOf<WalletRow?>(null) }
    var range by remember { mutableStateOf(StatRange(StatPeriod.MONTH, initial)) }
    val subscriptions = remember(rows) { rows.sortedBy { it.id }.map { it.id to it.subscription() } }
    val reduced = LocalRows.current.find { it.id == "prefs" }?.fields()?.optBoolean("reduced") == true
    SubSheet("订阅统计", close, cancel = "关闭") {
        PeriodPicker(range.period, reduced) { feedback.tick(); range = range.copy(period = it) }
        SubPeriodNavigator(range.month, range.annual, range.period.current,
            onCurrent = { range = range.copy(month = YearMonth.from(today)) }
        ) { range = range.copy(month = it) }
        Crossfade(targetState = range, modifier = Modifier.fillMaxWidth().weight(1f, false).height(470.dp),
            animationSpec = tween(if (reduced) 0 else 180), label = "切换统计") { target ->
            val summaries by produceState<List<Summary>?>(null, subscriptions, today, target) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { summarize(subscriptions,today,target) }
            }
            val snapshot = summaries ?: return@Crossfade
            val missing = remember(subscriptions, target, today) {
                subscriptions.mapNotNull { (id, sub) ->
                    val day = sub.unrecordedPurchase ?: return@mapNotNull null
                    if (day <= today && day.year == target.month.year && day.monthValue in target.months)
                        Triple(id, sub, day) else null
                }.sortedByDescending { it.third }
            }
            var showAllMissing by remember(target) { mutableStateOf(false) }
            val selectMonth: (Int) -> Unit = { range = StatRange(StatPeriod.MONTH, target.month.withMonth(it)) }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 12.dp)) {
                if (missing.isNotEmpty()) {
                    item {
                        Text("待补首购 · 未计入支出", Modifier.padding(start = 4.dp,bottom = 8.dp),
                            fontWeight = FontWeight.SemiBold,fontSize = 15.sp)
                    }
                    items(if (showAllMissing) missing else missing.take(2)) { (id, sub, day) ->
                        SubGroup {
                            SubSelect(day.stamp().takeLast(5),listOf(sub.title,sub.planName,"补记")
                                .filter(String::isNotBlank).joinToString(" · ")) {
                                purchase = rows.firstOrNull { it.id == id }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (missing.size > 2) item {
                        SubSelect(if (showAllMissing) "收起" else "查看全部待补首购","${missing.size} 笔") {
                            showAllMissing = !showAllMissing
                        }
                    }
                }
                if (snapshot.isEmpty() && missing.isEmpty()) item {
                    SubGroup {
                        Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(target.period.empty, color = subDim, fontSize = 15.sp)
                            if (target.annual) AnnualChart(null, target.month.year, today, selectMonth)
                        }
                    }
                }
                snapshot.forEach { summary ->
                    item {
                        Box(Modifier.clip(MaterialTheme.shapes.extraLarge).clickable(onClickLabel = "查看收支明细") {
                            selected = summary.totals
                        }) { SummaryHeader(summary, target, today, selectMonth) }
                        SubSelect("收支明细", "${summary.totals.lines.size} 项") { selected = summary.totals }
                        if (summary.expenses.isNotEmpty()) Text("支出占比",
                            Modifier.padding(top = 20.dp, start = 4.dp, bottom = 4.dp),
                            fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    }
                    items(summary.expenses) { expense -> ExpenseRow(expense, summary.total) }
                    item { Spacer(Modifier.height(14.dp)) }
                }
            }
        }
    }
    purchase?.let { source ->
        val model = LocalContent.current
        val scope = rememberCoroutineScope()
        var busy by remember(source) { mutableStateOf(false) }
        var error by remember(source) { mutableStateOf<String?>(null) }
        val original = remember(source) { source.subscription() }
        PurchaseForm(original,busy,error,{ if (!busy) purchase = null }) { updated, exit, message ->
            if (busy) return@PurchaseForm
            if (source !in rows) {
                error = "记录已变更，请返回后重新核对"
                return@PurchaseForm
            }
            busy = true
            scope.launch {
                if (model.putRow(updated.saved(source.id))) {
                    feedback.success()
                    model.confirm(message)
                    if (exit != null) exit.finish { purchase = null } else purchase = null
                } else {
                    busy = false
                    error = "保存失败，原记录已保留"
                }
            }
        }
    }
    selected?.let { period ->
        SubSheet("收支明细 · " + period.code, { selected = null },cancel="关闭") {
            LazyColumn(Modifier.weight(1f,false)) {
                items(period.lines.reversed()) { line ->
                    SubSelect(line.day.stamp().takeLast(5) + " · " + line.label,
                        line.sub.title + "  " + line.text) {
                        selected = null
                        goTo(line.day)
                    }
                }
            }
        }
    }
}
