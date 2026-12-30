package com.localvault.ui

import com.localvault.domain.subscription.Renewal
import java.math.BigDecimal
import java.time.LocalDate

internal enum class EventType { PENDING, EXPECTED, PAID, UNKNOWN, REFUND, EXPIRY }

internal data class CalendarFocus(val day:LocalDate, val bill:LocalDate?=null, val paymentId:String?=null)

internal class SubEvent(
    val id: String, val sub: Sub, val day: LocalDate, val type: EventType,
    val label: String, val code: String = "", val amount: BigDecimal? = null,
    val bill: LocalDate? = null, val plan: String = sub.planName, val paymentId:String? = null,
) {
    val text get() = when {
        type == EventType.EXPIRY -> ""
        type == EventType.UNKNOWN -> "金额待补"
        amount == null -> "金额待定"
        type == EventType.REFUND -> "−" + amount.money(code)
        amount.signum() == 0 -> "免费"
        else -> amount.money(code)
    }
}

internal fun List<Pair<String, Sub>>.events(from: LocalDate, through: LocalDate, today: LocalDate): List<SubEvent> =
    flatMap { (id, s) ->
        buildList<SubEvent> {
            s.payments.filter { it.date in from..through }.forEach { p ->
                add(SubEvent(id,s,p.date,EventType.PAID,p.label.ifBlank { "已付" },p.code,p.amount,p.bills.firstOrNull(),p.plan,p.id))
            }
            s.unknown.filter { it.date in from..through }.forEach {
                add(SubEvent(id,s,it.date,EventType.UNKNOWN,"已付",it.code,bill = it.bills.firstOrNull(),plan=it.plan,paymentId=it.id))
            }
            s.refunds.filter { it.date in from..through }.forEach {
                add(SubEvent(id,s,it.date,EventType.REFUND,"退款",it.code,it.amount,paymentId=it.paymentId))
            }
            if (!s.archived) {
                s.bills(from,through).forEach { b ->
                    val pending = b.failed || b.day <= today
                    val label = when {
                        b.failed -> "待重试"
                        s.renewal == Renewal.TRIAL -> if (pending) "待确认转付费" else "试用转付费"
                        pending -> if (b.day == today) "今天待确认" else "待确认"
                        else -> "预计续费"
                    }
                    add(SubEvent(id,s,b.day,if (pending) EventType.PENDING else EventType.EXPECTED,
                        label,b.code,b.amount,b.date,b.plan))
                }
                s.expiry?.takeIf { it in from..through }?.let {
                    add(SubEvent(id,s,it,EventType.EXPIRY,if (s.renewal.trial) "试用结束" else "到期"))
                }
            }
        }
    }.sortedWith(compareBy<SubEvent> { it.day }.thenBy { it.type.ordinal }.thenBy { it.sub.title }.thenBy { it.id })

internal class MoneyPeriod(val code: String, val lines: List<SubEvent>) {
    private fun of(type: EventType) = lines.filter { it.type == type }
    val paid = of(EventType.PAID).sumOf { it.amount ?: BigDecimal.ZERO }
    val refunds = of(EventType.REFUND).sumOf { it.amount ?: BigDecimal.ZERO }
    val net = paid - refunds
    val pending = of(EventType.PENDING)
    val expected = of(EventType.EXPECTED)
    val unknown = of(EventType.UNKNOWN).size
    fun amountText(events: List<SubEvent>): String {
        if (events.isEmpty()) return "—"
        val missing = events.count { it.amount == null }
        val value = events.sumOf { it.amount ?: BigDecimal.ZERO }
        return when (missing) {
            0 -> value.money(code)
            events.size -> "${missing} 笔待定"
            else -> value.money(code) + " + ${missing} 笔待定"
        }
    }
}

internal fun List<SubEvent>.moneyPeriods() = filter { it.type != EventType.EXPIRY }
    .groupBy { it.code }.toSortedMap().map { (code, items) -> MoneyPeriod(code, items) }
