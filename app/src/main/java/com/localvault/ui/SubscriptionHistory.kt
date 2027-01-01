package com.localvault.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localvault.domain.subscription.Renewal
import com.localvault.domain.subscription.decimals
import com.localvault.domain.subscription.parseAmount
import java.math.BigDecimal
import java.time.LocalDate

internal fun netTitle(year: Int?) = year?.let { "$it 年净支出" } ?: "已记录净支出"

internal fun Sub.fillPayment(p: UnknownPaid, date: LocalDate, code: String, amount: BigDecimal,
                             until: LocalDate?): Sub {
    val receipt = Paid(date,code,amount,p.bills.firstOrNull(),p.id,p.label,p.bills.drop(1),
        p.plan.ifBlank { planName },priorExpiry = p.priorExpiry,newExpiry = until,
        billingExpiry = true.takeIf { p.bills.isNotEmpty() && until != null },
        priorAnchor = p.priorAnchor,priorPrice = p.priorPrice,priorCurrency = p.priorCurrency,
        appliedPrice = p.appliedPrice,appliedCurrency = p.appliedCurrency)
    // Filling an older renewal must not place it after a dependent purchase.
    var boundary = p.newExpiry.takeIf { p.priorExpiry != null }
    if (boundary != null) {
        for (later in unknown.dropWhile { it.id != p.id }.drop(1)) {
            if (later.priorExpiry == boundary && later.newExpiry != null) boundary = later.newExpiry
        }
    }
    val successor = if (boundary != null) paid.indexOfFirst { it.priorExpiry == boundary } else -1
    val updated = if (successor < 0) paid + receipt else paid.toMutableList().apply { add(successor,receipt) }
    return copy(unknown = unknown - p,paid = updated)
}

private enum class HistoryEdit(val label: String) {
    ADD("补录支付"), PURCHASE("补记首购"), CORRECT("更正支付"), REFUND("登记退款"), FILL("补全金额"),
    EXTRA("补差价"), DOUBLE("额外扣款")
}

@Composable
internal fun SubscriptionHistory(
    s: Sub, paymentId: String?, busy: Boolean, error: String?, cancel: () -> Unit, save: SubSave, today: LocalDate,
) {
    var year by remember { mutableStateOf<Int?>(null) }
    var pickYear by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(s.paid.find { it.id == paymentId }) }
    var unknown by remember { mutableStateOf(s.unknown.find { it.id == paymentId }) }
    var edit by remember { mutableStateOf(if (unknown != null) HistoryEdit.FILL else null) }
    var undo by remember { mutableStateOf<String?>(null) }
    var removeRefund by remember { mutableStateOf<Refund?>(null) }
    val direct = paymentId != null
    val listState = rememberLazyListState()
    val years = remember(s) { (s.paid.map { it.date.year } + s.refunds.map { it.date.year } +
        s.unknown.map { it.date.year }).distinct().sortedDescending() }
    val entries = remember(s,year) {
        s.paid.filter { p -> year == null || p.date.year == year || s.refunds.any { it.paymentId == p.id && it.date.year == year } }
            .asReversed().sortedByDescending { it.date }
    }
    // Direct receipts never create the list window. When drilling into a list,
    // retain its scroll position and filter, and show just one sheet at a time.
    if (!direct && selected == null && edit == null) SubSheet("支付记录",cancel,
        { unknown = null; edit = HistoryEdit.ADD }, cancel = "关闭",done = "补录",enabled = !busy,confirmDiscard = busy) {
        LazyColumn(Modifier.weight(1f,false),state = listState,verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                SubGroup {
                    SubSelect(netTitle(year),s.netSummary(year).ifBlank { "—" })
                    s.unrecordedPurchase?.takeIf { year == null || it.year == year }?.let { day ->
                        SubLine()
                        SubSelect("补记首购",day.stamp()) { edit = HistoryEdit.PURCHASE }
                    }
                    if (years.size > 1) {
                        SubLine()
                        SubSelect("交易年份",year?.toString() ?: "全部") { pickYear = true }
                    }
                }
            }
            items(s.unknown.filter { year == null || it.date.year == year }.sortedByDescending { it.date }) { item ->
                SubGroup {
                    SubSelect(item.date.stamp(),"金额待补") { unknown = item; selected = null; edit = HistoryEdit.FILL }
                }
            }
            items(entries) { item ->
                val refunds = s.refunds.filter { it.paymentId == item.id }
                SubGroup {
                    SubSelect("${item.date.stamp()} · ${item.label}",item.amount.money(item.code)) {
                        selected = item; unknown = null
                    }
                    refunds.sortedByDescending { it.date }.forEach { r ->
                        SubLine()
                        SubSelect("${r.date.stamp()} · 退款","−${r.amount.money(r.code)}") { selected = item }
                    }
                }
            }
            items(s.skipped.filter { year == null || it.year == year }.sortedDescending()) { date ->
                SubGroup {
                    SubSelect(date.stamp(),"已跳过") { undo = "skip:$date" }
                }
            }
            items(s.packages.asReversed()) { q ->
                SubGroup {
                    SubSelect("${q.total} ${q.measure}",q.start?.stamp() ?: "日期未记录")
                    SubLine()
                    SubSelect("用完日期",q.finished?.stamp() ?: if (q.depleted) "未记录" else "尚未用完")
                }
            }
            if (entries.isEmpty() && s.unknown.isEmpty() && s.skipped.isEmpty())
                item { Text("还没有支付记录",Modifier.padding(16.dp),color = subDim) }
        }
    }
    if (pickYear) SubscriptionChoice("交易年份",listOf("" to "全部") + years.map { it.toString() to "${it} 年" },
        year?.toString().orEmpty(),{ pickYear = false },{ year = it.toIntOrNull(); pickYear = false })
    if (edit == null) selected?.let { item ->
        val refunds = s.refunds.filter { it.paymentId == item.id }
        SubSheet("支付明细",{ if (!busy) { if (direct) cancel() else selected = null } },
            cancel = if (direct) "关闭" else "返回",confirmDiscard = busy) {
            Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SubGroup {
                    SubSelect(item.label,item.amount.money(item.code))
                    SubLine()
                    SubSelect("实际支付日",item.date.stamp())
                    val expiry = s.paymentExpiry(item)
                    if (expiry != null || s.unit.timed) {
                        SubLine()
                        if (expiry != null) SubSelect(s.expiryCaption(expiry,today),expiry.stamp())
                        else SubSelect("有效至","补填日期") { edit = HistoryEdit.CORRECT }
                    }
                    if (item.id.startsWith("purchase-v1-")) { SubLine(); SubSelect("来源","从旧版购买信息恢复") }
                    val plan = s.paymentPlan(item)
                    if (plan.isNotBlank()) { SubLine(); SubSelect("套餐",plan) }
                    if (item.bills.isNotEmpty()) {
                        SubLine()
                        SubSelect("对应账期",item.bills.joinToString("、") { it.stamp() })
                    }
                    if (item.id.startsWith("old-")) { SubLine(); SubSelect("来源","沿用旧版记录") }
                    item.changes.forEach { previous -> SubLine(); SubSelect("更正前",previous) }
                    refunds.forEach { r ->
                        SubLine()
                        SubSelect("${r.date.stamp()} 退款",r.amount.money(r.code)) { removeRefund = r }
                    }
                }
                SubGroup {
                    SubSelect("更正","") { edit = HistoryEdit.CORRECT }
                    if (item.amount > s.refunded(item.id)) {
                        SubLine()
                        SubSelect("登记退款","") { edit = HistoryEdit.REFUND }
                    }
                    SubLine()
                    SubSelect("补差价","") { edit = HistoryEdit.EXTRA }
                    SubLine()
                    SubSelect("额外扣款","") { edit = HistoryEdit.DOUBLE }
                    if (refunds.isEmpty()) {
                        SubLine()
                        if (s.hasLaterPurchase(item.id)) SubSelect("撤销支付记录","请先撤销后续购买或续费")
                        else SubSelect("撤销支付记录","") { undo = item.id }
                    }
                }
                error?.let { Text(it,color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    edit?.let { mode ->
        if (mode == HistoryEdit.PURCHASE) PurchaseForm(s,busy,error,{ edit = null },save)
        else TransactionForm(s,mode,selected,unknown,busy,error,{
            if (!busy) {
                if (direct && mode == HistoryEdit.FILL) cancel() else edit = null
            }
        },{ undo = it },save)
    }
    undo?.let { id ->
        val skip = id.startsWith("skip:")
        val restored = if (skip) s.copy(skipped = s.skipped - LocalDate.parse(id.substringAfter(':'))) else s.undoPayment(id)
        VaultDialog(if (skip) "恢复这个账期？" else "撤销这笔记录？",Glyph.EDIT,{ undo = null },
            DialogAction("确认撤销",destructive = true) { save(restored,null,"已撤销") },
            description = if (skip) "该期将重新列为待确认或预计。"
                else if (s.renewal == Renewal.MANUAL && (restored.price != s.price || restored.currency != s.currency))
                    "移除这笔本地支付，恢复之前的有效期、价格和币种。其他付款会保留，不会向平台申请退款。"
                else if (restored.start != s.start || restored.due != s.due || restored.packages != s.packages)
                    "移除这笔本地支付并恢复上次购买信息。其他付款会保留，不会向平台申请退款。"
                else
                "仅移除这笔本地支付，恢复关联账期。后续改价和其他付款会保留，不会向平台申请退款。",
            busy = busy)
    }
    removeRefund?.let { r ->
        VaultDialog("撤销这笔退款记录？",Glyph.EDIT,{ removeRefund = null },
            DialogAction("撤销退款",destructive = true) { save(s.copy(refunds = s.refunds - r),null,"已撤销退款记录") },
            description = "${r.date.stamp()} 的净支出将增加 ${r.amount.money(r.code)}。",busy = busy)
    }
}

@Composable
internal fun PurchaseForm(s: Sub, busy: Boolean, error: String?, cancel: () -> Unit, save: SubSave) {
    TransactionForm(s,HistoryEdit.PURCHASE,null,null,busy,error,cancel,{},save)
}

@Composable
private fun TransactionForm(
    s: Sub, mode: HistoryEdit, item: Paid?, unknown: UnknownPaid?, busy: Boolean, error: String?,
    cancel: () -> Unit, undo: (String) -> Unit, save: SubSave,
) {
    val today = LocalDate.now()
    val exit = remember { SheetController() }
    val correction = mode == HistoryEdit.CORRECT
    val refund = mode == HistoryEdit.REFUND
    val purchase = mode == HistoryEdit.PURCHASE
    val old = if (correction) item else null
    val remaining = if (item != null) item.amount - s.refunded(item.id) else null
    var date by remember { mutableStateOf(if (purchase) requireNotNull(s.unrecordedPurchase) else old?.date ?: unknown?.date ?: today) }
    var input by remember { mutableStateOf(when {
        refund -> remaining?.quantity()
        purchase -> s.amount?.quantity()
        else -> old?.amount?.quantity()
    }.orEmpty()) }
    var code by remember { mutableStateOf(item?.code ?: unknown?.code ?: s.currency) }
    var bills by remember { mutableStateOf(old?.bills ?: unknown?.bills ?: emptyList()) }
    var picker by remember { mutableIntStateOf(0) }
    var stop by remember { mutableStateOf(false) }
    var end by remember { mutableStateOf(today) }
    val originalExpiry = remember(s,old,unknown,purchase) {
        when {
            old != null -> s.paymentExpiry(old)
            unknown != null -> unknown.newExpiry ?: s.billExpiry(unknown.bills)
            purchase && s.fixedTerm && !s.missingDue -> s.due
            else -> null
        }
    }
    val showExpiry = (s.unit.timed || originalExpiry != null) &&
        mode in setOf(HistoryEdit.ADD,HistoryEdit.PURCHASE,HistoryEdit.CORRECT,HistoryEdit.FILL)
    var chosenExpiry by remember { mutableStateOf<LocalDate?>(null) }
    val suggestedExpiry = if (bills != (old?.bills ?: unknown?.bills.orEmpty())) s.billExpiry(bills) else originalExpiry
    val expiryIssue = chosenExpiry?.let { s.paymentExpiryError(old?.id.orEmpty(),it,date) }
    val amount = parseAmount(input,decimals(code))
    var attempted by remember { mutableStateOf(false) }
    var saveIssue by remember(date,code,input,bills,chosenExpiry) { mutableStateOf<String?>(null) }
    val issue = when {
        purchase && (s.unrecordedPurchase == null || s.paid.any { it.date == date } || s.unknown.any { it.date == date }) ->
            "已有支付记录，请先核对明细"
        date > today -> "实际交易日不能晚于今天"
        expiryIssue != null -> expiryIssue
        purchase && s.renewal == Renewal.ENDED && chosenExpiry?.isAfter(today) == true ->
            "已过期的订阅到期日不能晚于今天"
        (correction || mode == HistoryEdit.FILL) && bills.isEmpty() && chosenExpiry == null &&
            suggestedExpiry != null && date != (old?.date ?: unknown?.date) && date > suggestedExpiry ->
            "请同时更正有效期"
        correction && chosenExpiry == null && s.currentPurchase?.id == item?.id && s.fixedTerm && !s.missingDue && date > s.due ->
            "购买日期不能晚于有效期"
        input.isBlank() -> "请填写金额"
        amount == null -> "请填写有效金额，$code 支持 ${decimals(code)} 位小数"
        refund && (amount.signum() <= 0 || amount > requireNotNull(remaining)) -> "退款金额须大于零且不超过剩余实付"
        refund && date < requireNotNull(item).date -> "退款到账不能早于支付日期"
        refund && stop && s.start != null && end < s.start -> "截止日期不能早于开通日期"
        correction && item != null && (amount < s.refunded(item.id) ||
            s.refunds.any { it.paymentId == item.id && (it.code != code || it.date < date) }) ->
            "已有关联退款，请核对币种、金额和日期"
        s.unit.timed && s.renewal == Renewal.TRIAL && s.due in bills &&
            s.schedule.advance() > lastBillDate -> "下一期超出可记录日期范围"
        bills.any { day -> old?.bills?.contains(day) != true && unknown?.bills?.contains(day) != true &&
            s.billAt(day) == null } -> "所选日期没有未结账期，请核对日期或取消关联"
        else -> null
    }
    fun change(amount: BigDecimal): Sub {
        val updated = when (mode) {
            HistoryEdit.REFUND -> {
                val next = s.refund(requireNotNull(item).id,date,amount,today)
                if (stop) next.stop(end,today.plusDays(1)) else next
            }
            HistoryEdit.CORRECT -> {
                val p = requireNotNull(item)
                if (p.date == date && p.code == code && p.amount.compareTo(amount) == 0 && p.bills == bills)
                    chosenExpiry?.let { s.withPaymentExpiry(p.id,it) } ?: s
                else s.correct(p.id,date,code,amount,bills,today,chosenExpiry)
            }
            HistoryEdit.FILL -> s.fillPayment(requireNotNull(unknown),date,code,amount,suggestedExpiry)
            HistoryEdit.PURCHASE -> s.recordPurchase(date,code,amount,today)
            else -> s.record(bills,date,code,amount,today,if (mode == HistoryEdit.ADD) "补录" else mode.label)
        }
        return chosenExpiry?.takeUnless { correction }?.let { until ->
            updated.withPaymentExpiry(unknown?.id ?: updated.paid.last().id,until)
        } ?: updated
    }
    fun commit() {
        attempted = true
        if (issue != null || busy || amount == null) return
        val result = try {
            change(amount)
        } catch (_: IllegalArgumentException) {
            // A corrected price/date can make a previously detached purchase
            // the current purchase. Validate that new relationship before saving.
            saveIssue = if (s.renewal == Renewal.ENDED && chosenExpiry?.isAfter(today) == true)
                "已过期的订阅到期日不能晚于今天" else "请核对支付日期、有效期和对应账期"
            return
        }
        if (correction && result === s) {
            saveIssue = "请先修改支付信息或有效期"
            return
        }
        saveIssue = null
        save(result,exit,when (mode) {
            HistoryEdit.ADD -> "已补录 ${amount.money(code)}"
            HistoryEdit.PURCHASE -> "已补记首购 ${amount.money(code)}"
            HistoryEdit.REFUND -> "已记录退款"
            else -> "已更新支付记录"
        })
    }
    val dateLabel = if (refund) "退款到账日" else "实际支付日"
    SubSheet(mode.label,cancel,{ commit() },done = if (busy) "保存中" else "确认",
        controller = exit,enabled = !busy,confirmDiscard = busy) {
        val problem = if (attempted || input.isNotBlank()) issue ?: saveIssue ?: error else error
        problem?.let { Text(it,Modifier.padding(bottom = 10.dp),color = MaterialTheme.colorScheme.error) }
        Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SubGroup {
                if (purchase) {
                    SubSelect("服务",listOf(s.title,s.planName).filter(String::isNotBlank).joinToString(" · "))
                    SubLine()
                    s.unrecordedPurchase?.let { day ->
                        if (s.billAt(day) != null) {
                            SubSelect("对应账期",day.stamp())
                            SubLine()
                        }
                    }
                }
                if (item != null) {
                    SubSelect("原支付","${item.date.stamp()} · ${item.amount.money(item.code)}")
                    SubLine()
                }
                SubInput(if (refund) "已退金额" else "实付金额",input,"必填",KeyboardType.Decimal,17) { input = it }
                SubLine()
                SubSelect("币种",code,if (refund) null else ({ picker = 1 }))
                SubLine()
                SubSelect(dateLabel,date.stamp()) { picker = 2 }
                if (showExpiry) {
                    SubLine()
                    SubSelect("有效至",(chosenExpiry ?: suggestedExpiry)?.stamp() ?: "未记录") { picker = 5 }
                }
                if ((mode == HistoryEdit.ADD || correction) && s.unit.timed && bills.size <= 1 && !s.archived) {
                    SubLine()
                    SubSelect("对应账期",bills.firstOrNull()?.stamp() ?: "不关联") { picker = 3 }
                    if (bills.isNotEmpty()) TextButton({ bills = emptyList() }) { Text("取消关联",color = subBlue) }
                }
                if (refund && s.unit.timed && !s.archived && !s.expired) {
                    SubLine()
                    SubToggle("同时结束订阅",stop) { stop = it }
                    if (stop) { SubLine(); SubSelect("有效至",end.stamp()) { picker = 4 } }
                }
            }
            if (correction && amount != null && old != null) {
                Text("${old.date.stamp()} · ${old.amount.money(old.code)} → ${date.stamp()} · ${amount.money(code)}",
                    color = subDim,fontSize = 14.sp)
            }
            if (mode == HistoryEdit.FILL && unknown != null) {
                if (s.hasLaterPurchase(unknown.id)) SubSelect("撤销支付记录","请先撤销后续购买或续费")
                else TextButton({ undo(unknown.id) }) { Text("撤销支付记录",color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    val back = { picker = 0 }
    when (picker) {
        1 -> SubscriptionChoice("币种",currencyList,code,back,{ code = it; back() },true)
        2 -> SubscriptionDatePicker(dateLabel,date,back,{ it?.let { v -> date = v }; back() })
        3 -> SubscriptionDatePicker("对应账期",bills.firstOrNull() ?: date,back,{ bills = listOfNotNull(it); back() })
        4 -> SubscriptionDatePicker("有效至",end,back,{ it?.let { v -> end = v }; back() })
        5 -> SubscriptionDatePicker("有效至",chosenExpiry ?: suggestedExpiry ?: date,back,{
            chosenExpiry = it?.takeUnless { day -> day == suggestedExpiry }
            back()
        })
    }
}
