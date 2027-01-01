package com.localvault.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localvault.domain.subscription.*
import java.math.BigDecimal
import java.time.LocalDate

private enum class ResultType(val label: String) {
    PAID("已扣款"), UNKNOWN("已付，金额待补"), FREE("本期免费"), PREPAY("预付多期"),
    SKIP("跳过本期"), FAILED("扣款失败"), STOP("从这期停止"), DECLINE("未转付费"), EXTEND("延长试用")
}

private enum class RenewalField { BILL, PAYMENT, NEXT, CURRENCY, RESULT, MEASURE }

internal fun Sub.applyManualRenewal(
    recorded: Sub, paymentDay: LocalDate, next: LocalDate, fromDue: Boolean,
    custom: Boolean, newPrice: String? = null, code: String = currency,
): Sub {
    val updated = recorded.copy(due = next,
        anchor = when { custom -> next.dayOfMonth; fromDue -> anchor; else -> paymentDay.dayOfMonth },
        price = newPrice ?: price,currency = if (newPrice != null) code else currency)
    // An unpriced payment appends only to unknown, never to the paid ledger.
    val pending = recorded.unknown.getOrNull(unknown.size)
    if (pending != null) return updated.copy(unknown = unknown + pending.copy(
        priorExpiry = due,newExpiry = next,priorAnchor = anchor,
        priorPrice = price.takeIf { newPrice != null },priorCurrency = currency.takeIf { newPrice != null },
        appliedPrice = newPrice,appliedCurrency = code.takeIf { newPrice != null }))
    val appended = recorded.paid.getOrNull(paid.size) ?: return updated
    val receipt = appended.copy(priorExpiry = due,newExpiry = next,priorAnchor = anchor,
        priorPrice = price.takeIf { newPrice != null },priorCurrency = currency.takeIf { newPrice != null },
        appliedPrice = newPrice,appliedCurrency = code.takeIf { newPrice != null })
    return updated.copy(paid = paid + receipt)
}

@Composable
internal fun RenewalSheet(
    s: Sub, selected: Bill?, manual: Boolean, purchase: Boolean,
    busy: Boolean, error: String?, cancel: () -> Unit, save: SubSave,
) {
    val today = LocalDate.now()
    val manualPayment = manual && !purchase
    val quotaPurchase = purchase && s.unit == BillingUnit.QUOTA
    val termPurchase = purchase && s.unit.timed
    val setExpiry = manual || termPurchase
    val exit = remember { SheetController() }
    var bill by remember { mutableStateOf(selected) }
    val trial = s.renewal == Renewal.TRIAL && bill?.date == s.due
    val title = when {
        purchase -> if (s.renewal == Renewal.FREE) "购买付费版" else "再次购买"
        trial -> if (s.trialPending) "确认转付费" else "记录转付费"
        else -> "记录续费"
    }
    var picker by remember { mutableStateOf<RenewalField?>(null) }
    var method by remember { mutableStateOf(ResultType.PAID) }
    var count by remember { mutableStateOf("2") }
    var paymentDay by remember { mutableStateOf(today) }
    var currency by remember(bill) {
        mutableStateOf(bill?.code ?: s.currency)
    }
    var input by remember(bill,method.takeUnless { manualPayment }) {
        mutableStateOf(if (method == ResultType.PREPAY) "" else if (bill == null) s.price else bill?.amount?.quantity().orEmpty())
    }
    var permanent by remember(bill,method.takeUnless { manualPayment }) { mutableStateOf(false) }
    var fromDue by remember { mutableStateOf(!s.missingDue && s.due >= today) }
    // Both manual results extend the same term, including a user-selected end date.
    var rawNext by remember(bill,method.takeUnless { manualPayment },count) { mutableStateOf<LocalDate?>(null) }
    var oneOff by remember { mutableStateOf(true) }
    var volume by remember { mutableStateOf(s.total) }
    var measure by remember { mutableStateOf(s.measure) }
    var warning by remember { mutableStateOf<String?>(null) }
    val prepay = method == ResultType.PREPAY
    val money = method == ResultType.PAID || prepay
    val unknown = method == ResultType.UNKNOWN
    val isPayment = money || unknown || method == ResultType.FREE
    val value = when {
        unknown -> null
        method == ResultType.FREE -> BigDecimal.ZERO
        else -> parseAmount(input,decimals(currency))
    }
    val qty = if (prepay) count.toIntOrNull()?.takeIf { it in 2..120 } ?: 0 else 1
    val selectedBills = remember(bill,qty) {
        val first = bill
        if (first == null || qty == 0) emptyList()
        else listOf(first) + s.preview(first.day.plusDays(1),qty - 1)
    }
    val dates = selectedBills.map { it.date }
    val newCost = method == ResultType.PAID && value != null &&
        (currency != s.currency || s.amount?.compareTo(value) != 0)
    val provisional = remember(s,dates,trial,today) {
        if (trial && s.schedule.advance() <= lastBillDate)
            s.record(dates,today,s.currency,BigDecimal.ZERO,today)
        else s.copy(skipped = s.skipped + dates)
    }
    val nextBill = provisional.nextBill(today.plusDays(1))
    val regular = nextBill?.date
    val next = rawNext ?: when (method) {
        ResultType.FAILED -> today.plusDays(1)
        ResultType.EXTEND -> maxOf(today,s.due).plusDays(7)
        ResultType.DECLINE -> s.trialEnd ?: s.due
        ResultType.STOP -> bill?.date ?: today
        else -> if (setExpiry) s.manualExpiry(paymentDay,fromDue) else if (purchase) null else regular
    }
    val changeDate = rawNext != null && regular != next && !manual && !purchase && isPayment
    val changePrice = permanent && newCost && !manual && !purchase
    val resume = if (regular != null && oneOff && changeDate) provisional.nextBill(regular.plusDays(1))?.date else null
    val issue = when {
        !manual && !purchase && bill == null -> "没有可处理的账期"
        isPayment && paymentDay > today -> "实际支付日不能晚于今天"
        isPayment && s.start != null && paymentDay < s.start && bill?.date?.isBefore(s.start) != true ->
            "实付日不能早于${s.startLabel}"
        money && value == null -> "请填写有效金额，$currency 支持 ${decimals(currency)} 位小数"
        prepay && (qty == 0 || dates.size != qty) -> "请选择 2 至 120 个可用账期"
        quotaPurchase && parseAmount(volume,6)?.signum() != 1 -> "请填写大于零的流量"
        setExpiry && (next == null || next <= paymentDay || !s.missingDue && next <= s.due || next > lastBillDate) -> "新有效期须晚于购买日和原有效期"
        (changePrice || changeDate) && (regular == null || regular < s.due || nextBill.failed) ->
            "请先完成已有的计划变更或重试账期"
        (changePrice || changeDate) && regular != null && (s.covered + dates).any { it >= regular } ->
            "本次调整涉及已处理账期，请在编辑中指定生效日"
        changeDate && (next == null || next <= today || next in dates || next in s.covered) -> "请选择尚未处理的未来日期"
        changeDate && next != null && (s.covered + dates).any { it >= next } -> "下次日期须晚于已支付或跳过的最后一期"
        changeDate && oneOff && (resume == null || next!! >= resume) -> "已跨过下期，请选择从这次起调整"
        method == ResultType.FAILED && (next == null || next < today || bill!!.date > today) -> "仅已到期的账期可安排重试"
        method == ResultType.EXTEND && next!! <= s.due -> "延长日期须晚于原首次扣费日"
        method in listOf(ResultType.STOP,ResultType.DECLINE) && s.start != null && next!! < s.start ->
            "截止日期不能早于开通日期"
        trial && isPayment && s.schedule.advance() > lastBillDate -> "下一期超出可记录日期范围"
        else -> null
    }
    val outcome = when (method) {
        ResultType.SKIP -> "跳过本期"
        ResultType.STOP,ResultType.DECLINE -> "确认停止"
        ResultType.FAILED -> "安排重试"
        ResultType.EXTEND -> "确认延长"
        ResultType.FREE -> "确认免单"
        ResultType.UNKNOWN -> "确认已付"
        else -> "记录 " + (value?.money(currency) ?: "实付")
    }
    fun commit() {
        if (busy || issue != null || warning != null) return
        val updated = when (method) {
            ResultType.SKIP -> s.copy(skipped = s.skipped + dates, retries = s.retries - dates.toSet())
            ResultType.FAILED -> s.copy(retries = s.retries + (dates.single() to requireNotNull(next)))
            ResultType.STOP,ResultType.DECLINE -> s.stop(requireNotNull(next),dates.single())
            ResultType.EXTEND -> s.copy(due = requireNotNull(next),trialEnd = next,anchor = next.dayOfMonth)
            else -> {
                val label = when {
                    purchase -> "再次购买"
                    prepay -> "预付"
                    trial -> "转付费"
                    method == ResultType.FREE -> "免单"
                    manual -> "手动续费"
                    else -> "续费"
                }
                val paid = if (purchase) s.buyAgain(paymentDay,currency,requireNotNull(value),next,today,volume,measure,
                    extendFromDue = fromDue && rawNext == null)
                    else s.record(dates,paymentDay,currency,value,today,label)
                when {
                    manual -> s.applyManualRenewal(paid,paymentDay,requireNotNull(next),fromDue,
                        rawNext != null,input.takeIf { permanent && newCost },currency)
                    (changeDate || changePrice) && regular != null && next != null -> {
                        val plan = paid.copy(due = next,anchor = if (changeDate && !oneOff) next.dayOfMonth else s.anchor,
                            price = if (changePrice) input else s.price,currency = if (changePrice) currency else s.currency)
                        val revised = paid.replan(plan,regular,resume)
                        // Changing a future debit must not rewrite an unrelated overdue period.
                        if (changeDate && s.billExpiry(dates) == regular) {
                            if (unknown) revised.copy(unknown = revised.unknown.dropLast(1) +
                                revised.unknown.last().copy(newExpiry = next))
                            else revised.copy(paid = revised.paid.dropLast(1) + revised.paid.last().copy(newExpiry = next))
                        } else revised
                    }
                    else -> paid
                }
            }
        }
        val message = when {
            !isPayment -> "账期已更新"
            unknown -> "已记录，金额待补"
            setExpiry -> "已记录，有效至 ${next?.stamp()}"
            else -> "已记录 ${value?.money(currency)}" + if (!purchase && next != null) "，下次 ${next.stamp()}" else ""
        }
        save(updated,exit,message)
    }
    SubSheet(title,cancel,controller = exit,confirmDiscard = busy) {
        Column(Modifier.fillMaxWidth().weight(1f,false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SubGroup(Modifier.animateContentSize()) {
                SubSelect("服务",listOf(s.title,s.planName).filter { it.isNotEmpty() }.joinToString(" · "))
                if (bill != null) {
                    SubLine()
                    SubSelect("对应账期",bill!!.date.stamp()) { picker = RenewalField.BILL }
                }
                if (bill != null || manualPayment) {
                    SubLine()
                    SubSelect("本期结果",method.label) { picker = RenewalField.RESULT }
                }
                if (prepay) {
                    SubLine()
                    SubInput("覆盖期数",count,"2–120",KeyboardType.Number,3) { count = it }
                    if (dates.isNotEmpty()) {
                        SubLine()
                        SubSelect("覆盖至",dates.last().stamp())
                    }
                }
                if (quotaPurchase) {
                    SubLine()
                    SubInput("新包流量",volume,measure,KeyboardType.Decimal,19) { volume = it }
                    SubLine()
                    SubSelect("单位",measure) { picker = RenewalField.MEASURE }
                }
                if (money) {
                    SubLine()
                    SubInput(if (prepay) "预付总额" else "本次实付",input,"必填",KeyboardType.Decimal,17) { input = it }
                    SubLine()
                    SubSelect("币种",currency) { picker = RenewalField.CURRENCY }
                }
                if (isPayment) {
                    SubLine()
                    SubSelect(if (method == ResultType.FREE) "免单日期" else "实际支付日",
                        if (paymentDay == today) "今天 · ${today.stamp()}" else paymentDay.stamp()) { picker = RenewalField.PAYMENT }
                    if (bill != null && bill!!.date <= today && bill!!.date != paymentDay) {
                        TextButton({ paymentDay = bill!!.date }) { Text("同账期日",color = subBlue) }
                    }
                    if (newCost && !purchase && (manual || regular != null)) {
                        SubLine()
                        SubToggle("以后也用 ${value?.money(currency)}",permanent) { permanent = it }
                    }
                }
            }
            if (next != null && method != ResultType.SKIP) SubGroup {
                if (setExpiry && !s.missingDue) {
                    SubToggle("从原有效期顺延",fromDue) { fromDue = it; rawNext = null }
                    SubLine()
                }
                val caption = when (method) {
                    ResultType.FAILED -> "重试日期"
                    ResultType.STOP,ResultType.DECLINE -> "有效至"
                    ResultType.EXTEND -> "延长至"
                    else -> if (setExpiry) "新有效期至" else "下次续费"
                }
                SubSelect(caption,if (next <= lastBillDate) next.stamp() else "请指定日期") { picker = RenewalField.NEXT }
                if (changeDate) {
                    SubLine()
                    SubToggle("仅改这一次",oneOff) { oneOff = it }
                }
                if (isPayment && !setExpiry) {
                    SubLine()
                    SubSelect("后续价格",if (changePrice) value!!.money(currency) else
                        nextBill?.amount?.money(nextBill.code) ?: "待定")
                    if (!prepay && bill != null && paymentDay != bill!!.date) {
                        TextButton({
                            rawNext = s.schedule.copy(renewal = Renewal.AUTO,due = paymentDay,anchorDay = paymentDay.dayOfMonth).advance()
                            oneOff = false
                        }) { Text("从实付日起算",color = subBlue) }
                    }
                }
            }
            if (trial && isPayment) {
                val missed = provisional.pendingCount(today)
                if (missed > 0) Text("转付费后另有 $missed 期需核对，不会自动记为已支付。",color = subDim)
            }
            if (method == ResultType.SKIP) Text("本期不计支出，保留后续计划。",color = subDim)
            if (method == ResultType.STOP || method == ResultType.DECLINE)
                Text("本期及后续不再预计扣费。请在平台确认是否已停止。",color = subDim)
            (warning ?: issue ?: error)?.let { Text(it,color = MaterialTheme.colorScheme.error) }
            Button({ commit() },Modifier.fillMaxWidth().heightIn(min = 52.dp),enabled = !busy && issue == null && warning == null,
                colors = ButtonDefaults.buttonColors(containerColor = subBlue,contentColor = Color.White)) {
                Text(outcome,fontSize = 17.sp)
            }
        }
    }
    val back = { picker = null }
    when (picker) {
        RenewalField.RESULT -> {
            val options = if (manualPayment) listOf(ResultType.PAID,ResultType.UNKNOWN)
            else ResultType.entries.filter {
                when (it) {
                    ResultType.SKIP,ResultType.STOP,ResultType.PREPAY -> !trial
                    ResultType.FAILED -> !trial && bill!!.date <= today
                    ResultType.DECLINE,ResultType.EXTEND -> trial
                    else -> true
                }
            }
            SubscriptionChoice("本期结果",options.map { it.name to it.label },method.name,back,{
                method = ResultType.valueOf(it)
                back()
            })
        }
        RenewalField.BILL -> SubscriptionDatePicker("对应账期",bill!!.date,back,{ date ->
            val new = date?.let { s.billAt(it) }
            if (new == null) {
                val paid = s.paid.firstOrNull { date in it.bills }
                warning = if (paid != null) "这期已于 ${paid.date.stamp()} 支付，可在支付记录中更正或补差价"
                    else "所选日期没有可确认的账期，请重新选择"
            } else {
                warning = null
                method = ResultType.PAID
                bill = new
            }
            back()
        })
        RenewalField.CURRENCY -> SubscriptionChoice("币种",currencyList,currency,back,{ currency = it; back() },true)
        RenewalField.MEASURE -> SubscriptionChoice("单位",listOf("MB","GB","TB","MiB","GiB","TiB").map { it to it },
            measure,back,{ measure = it; back() })
        RenewalField.PAYMENT -> SubscriptionDatePicker("实际支付日",paymentDay,back,{ day ->
            if (day != null) {
                paymentDay = day
                if (setExpiry) { fromDue = !s.missingDue && day <= s.due; rawNext = null }
            }
            back()
        })
        RenewalField.NEXT -> SubscriptionDatePicker("选择日期",next?.takeIf { it <= lastBillDate } ?: today,back,{
            rawNext = it; back()
        })
        null -> Unit
    }
}
