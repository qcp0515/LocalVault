package com.localvault.ui

import com.localvault.domain.subscription.Renewal
import java.time.LocalDate

internal fun Sub.paymentPlan(p: Paid): String = p.plan.ifBlank { planName }

// A bank debit may be early or late. The entitlement ends on the boundary
// following the last covered bill, independent of the transaction date.
internal fun Sub.billExpiry(bills: List<LocalDate>): LocalDate? {
    val bill = bills.maxOrNull() ?: return null
    // Plan windows are chronological, half-open intervals. Avoid rescanning
    // (or copying) the entire plan history once for every old payment.
    val index = prior.binarySearchBy(bill) { it.schedule.due }.let { if (it < 0) -it - 2 else it }
    val window = prior.getOrNull(index)?.takeIf { bill < it.until }
    // A settled bill retained across archive is not a one-off date shift.
    window?.settledExpiry?.let { return it }
    val grid = window?.schedule ?: schedule.takeUnless { missingDue } ?: return null
    if (!grid.recurring || grid.upcoming(bill) != bill ||
        grid.renewal == Renewal.TRIAL && grid.due != bill) return null
    val next = grid.upcoming(bill.plusDays(1)) ?: return null
    // A one-off moved bill rejoins the original grid on the following date.
    if (window?.until == bill.plusDays(1)) {
        val resume = prior.getOrNull(index + 1)?.schedule?.due ?: due.takeIf { !missingDue && schedule.recurring }
        if (resume != null && resume > bill && resume <= (grid.upcoming(next.plusDays(1)) ?: lastBillDate))
            return resume
    }
    return next.takeIf { it <= lastBillDate }
}

// A purchase ID protects undo order even if the tariff changed. Only the next
// dependent snapshot inherits an expiry. Ignore unrelated backfilled periods.
internal fun Sub.expirySuccessor(p: Paid): RenewalSnapshot? {
    if (p.label != "首购" && p.label != "手动续费" && p.label != "再次购买") return null
    val index = paid.indexOfFirst { it.id == p.id }
    if (index == -1) return null
    // Pending renewals live in a separate list. Match the recorded boundary,
    // never the bank date (which the user can change when filling the amount).
    if (p.newExpiry != null) unknown.firstOrNull { it.priorExpiry == p.newExpiry }?.let { return it }
    val next = paid.asSequence().drop(index + 1)
        .firstOrNull { it.priorPurchase != null || it.priorExpiry != null } ?: return null
    if (p.newExpiry != null && p.newExpiry != next.priorExpiry) return null
    return next.takeIf {
        it.priorPurchase?.paymentId == p.id ||
            it.priorExpiry != null && (it.label == "手动续费" || p.label == "手动续费" && it.priorPurchase != null)
    }
}

internal fun Sub.firstExpiry(p: Paid): LocalDate? {
    if (!unit.timed || missingDue) return null
    if (p.label != "首购" || p.date != start || trialStart) return null
    if (renewal == Renewal.AUTO) {
        val first = prior.firstOrNull()?.schedule?.due ?: due
        // Build 18 could already have advanced the due date past paid bills.
        return (paid.mapNotNull { it.bill }.minOrNull()?.let { minOf(first,it) } ?: first)
            .takeIf { it > p.date }
    }
    // A later debit without an explicit link cannot prove the old expiry.
    if (paid.any { it.id != p.id && it.date >= p.date } || unknown.any { it.date >= p.date }) return null
    return due.takeIf { (renewal == Renewal.MANUAL || fixedTerm) && it >= p.date }
}

// Index previous entitlements in one pass. The next purchase stores the exact
// prior expiry for undo, even if it was bought early or after a lapse.
private fun Sub.purchaseExpiries(): Map<String,LocalDate?> = buildMap {
    firstPayment?.let { put(it.id,firstExpiry(it)) }
    if (fixedTerm && !missingDue) currentPurchase?.let { put(it.id,due) }
    var next: Paid? = null
    for (p in paid.asReversed()) {
        val later = next
        if ((p.label == "手动续费" || p.label == "首购") &&
            later?.label == "手动续费" && later.priorExpiry != null && later.priorPurchase == null)
            put(p.id,later.priorExpiry)
        if (p.priorPurchase != null || p.bill != null || p.priorExpiry != null) next = p
    }
    for (p in paid) p.priorPurchase?.paymentId?.let { put(it,p.priorExpiry) }
}

private fun Paid.purchaseReceipt() = label == "首购" || label == "再次购买" || label == "手动续费"

internal fun Sub.paymentExpiry(p: Paid): LocalDate? = p.newExpiry ?: when {
    p.bill != null -> billExpiry(p.bills)
    !p.purchaseReceipt() -> null
    else -> purchaseExpiries()[p.id]
}

// Resolve missing fields before an edit changes the plan. Pure in-memory
// enrichment, persisted only by the next normal save of this subscription.
internal fun Sub.withPaymentSnapshots(): Sub {
    if (paid.none { it.newExpiry == null || it.plan.isBlank() && planName.isNotBlank() ||
            it.billingExpiry == null && it.label == "首购" && it.newExpiry == due } &&
        unknown.none { it.newExpiry == null || it.plan.isBlank() && planName.isNotBlank() }) return this
    val purchases = if (paid.any { it.newExpiry == null && it.bill == null && it.purchaseReceipt() })
        purchaseExpiries() else emptyMap()
    return copy(
        paid = paid.map { p ->
            val plan = paymentPlan(p)
            val until = p.newExpiry ?: if (p.bill == null) purchases[p.id] else billExpiry(p.bills)
            // Preserve the origin while the original plan is still known.
            // Its first bill can disappear entirely on an early cancellation.
            val billing = p.billingExpiry ?: when {
                until == null -> null
                p.bill != null && p.newExpiry == null -> true
                p.bill == null && p.label == "首购" && p.date == start && !missingDue && unit.timed &&
                    until == due && (renewal == Renewal.AUTO || renewal == Renewal.MANUAL || fixedTerm) ->
                    renewal == Renewal.AUTO
                else -> null
            }
            if (p.plan == plan && p.newExpiry == until && billing == p.billingExpiry) p
            else p.copy(plan = plan,newExpiry = until,billingExpiry = billing)
        },
        unknown = unknown.map { p ->
            val plan = p.plan.ifBlank { planName }
            val until = p.newExpiry ?: billExpiry(p.bills)
            if (p.plan == plan && p.newExpiry == until) p else p.copy(plan = plan,newExpiry = until)
        }
    )
}

internal fun Sub.paymentExpiryError(id: String, until: LocalDate, paidOn: LocalDate): String? {
    if (until < paidOn || until > lastBillDate) return "有效期不能早于实际支付日"
    val p = paid.firstOrNull { it.id == id } ?: return null
    if (p.priorExpiry != null && until <= p.priorExpiry) return "有效期须晚于上一笔的有效期"
    val next = expirySuccessor(p)
    val nextExpiry = next?.newExpiry
    if (nextExpiry != null && until >= nextExpiry) return "有效期须早于下一笔的有效期"
    if (fixedTerm && currentPurchase?.id == id && renewal == Renewal.ENDED && until > LocalDate.now())
        return "已过期的订阅到期日不能晚于今天"
    return null
}

// Editing an old payment changes the undo snapshot of its successor, never
// the current tariff, next recurring bill, or a later purchase's expiry.
internal fun Sub.activeReceipt(p: Paid): Boolean {
    if (!unit.timed || p.plan.isNotBlank() && p.plan != planName) return false
    if (fixedTerm) return currentPurchase?.id == p.id && (p.newExpiry == null || p.newExpiry == due)
    return renewal == Renewal.MANUAL && !missingDue && expirySuccessor(p) == null &&
        (p.label == "手动续费" || p.label == "首购" && p.date == start) && paymentExpiry(p) == due
}

// Correcting a manual expiry sets the anchor to that date, just as it would
// if we had undone the successor first. An unchanged short month keeps day 31.
internal fun RenewalSnapshot.correctedAnchor(until: LocalDate): Int? =
    if (priorAnchor != null && priorExpiry != until) until.dayOfMonth else priorAnchor

internal fun Sub.withPaymentExpiry(id: String, until: LocalDate): Sub {
    val p = paid.single { it.id == id }
    require(paymentExpiryError(id,until,p.date) == null)
    val successor = expirySuccessor(p)
    val current = activeReceipt(p)
    val updated = copy(paid = paid.map {
        when {
            it.id == id -> it.copy(newExpiry = until,billingExpiry = when {
                until == it.newExpiry -> it.billingExpiry
                it.bill != null -> until == billExpiry(it.bills) || billAt(until) != null || until in covered
                else -> renewal == Renewal.AUTO && until == firstExpiry(it)
            })
            it.id == successor?.id -> it.copy(priorExpiry = until,priorAnchor = it.correctedAnchor(until))
            else -> it
        }
    }, unknown = if (successor is UnknownPaid)
        unknown.map { if (it.id == successor.id) it.copy(priorExpiry = until,priorAnchor = it.correctedAnchor(until)) else it }
        else unknown)
    return if (current) updated.copy(due = until,missingDue = false,anchor = until.dayOfMonth) else updated
}
