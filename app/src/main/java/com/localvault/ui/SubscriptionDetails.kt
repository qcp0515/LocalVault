package com.localvault.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localvault.data.local.WalletRow
import com.localvault.domain.model.EntrySummary
import com.localvault.domain.subscription.*
import kotlinx.coroutines.launch
import java.time.LocalDate

private enum class Action { REMOVE, RENEW, QUOTA, REOPEN, STOP, HISTORY, RECEIPT, PENDING, MORE, ARCHIVE, PAUSE, EXTEND, BUY, MANUAL }
internal typealias SubSave = (Sub,SheetController?,String) -> Unit

@Composable
internal fun SubscriptionDetails(
    row: WalletRow, model: VaultContentViewModel, accounts: List<EntrySummary>, close: () -> Unit,
    today: LocalDate, target: CalendarFocus? = null,
) = key(row.id) {
    val s = remember(row.content) { row.subscription() }
    val rows = LocalRows.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var action by remember { mutableStateOf<Action?>(null) }
    var selected by remember { mutableStateOf<Bill?>(null) }
    var snapshot by remember { mutableStateOf(row) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val pending = remember(s,today) { s.pendingCount(today) }
    val due = remember(s,today) { s.pendingPage(today,LocalDate.MIN,1).firstOrNull() }
    val upcoming = remember(s,today) { s.preview(today.plusDays(1)) }
    val next = upcoming.firstOrNull()
    val focusBill=target?.bill
    val focus = remember(s,focusBill) { focusBill?.let { s.billAt(it) } }
    val payment = remember(s,target) { s.paymentSelection(target) }
    val historical = payment.takeIf { target?.paymentId != null }
    var receiptId by remember { mutableStateOf<String?>(null) }
    // A removed transaction must not quietly turn into another payment's detail.
    LaunchedEffect(target,s,busy,action) {
        if (!busy && action == null && target != null && !s.hasCalendarTarget(target)) close()
    }
    val summary = remember(s) { s.netSummary() }
    var expanded by remember { mutableStateOf(false) }
    fun open(which: Action, bill: Bill? = null) {
        if (busy) return
        if (action == null) snapshot = row
        selected = bill
        action = which
        error = null
    }
    fun current(): Boolean {
        if (busy) return false
        if ((action != null && snapshot != row) || rows.none { it == row }) {
            error = "记录已变更，请退出后重新核对"
            return false
        }
        return true
    }
    fun update(new: Sub, exit: SheetController? = null, message: String = "已更新", fromSwitch: Boolean = false) {
        if (!current()) return
        busy = true
        scope.launch {
            val saved = new.saved(row.id)
            if (model.putRow(saved)) {
                error = null
                if (!fromSwitch) model.feedback.success()
                model.confirm(message)
                val finish = { action = null; busy = false }
                if (exit != null) exit.finish(finish) else finish()
            } else {
                error = "保存失败，原记录已保留"
                busy = false
            }
        }
    }
    val cancel = { if (!busy) { action = null; error = null } }
    val primary = when {
        s.archived -> "恢复归档" to Action.REOPEN
        focus != null -> "确认 ${focus.date.stamp()} 这期" to Action.RENEW
        s.trialPending -> "确认结果" to Action.RENEW
        pending > 1 -> "处理待确认" to Action.PENDING
        pending == 1 -> "确认本期" to Action.RENEW
        s.fixedTerm -> "再次购买" to Action.BUY
        s.unit == BillingUnit.QUOTA -> if (s.quotaEnded) "再次购买" to Action.BUY else "记录用完" to Action.QUOTA
        !s.unit.timed -> "再次购买" to Action.BUY
        s.missingDue -> "补充日期" to Action.REOPEN
        s.renewal == Renewal.MANUAL -> "记录续费" to Action.MANUAL
        s.renewal == Renewal.TRIAL -> "记录转付费" to Action.RENEW
        s.renewal == Renewal.FREE -> "购买付费版" to Action.BUY
        s.renewal == Renewal.AUTO && next != null -> "记录续费" to Action.RENEW
        s.expired -> "重新开通" to Action.REOPEN
        else -> "恢复续订" to Action.REOPEN
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SubGroup(Modifier.animateContentSize()) {
            if (payment != null) {
                SubSelect(payment.date.stamp(),payment.summary) {
                    receiptId = payment.id
                    open(Action.RECEIPT)
                }
                SubLine()
            }
            if (pending > 0 && historical == null) {
                SubSelect(if (s.trialPending) "待确认转付费" else "待确认","$pending 期") { open(Action.PENDING) }
                SubLine()
            }
            if (historical != null) {
                when {
                    historical.expiry != null || s.unit.timed ->
                        SubSelect(s.expiryCaption(historical.expiry,today),historical.expiry?.stamp() ?: "未记录")
                    s.unit == BillingUnit.LIFETIME -> SubSelect("终身买断","长期有效")
                    else -> SubSelect("不限时流量包",historical.label)
                }
            } else if (focus != null) {
                SubSelect(if (focus.failed) "重试日期" else "扣费日期",focus.day.stamp())
                SubLine()
                SubSelect("续费金额",focus.amount?.money(focus.code) ?: "待定")
            } else if (s.unit.timed) {
                val caption = when {
                    s.archived -> "已归档"
                    s.expired -> "已过期"
                    else -> s.renewal.label
                }
                SubSelect(caption,if (s.archived || s.missingDue || s.renewal == Renewal.PAUSED) "—"
                    else (next?.day ?: s.expiry ?: s.due).stamp(),
                    if (upcoming.isNotEmpty()) ({ expanded = !expanded }) else null)
                if (expanded) upcoming.forEach { item ->
                    SubLine()
                    SubSelect(item.date.stamp(),item.amount?.money(item.code) ?: "金额待定") { open(Action.RENEW,item) }
                }
                if (s.renewal == Renewal.TRIAL && s.trialEnd != null && s.due != s.trialEnd) {
                    SubLine()
                    SubSelect("试用结束",s.trialEnd.stamp())
                }
                if (s.schedule.recurring || s.renewal == Renewal.MANUAL) {
                    SubLine()
                    SubSelect(s.period,next?.let { it.amount?.money(it.code) ?: "待定" } ?: s.payment)
                }
            } else if (s.unit == BillingUnit.QUOTA) {
                SubSelect("总流量","${s.quotaTotal?.quantity() ?: "—"} ${s.measure}")
                SubLine()
                SubSelect("用完日期",s.finished?.stamp() ?: if (s.quotaEnded) "已用完 · 日期未记录" else "尚未用完")
            } else SubSelect("终身买断","长期有效")
        }
        Button({
            val bill = focus ?: if (s.trialPending) s.billAt(s.due) else due ?: next
            open(primary.second,bill)
        },Modifier.fillMaxWidth().heightIn(min = 52.dp),enabled = !busy,
            colors = ButtonDefaults.buttonColors(containerColor = subBlue,contentColor = Color.White)) {
            Text(primary.first,fontSize = 16.sp,fontWeight = FontWeight.SemiBold)
        }
        if (!s.archived && s.unit.timed && s.renewal in listOf(Renewal.AUTO,Renewal.MANUAL,Renewal.TRIAL)) {
            TextButton({ open(Action.STOP) },Modifier.fillMaxWidth(),enabled = !busy) {
                Text(if (s.renewal == Renewal.TRIAL) "设为试用后停止" else "设为到期不续",color = subBlue)
            }
        }
        SubGroup {
            SubSelect("支付记录",listOf(summary,"${s.paid.size + s.unknown.size} 笔").filter { it.isNotBlank() }
                .joinToString(" · ")) { open(Action.HISTORY) }
            if (s.unknown.isNotEmpty()) {
                SubLine()
                SubSelect("金额待补","${s.unknown.size} 笔") { open(Action.HISTORY) }
            }
            val plan = historical?.plan ?: focus?.plan?.ifBlank { s.planName } ?: s.planName
            if (plan.isNotBlank()) { SubLine(); SubSelect("套餐",plan) }
            SubLine()
            if (historical != null)
                SubSelect(if (historical.refunded) "退款日期" else "支付日期",historical.date.stamp())
            else SubSelect(s.startLabel,s.start?.stamp() ?: "未记录")
            if (s.canNotify) {
                SubLine()
                SubToggle(leadLabel(s.days.toIntOrNull() ?: 3) + "提醒",s.alert,!busy) { update(s.copy(alert = it), fromSwitch = true) }
                if (s.alert && !remindersAllowed(context)) {
                    SubLine()
                    SubSelect("系统通知未开启","前往设置") { runCatching { context.startActivity(reminderSettings(context)) } }
                }
            }
            if (!s.archived) { SubLine(); SubToggle("主要订阅",s.pin,!busy) { update(s.copy(pin = it), fromSwitch = true) } }
            if (s.account.isNotEmpty()) {
                SubLine()
                SubSelect("关联账号",accounts.find { it.id == s.account }?.subLinkLabel() ?: "账号已移除，请重新关联")
            }
            if (s.notes.isNotEmpty()) { SubLine(); SubSelect("备注",s.notes) }
            SubLine()
            SubSelect("更多操作","") { open(Action.MORE) }
        }
        error?.let { Text(it,color = MaterialTheme.colorScheme.error) }
    }
    // Bind forms to their opening snapshot. An import or second entry point cannot
    // silently replace the amount, selected plan or payment under the user's hand.
    val base = remember(snapshot) { snapshot.subscription() }
    val saveChange: SubSave = { changed, exit, message -> update(changed,exit,message) }
    when (action) {
        Action.REMOVE -> VaultDialog(
            title = "永久删除这条订阅？",glyph = Glyph.TRASH,dismiss = cancel,busy = busy,
            description = "将移除 ${base.paid.size + base.unknown.size} 笔支付和 ${base.refunds.size} 笔退款。" +
                (if (summary.isEmpty()) "" else "统计将扣除净支出 $summary。") +
                "不会删除关联密码，也不会取消平台扣款。",
            confirm = DialogAction("删除",destructive = true) {
                if (current()) {
                    busy = true
                    scope.launch {
                        if (model.removeRow(row.id)) close() else error = "删除失败，请重试"
                        action = null
                        busy = false
                    }
                }
            }
        )
        Action.ARCHIVE -> VaultDialog("归档这条订阅？",Glyph.EDIT,cancel,
            DialogAction("归档") { update(base.archive(today),message = "已归档") },
            description = (if (pending > 0) "还有 $pending 期待确认。" else "") +
                "归档后停止预测和提醒，保留支付和退款。平台仍可能继续扣款。",busy = busy)
        Action.QUOTA -> SubscriptionDatePicker("用完日期",base.finished ?: today,cancel,{ day ->
            if (day != null) {
                val updated = base.copy(finished = day,depletedWithoutDate = false)
                error = updated.error()
                if (error == null) update(updated) else action = null
            } else cancel()
        })
        Action.MORE -> {
            val choices = buildList {
                if (!base.archived) {
                    if (base.schedule.recurring && base.renewal == Renewal.AUTO) add("PAUSE" to "暂停订阅")
                    if (base.renewal == Renewal.TRIAL && base.unit.timed) add("EXTEND" to "延长试用")
                    if (base.purchasePriced) add("BUY" to "再次购买")
                    if (base.unit.timed && base.renewal == Renewal.FREE) add("BUY" to "购买付费版")
                    if (base.fixedTerm) add("REOPEN" to "恢复续订")
                    if (base.quotaEnded) add("UNDO" to "撤销用完")
                    if (base.renewal == Renewal.MANUAL && base.unit.timed) add("REOPEN" to "开启自动续费")
                    add("ARCHIVE" to "归档订阅")
                }
                add("REMOVE" to "永久删除")
            }
            SubscriptionChoice("更多操作",choices,"",cancel,{ token ->
                if (token == "UNDO") {
                    action = null
                    update(base.copy(finished = null,depletedWithoutDate = false))
                } else open(Action.valueOf(token))
            })
        }
        Action.PENDING -> {
            var limit by remember { mutableIntStateOf(48) }
            val items = remember(base,today,limit) { base.pendingPage(today,LocalDate.MIN,limit) }
            SubSheet("待确认 · $pending 期",cancel,cancel = "关闭") {
                val finish = LocalSheetFinish.current
                LazyColumn(Modifier.weight(1f,false)) {
                    items(items) { item ->
                        SubSelect(item.date.stamp() + if (item.failed) " · 重试" else "",
                            item.amount?.money(item.code) ?: "待定") {
                            finish { open(Action.RENEW,item) }
                        }
                    }
                    if (pending > items.size) item { TextButton({ limit += 48 }) { Text("显示更多") } }
                }
            }
        }
        Action.RENEW, Action.MANUAL, Action.BUY -> RenewalSheet(base,selected.takeIf { action == Action.RENEW },
            action == Action.MANUAL,action == Action.BUY,busy,error,cancel,saveChange)
        Action.HISTORY -> SubscriptionHistory(base,null,busy,error,cancel,saveChange,today)
        Action.RECEIPT -> SubscriptionHistory(base,requireNotNull(receiptId),busy,error,cancel,saveChange,today)
        Action.REOPEN, Action.STOP, Action.PAUSE, Action.EXTEND -> PlanSheet(base,requireNotNull(action),busy,error,cancel,saveChange)
        null -> Unit
    }
}

@Composable
private fun PlanSheet(s: Sub, action: Action, busy: Boolean, error: String?, cancel: () -> Unit, save: SubSave) {
    val today = LocalDate.now()
    val exit = remember { SheetController() }
    val reopen = action == Action.REOPEN
    val stop = action == Action.STOP
    val pause = action == Action.PAUSE
    val title = when {
        stop -> if (s.renewal.trial) "试用后停止" else "到期不续"
        pause -> "暂停订阅"
        !reopen -> "延长试用"
        s.archived -> "恢复归档"
        else -> "恢复订阅"
    }
    var day by remember { mutableStateOf(when {
        stop && s.renewal.trial -> s.trialEnd ?: s.due
        stop -> s.expiry ?: s.nextBill(today)?.date ?: today
        pause -> today
        reopen -> maxOf(today,s.due)
        else -> maxOf(today,s.due).plusDays(7)
    }) }
    var renewal by remember { mutableStateOf(Renewal.AUTO) }
    var price by remember { mutableStateOf(s.price) }
    var pick by remember { mutableIntStateOf(0) }
    var preserve by remember { mutableStateOf(true) }
    val label = when {
        stop || (reopen && renewal != Renewal.AUTO) -> "有效至"
        pause -> "暂停开始"
        reopen -> "下次扣费"
        else -> "试用结束"
    }
    val updated = when {
        !s.unit.timed -> s.copy(archived = false,archivedOn = null)
        stop -> s.stop(day,today.plusDays(1))
        pause -> s.stop(day,day,pause = true)
        reopen -> s.restore(day,renewal).copy(price = price,anchor = if (preserve) s.anchor else day.dayOfMonth)
            .afterTariffEdit(s)
        else -> s.copy(due = day,trialEnd = day,anchor = day.dayOfMonth)
    }
    val issue = when {
        !s.unit.timed -> null
        reopen && day < today -> "请选择今天或以后的日期"
        pause && day < today -> "暂停不能改写历史账期"
        !reopen && !pause && !stop && day <= s.due -> "新日期应晚于原试用结束日期"
        else -> updated.error()
    }
    SubSheet(title,cancel,{ if (issue == null) save(updated,exit,"已更新订阅") },done = "确认",
        enabled = !busy && issue == null,controller = exit,confirmDiscard = busy) {
        Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (s.unit.timed) SubGroup {
                if (reopen) {
                    SubSelect("续订方式",renewal.label) { pick = 2 }
                    if (renewal != Renewal.STOP) {
                        SubLine()
                        SubInput("金额 · ${s.currency}",price,"待定",KeyboardType.Decimal,17) { price = it }
                    }
                    SubLine()
                }
                SubSelect(label,day.stamp()) { pick = 1 }
                if (reopen && renewal == Renewal.AUTO && s.anchor != day.dayOfMonth &&
                    s.unit in listOf(BillingUnit.MONTH,BillingUnit.YEAR)) {
                    SubLine()
                    SubToggle("保留原定 ${s.anchor} 日",preserve) { preserve = it }
                }
                if (reopen && renewal == Renewal.AUTO && issue == null) {
                    SubLine()
                    SubSelect("后续安排",updated.preview(day).joinToString(" → ") { "${it.date.monthValue}/${it.date.dayOfMonth}" })
                }
            }
            Text(when {
                stop -> "请按平台实际有效期确认。这里只停止本地预测，不会取消平台扣款。"
                pause -> "暂停期间不再预测扣款，恢复时可指定下次日期。请在平台确认权益。"
                reopen -> "恢复不会补记空档期。实际付款可在支付记录中补录。"
                else -> "首次扣费同步延至所选日期。"
            },color = subDim,fontSize = 14.sp)
            (issue ?: error)?.let { Text(it,color = MaterialTheme.colorScheme.error) }
        }
    }
    if (pick == 1) SubscriptionDatePicker(label,day,{ pick = 0 },{ it?.let { date -> day = date }; pick = 0 })
    if (pick == 2) SubscriptionChoice("续订方式",listOf(Renewal.AUTO,Renewal.MANUAL,Renewal.STOP).map { it.name to it.label },
        renewal.name,{ pick = 0 },{ renewal = Renewal.valueOf(it); pick = 0 })
}
