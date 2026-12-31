package com.localvault.ui

import com.localvault.domain.subscription.BillingUnit
import com.localvault.domain.subscription.Renewal
import java.time.LocalDate

internal fun Sub.isExpiredOn(until: LocalDate?, today: LocalDate): Boolean =
    until != null && (until < today || renewal == Renewal.ENDED && until == expiry)

internal fun Sub.expiryCaption(until: LocalDate?, today: LocalDate) =
    if (isExpiredOn(until,today)) "已过期" else "有效至"

// Resolve the card, summary and direct receipt from one transaction. A corrected
// date may move between months, so identity comes from the payment, never the day.
internal class PaymentSelection(
    val id: String, val date: LocalDate, val label: String, val amount: String,
    val plan: String, val expiry: LocalDate?, val refunded: Boolean = false,
    val unpriced: Boolean = false,
) {
    val summary get() = when {
        refunded -> "退款 $amount"
        unpriced -> "金额待补"
        else -> "已付 $amount"
    }
}

internal fun Sub.paymentSelection(target: CalendarFocus?): PaymentSelection? {
    val id = target?.paymentId
    if (target != null && id == null) return null
    val paidItem = if (id != null) paid.find { it.id == id }
        else paid.asReversed().maxByOrNull { it.date }
    if (target?.historicalExpiry == true && (paidItem == null || historicalExpiry(paidItem) != target.day))
        return null
    val pending = if (id != null) unknown.find { it.id == id }
        else unknown.asReversed().maxByOrNull { it.date }
    val refund = target?.refund
    if (refund != null) {
        if (paidItem == null || refund.paymentId != id || refund !in refunds) return null
        return PaymentSelection(paidItem.id,refund.date,"退款","−" + refund.amount.money(refund.code),
            paymentPlan(paidItem),paymentExpiry(paidItem),refunded = true)
    }
    if (pending != null && (paidItem == null || pending.date > paidItem.date)) {
        return PaymentSelection(pending.id,pending.date,pending.label,"待补",pending.plan.ifBlank { planName },
            pending.newExpiry ?: billExpiry(pending.bills),unpriced = true)
    }
    return paidItem?.let {
        PaymentSelection(it.id,it.date,it.label,it.amount.money(it.code),paymentPlan(it),paymentExpiry(it))
    }
}

internal fun Sub.hasCalendarTarget(target: CalendarFocus): Boolean = when {
    target.paymentId != null -> paymentSelection(target) != null
    target.bill != null -> billAt(target.bill)?.day == target.day
    else -> expiry == target.day
}

internal fun Sub.calendarCard(card: WalletCard, target: CalendarFocus, today: LocalDate = LocalDate.now()): WalletCard {
    val payment = paymentSelection(target)
    if (payment != null) {
        val timed = payment.expiry != null || unit.timed
        return card.copy(
            subtitle = listOf(payment.plan,payment.label).filter(String::isNotBlank).joinToString(" · "),
            leftLabel = if (payment.refunded) "退款" else "实付",
            leftValue = payment.amount,
            rightLabel = when {
                timed -> expiryCaption(payment.expiry,today)
                unit == BillingUnit.LIFETIME -> "权益"
                payment.refunded -> "退款日期"
                else -> "购买日期"
            },
            rightValue = when {
                timed -> payment.expiry?.stamp() ?: "未记录"
                unit == BillingUnit.LIFETIME -> "长期有效"
                else -> payment.date.stamp()
            },
        )
    }
    if (target.paymentId == null && target.bill == null && expiry == target.day)
        return card.copy(rightLabel = if (renewal.trial && !isExpiredOn(target.day,today)) "试用结束"
            else expiryCaption(target.day,today),rightValue = target.day.stamp())
    val bill = target.bill?.let { billAt(it) } ?: return card
    return card.copy(
        subtitle = listOf(bill.plan.ifBlank { planName },if (bill.failed) "待重试" else "续费")
            .filter(String::isNotBlank).joinToString(" · "),
        leftLabel = "续费金额", leftValue = bill.amount?.money(bill.code) ?: "待定",
        rightLabel = if (bill.failed) "重试日期" else "扣费日期", rightValue = bill.day.stamp(),
    )
}
