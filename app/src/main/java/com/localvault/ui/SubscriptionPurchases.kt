package com.localvault.ui

import com.localvault.domain.subscription.BillingUnit
import com.localvault.domain.subscription.Renewal
import java.math.BigDecimal
import java.time.LocalDate

internal data class PurchaseState(
    val start: LocalDate?, val price: String, val code: String,
    val renewal: Renewal, val anchor: Int, val fromTrial: Boolean,
    val unit: BillingUnit, val trialEnd: LocalDate?, val used: String, val paymentId: String?,
) {
    override fun toString() = "PurchaseState(REDACTED)"
}

private val Paid.isPurchase get() = label == "首购" || label == "再次购买"

internal val Sub.currentPurchase: Paid? get() = if (!purchasePriced || trialStart) null else
    paid.lastOrNull { it.isPurchase }?.takeIf {
        it.date == start && it.code == currency && amount?.compareTo(it.amount) == 0
    }

// Build 19 let the editor move the displayed purchase date and amount without
// appending a payment. Only recover a dated purchase, never a future tariff.
internal fun Sub.recoverBuild19Purchase(today: LocalDate): Sub {
    val day = start ?: return this
    val cost = amount ?: return this
    if (!purchasePriced || day > today || beganWithTrial || trialStart || day in covered ||
        (unit.timed && !missingDue && day > due) || retries.containsKey(day) ||
        paid.any { it.date == day || it.changes.isNotEmpty() && it.changes.any { change -> change.startsWith(day.stamp()) } } ||
        unknown.any { it.date == day } || copy(archived = false).billAt(day) != null)
        return this
    // A later legacy renewal can already include this purchase. Never infer
    // a historic introductory price from a newer package or recurring price.
    if (paid.any { it.date > day } || unknown.any { it.date > day }) return this
    val id = "purchase-v1-$day"
    if (paid.any { it.id == id }) return this
    val label = if (paid.isEmpty() && unknown.isEmpty()) "首购" else "再次购买"
    return copy(paid = paid + Paid(day,currency,cost,id = id,label = label,plan = planName,
        newExpiry = due.takeIf { fixedTerm && !missingDue }))
}

internal fun Sub.buyAgain(
    day: LocalDate, code: String, cost: BigDecimal, until: LocalDate?, today: LocalDate,
    volume: String = total, volumeUnit: String = measure,
    extendFromDue: Boolean = false,
): Sub {
    require((purchasePriced || renewal == Renewal.FREE) && day <= today && (start == null || day >= start))
    if (unit.timed) require(until != null && until > day && until <= lastBillDate && (missingDue || until > due))
    else require(until == null)
    val previous = PurchaseState(start,price,currency,renewal,anchor,beganWithTrial,unit,trialEnd,used,
        paid.lastOrNull { it.isPurchase }?.id)
    val recorded = record(emptyList(),day,code,cost,today,if (renewal == Renewal.FREE && paid.isEmpty()) "首购" else "再次购买")
    val last = recorded.paid.last().copy(
        priorExpiry = due.takeIf { unit.timed && !missingDue },newExpiry = until,priorPurchase = previous)
    val next = recorded.copy(paid = paid + last, start = day, price = cost.toPlainString(),
        currency = code,beganWithTrial = false)
    return when {
        unit.timed -> next.copy(renewal = Renewal.STOP,due = requireNotNull(until),missingDue = false,
            anchor = if (extendFromDue && fixedTerm) anchor else until.dayOfMonth,trialEnd = null)
        unit == BillingUnit.QUOTA -> next.copy(total = volume,measure = volumeUnit,finished = null,
            used = "",depletedWithoutDate = false,
            packages = packages + QuotaPurchase(start,total,measure,finished,quotaEnded))
        else -> next
    }
}

internal fun Sub.hasLaterPurchase(id: String): Boolean {
    val pending = unknown.firstOrNull { it.id == id && it.priorExpiry != null }
    if (pending != null) {
        val end = pending.newExpiry ?: return false
        return unknown.any { it.id != id && it.priorExpiry == end } || paid.any { it.priorExpiry == end }
    }
    // Older snapshots can lack paymentId after a tariff change. Use insertion order,
    // since a corrected bank date need not match the order of purchases.
    var found = false
    for (p in paid) {
        if (p.priorPurchase?.paymentId == id || found && p.isPurchase) return true
        if (p.id == id) {
            if (expirySuccessor(p) != null) return true
            found = p.isPurchase
        }
    }
    return false
}

internal fun Sub.undoLatestPurchase(p: Paid): Sub {
    val before = p.priorPurchase ?: return this
    if (before.unit != unit || start != p.date || !purchasePriced || currency != p.code || amount?.compareTo(p.amount) != 0 ||
        (p.newExpiry != null && (!fixedTerm || due != p.newExpiry)) || (p.newExpiry == null && fixedTerm)) return this
    val reverted = copy(start = before.start,price = before.price,currency = before.code,
        renewal = before.renewal,anchor = before.anchor,beganWithTrial = before.fromTrial,trialEnd = before.trialEnd,
        due = p.priorExpiry ?: due,missingDue = fixedTerm && p.priorExpiry == null)
    val oldPackage = packages.lastOrNull()
    return if (unit == BillingUnit.QUOTA && oldPackage != null) reverted.copy(total = oldPackage.total,
        measure = oldPackage.measure,finished = oldPackage.finished,used = before.used,
        depletedWithoutDate = oldPackage.finished == null && oldPackage.depleted,
        packages = packages.dropLast(1)) else reverted
}
