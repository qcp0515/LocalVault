package com.localvault.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localvault.data.local.WalletRow
import com.localvault.domain.model.EntrySummary
import com.localvault.domain.subscription.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Currency
import java.util.Locale
import java.util.UUID

private enum class Field { PERIOD, UNIT, CURRENCY, STATE, START, DATE, FINISHED, ALERT, ACCOUNT, MEASURE, RULE, END, EFFECTIVE }

internal fun Sub.firstEffectiveDay(today: LocalDate) =
    takeIf { renewal == Renewal.AUTO && unit.timed }?.nextBill(today.plusDays(1))?.day

// The picker shows the retry day. Its ledger key remains the original bill date.
internal fun Sub.effectiveBill(day: LocalDate): Bill? =
    nextBill(day)?.takeIf { it.day == day }

internal fun Sub.retryPlanIssue(changed: Sub, effective: LocalDate, resume: LocalDate?): String? {
    val retry = effectiveBill(effective)?.takeIf { it.failed } ?: return null
    val next = schedule.upcoming(retry.date.plusDays(1))
    if (retry.date < due || next != null && next <= effective ||
        changed.schedule.copy(due = retry.date).advance() <= changed.due)
        return "重试已跨账期，请先处理重试或选择之后的生效账期"
    if (changed.due != effective && resume == null)
        return "重试日期仅可单次调整，长期改期请选择之后的生效账期"
    return null
}

internal fun Sub.editPlan(changed: Sub, effective: LocalDate, resume: LocalDate?): Sub {
    val retry = effectiveBill(effective)?.takeIf { it.failed } ?: return replan(changed,effective,resume)
    require(retryPlanIssue(changed,effective,resume) == null)
    // Keep the original pending period even when moving its retry once.
    return replan(changed.copy(due = retry.date,retries = retries + (retry.date to changed.due)),retry.date)
}

private val periods = listOf(
    "WEEK1" to "每周", "DAY30" to "每 30 天", "DAY31" to "每 31 天",
    "MONTH1" to "每月按指定日期",
    "MONTH3" to "每季度", "MONTH6" to "每半年", "YEAR1" to "每年",
    "LIFETIME" to "终身", "QUOTA" to "不限时流量包", "custom" to "自定义周期",
)
private fun fixedDayLabel(day: Int) = "固定 $day 日" + if (day >= 29) "，短月取月底" else ""

private val alerts = listOf("off" to "关闭") +
    listOf(0,1,3,7,14,30).map { it.toString() to leadLabel(it) } + ("custom" to "自定义天数")

internal val currencyList by lazy {
    val preferred = listOf("CNY","USD","HKD","EUR","TWD","JPY","GBP","KRW","SGD","CAD","AUD","INR","TRY")
    Currency.getAvailableCurrencies().filter { it.defaultFractionDigits in 0..4 }.sortedWith(
        compareBy<Currency> { preferred.indexOf(it.currencyCode).let { index -> if (index == -1) Int.MAX_VALUE else index } }
            .thenBy { it.currencyCode }
    ).map { it.currencyCode to (it.getDisplayName(Locale.SIMPLIFIED_CHINESE) + "  ·  " + it.currencyCode) }
}

internal fun EntrySummary.subLinkLabel() = title + if (username.isBlank()) "" else
    "  ·  " + if (username.length <= 3) "•••" else username.take(2) + "•••" + username.takeLast(1)

@Composable
internal fun SubscriptionEditor(
    row: WalletRow?, draft: WalletRow?, accounts: List<EntrySummary>,
    model: VaultContentViewModel, close: () -> Unit,
    chooseIcon: @Composable (String,String,(String) -> Unit) -> Unit,
) {
    val rows = LocalRows.current
    val snapshot = remember(row?.id) { row ?: draft }
    val today = LocalDate.now()
    val saved = remember(snapshot) { snapshot?.subscription() }
    val firstFuture = remember(saved,today) {
        saved?.firstEffectiveDay(today)
    }
    val original = remember(snapshot) {
        val recent = rows.asSequence().filter { it.kind == "sub" && !it.id.startsWith("draft:") }
            .map { it.subscription() }.maxByOrNull { it.paid.lastOrNull()?.date ?: it.start ?: LocalDate.MIN }
        when {
            saved == null -> newSubscription(today,recent?.currency ?: "CNY")
            row != null && firstFuture != null && saved.due <= firstFuture -> saved.copy(due = firstFuture)
            else -> saved
        }
    }
    val targetId = remember(row?.id) { row?.id ?: UUID.randomUUID().toString() }
    var sub by remember(row?.id) { mutableStateOf(original) }
    var choice by remember { mutableStateOf<Field?>(null) }
    var prompt by remember { mutableStateOf(false) }
    var duplicate by remember { mutableStateOf<Sub?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val exit = remember { SheetController() }
    val periodKey = sub.unit.name + if (sub.unit.timed) sub.interval else ""
    var customPeriod by remember { mutableStateOf(periods.none { it.first == periodKey }) }
    var timedUnit by remember { mutableStateOf(original.unit.takeIf { it.timed }) }
    var customLead by remember { mutableStateOf(alerts.none { it.first == sub.days }) }
    var autoDate by remember(row?.id) { mutableStateOf(row == null && draft == null) }
    var effective by remember { mutableStateOf(original.due) }
    var oneOff by remember { mutableStateOf(true) }
    val editingAuto = row != null && original.unit.timed && original.renewal == Renewal.AUTO && !original.missingDue
    val changing = editingAuto && sub.unit.timed && sub.renewal == Renewal.AUTO
    val shift = changing && sub.due != effective && sub.unit == original.unit && sub.interval == original.interval
    val resume = if (shift && oneOff) saved?.nextBill(effective.plusDays(1))?.date else null
    val showNewPurchase = row == null && !sub.existing && !(sub.unit.timed && sub.renewal.trial)
    val direct = sub.purchasePriced && sub.start != null && !sub.trialStart && !sub.beganWithTrial &&
        (row == null || saved?.purchasePriced == true && !saved.trialStart)
    val purchaseDay = if (showNewPurchase || direct || saved?.trialStart == true && row != null) null else sub.unrecordedPurchase
    val editDay = sub.start
    val priceChanged = sub.price != original.price || sub.currency != original.currency
    val matched = if (direct && row != null && editDay == original.start) original.currentPurchase else null
    val offerPurchase = direct && row != null && editDay != null &&
        (editDay != original.start || priceChanged) && editDay !in sub.covered &&
        sub.paid.none { it.date == editDay } && sub.unknown.none { it.date == editDay }
    var addPurchase by remember(editDay,offerPurchase) { mutableStateOf(true) }
    val changedPlan = sub.schedule != original.schedule || sub.price != original.price || sub.currency != original.currency ||
        sub.planName != original.planName || sub.trialEnd != original.trialEnd || sub.missingDue != original.missingDue
    val needsPrompt = sub != original || (row == null && draft != null)
    fun changePlan(value: Sub) {
        error = null
        val start = value.start
        val length = value.interval.toIntOrNull()
        sub = when {
            !autoDate || !value.unit.timed || start == null || length == null || length !in 1..9999 -> value
            value.renewal.trial -> value
            else -> {
                val next = Schedule(value.unit,length,Renewal.AUTO,start,value.anchor,value.rule).advance()
                value.copy(due = if (next.year > 9999) value.due else next)
            }
        }
    }
    fun dismiss() {
        if (!saving) {
            if (needsPrompt) prompt = true else close()
        }
    }
    fun prepare(): Sub? {
        error = sub.error()
        if (error != null) return null
        fun invalid(reason: String): Sub? { error = reason; return null }
        val extra = sub.initialPrice?.takeIf { purchaseDay != null && it.isNotBlank() }
        val firstAmount = extra?.let {
            parseAmount(it,decimals(sub.currency)) ?: return invalid("请检查首购实付金额")
        }
        fun withPurchase(value: Sub): Sub? {
            if (firstAmount != null && purchaseDay != null)
                return value.recordPurchase(purchaseDay,sub.currency,firstAmount,today)
            if (matched != null && priceChanged) {
                val amount = value.amount ?: return invalid("如需撤销这笔实付，请到支付记录中操作")
                if (amount < value.refunded(matched.id) || value.refunds.any { it.paymentId == matched.id && it.code != value.currency })
                    return invalid("已有关联退款，请核对币种和金额")
                if (matched.code != value.currency || matched.amount.compareTo(amount) != 0)
                    return value.correct(matched.id,matched.date,value.currency,amount,matched.bills,today)
            }
            if (offerPurchase && addPurchase) {
                val amount = value.amount ?: return invalid("请填写实付金额或关闭新增支付记录")
                if (value.billAt(editDay) != null) return invalid("该日已有账期，请在详情中确认")
                if (value.paid.isEmpty() && value.unknown.isEmpty())
                    return value.record(emptyList(),editDay,value.currency,amount,today,"首购")
                if (original.start?.let { editDay < it } == true)
                    return invalid("更早的购买请在支付记录中补录")
                if (value.fixedTerm && (value.due <= editDay || !original.missingDue && value.due <= original.due))
                    return invalid("再次购买请延长有效期，或关闭新增支付记录")
                if (original.unit != value.unit) return invalid("请先保存订阅类型，再记录购买")
                val purchased = original.copy(planName = value.planName).buyAgain(editDay,value.currency,amount,
                    value.due.takeIf { value.fixedTerm },today,value.total,value.measure)
                return value.copy(paid = purchased.paid,packages = purchased.packages,
                    renewal = purchased.renewal,anchor = purchased.anchor,used = purchased.used)
            }
            return value
        }
        if (row == null) {
            if (!showNewPurchase && !direct) return withPurchase(sub)
            val input = if (sub.schedule.recurring) sub.initialPrice ?: sub.price else sub.price
            val start = sub.start
            if (input.isBlank()) return sub
            if (start == null) return invalid("请填写购买日期")
            val value = parseAmount(input,decimals(sub.currency)) ?: return invalid("请检查首购金额")
            if (sub.schedule.recurring && sub.due == start) return invalid("续费日须晚于购买日期")
            return sub.record(emptyList(),start,sub.currency,value,label = "首购")
        }
        val old = requireNotNull(saved)
        if (!changedPlan) return withPurchase(sub.copy(due = old.due))
        if (changing && old.archived) return invalid("请先恢复归档，再调整自动续费计划")
        if (changing) old.retryPlanIssue(sub,effective,resume)?.let { return invalid(it) }
        if (shift && oneOff && (resume == null || sub.due >= resume)) return invalid("已跨过下期，请选择从这次起调整")
        if (changing && effective < old.due)
            return invalid("已安排 ${old.due.stamp()} 的计划，请从该期或之后调整")
        if (!editingAuto && sub.schedule.recurring && sub.due < today)
            return invalid("请指定今天或以后的下一次扣费日，历史支付请在详情中补录")
        val cutoff = when {
            changing -> effective
            old.renewal == Renewal.TRIAL -> minOf(old.due,sub.due)
            sub.schedule.recurring -> minOf(today.plusDays(1),sub.due)
            else -> today.plusDays(1)
        }
        if (changing && (effective <= today || old.effectiveBill(effective) == null))
            return invalid("请选择尚未支付的未来账期，历史账期请在详情中处理")
        if (sub.schedule.recurring && editingAuto && sub.due <= today)
            return invalid("变更日期须在今天之后，已发生的账期请在详情中处理")
        if (changing && old.covered.any { it >= minOf(sub.due,cutoff) })
            return invalid("已处理至 ${old.covered.maxOrNull()?.stamp()}，请选择之后的生效账期")
        if (changing && sub.due < cutoff && old.bills(sub.due,cutoff.minusDays(1)).isNotEmpty())
            return invalid("新日期与前一期重叠，请先核对账期")
        val plan = if (changing) old.editPlan(sub,cutoff,resume) else old.replan(sub,cutoff,resume)
        val edited = withPurchase(plan) ?: return null
        if (!edited.unit.timed || edited.start != old.start || !old.missingDue && edited.due == old.due ||
            old.planName.isNotBlank() && edited.planName != old.planName)
            return edited
        // Correcting the active purchase's date in the editor must agree with
        // its receipt. A plan change or a new purchase keeps the old snapshot.
        val receipt = when {
            old.fixedTerm && edited.fixedTerm -> old.currentPurchase
            old.renewal == Renewal.MANUAL && edited.renewal == Renewal.MANUAL ->
                old.paid.lastOrNull { it.label == "手动续费" || it.label == "首购" }
                    ?.takeIf { it.newExpiry == old.due }
            else -> null
        }?.takeIf { old.activeReceipt(it) } ?: return edited
        edited.paymentExpiryError(receipt.id,edited.due,receipt.date)?.let { return invalid(it) }
        return edited.withPaymentExpiry(receipt.id,edited.due)
    }
    fun persist(asDraft: Boolean, allowDuplicate: Boolean = false) {
        if (saving) return
        if (snapshot != null && rows.none { it == snapshot }) {
            error = "记录已变更，请退出后重新核对"
            prompt = false
            return
        }
        val value = if (asDraft) sub else prepare() ?: return
        if (row == null && !asDraft && !allowDuplicate) {
            duplicate = rows.asSequence().filter { it.kind == "sub" && !it.id.startsWith("draft:") }
                .map { it.subscription() }.firstOrNull {
                    it.title.equals(value.title.trim(),ignoreCase = true) && it.account == value.account &&
                        (if (value.unit.timed) it.unit.timed && it.nextDate(today) == value.due
                        else it.unit == value.unit && it.start == value.start)
                }
            if (duplicate != null) return
        }
        saving = true
        scope.launch {
            val data = value.saved(if (asDraft) "draft:sub" else targetId)
            if (model.putRow(data,clearDraft = !asDraft && row == null)) {
                model.feedback.success()
                prompt = false
                exit.finish(close)
            } else {
                error = "订阅保存失败，原记录已保留"
                prompt = false
                saving = false
            }
        }
    }
    SubSheet(if (row == null) "新增订阅" else "编辑订阅",{ dismiss() },{ persist(false) },done = "保存",
        enabled = !saving,confirmDiscard = needsPrompt || saving,controller = exit) {
        error?.let { Text(it,Modifier.padding(bottom = 10.dp),color = MaterialTheme.colorScheme.error) }
        Column(Modifier.fillMaxWidth().weight(1f,false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SubGroup {
                SubInput("服务名称",sub.title,"必填") { sub = sub.copy(title = it); error = null }
                SubLine()
                chooseIcon(sub.title,sub.icon) { sub = sub.copy(icon = it) }
                SubLine()
                CardColorRow(sub.cardColor,sub.cardInk,sub.title,sub.icon) { color,ink ->
                    sub = sub.copy(cardColor = color,cardInk = ink)
                }
                SubLine()
                SubInput("套餐名称",sub.planName,"可选") { sub = sub.copy(planName = it) }
            }
            SubGroup(Modifier.animateContentSize()) {
                if (row == null) {
                    SubToggle("已有订阅",sub.existing) {
                        autoDate = !it
                        changePlan(sub.copy(existing = it,start = if (it) null else today,initialPrice = null))
                    }
                    SubLine()
                }
                SubSelect("订阅类型",if (sub.unit.timed) sub.renewal.label else sub.unit.label) { choice = Field.STATE }
                if (sub.unit.timed && sub.renewal != Renewal.FREE && sub.renewal != Renewal.STOP) {
                    SubLine()
                    SubSelect("付款周期",if (customPeriod) "自定义周期" else sub.period) { choice = Field.PERIOD }
                    if (customPeriod) {
                        SubLine()
                        SubInput("每隔",sub.interval,"正整数",KeyboardType.Number,4) { changePlan(sub.copy(interval = it)) }
                        SubLine()
                        SubSelect("周期单位",sub.unit.label) { choice = Field.UNIT }
                    }
                }
                if (!sub.unit.timed || sub.renewal != Renewal.FREE) {
                    SubLine()
                    SubSelect("币种",sub.currency) { choice = Field.CURRENCY }
                    SubLine()
                    if (showNewPurchase && sub.schedule.recurring) {
                        SubInput("首购实付",sub.initialPrice ?: sub.price,"未记录",KeyboardType.Decimal,17) {
                            sub = if (sub.initialPrice == null) sub.copy(price = it) else sub.copy(initialPrice = it)
                            error = null
                        }
                        SubLine()
                        SubToggle("首期优惠",sub.initialPrice != null) {
                            sub = if (it) sub.copy(initialPrice = sub.price)
                                  else sub.copy(price = sub.initialPrice ?: sub.price,initialPrice = null)
                        }
                    }
                    if (!showNewPurchase || !sub.schedule.recurring || sub.initialPrice != null) {
                        if (showNewPurchase && sub.schedule.recurring) SubLine()
                        val label = when {
                            direct || showNewPurchase && !sub.schedule.recurring -> "本次实付"
                            sub.renewal == Renewal.TRIAL && sub.unit.timed -> "转付费金额"
                            sub.schedule.recurring -> "每期金额"
                            else -> "参考价"
                        }
                        SubInput(label,sub.price,if (showNewPurchase && !sub.schedule.recurring) "未记录" else "待定",
                            KeyboardType.Decimal,17) { sub = sub.copy(price = it); error = null }
                    }
                }
            }
            if (sub.unit == BillingUnit.QUOTA) {
                SubGroup {
                    SubSelect("流量单位",sub.measure) { choice = Field.MEASURE }
                    SubLine()
                    SubInput("总流量",sub.total,sub.measure,KeyboardType.Decimal,19) { sub = sub.copy(total = it) }
                }
            }
            SubGroup(Modifier.animateContentSize()) {
                SubSelect(sub.startLabel,sub.start?.stamp() ?: "未记录") { choice = Field.START }
                if (offerPurchase) {
                    SubLine()
                    SubToggle("新增支付记录",addPurchase) { addPurchase = it; error = null }
                } else if (matched != null && priceChanged) {
                    Text("将更正当日实付，保留更正前的金额。",color = subDim)
                }
                if (sub.start != null && (sub.existing || sub.renewal.trial)) {
                    TextButton({ sub = sub.copy(start = null,initialPrice = null) }) { Text("清除日期",color = subBlue) }
                }
                if (purchaseDay != null) {
                    SubLine()
                    SubInput("首购实付",sub.initialPrice.orEmpty(),"未填不计支出",KeyboardType.Decimal,17) {
                        sub = sub.copy(initialPrice = it.ifBlank { null })
                        error = null
                    }
                }
                if (sub.unit == BillingUnit.QUOTA) {
                    SubLine()
                    SubToggle("已用完",sub.quotaEnded) { ended ->
                        sub = sub.copy(finished = if (ended) today else null, depletedWithoutDate = false)
                        error = null
                    }
                    if (sub.quotaEnded) {
                        SubLine()
                        SubSelect("用完日期",sub.finished?.stamp() ?: "未记录") { choice = Field.FINISHED }
                    }
                }
                if (sub.unit.timed) {
                    if (sub.renewal == Renewal.TRIAL) {
                        SubLine()
                        SubSelect("试用结束",(sub.trialEnd ?: sub.due).stamp()) { choice = Field.END }
                    }
                    if (changing && changedPlan) {
                        SubLine()
                        SubSelect("生效账期",effective.stamp()) { choice = Field.EFFECTIVE }
                    }
                    SubLine()
                    SubSelect(sub.dueLabel,if (sub.missingDue) "未记录" else sub.due.stamp()) { choice = Field.DATE }
                    if (shift) {
                        SubLine()
                        SubToggle("仅改这一次",oneOff) {
                            oneOff = it
                            sub = sub.copy(anchor = if (it) original.anchor else sub.due.dayOfMonth)
                        }
                    }
                    if (sub.schedule.recurring && !sub.missingDue) {
                        if (sub.unit == BillingUnit.MONTH || sub.unit == BillingUnit.YEAR) {
                            SubLine()
                            SubSelect("扣费规则",when (sub.rule) {
                                MonthRule.FIXED -> fixedDayLabel(sub.anchor)
                                else -> sub.rule.label
                            }) { choice = Field.RULE }
                        }
                        val start = if (sub.renewal == Renewal.TRIAL) sub.copy(renewal = Renewal.AUTO) else sub
                        val preview = start.copy(prior = emptyList(),archived = false)
                        val retry = if (changing && sub.due == effective) saved?.effectiveBill(effective)?.takeIf { it.failed } else null
                        val dates = if (retry != null) preview.copy(due = retry.date).preview(effective).map { it.day }
                            else if (resume != null) listOf(sub.due) +
                            preview.copy(due = resume).preview(resume,2).map { it.date }
                            else preview.preview(sub.due).map { it.date }
                        Text(dates.joinToString("  →  ") { "${it.monthValue} 月 ${it.dayOfMonth} 日" },
                            Modifier.padding(start = 16.dp,end = 12.dp,bottom = 14.dp),color = subDim,fontSize = 13.sp)
                    }
                    if (sub.schedule.active) {
                        SubLine()
                        SubSelect("提醒",when {
                            !sub.alert -> "关闭"
                            customLead -> "自定义天数"
                            else -> leadLabel(sub.days.toIntOrNull() ?: 3)
                        }) { choice = Field.ALERT }
                        if (customLead && sub.alert) {
                            SubLine()
                            SubInput("提前天数",sub.days,"天",KeyboardType.Number,4) { sub = sub.copy(days = it) }
                        }
                    }
                }
            }
            SubGroup {
                SubSelect("关联账号",accounts.find { it.id == sub.account }?.subLinkLabel() ?: if (sub.account.isBlank()) "无" else "请重新关联") { choice = Field.ACCOUNT }
                SubLine()
                SubToggle("主要订阅",sub.pin) { sub = sub.copy(pin = it) }
            }
            SubGroup {
                SubInput("备注",sub.notes,"可选",length = 4096,multiline = true) { sub = sub.copy(notes = it) }
            }
            Button({ persist(false) },Modifier.fillMaxWidth().heightIn(min = 52.dp),enabled = !saving,
                colors = ButtonDefaults.buttonColors(containerColor = subBlue,contentColor = Color.White)) {
                Text("保存",fontSize = 17.sp,fontWeight = FontWeight.SemiBold)
            }
        }
    }

    val back = { choice = null }
    when (choice) {
        Field.PERIOD -> SubscriptionChoice("付款周期",periods.filterNot { it.first in listOf("QUOTA","LIFETIME") },if (customPeriod) "custom" else periodKey,back,{ token ->
            customPeriod = token == "custom"
            if (customPeriod) {
                if (!sub.unit.timed) changePlan(sub.copy(unit = BillingUnit.DAY,interval = "30"))
            } else {
                val unit = BillingUnit.entries.first { token.startsWith(it.name) }
                val n = token.removePrefix(unit.name).ifEmpty { "1" }
                changePlan(sub.copy(unit = unit,interval = n))
            }
            back()
        })
        Field.UNIT -> SubscriptionChoice("周期单位",BillingUnit.entries.filter { it.timed }.map { it.name to it.label },
            sub.unit.name,back,{ changePlan(sub.copy(unit = BillingUnit.valueOf(it))); back() })
        Field.CURRENCY -> SubscriptionChoice("币种",currencyList,sub.currency,back,
            { sub = sub.copy(currency = it); back() },true)
        Field.STATE -> SubscriptionChoice("订阅类型",
            Renewal.entries.filter { it != Renewal.ENDED && it != Renewal.PAUSED }.map { it.name to it.label } +
                listOf("LIFETIME" to "终身买断","QUOTA" to "不限时流量包"),
            if (sub.unit.timed) sub.renewal.name else sub.unit.name,back,{ token ->
                val fixed = token == "LIFETIME" || token == "QUOTA"
                val mode = if (fixed) Renewal.AUTO else Renewal.valueOf(token)
                if (sub.unit.timed) timedUnit = sub.unit
                val type = if (fixed) BillingUnit.valueOf(token) else timedUnit ?: BillingUnit.DAY
                val end = if (mode.trial) sub.trialEnd ?: sub.due else null
                val proposed = if (mode == Renewal.FREE) end ?: sub.due else sub.due
                val restarting = row != null && type.timed && mode.recurring &&
                    (!sub.unit.timed || sub.renewal != mode || sub.missingDue)
                changePlan(sub.copy(unit = type,renewal = mode,trialEnd = end,
                    interval = if (type.timed && timedUnit == null) "30" else sub.interval,
                    due = if (restarting) maxOf(today,proposed) else proposed,
                    price = if (mode == Renewal.FREE) "" else sub.price,missingDue = false))
                back()
            })
        Field.RULE -> SubscriptionChoice("扣费规则",listOf("END" to "每月最后一天","CLAMP" to "短月后沿用调整日") +
            (1..31).map { it.toString() to fixedDayLabel(it) },
            if (sub.rule == MonthRule.FIXED) sub.anchor.toString() else sub.rule.name,back,{ token ->
                val rule = token.toIntOrNull()?.let { MonthRule.FIXED } ?: MonthRule.valueOf(token)
                val day = token.toIntOrNull() ?: if (rule == MonthRule.END) 31 else sub.due.dayOfMonth
                changePlan(sub.copy(rule = rule,anchor = day))
                back()
            })
        Field.START -> SubscriptionDatePicker(sub.startLabel,sub.start ?: today,back,{ date ->
            if (date != null) {
                val resetPackage = row != null && sub.unit == BillingUnit.QUOTA && date != original.start &&
                    (sub.paid.isNotEmpty() || sub.unknown.isNotEmpty()) && sub.paid.none { it.date == date }
                val restorePackage = row != null && sub.unit == BillingUnit.QUOTA && date == original.start && sub.start != date
                changePlan(sub.copy(start = date,anchor = if (autoDate) date.dayOfMonth else sub.anchor,
                    finished = when { resetPackage -> null; restorePackage -> original.finished; else -> sub.finished },
                    depletedWithoutDate = when { resetPackage -> false; restorePackage -> original.depletedWithoutDate; else -> sub.depletedWithoutDate }))
            }
            back()
        })
        Field.END -> SubscriptionDatePicker("试用结束",sub.trialEnd ?: sub.due,back,{ date ->
            if (date != null) {
                val sync = sub.trialEnd == null || sub.trialEnd == sub.due
                sub = sub.copy(trialEnd = date,due = if (sync) date else sub.due,
                    anchor = if (sync) date.dayOfMonth else sub.anchor,missingDue = false)
            }
            back()
        })
        Field.EFFECTIVE -> SubscriptionDatePicker("生效账期",effective,back,{ date ->
            if (date != null) {
                effective = date
                sub = sub.copy(due = date)
            }
            back()
        })
        Field.FINISHED -> SubscriptionDatePicker("用完日期",sub.finished ?: LocalDate.now(),back,{ date ->
            if (date != null) sub = sub.copy(finished = date, depletedWithoutDate = false)
            error = null
            back()
        })
        Field.DATE -> SubscriptionDatePicker(sub.dueLabel,sub.due,back,{ date ->
            autoDate = false
            error = null
            if (date != null && (date != sub.due || sub.missingDue)) {
                sub = sub.copy(due = date,anchor = if (changing && oneOff) original.anchor else date.dayOfMonth,missingDue = false)
            }
            back()
        })
        Field.ALERT -> SubscriptionChoice("提醒",alerts,when {
            !sub.alert -> "off"
            customLead -> "custom"
            else -> sub.days
        },back,{ token ->
            customLead = token == "custom"
            sub = sub.copy(alert = token != "off",days = token.toIntOrNull()?.toString() ?: sub.days)
            back()
        })
        Field.ACCOUNT -> SubscriptionChoice("关联账号",listOf("" to "无") + accounts.map { it.id to it.subLinkLabel() },
            sub.account,back,{ sub = sub.copy(account = it); back() },accounts.size > 6)
        Field.MEASURE -> SubscriptionChoice("流量单位",listOf("MB","GB","TB","MiB","GiB","TiB").map { it to it },
            sub.measure,back,{ sub = sub.copy(measure = it); back() })
        null -> Unit
    }
    duplicate?.let { match ->
        VaultDialog("可能已添加此订阅",Glyph.EDIT,{ duplicate = null },
            DialogAction("继续新增") { duplicate = null; persist(false,true) },
            description = listOf(match.title,match.planName,match.payment,match.nextDate(today)?.stamp().orEmpty())
                .filter { it.isNotBlank() }.joinToString(" · "))
    }
    if (prompt) VaultDialog(
        title = if (row == null) "保留这份草稿？" else "放弃本次修改？",
        glyph = Glyph.EDIT, dismiss = { prompt = false },busy = saving,
        secondary = DialogAction("继续编辑") { prompt = false },
        extra = if (row != null) null else DialogAction("放弃草稿",destructive = true) {
            if (draft == null) {
                prompt = false
                exit.finish(close)
            } else {
                saving = true
                scope.launch {
                    if (model.removeRow("draft:sub")) exit.finish(close) else error = "草稿清除失败"
                    prompt = false
                    saving = false
                }
            }
        },
        confirm = if (row == null) DialogAction("保存草稿") { persist(true) }
                  else DialogAction("放弃修改",destructive = true) { prompt = false; exit.finish(close) },
    )
}
