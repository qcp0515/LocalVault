package com.localvault.ui

import com.localvault.domain.subscription.*
import java.math.BigDecimal
import java.time.LocalDate

// Each plan owns a half-open interval. An amendment only closes the prior interval.
// Billing dates, including overdue dates, remain independent of bank transaction dates.
private fun Sub.plans(): List<PlanWindow> =
    if (!missingDue && schedule.recurring) prior + currentPlan else prior

private fun PlanWindow.next(from: LocalDate): LocalDate? {
    if (from >= until) return null
    val date = if (schedule.renewal == Renewal.TRIAL) schedule.due?.takeIf { it >= from }
               else schedule.upcoming(from)
    return date?.takeIf { it < until && it <= lastBillDate }
}

private fun PlanWindow.bill(date: LocalDate) = Bill(date,code,amount,plan = plan)

internal fun Sub.billAt(date: LocalDate): Bill? {
    if (archived || date in covered) return null
    val original = plans().firstOrNull { it.next(date) == date }?.bill(date) ?: return null
    return retries[date]?.let { original.copy(day = it,failed = true) } ?: original
}

private fun Sub.occurrences(from: LocalDate, through: LocalDate) = sequence {
    if (archived || through < from) return@sequence
    for (window in plans()) {
        var cursor = from
        while (cursor <= through) {
            val date = window.next(cursor) ?: break
            if (date > through) break
            if (date !in covered && date !in retries) yield(window.bill(date))
            cursor = date.plusDays(1)
        }
    }
}

internal fun Sub.bills(from: LocalDate, through: LocalDate): List<Bill> {
    if (archived) return emptyList()
    val normal = occurrences(from,through).toList()
    if (retries.isEmpty()) return normal
    val retry = retries.mapNotNull { (bill,day) -> if (day in from..through) billAt(bill) else null }
    return (normal + retry).sortedBy { it.day }
}

internal fun Sub.pendingCount(today: LocalDate): Int {
    if (archived) return 0
    val windows = plans()
    val count = windows.sumOf { it.schedule.countThrough(minOf(today,it.until.minusDays(1))) }
    return count - covered.count { day -> day <= today && windows.any { it.next(day) == day } }
}

// Q2 pending: cards use Bill.day (the retry date), while Bill.date stays the
// original ledger key. Keep pendingPage's current presentation until confirmed.
internal fun Sub.nextBill(from: LocalDate): Bill? {
    if (archived || from > lastBillDate) return null
    val next = occurrences(from,lastBillDate).firstOrNull()
    return retries.asSequence().filter { it.value >= from && (next == null || it.value <= next.day) }
        .mapNotNull { billAt(it.key) }.minByOrNull { it.day } ?: next
}

internal fun Sub.nextDate(from: LocalDate): LocalDate? =
    listOfNotNull(nextBill(from)?.day,expiry?.takeIf { it >= from }).minOrNull()

internal fun Sub.preview(from: LocalDate, limit: Int = 3): List<Bill> =
    generateSequence(nextBill(from)) { nextBill(it.day.plusDays(1)) }.take(limit).toList()

internal fun Sub.pendingPage(today: LocalDate, from: LocalDate, limit: Int): List<Bill> {
    val retry = retries.mapNotNull { (date,day) -> if (date <= today && day >= from) billAt(date) else null }
    return (occurrences(from,today).take(limit).toList() + retry).sortedBy { it.day }.take(limit)
}

internal fun Sub.planUntil(until: LocalDate): List<PlanWindow> = plans().mapNotNull { window ->
    if (requireNotNull(window.schedule.due) >= until) null
    else window.copy(until = minOf(until,window.until))
}

// A saved plan edit takes ownership of the tariff, even if another edit later
// restores its numeric value. Renewal and repurchase snapshots stay reversible.
internal fun Sub.afterTariffEdit(previous: Sub): Sub {
    val old = previous.amount
    if (currency == previous.currency && (price == previous.price || old != null && amount?.compareTo(old) == 0))
        return this
    return copy(
        paid = paid.map {
            if (it.appliedPrice == null && it.appliedCurrency == null) it
            else it.copy(appliedPrice = null,appliedCurrency = null)
        },
        unknown = unknown.map {
            if (it.appliedPrice == null && it.appliedCurrency == null) it
            else it.copy(appliedPrice = null,appliedCurrency = null)
        }
    )
}

// A one-off change gets its own single, bounded interval. Resume on the original grid,
// including for a fixed-day plan where computing the next date from the moved bill drifts.
internal fun Sub.replan(changed: Sub, effective: LocalDate, resume: LocalDate? = null): Sub {
    val history = planUntil(effective)
    val result = changed.copy(prior = history, missingDue = false,
        beganWithTrial = trialStart || changed.trialStart).afterTariffEdit(this)
    if (resume == null || !changed.schedule.recurring) return result
    require(changed.due < resume && changed.renewal == Renewal.AUTO)
    val once = result.currentPlan.copy(until = changed.due.plusDays(1))
    return result.copy(due = resume, prior = history + once)
}

internal fun Sub.stop(day: LocalDate, from: LocalDate, pause: Boolean = false): Sub {
    val state = when {
        pause -> Renewal.PAUSED
        renewal == Renewal.TRIAL -> Renewal.FREE
        else -> Renewal.STOP
    }
    val cutoff = if (renewal == Renewal.TRIAL) minOf(due,from) else from
    return replan(copy(renewal = state,due = day,trialEnd = null),cutoff)
}

internal fun Sub.archive(today: LocalDate): Sub = copy(archived = true, archivedOn = today)

// Keep only settled periods so that undo can still release their original bill.
private fun Sub.settledWindows(before: LocalDate): List<PlanWindow> {
    val windows = plans()
    return covered.filter { it < before }.sorted().mapNotNull { date ->
        val index = windows.binarySearchBy(date) { it.schedule.due }.let { if (it < 0) -it - 2 else it }
        val old = windows.getOrNull(index)?.takeIf { it.next(date) == date } ?: return@mapNotNull null
        old.copy(schedule = old.schedule.copy(due = date),until = date.plusDays(1),
            settledExpiry = billExpiry(listOf(date)))
    }
}

internal fun Sub.restore(day: LocalDate, mode: Renewal): Sub {
    val updated = copy(archived = false,archivedOn = null,due = day,renewal = mode,trialEnd = null)
    if (!unit.timed) return updated
    // Restoring an archive starts a new schedule. Keep transaction snapshots,
    // but never reopen outstanding bills or retries from the retired schedule.
    if (archived) return updated.copy(prior = settledWindows(day),retries = emptyMap(),missingDue = false,
        beganWithTrial = trialStart || updated.trialStart)
    return replan(updated,if (renewal == Renewal.TRIAL) minOf(day,due) else day)
}

internal fun Sub.record(
    bills: List<LocalDate>, date: LocalDate, code: String, value: BigDecimal?,
    today: LocalDate = LocalDate.now(), label: String = "续费",
): Sub {
    require(date <= today && bills.distinct().size == bills.size)
    require(value == null || parseAmount(value.toPlainString(),decimals(code)) != null)
    val items = bills.map { requireNotNull(billAt(it)) }
    val name = items.firstOrNull()?.plan?.ifBlank { planName } ?: planName
    val until = billExpiry(bills)
    val result = if (value == null) copy(unknown = unknown + UnknownPaid(date,code,bills,
        label = label,plan = name,newExpiry = until))
    else {
        val payment = Paid(date,code,value,bills.firstOrNull(),extraBills = bills.drop(1),label = label,
            plan = name,newExpiry = until)
        val first = if (label == "首购" && bills.isEmpty()) firstExpiry(payment.copy(date = start ?: date)) else until
        copy(paid = paid + payment.copy(newExpiry = first,
            billingExpiry = first?.let { bills.isNotEmpty() || renewal == Renewal.AUTO }))
    }
    val updated = result.copy(retries = retries - bills.toSet())
    return updated.convertTrialIfPaid(bills)
}

// An existing plan can start on an outstanding billing date. Settle only
// that exact period, without changing the next price or inventing earlier payments.
internal fun Sub.recordPurchase(date: LocalDate, code: String, value: BigDecimal, today: LocalDate): Sub {
    val purchase = requireNotNull(unrecordedPurchase)
    val source = if (archived) copy(archived = false) else this
    val bills = if (source.billAt(purchase) != null && (archivedOn == null || purchase <= archivedOn))
        listOf(purchase) else emptyList()
    return source.record(bills,date,code,value,today,"首购").copy(archived = archived)
}

private fun Sub.convertTrialIfPaid(bills: List<LocalDate>): Sub {
    if (renewal != Renewal.TRIAL || !unit.timed || due !in bills) return this
    val next = schedule.advance()
    require(next <= lastBillDate)
    return replan(copy(renewal = Renewal.AUTO,due = next,beganWithTrial = true),next)
}

// Build 18 advanced due on each renewal. Recover only the detached original
// bill when undoing it, never backfill an assumed series across a gap.
private fun Sub.restoreDetached(p: Paid?, released: List<LocalDate>): Sub {
    if (p == null || !p.id.startsWith("old-") || released.isEmpty()) return this
    val windows = plans()
    val missing = released.filter { date -> date < due && date !in covered && windows.none { it.next(date) == date } }
    if (missing.isEmpty()) return this
    val restored = missing.map { day ->
        PlanWindow(Schedule(BillingUnit.DAY,1,Renewal.AUTO,day),p.code,p.amount,p.plan,day.plusDays(1))
    }
    return copy(prior=(prior + restored).sortedBy { it.schedule.due })
}

internal fun Sub.renewed(date: LocalDate, bill: LocalDate, next: LocalDate, billingDay: Int): Sub {
    val updated = record(listOf(bill),date,currency,requireNotNull(amount))
    return updated.replan(updated.copy(due = next,anchor = billingDay),bill.plusDays(1))
}

internal fun Sub.manualExpiry(date: LocalDate, fromDue: Boolean): LocalDate {
    val base = if (fromDue) due else date
    val keepAnchor = fromDue && (renewal == Renewal.MANUAL || fixedTerm)
    return schedule.copy(renewal = Renewal.AUTO, due = base, anchorDay = if (keepAnchor) anchor else base.dayOfMonth)
        .advance()
}

internal fun Sub.refunded(id: String) = refunds.filter { it.paymentId == id }.sumOf { it.amount }
internal fun Sub.refund(id: String, day: LocalDate, value: BigDecimal, today: LocalDate = LocalDate.now()): Sub {
    val p = paid.single { it.id == id }
    require(day in p.date..today && value.signum() > 0 && value + refunded(id) <= p.amount)
    require(parseAmount(value.toPlainString(),decimals(p.code)) != null)
    return copy(refunds = refunds + Refund(id,day,p.code,value))
}

internal fun Sub.correct(id: String, date: LocalDate, code: String, value: BigDecimal,
                         bills: List<LocalDate>, today: LocalDate = LocalDate.now(), until: LocalDate? = null): Sub {
    val p = paid.single { it.id == id }
    require(date <= today && parseAmount(value.toPlainString(),decimals(code)) != null)
    require(bills.distinct().size == bills.size && bills.all { it in p.bills || billAt(it) != null })
    require(value >= refunded(id) && refunds.none { it.paymentId == id && (it.code != code || it.date < date) })
    val prior = "${p.date.stamp()} · ${p.amount.money(p.code)}" +
        if (p.bills.isEmpty()) "" else " · " + p.bills.joinToString { it.stamp() }
    val next = p.copy(date = date, code = code, amount = value, bill = bills.firstOrNull(),
        extraBills = bills.drop(1), changes = p.changes + prior,
        newExpiry = if (p.bills == bills) p.newExpiry else billExpiry(bills),
        billingExpiry = if (p.bills == bills) p.billingExpiry else true.takeIf { bills.isNotEmpty() })
    // Resolve the successor using the old expiry, before changing the bill link.
    val successor = if (p.bills != bills || until != null) expirySuccessor(p) else null
    val newEnd = until ?: next.newExpiry
    if (successor != null && newEnd != null && newEnd != p.newExpiry)
        require(paymentExpiryError(id,newEnd,date) == null)
    val corrected = copy(paid = paid.map {
        val before = it.priorPurchase
        if (it.id == id) next else {
            val linked = if (it.id == successor?.id && newEnd != null)
                it.copy(priorExpiry = newEnd,priorAnchor = it.correctedAnchor(newEnd)) else it
            if (before?.paymentId != id) linked else {
                val sameTariff = before.code == p.code && before.price.toBigDecimalOrNull()?.compareTo(p.amount) == 0
                linked.copy(priorPurchase = before.copy(
                    start = if (before.start == p.date) date else before.start,
                    code = if (sameTariff) code else before.code,
                    price = if (sameTariff && value != p.amount) value.toPlainString() else before.price))
            }
        }
    }, unknown = if (successor is UnknownPaid && newEnd != null)
        unknown.map { if (it.id == successor.id) it.copy(priorExpiry = newEnd,priorAnchor = it.correctedAnchor(newEnd)) else it }
        else unknown,
        retries = retries - bills.toSet())
        .restoreDetached(p,p.bills - bills.toSet()).convertTrialIfPaid(bills)
    // Check identity against the original timestamp before changing the first
    // purchase. A manual plan's reference price is not the amount paid.
    val updated = when {
        currentPurchase?.id == id && (!unit.timed || activeReceipt(p) && (missingDue || date <= (until ?: due))) ->
            corrected.copy(start = date,currency = code,price = value.toPlainString())
        renewal == Renewal.MANUAL && p.label == "首购" && activeReceipt(p) && date <= (until ?: due) ->
            corrected.copy(start = date)
        else -> corrected
    }
    return if (until != null) updated.withPaymentExpiry(id,until) else updated
}

internal fun Sub.undoPayment(id: String): Sub {
    require(refunds.none { it.paymentId == id } && !hasLaterPurchase(id))
    val p = paid.singleOrNull { it.id == id }
    val pending = if (p == null) unknown.single { it.id == id } else null
    val bills = p?.bills ?: requireNotNull(pending).bills
    val result = copy(paid = paid.filterNot { it.id == id }, unknown = unknown.filterNot { it.id == id })
        .restoreDetached(p,bills)
    if (p?.priorPurchase != null && currentPurchase?.id == id) return result.undoLatestPurchase(p)
    val snapshot: RenewalSnapshot = p ?: requireNotNull(pending)
    val previous = snapshot.priorExpiry
    if (previous != null && p?.priorPurchase == null && snapshot.newExpiry == due &&
        renewal in setOf(Renewal.MANUAL,Renewal.STOP,Renewal.PAUSED)) {
        val applied = snapshot.appliedPrice?.toBigDecimalOrNull()
        val sameTariff = currency == snapshot.appliedCurrency && applied != null && amount?.compareTo(applied) == 0
        return result.copy(due = previous,anchor = snapshot.priorAnchor ?: anchor,
            price = if (sameTariff) snapshot.priorPrice ?: price else price,
            currency = if (sameTariff) snapshot.priorCurrency ?: currency else currency)
    }
    val trial = prior.lastOrNull()
    if (trial?.schedule?.renewal == Renewal.TRIAL && trial.schedule.due in bills && trial.until == due &&
        result.covered.none { it >= due } && renewal == Renewal.AUTO) {
        return result.copy(renewal = Renewal.TRIAL,due = requireNotNull(trial.schedule.due),prior = prior.dropLast(1))
    }
    return result
}

internal fun Sub.netSummary(year: Int? = null): String {
    // A refund can be shown alongside the original receipt in two years.
    // Count each movement only on its own transaction date.
    val totals = linkedMapOf<String,BigDecimal>()
    for (p in paid) if (year == null || p.date.year == year)
        totals[p.code] = (totals[p.code] ?: BigDecimal.ZERO) + p.amount
    for (r in refunds) if (year == null || r.date.year == year)
        totals[r.code] = (totals[r.code] ?: BigDecimal.ZERO) - r.amount
    return totals.entries.joinToString(" · ") { (code,net) ->
        if (net.signum() < 0) "−" + net.abs().money(code) else net.money(code)
    }.ifBlank { if (year == null) "" else "—" }
}
