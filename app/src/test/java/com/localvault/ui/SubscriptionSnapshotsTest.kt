package com.localvault.ui

import com.localvault.domain.subscription.BillingUnit
import com.localvault.domain.subscription.Renewal
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class SubscriptionSnapshotsTest {
    private val jan = LocalDate.of(2027,1,31)
    private val feb = jan.plusMonths(1)
    private val mar = jan.plusMonths(2)
    private val apr = jan.plusMonths(3)
    private val base = Sub(title = "Demo",planName = "Plus",start = jan,due = feb,anchor = 31,price = "10")
    private val fixed = base.copy(renewal = Renewal.STOP)

    @Test fun oldFirstPurchaseAndBackfillCannotInheritNewestExpiry() {
        val a = Paid(jan,"CNY",BigDecimal.ONE,label = "首购")
        val b = Paid(feb,"USD",BigDecimal.TEN,label = "补录",plan = "Basic")
        val old = fixed.copy(paid = listOf(a,b),start = mar,due = apr).recoverBuild19Purchase(mar)
        val s = old.withPaymentSnapshots()
        assertEquals(listOf("Plus","Basic","Plus"),s.paid.map { it.plan })
        assertEquals(listOf(null,null,apr),s.paid.map { s.paymentExpiry(it) })
        val fixedDates = s.withPaymentExpiry(a.id,feb).withPaymentExpiry(b.id,mar)
        assertEquals(listOf(feb,mar,apr),fixedDates.paid.map { it.newExpiry })
        assertEquals(apr,fixedDates.due)
        assertEquals(old.netSummary(),fixedDates.netSummary())
        val renamed = fixedDates.copy(planName = "Pro").withPaymentSnapshots()
        assertEquals(listOf("Plus","Basic","Plus"),renamed.paid.map { renamed.paymentPlan(it) })
    }

    @Test fun legacyPurchaseUsesLinkedExpiryEvenWhenRepurchasedEarly() {
        val a = Paid(jan,"CNY",BigDecimal.TEN,label = "首购")
        val b = fixed.copy(paid = listOf(a)).buyAgain(jan,"USD",BigDecimal.ONE,mar,jan)
        val c = b.buyAgain(feb,"CNY",BigDecimal.TEN,apr,feb).withPaymentSnapshots()
        assertEquals(listOf(feb,mar,apr),c.paid.map { it.newExpiry })
        assertEquals(listOf(jan,jan,feb),c.paid.map { it.date })
        assertEquals(c,c.withPaymentSnapshots())
    }

    @Test fun correctingMiddleExpiryUpdatesOnlyItsSuccessorsUndoSnapshot() {
        val first = fixed.record(emptyList(),jan,"CNY",BigDecimal.TEN,jan,"首购")
        assertEquals(feb,first.paid.single().newExpiry)
        val b = first.buyAgain(feb,"CNY",BigDecimal.ONE,mar,feb)
        val c = b.buyAgain(mar,"CNY",BigDecimal.ONE,apr,mar)
        val middle = b.paid.last().id
        val corrected = mar.minusDays(1)
        assertThrows(IllegalArgumentException::class.java) { c.withPaymentExpiry(middle,apr) }
        assertThrows(IllegalArgumentException::class.java) { c.withPaymentExpiry(middle,feb) }
        val changed = c.withPaymentExpiry(middle,corrected)
        assertEquals(apr,changed.due)
        assertEquals(corrected,changed.paid.last().priorExpiry)
        val undo = changed.undoPayment(changed.paid.last().id)
        assertEquals(corrected,undo.due)
        assertEquals(first,undo.undoPayment(middle))
        assertEquals(mar,b.withPaymentExpiry(middle,corrected).withPaymentExpiry(middle,mar).due)
    }

    @Test fun recurringExpiryBelongsToLastBillEvenForEarlyOrReassignedPayments() {
        val s = base.record(emptyList(),jan,"CNY",BigDecimal.TEN,jan,"首购")
        val early = s.record(listOf(feb),jan,"CNY",BigDecimal.ONE,jan)
        assertEquals(listOf(feb,mar),early.paid.map { it.newExpiry })
        val moved = early.correct(early.paid.last().id,jan,"USD",BigDecimal.ONE,listOf(mar),jan)
        assertEquals(apr,moved.paid.last().newExpiry)
        assertEquals(feb,moved.due)
        val prepaid = s.record(listOf(feb,mar,apr),jan,"CNY",BigDecimal.TEN,jan)
        assertEquals(jan.plusMonths(4),prepaid.paid.last().newExpiry)
        val unknown = s.record(listOf(feb),jan,"CNY",null,jan)
        assertEquals(mar,unknown.unknown.single().newExpiry)
        val unlinked = s.record(emptyList(),jan,"CNY",BigDecimal.ONE,jan,"补录")
        assertNull(unlinked.paid.last().newExpiry)
        assertEquals(feb,unlinked.withPaymentExpiry(unlinked.paid.last().id,mar).due)
    }

    @Test fun correctingPurchaseDateAndExpiryTogetherCanMoveBeyondOldExpiry() {
        val s = fixed.record(emptyList(),jan,"CNY",BigDecimal.TEN,jan,"首购")
        val id = s.paid.single().id
        val changed = s.correct(id,mar,"USD",BigDecimal.ONE,emptyList(),mar,apr)
        assertEquals(mar,changed.start)
        assertEquals(apr,changed.due)
        assertEquals(apr,changed.currentPurchase?.newExpiry)
        assertEquals("USD",changed.currency)
        assertEquals(id,changed.currentPurchase?.id)
    }

    @Test fun movedPeriodAndTrialRespectTheirOwnBoundary() {
        val moved = base.replan(base.copy(due = feb.minusDays(4)),feb,mar)
        val charge = moved.record(listOf(feb.minusDays(4)),jan,"CNY",BigDecimal.TEN,jan)
        assertEquals(mar,charge.paid.single().newExpiry)
        val trial = base.copy(renewal = Renewal.TRIAL)
        val paid = trial.record(listOf(feb),jan,"CNY",BigDecimal.ONE,jan,"转付费")
        assertEquals(mar,paid.paid.single().newExpiry)
        // Undo reopens the trial and retains the marker that prevents a synthetic first charge.
        val restored = paid.undoPayment(paid.paid.single().id)
        assertEquals(trial.copy(beganWithTrial = true),restored)
        assertNull(restored.unrecordedPurchase)
    }

    @Test fun movingTheFirstOfTheMonthIntoFebruaryDoesNotLoseTheRestOfMarch() {
        val marchFirst = mar.withDayOfMonth(1)
        val aprilFirst = apr.withDayOfMonth(1)
        val regular = base.copy(due = marchFirst,anchor = 1)
        val moved = regular.replan(regular.copy(due = feb),marchFirst,aprilFirst)
        assertEquals(aprilFirst,moved.billExpiry(listOf(feb)))
    }

    @Test fun manualHistoryUsesPriorExpiryAndRemainsUndoableAfterCorrection() {
        val a = Paid(jan,"CNY",BigDecimal.ONE,label = "首购")
        val b = Paid(feb,"CNY",BigDecimal.ONE,label = "手动续费",priorExpiry = feb,newExpiry = mar)
        val manual = base.copy(renewal = Renewal.MANUAL,due = mar,paid = listOf(a,b)).withPaymentSnapshots()
        assertEquals(feb,manual.paid.first().newExpiry)
        val adjusted = manual.withPaymentExpiry(a.id,feb.minusDays(1))
        assertEquals(mar,adjusted.due)
        assertEquals(feb.minusDays(1),adjusted.undoPayment(b.id).due)
    }

    @Test fun correctingManualFirstReceiptMovesOnlyTheMatchingEntitlement() {
        val manual = base.copy(renewal = Renewal.MANUAL).record(emptyList(),jan,"USD",BigDecimal.ONE,jan,"首购")
        val id = manual.paid.single().id
        val replacement = feb.plusDays(1)
        val changed = manual.correct(id,replacement,"USD",BigDecimal.ONE,emptyList(),mar,mar)
        assertEquals(replacement,changed.start)
        assertEquals(mar,changed.due)
        assertEquals(mar,changed.paid.single().newExpiry)
        assertEquals("10",changed.price)
        assertEquals("CNY",changed.currency)
        for (replanned in listOf(manual.copy(due = apr),manual.copy(planName = "Pro"))) {
            val historic = replanned.correct(id,replacement,"USD",BigDecimal.ONE,emptyList(),mar,mar)
            assertEquals(replanned.start,historic.start)
            assertEquals(replanned.due,historic.due)
            assertEquals(mar,historic.paid.single().newExpiry)
        }
    }

    @Test fun untimedServicesAndMissingDatesHaveNoInventedExpiry() {
        for (s in listOf(fixed.copy(unit = BillingUnit.LIFETIME),fixed.copy(unit = BillingUnit.QUOTA),
            fixed.copy(missingDue = true))) {
            val paid = s.record(emptyList(),jan,"CNY",BigDecimal.TEN,jan,"首购")
            assertNull(paid.withPaymentSnapshots().paid.single().newExpiry)
        }
    }
}
