package com.localvault.ui

import com.localvault.domain.subscription.*
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class SubscriptionEventsTest {
    private val jan=LocalDate.of(2027,1,31)
    private val feb=jan.plusMonths(1)
    private val mar=jan.plusMonths(2)
    private val plan=Sub(start=jan,due=feb,anchor=31,title="Demo",alert=true,price="15",
        paid=listOf(Paid(jan,"CNY",BigDecimal.TEN,label="首购")))
    private fun period(sub:Sub,day:LocalDate,today:LocalDate) =
        listOf("1" to sub).events(day.withDayOfMonth(1),day.withDayOfMonth(day.lengthOfMonth()),today)

    @Test fun build19FixedTermCountsSeparatePaymentsBeforeEitherExpiry() {
        val today = jan.minusMonths(1)
        val first = today.minusMonths(2).withDayOfMonth(5)
        val original = Paid(first,"CNY",BigDecimal("29.90"),label="首购")
        val a = plan.copy(renewal=Renewal.STOP,start=today.minusDays(9),due=jan.minusDays(7),
            paid=listOf(original),price="12.50").recoverBuild19Purchase(today)
        val b = plan.copy(renewal=Renewal.STOP,start=today,due=jan,paid=emptyList(),
            price="8").recoverBuild19Purchase(today)
        assertSame(original,a.paid.first())
        assertEquals("再次购买",a.paid.last().label)
        assertEquals("首购",b.paid.single().label)
        assertEquals(a,a.recoverBuild19Purchase(today))
        assertEquals(b,b.recoverBuild19Purchase(today))
        val both = listOf("a" to a, "b" to b)
        assertEquals(BigDecimal("29.90"),both.events(first,first,today).moneyPeriods().single().paid)
        assertEquals(BigDecimal("20.50"),both.events(today.withDayOfMonth(1),today,today).moneyPeriods().single().net)
        assertTrue(both.events(today.plusDays(1),jan,today).moneyPeriods().isEmpty())
        assertEquals(a.paid.first(),a.undoPayment(a.paid.last().id).paid.single())
    }

    @Test fun purchasePreservesOlderAmountsAndCanBeUndoneEvenAfterCorrection() {
        val old = plan.copy(renewal=Renewal.STOP)
        val paid = old.buyAgain(feb,"USD",BigDecimal("7"),mar,feb)
        assertEquals(old.paid,paid.paid.dropLast(1))
        assertEquals(mar,paid.expiry)
        assertNull(paid.nextBill(feb))
        val id = paid.paid.last().id
        val changed = paid.correct(id,feb,"USD",BigDecimal("8"),emptyList(),feb)
        assertEquals("8",changed.price)
        assertEquals(1,changed.paid.last().changes.size)
        assertEquals(old,changed.undoPayment(id))
        val expired = old.copy(renewal=Renewal.ENDED)
        val fresh = expired.buyAgain(mar,"CNY",BigDecimal.ONE,mar.plusMonths(1),mar)
        assertEquals(Renewal.STOP,fresh.renewal)
        assertEquals(expired,fresh.undoPayment(fresh.paid.last().id))
    }

    @Test fun chainedPurchasesPreserveCorrectionsAndRequireReverseUndo() {
        val original = plan.copy(renewal=Renewal.STOP,price="10")
        val b = original.buyAgain(feb,"CNY",BigDecimal.ONE,mar,feb)
        val c = b.buyAgain(mar,"CNY",BigDecimal.TEN,mar.plusMonths(1),mar)
        val id = b.paid.last().id
        assertTrue(c.hasLaterPurchase(id))
        assertThrows(IllegalArgumentException::class.java) { c.undoPayment(id) }
        val updated = c.correct(id,feb,"CNY",BigDecimal("6"),emptyList(),mar)
        val second = updated.undoPayment(c.paid.last().id)
        assertEquals("6",second.price)
        assertEquals(original,second.undoPayment(id))
    }

    @Test fun recurringPricesTrialsPendingAndSkippedPeriodsDoNotBecomeCharges() {
        val old = plan.copy(paid=emptyList())
        for (type in listOf(Renewal.AUTO,Renewal.MANUAL,Renewal.PAUSED,Renewal.FREE,Renewal.TRIAL))
            assertTrue(old.copy(renewal=type).recoverBuild19Purchase(feb).paid.isEmpty())
        val stop = old.copy(renewal=Renewal.STOP)
        for (s in listOf(stop.copy(beganWithTrial=true),stop.copy(skipped=setOf(jan)),
            stop.copy(unknown=listOf(UnknownPaid(jan,"CNY",emptyList()))),stop.copy(start=mar),
            stop.copy(price=""),stop.copy(retries=mapOf(jan to feb))))
            assertTrue(s.recoverBuild19Purchase(feb).paid.isEmpty())
        val trial = old.copy(renewal=Renewal.FREE,trialEnd=feb,beganWithTrial=true)
        val converted = trial.buyAgain(feb,"CNY",BigDecimal.TEN,mar,feb)
        assertEquals(trial,converted.undoPayment(converted.paid.single().id))
        val archived = old.copy(start=feb).archive(mar).recordPurchase(feb,"CNY",BigDecimal.ONE,mar)
        assertTrue(archived.archived)
        assertEquals(feb,archived.paid.single().bill)
    }

    @Test fun quotaAndLifetimePreservePurchaseAndPackageHistory() {
        for (unit in listOf(BillingUnit.QUOTA,BillingUnit.LIFETIME)) {
            val s = plan.copy(unit=unit,paid=emptyList(),total="5",used=if (unit==BillingUnit.QUOTA) "3" else "")
                .recoverBuild19Purchase(jan)
            val next = s.buyAgain(feb,"CNY",BigDecimal.TEN,null,feb,"20","GB")
            assertEquals(2,next.paid.size)
            assertEquals(s.paid.first(),next.paid.first())
            if (unit==BillingUnit.QUOTA) assertEquals("5",next.packages.single().total)
            assertEquals(s,next.undoPayment(next.paid.last().id))
            assertTrue(next.reminderRules(jan).isEmpty())
        }
    }

    @Test fun earlyPaymentReplacesOnlyItsOwnForecast() {
        val s=plan.record(listOf(mar),feb,"CNY",BigDecimal("12"),feb)
        val actual=period(s,feb,feb).moneyPeriods().single()
        assertEquals(BigDecimal("12"),actual.net)
        assertEquals(1,actual.pending.size)
        assertTrue(period(s,mar,feb).isEmpty())
        val backfilled=s.record(listOf(feb),feb,"CNY",BigDecimal("15"),feb)
        assertEquals(BigDecimal("27"),period(backfilled,feb,feb).moneyPeriods().single().paid)
        assertEquals(BigDecimal.TEN,period(backfilled,jan,feb).moneyPeriods().single().paid)
        assertEquals(jan.plusMonths(3),backfilled.nextBill(feb)?.day)
        val rule=backfilled.reminderRules(feb).single().first
        val restored=ReminderRule.decode(rule.encode(null))!!.first
        assertEquals(jan.plusMonths(3),restored.nextDue(feb))
    }

    @Test fun scheduledBoundariesDoNotProduceExtraExpiryEventsAfterPaymentOrCancellation() {
        val paid = plan.withPaymentSnapshots().record(listOf(feb),feb,"CNY",BigDecimal.TEN,feb)
        val today = mar.plusDays(3)
        for (s in listOf(paid,paid.stop(today,today))) {
            assertEquals(listOf(EventType.PAID),period(s,feb,today).map { it.type })
            assertEquals(EventType.PENDING,period(s,mar,today).single { it.day == mar }.type)
        }
    }

    @Test fun cancellingOrPausingBeforeTheFirstBillDoesNotLeaveAPhantomExpiry() {
        val start = jan.withDayOfMonth(1)
        val bill = feb.withDayOfMonth(1)
        val first = plan.copy(start = start,due = bill,anchor = 1,paid = emptyList())
            .record(emptyList(),start,"CNY",BigDecimal.TEN,start,"首购")
        val legacy = first.copy(paid = first.paid.map { it.copy(billingExpiry = null) })
        for (s in listOf(first,legacy,legacy.withPaymentSnapshots())) {
            val cancelOn = start.plusDays(9)
            val stopped = s.stop(jan,cancelOn.plusDays(1))
            val paused = s.stop(cancelOn,cancelOn,pause = true)
            assertTrue(stopped.prior.isEmpty())
            assertTrue(paused.prior.isEmpty())
            val today = bill.plusDays(1)
            assertTrue(period(stopped,bill,today).isEmpty())
            assertTrue(period(paused,bill,today).isEmpty())
            assertEquals(jan,period(stopped,jan,today).single { it.type == EventType.EXPIRY }.day)
        }
    }

    @Test fun correctingFirstDebitDateDoesNotTurnTheFirstBillIntoAnExpiry() {
        val start = jan.withDayOfMonth(1)
        val bill = feb.withDayOfMonth(1)
        val first = plan.copy(start = start,due = bill,anchor = 1,paid = emptyList())
            .record(emptyList(),start,"CNY",BigDecimal.TEN,start,"首购")
        for (s in listOf(first,first.copy(paid = first.paid.map { it.copy(billingExpiry = null) }))) {
            val changed = s.correct(s.paid.single().id,start.plusDays(1),"CNY",BigDecimal.TEN,emptyList(),bill)
            assertEquals(start,changed.start)
            assertEquals(bill,changed.paid.single().newExpiry)
            assertEquals(EventType.PENDING,period(changed,bill,bill.plusDays(1)).single().type)
        }
    }

    @Test fun resumingAutomaticBillingPreservesTheOriginalManualEntitlement() {
        val first = plan.copy(renewal = Renewal.MANUAL,paid = emptyList())
            .record(emptyList(),jan,"CNY",BigDecimal.TEN,jan,"首购")
        val legacy = first.copy(paid = first.paid.map { it.copy(billingExpiry = null) })
        for (s in listOf(first,legacy,legacy.withPaymentSnapshots())) {
            val today = feb.plusDays(9)
            val resumed = s.restore(today,Renewal.AUTO)
            val end = period(resumed,feb,today).single()
            assertEquals(EventType.EXPIRY,end.type)
            assertEquals(first.paid.single().id,end.paymentId)
            assertEquals(today,resumed.nextBill(today)?.date)
        }
    }

    @Test fun detachedLegacyBillGainsAnIndependentEndWithoutLosingItsBillLink() {
        val bill = LocalDate.of(2026,11,18)
        val due = bill.plusMonths(1)
        val end = due.minusDays(1)
        val today = due.plusDays(1)
        val receipt = Paid(bill,"CNY",BigDecimal.TEN,bill,id = "old-0")
        val old = plan.copy(start = bill.minusMonths(1),due = due,anchor = 18,paid = listOf(receipt))
        assertNull(old.billExpiry(receipt.bills))
        val enteredOn21 = old.copy(paid = listOf(receipt.copy(newExpiry = end)))
        val enteredOn22 = old.withPaymentExpiry(receipt.id,end)
        for (s in listOf(enteredOn21,enteredOn22)) {
            val events = period(s,end,today)
            val event = events.single { it.type == EventType.EXPIRY }
            assertEquals(end,event.day)
            assertEquals(receipt.id,s.paymentSelection(event.focus())?.id)
            assertEquals(due,events.single { it.type == EventType.PENDING }.day)
            assertEquals(BigDecimal.ZERO,events.moneyPeriods().single().paid)
            assertEquals(bill,s.paid.single().bill)
        }
        val boundary = old.copy(paid = listOf(receipt.copy(newExpiry = due)))
        assertEquals(EventType.PENDING,period(boundary,due,today).single().type)
    }

    @Test fun manualRenewalKeepsHistoricalExpirySeparateFromNewRemindersAndStatistics() {
        val p = Paid(feb.minusDays(1),"CNY",BigDecimal.ONE,label = "手动续费",priorExpiry = feb,newExpiry = mar)
        val s = plan.copy(renewal = Renewal.MANUAL,due = mar,paid = plan.paid + p).withPaymentSnapshots()
        val today = feb.plusDays(1)
        val events = period(s,feb,today)
        assertEquals(plan.paid.single().id,events.single { it.type == EventType.EXPIRY }.paymentId)
        assertEquals(BigDecimal.ONE,events.moneyPeriods().single().net)
        assertEquals(mar,s.reminderRules(today).single().first.nextDue(today))
        assertEquals(1,period(s,mar,mar.plusDays(1)).size)
    }

    @Test fun refundsKeepTheirMonthEvenAfterArchiving() {
        val s = plan.refund(plan.paid.single().id,feb,BigDecimal("3"),feb).archive(feb)
        assertEquals(BigDecimal("-3"),period(s,feb,mar).moneyPeriods().single().net)
        assertEquals(BigDecimal.TEN,period(s,jan,mar).moneyPeriods().single().net)
        assertTrue(s.reminderRules(feb).isEmpty())
        assertTrue(period(s,mar,mar).isEmpty())
    }

    @Test fun manualTrialAndPausedDoNotGenerateAutomaticCharges() {
        val manual=plan.copy(renewal=Renewal.MANUAL)
        assertEquals(EventType.EXPIRY,period(manual,feb,jan).single().type)
        assertTrue(period(manual,feb,jan).moneyPeriods().isEmpty())
        assertEquals(ReminderKind.STOP,manual.reminderRules(jan).single().second)
        val trial=plan.copy(renewal=Renewal.TRIAL,paid=emptyList())
        assertEquals(ReminderKind.CONVERT,trial.reminderRules(jan).single().second)
        assertTrue(trial.reminderRules(mar).isEmpty())
        assertTrue(period(trial,mar,mar).isEmpty())
        assertTrue(plan.copy(renewal=Renewal.PAUSED).reminderRules(jan).isEmpty())
    }

    @Test fun reminderPreservesShortMonthAndSingleMovedDate() {
        for (mode in MonthRule.entries) {
            val s=plan.copy(rule=mode)
            val r=s.reminderRules(jan).single().first
            val back=ReminderRule.decode(r.encode(null))!!.first
            assertEquals(s.nextBill(feb.plusDays(1))?.day,back.nextDue(feb.plusDays(1)))
        }
        val changed=plan.replan(plan.copy(due=feb.minusDays(2)),feb,mar)
        val actual=changed.reminderRules(jan).mapNotNull{it.first.nextDue(jan)}.sorted()
        assertEquals(listOf(feb.minusDays(2),mar),actual)
        assertEquals(1,period(changed,feb,jan).size)
    }

    @Test fun mixedCurrenciesAndUnknownAmountsNeverNetTogether() {
        val one=plan.record(listOf(feb),feb,"USD",BigDecimal.ONE,feb)
        val two=plan.record(listOf(feb),feb,"CNY",null,feb)
        val groups=listOf("a" to one,"b" to two).events(feb,feb,feb).moneyPeriods()
        assertEquals(listOf("CNY","USD"),groups.map { it.code })
        assertEquals(1,groups.first().unknown)
        assertEquals(BigDecimal.ONE,groups.last().net)
        assertTrue(groups.all { it.pending.isEmpty() && it.expected.isEmpty() })
    }
}
