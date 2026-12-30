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

private enum class Field { PERIOD, UNIT, CURRENCY, STATE, START, DATE, FINISHED, ALERT, ACCOUNT, MEASURE }

private val periods = listOf(
    "DAY7" to "每 7 天", "DAY14" to "每 14 天", "MONTH1" to "每月",
    "MONTH3" to "每季度", "MONTH6" to "每半年", "YEAR1" to "每年",
    "LIFETIME" to "终身", "QUOTA" to "不限时流量包", "custom" to "自定义周期",
)
private val alerts = listOf("off" to "关闭") +
    listOf(0,1,3,7,14,30).map { it.toString() to leadLabel(it) } + ("custom" to "自定义天数")

private val currencyList by lazy {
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
    val original = remember(row?.id) { (row ?: draft)?.subscription() ?: Sub(anchor = LocalDate.now().dayOfMonth) }
    val targetId = remember(row?.id) { row?.id ?: UUID.randomUUID().toString() }
    var sub by remember(row?.id) { mutableStateOf(original) }
    var choice by remember { mutableStateOf<Field?>(null) }
    var prompt by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val exit = remember { SheetController() }
    val periodKey = sub.unit.name + if (sub.unit.timed) sub.interval else ""
    var customPeriod by remember { mutableStateOf(periods.none { it.first == periodKey }) }
    var customLead by remember { mutableStateOf(alerts.none { it.first == sub.days }) }
    var autoDate by remember(row?.id) { mutableStateOf(row == null && draft == null) }
    fun changePlan(value: Sub) {
        error = null
        val start = value.start
        val length = value.interval.toIntOrNull()
        sub = when {
            !autoDate || !value.unit.timed || start == null || length == null || length !in 1..9999 -> value
            else -> {
                val next = Schedule(value.unit, length, Renewal.AUTO, start).advance()
                val date = when {
                    value.renewal == Renewal.ENDED -> minOf(next, LocalDate.now())
                    next.year > 9999 -> value.due
                    else -> next
                }
                value.copy(due = date, anchor = start.dayOfMonth)
            }
        }
    }
    val needsPrompt = sub != original || (row == null && draft != null)
    fun dismiss() {
        if (!saving) {
            if (needsPrompt) prompt = true else close()
        }
    }
    fun persist(asDraft: Boolean) {
        if (saving) return
        if (!asDraft) {
            error = sub.error()
            if (error != null) return
        }
        saving = true
        scope.launch {
            val data = sub.saved(if (asDraft) "draft:sub" else targetId)
            if (model.putRow(data,clearDraft = !asDraft && row == null)) {
                model.feedback.success()
                prompt = false
                exit.finish(close)
            } else {
                error = "订阅保存失败，请重试"
                prompt = false
                saving = false
            }
        }
    }
    SubSheet(if (row == null) "新增订阅" else "编辑订阅",::dismiss,{ persist(false) },done = "保存",
        enabled = !saving,confirmDiscard = needsPrompt || saving,controller = exit) {
        error?.let { Text(it,Modifier.padding(bottom = 10.dp),color = MaterialTheme.colorScheme.error) }
        Column(Modifier.fillMaxWidth().weight(1f,false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SubGroup {
                SubInput("服务名称",sub.title,"必填") { sub = sub.copy(title = it); error = null }
                SubLine()
                chooseIcon(sub.title,sub.icon) { sub = sub.copy(icon = it) }
            }
            SubGroup(Modifier.animateContentSize()) {
                SubSelect("付款周期",if (customPeriod) "自定义周期" else sub.period) { choice = Field.PERIOD }
                if (customPeriod) {
                    SubLine()
                    SubInput("每隔",sub.interval,"正整数",KeyboardType.Number,4) { changePlan(sub.copy(interval = it)) }
                    SubLine()
                    SubSelect("周期单位",sub.unit.label) { choice = Field.UNIT }
                }
                if (!sub.unit.timed || sub.renewal != Renewal.FREE) {
                    SubLine()
                    SubSelect("币种",sub.currency) { choice = Field.CURRENCY }
                    SubLine()
                    val title = when {
                        !sub.unit.timed -> "购买金额"
                        sub.renewal == Renewal.TRIAL -> "转付费金额"
                        sub.paid.isNotEmpty() -> "续费金额"
                        else -> "金额"
                    }
                    SubInput(title,sub.price,if (sub.schedule.recurring) "必填" else "可选",KeyboardType.Decimal,17) {
                        sub = sub.copy(price = it)
                        error = null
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
                if (sub.unit.timed) {
                    SubSelect("续订状态",sub.renewal.label) { choice = Field.STATE }
                    SubLine()
                }
                SubSelect(sub.startLabel,sub.start?.stamp() ?: "未记录") { choice = Field.START }
                if (sub.unit == BillingUnit.QUOTA) {
                    SubLine()
                    SubToggle("已用完",sub.quotaEnded) { ended ->
                        sub = sub.copy(finished = if (ended) LocalDate.now() else null, depletedWithoutDate = false)
                        error = null
                    }
                    if (sub.quotaEnded) {
                        SubLine()
                        SubSelect("用完日期",sub.finished?.stamp() ?: "未记录") { choice = Field.FINISHED }
                    }
                }
                if (sub.unit.timed) {
                    SubLine()
                    SubSelect(sub.dueLabel,sub.due.stamp()) { choice = Field.DATE }
                    if (sub.renewal != Renewal.ENDED) {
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
                SubSelect("关联账号",accounts.find { it.id == sub.account }?.subLinkLabel() ?: "无") { choice = Field.ACCOUNT }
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
        Field.PERIOD -> SubscriptionChoice("付款周期",periods,if (customPeriod) "custom" else periodKey,back,{ token ->
            customPeriod = token == "custom"
            if (customPeriod) {
                if (!sub.unit.timed) changePlan(sub.copy(unit = BillingUnit.MONTH,interval = "1"))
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
        Field.STATE -> SubscriptionChoice("续订状态",Renewal.entries.map { it.name to it.label },sub.renewal.name,back,
            {
                // Changing a trial's status must not bill its original free start.
                changePlan(sub.copy(renewal = Renewal.valueOf(it),beganWithTrial = row != null && original.trialStart))
                back()
            })
        Field.START -> SubscriptionDatePicker(sub.startLabel,sub.start ?: LocalDate.now(),back,{ date ->
            if (date != null) changePlan(sub.copy(start = date))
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
            if (date != null && date != sub.due) sub = sub.copy(due = date,anchor = date.dayOfMonth)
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
