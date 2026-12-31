package com.localvault.ui

import com.localvault.domain.subscription.Renewal
import java.math.BigDecimal
import java.time.LocalDate

internal enum class EventType { PENDING, EXPECTED, PAID, UNKNOWN, REFUND, EXPIRY }

internal data class CalendarFocus(
    val day: LocalDate, val bill: LocalDate? = null, val paymentId: String? = null,
    val refund: Refund? = null, val historicalExpiry: Boolean = false,
) {
    override fun toString() = "CalendarFocus(REDACTED)"
}

internal class SubEvent(
    val id: String, val sub: Sub, val day: LocalDate, val type: EventType,
    val label: String, val code: String = "", val amount: BigDecimal? = null,
    val bill: LocalDate? = null, val plan: String = sub.planName, val paymentId:String? = null,
    val refund: Refund? = null,
) {
    fun focus() = CalendarFocus(day, bill.takeIf { paymentId == null }, paymentId, refund,
        historicalExpiry = type == EventType.EXPIRY && paymentId != null)
    val text get() = when {
        type == EventType.EXPIRY -> ""
        type == EventType.UNKNOWN -> "金额待补"
        amount == null -> "金额待定"
        type == EventType.REFUND -> "−" + amount.money(code)
        amount.signum() == 0 -> "免费"
        else -> amount.money(code)
    }
}

// A recurring receipt also stores the next billing boundary. That date is
// already represented by a bill, not by the end of a separate entitlement.
internal fun Sub.historicalExpiry(p: Paid): LocalDate? {
    val day = p.newExpiry ?: return null
    if (archived || day == expiry || p.billingExpiry == true) return null
    if (p.billingExpiry == false) return day
    // Older versions have no marker. A detached build-18 bill with no
    // computable end could only gain an independent date through backfill.
    if (p.bill != null || p.extraBills.isNotEmpty()) {
        if (!p.id.startsWith("old-") || billExpiry(p.bills) != null) return null
        if (day in covered || billAt(day) != null) return null
    } else if (p.label == "首购") {
        if (day in covered || billAt(day) != null) return null
        if (p.date == start && !missingDue && (fixedTerm || renewal == Renewal.PAUSED) && day > due)
            return null
    }
    return day
}

internal fun List<Pair<String, Sub>>.events(from: LocalDate, through: LocalDate, today: LocalDate): List<SubEvent> =
    flatMap { (id, s) ->
        buildList<SubEvent> {
            s.payments.filter { it.date in from..through }.forEach { p ->
                add(SubEvent(id,s,p.date,EventType.PAID,p.label.ifBlank { "已付" },p.code,p.amount,p.bills.firstOrNull(),s.paymentPlan(p),p.id))
            }
            s.unknown.filter { it.date in from..through }.forEach {
                add(SubEvent(id,s,it.date,EventType.UNKNOWN,"已付",it.code,bill = it.bills.firstOrNull(),plan=it.plan.ifBlank { s.planName },paymentId=it.id))
            }
            s.refunds.filter { it.date in from..through }.forEach {
                val original = s.paid.find { p -> p.id == it.paymentId }
                add(SubEvent(id,s,it.date,EventType.REFUND,"退款",it.code,it.amount,
                    plan = original?.let { p -> s.paymentPlan(p) } ?: s.planName, paymentId = it.paymentId, refund = it))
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
                s.expiry?.takeIf { it in from..through }?.let { day ->
                    val label = when {
                        s.renewal.trial -> "试用结束"
                        s.isExpiredOn(day,today) -> "已过期"
                        else -> "到期"
                    }
                    add(SubEvent(id,s,day,EventType.EXPIRY,label))
                }
                // Only elapsed periods belong to history. A superseded
                // future date must never surface as an upcoming reminder.
                if (from < today) for (p in s.paid) {
                    val day = p.newExpiry ?: continue
                    if (day >= today || day !in from..through || s.historicalExpiry(p) == null) continue
                    add(SubEvent(id,s,day,EventType.EXPIRY,"已过期",plan = s.paymentPlan(p),paymentId = p.id))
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
