package com.localvault.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localvault.data.local.WalletRow
import com.localvault.domain.model.EntrySummary
import com.localvault.domain.subscription.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private enum class Action { REMOVE, RENEW, QUOTA, REOPEN, STOP, HISTORY }

@Composable
internal fun SubscriptionDetails(
    row: WalletRow, model: VaultContentViewModel, accounts: List<EntrySummary>, close: () -> Unit,
) = key(row.id) {
    val s = remember(row.content) { row.subscription() }
    val scope = rememberCoroutineScope()
    var action by remember { mutableStateOf<Action?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun update(new: Sub, exit: SheetController? = null) {
        if (busy) return
        busy = true
        scope.launch {
            if (model.putRow(new.saved(row.id))) {
                if (exit != null) exit.finish { action = null }
                else if (action == Action.STOP) action = null
                error = null
                model.feedback.success()
            } else {
                error = "更新失败，请重试"
            }
            busy = false
        }
    }
    val cancel = { if (!busy) action = null }
    val today = LocalDate.now()
    val due = if (s.trialPending) s.due else s.schedule.upcoming(today) ?: s.due
    val daysLeft = ChronoUnit.DAYS.between(today,due)
    val payments = remember(s) { s.payments.sortedByDescending { it.date } }
    Column(Modifier.fillMaxWidth(),verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SubGroup {
            SubSelect(if (s.unit.timed) "付款周期" else "套餐类型",s.period)
            SubLine()
            SubSelect(s.startLabel, s.start?.stamp() ?: "未记录")
            if (!s.unit.timed || s.renewal != Renewal.FREE) {
                SubLine()
                SubSelect(when {
                    !s.unit.timed -> "购买金额"
                    s.renewal == Renewal.TRIAL -> "转付费金额"
                    s.paid.isNotEmpty() -> "续费金额"
                    else -> "金额"
                },s.payment)
            }
            if (s.unit == BillingUnit.QUOTA) {
                SubLine()
                SubSelect("总流量","${s.quotaTotal?.quantity() ?: "—"} ${s.measure}")
                SubLine()
                SubSelect("用完日期",s.finished?.stamp() ?: if (s.quotaEnded) "已用完 · 日期未记录" else "尚未用完")
            } else if (s.unit.timed) {
                SubLine()
                SubSelect("续订状态",when {
                    s.expired -> "已过期"
                    s.trialPending -> "待确认转付费"
                    else -> s.renewal.label
                })
                SubLine()
                SubSelect(if (s.expired) "到期日" else s.dueLabel, due.stamp() + when {
                    s.expired || s.trialPending -> ""
                    daysLeft == 0L -> " · 今天"
                    else -> " · ${daysLeft} 天后"
                })
                if (s.canNotify) {
                    SubLine()
                    SubToggle(leadLabel(s.days.toIntOrNull() ?: 3) + "提醒",s.alert,!busy) { update(s.copy(alert = it)) }
                }
            }
            if (s.account.isNotEmpty()) {
                SubLine()
                SubSelect("关联账号",accounts.find { it.id == s.account }?.subLinkLabel() ?: "账号已移除")
            }
            if (s.notes.isNotEmpty()) {
                SubLine()
                SubSelect("备注",s.notes)
            }
            if (payments.isNotEmpty()) {
                SubLine()
                SubSelect("支付记录","${payments.size} 笔") { if (!busy) action = Action.HISTORY }
            }
        }
        SubGroup {
            SubToggle("主要订阅",s.pin,!busy) { update(s.copy(pin = it)) }
        }
        error?.let { Text(it,color = MaterialTheme.colorScheme.error) }
        if (s.unit == BillingUnit.QUOTA || s.schedule.recurring) {
            Button(
                { action = if (s.unit == BillingUnit.QUOTA) Action.QUOTA else Action.RENEW },
                Modifier.fillMaxWidth().heightIn(min = 52.dp),enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = subBlue,contentColor = Color.White),
            ) {
                Text(when {
                    s.unit == BillingUnit.QUOTA -> if (s.finished == null) "记录用完日期" else "修改用完日期"
                    s.renewal == Renewal.TRIAL -> "记录已转付费"
                    else -> "记录已续费"
                },fontSize = 16.sp,fontWeight = FontWeight.SemiBold)
            }
        }
        if (s.unit.timed) {
            TextButton({ action = if (s.schedule.recurring) Action.STOP else Action.REOPEN },
                Modifier.fillMaxWidth(),enabled = !busy) {
                Text(if (s.schedule.recurring) "设为到期不续" else "恢复续订记录",color = subBlue,fontSize = 16.sp)
            }
        }
        TextButton({ action = Action.REMOVE },Modifier.fillMaxWidth(),enabled = !busy) {
            Text("删除订阅",color = MaterialTheme.colorScheme.error,fontSize = 16.sp)
        }
    }
    when (action) {
        Action.REMOVE -> VaultDialog(
            title = "删除这条订阅？",glyph = Glyph.TRASH,dismiss = cancel,busy = busy,
            description = "本地订阅、支付记录和提醒将被移除。服务商的扣费设置不会改变。",
            confirm = DialogAction("删除",destructive = true) {
                if (!busy) {
                    busy = true
                    scope.launch {
                        if (model.removeRow(row.id)) close() else error = "删除失败，请重试"
                        action = null
                        busy = false
                    }
                }
            }
        )
        Action.QUOTA -> SubscriptionDatePicker("用完日期", s.finished ?: today, cancel, { day ->
            // The picker has already animated out. Detach it before the database write
            // so neither a slow write nor an error can reopen the dialog.
            action = null
            if (day != null) {
                val updated = s.copy(finished = day, depletedWithoutDate = false)
                error = updated.error()
                if (error == null) update(updated)
            }
        })
        Action.RENEW -> {
            val exit = remember { SheetController() }
            var paymentDate by remember { mutableStateOf(today) }
            var bill by remember { mutableStateOf(s.due) }
            var picker by remember { mutableStateOf(0) }
            val anchor = if (bill == s.due || bill == due) s.anchor else bill.dayOfMonth
            val next = s.schedule.copy(due = bill,anchorDay = anchor).advance()
            val validation = when {
                paymentDate > today -> "实际支付日不能晚于今天"
                s.start != null && (bill < s.start || paymentDate < s.start) -> "续费不能早于${s.startLabel}"
                s.firstPayment?.date == bill -> "该日期已记录购买，请选择续费日"
                s.paid.any { it.bill == bill || (it.bill == null && it.date == bill) } -> "这期续费已有记录"
                s.paid.any { it.bill != null && it.bill > bill } -> "续费日须晚于上期续费日"
                next.year > 9999 || s.amount == null -> "请检查金额和续费日"
                else -> null
            }
            SubSheet("确认已付款",cancel,{
                if (validation == null) update(s.renewed(paymentDate,bill,next,anchor),exit)
            },done = "记录",enabled = !busy && validation == null,controller = exit,confirmDiscard = busy) {
                SubGroup {
                    SubSelect("金额",s.payment)
                    SubLine()
                    SubSelect("实际支付日",paymentDate.stamp()) { picker = 1 }
                    SubLine()
                    SubSelect("本期续费日",bill.stamp()) { picker = 2 }
                    SubLine()
                    SubSelect("下次续费",next.stamp())
                }
                validation?.let { Text(it,color = MaterialTheme.colorScheme.error) }
                error?.let { Text(it,color = MaterialTheme.colorScheme.error) }
            }
            if (picker != 0) SubscriptionDatePicker(if (picker == 1) "实际支付日" else "本期续费日",
                if (picker == 1) paymentDate else bill,{ picker = 0 },{ date ->
                    if (date != null) { if (picker == 1) paymentDate = date else bill = date }
                    picker = 0
                })
        }
        Action.REOPEN -> SubscriptionDatePicker("下次续费",maxOf(today,s.due),cancel,{ date ->
            action = null
            if (date != null) {
                val reopened = s.copy(renewal = if (s.renewal == Renewal.FREE) Renewal.TRIAL else Renewal.AUTO,
                    due = date,anchor = date.dayOfMonth)
                error = reopened.error()
                if (error == null) update(reopened)
            }
        })
        Action.STOP -> VaultDialog(
            title = "记录为到期不续？",glyph = Glyph.EDIT,dismiss = cancel,busy = busy,
            description = if (s.trialPending) "试用已于 ${due.stamp()} 到期。请先确认服务商没有扣费。"
                else "权益保留至 ${due.stamp()}。如需停止扣费，请在服务商处关闭自动续订。",
            confirm = DialogAction("确认") {
                update(s.copy(renewal = if (s.renewal == Renewal.TRIAL) Renewal.FREE else Renewal.STOP,due = due))
            }
        )
        Action.HISTORY -> SubSheet("支付记录",{ action = null },cancel = "关闭") {
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().weight(1f,false)) {
                items(payments.size) { index ->
                    val item = payments[index]
                    val type = if (item == s.firstPayment) "购买" else "续费"
                    SubSelect("${item.date.stamp()} · $type",item.amount.money(item.code))
                }
            }
        }
        null -> Unit
    }
}
