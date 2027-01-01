package com.localvault.ui

import com.localvault.domain.subscription.*
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class SubscriptionLedgerTest {
    private fun day(month: Int, day: Int) = LocalDate.of(2027,month,day)
    private val jan = day(1,31)
    private val feb = day(2,28)
    private val mar = day(3,31)
    private val apr = day(4,30)
    private val s = Sub(title = "样例",start = jan,price = "15",due = feb,anchor = 31)
        .record(emptyList(),jan,"CNY",BigDecimal.TEN,jan,"首购")

    @Test fun billingGridsKeepMonthAndLeapDayRulesDistinct() {
        assertEquals(listOf(feb,mar,apr),s.preview(jan).map { it.date })
        assertEquals(day(3,30),s.copy(anchor = 30).nextBill(day(3,1))?.date)
        assertEquals(day(3,28),s.copy(rule = MonthRule.CLAMP).nextBill(day(3,1))?.date)
        assertEquals(mar,s.copy(rule = MonthRule.END,anchor = 28).nextBill(day(3,1))?.date)
        val leap = s.copy(unit = BillingUnit.YEAR,due = LocalDate.of(2024,2,29),anchor = 29)
        assertEquals(LocalDate.of(2028,2,29),leap.nextBill(mar)?.date)
        assertEquals(day(3,2),s.copy(unit = BillingUnit.DAY,interval = "30",due = jan).nextBill(feb)?.date)
        val weekly = s.copy(unit = BillingUnit.WEEK,due = day(1,1))
        assertEquals(5,weekly.bills(day(1,1),jan).size)
        assertEquals(5,weekly.pendingCount(jan))
        assertNotNull(s.copy(unit = BillingUnit.YEAR,interval = "9999").error(mar))
    }

    @Test fun earlyChargeHasItsOwnPriceAndCalendarDay() {
        val paid = s.record(listOf(feb),feb.minusDays(1),"CNY",BigDecimal("12"),feb)
        assertEquals("¥22.00",paid.netSummary())
        assertEquals(feb.minusDays(1),paid.payments.last().date)
        assertEquals(feb,paid.payments.last().bill)
        assertTrue(paid.bills(jan,feb).isEmpty())
        assertEquals(mar,paid.nextBill(jan)?.date)
        assertEquals(BigDecimal("15"),paid.nextBill(jan)?.amount)
        val raised = paid.replan(paid.copy(price = "18",currency = "USD",due = apr),apr)
        assertEquals(BigDecimal("15"),raised.billAt(mar)?.amount)
        assertEquals("CNY",raised.billAt(mar)?.code)
        assertEquals("USD",raised.billAt(apr)?.code)
        assertEquals("¥22.00",raised.netSummary())
    }

    @Test fun confirmNewestFirstAndBackfillEarlierWithoutAdvancingAgain() {
        assertEquals(2,s.pendingCount(mar))
        val latest = s.record(listOf(mar),mar,"USD",BigDecimal.ONE,mar)
        assertEquals(listOf(feb),latest.pendingPage(mar,LocalDate.MIN,10).map { it.date })
        val both = latest.record(listOf(feb),day(3,15),"CNY",BigDecimal.TEN,mar)
        assertEquals(apr,both.nextBill(jan)?.day)
        assertEquals(0,both.pendingCount(mar))
        assertThrows(IllegalArgumentException::class.java) {
            both.record(listOf(feb),mar,"CNY",BigDecimal.ONE,mar)
        }
        val restored = both.undoPayment(both.paid.last().id)
        assertEquals(feb,restored.nextBill(jan)?.date)
        assertNull(restored.billAt(mar))
    }

    @Test fun prepayIsOneTransactionAcrossThreePeriodsAndDoesNotConsumeOlderBills() {
        val prepaid = s.record(listOf(mar,apr,day(5,31)),day(3,15),"CNY",BigDecimal("90"),mar)
        assertEquals(2,prepaid.paid.size)
        assertEquals(3,prepaid.paid.last().bills.size)
        assertEquals("¥100.00",prepaid.netSummary())
        assertEquals(1,prepaid.pendingCount(mar))
        assertEquals(day(6,30),prepaid.nextBill(mar)?.date)
        assertEquals(0,prepaid.bills(mar,day(5,31)).size)
    }

    @Test fun failedRetryAndUnknownDoNotDuplicateCharges() {
        val retryDay = day(3,5)
        val retry = s.copy(retries = mapOf(feb to retryDay))
        assertEquals(listOf(retryDay),retry.bills(jan,retryDay).map { it.day })
        assertTrue(retry.nextBill(feb)!!.failed)
        val paid = retry.record(listOf(feb),retryDay,"CNY",null,retryDay)
        assertEquals(1,paid.unknown.size)
        assertEquals("¥10.00",paid.netSummary())
        assertEquals(mar,paid.nextBill(feb)?.day)
        val skipped = paid.copy(skipped = setOf(mar))
        assertEquals(apr,skipped.nextBill(feb)?.date)
        val free = skipped.record(listOf(apr),apr,"CNY",BigDecimal.ZERO,apr)
        assertEquals("¥10.00",free.netSummary())
        assertEquals(0,free.pendingCount(apr))
    }

    @Test fun aSingleMovedInstallmentRejoinsOriginalGrid() {
        val original = s.copy(due = day(4,10),anchor = 10)
        val moved = original.copy(due = day(4,12))
        val once = original.replan(moved,day(4,10),day(5,10))
        assertEquals(listOf(day(4,12),day(5,10),day(6,10)),once.preview(apr.minusDays(25)).map { it.date })
        val ongoing = original.replan(moved.copy(anchor = 12),day(4,10))
        assertEquals(day(5,12),ongoing.nextBill(apr)?.date)
        assertEquals(1,once.pendingCount(apr))
    }

    @Test fun trialHasOneChargeUntilConfirmedAndUndoReopensIt() {
        val trial = s.copy(renewal = Renewal.TRIAL,trialEnd = day(2,27),paid = emptyList())
        assertEquals(day(2,27),trial.expiry)
        assertEquals(1,trial.bills(jan,apr).size)
        assertNull(trial.nextBill(mar))
        val converted = trial.record(listOf(feb),feb,"CNY",BigDecimal("10"),apr)
        assertEquals(2,converted.pendingCount(apr))
        assertEquals(mar,converted.nextBill(feb)?.date)
        assertTrue(converted.beganWithTrial)
        val undone = converted.undoPayment(converted.paid.last().id)
        assertEquals(Renewal.TRIAL,undone.renewal)
        assertEquals(1,undone.pendingCount(apr))
        assertTrue(trial.stop(feb,mar).bills(jan,apr).isEmpty())
    }

    @Test fun stoppedManualAndArchivedSubscriptionsKeepTheirHistory() {
        val stopped = s.stop(apr,mar)
        assertEquals(apr,stopped.expiry)
        assertEquals(feb,stopped.nextBill(jan)?.date)
        assertNull(stopped.nextBill(mar))
        val manual = s.copy(renewal = Renewal.MANUAL,due = mar)
        assertEquals(apr,manual.manualExpiry(day(3,20),true))
        assertEquals(day(5,5),manual.manualExpiry(day(4,5),false))
        assertTrue(manual.bills(jan,apr).isEmpty())
        val archive = s.archive(day(3,1))
        assertNull(archive.nextDate(jan))
        assertEquals(0,archive.pendingCount(apr))
        assertEquals(s.payments,archive.payments)
        val restored = archive.restore(apr,Renewal.AUTO)
        // Build 24 closes unresolved bills on archive restore, unlike an ordinary stop.
        assertEquals(listOf(apr),restored.bills(jan,apr).map { it.date })
        assertEquals(s.payments,restored.payments)
        assertEquals(day(5,31),restored.nextBill(day(5,1))?.date)
    }

    @Test fun refundsCannotExceedOriginalOrBeOrphanedByCorrections() {
        val id = s.paid.single().id
        val first = s.refund(id,feb,BigDecimal("3"),mar)
        val full = first.refund(id,mar,BigDecimal("7"),mar)
        assertEquals("¥0.00",full.netSummary())
        assertEquals(listOf(feb,mar),full.refunds.map { it.date })
        assertThrows(IllegalArgumentException::class.java) { full.refund(id,mar,BigDecimal.ONE,mar) }
        assertThrows(IllegalArgumentException::class.java) { first.undoPayment(id) }
        assertThrows(IllegalArgumentException::class.java) { first.correct(id,jan,"USD",BigDecimal.TEN,emptyList(),mar) }
        assertThrows(IllegalArgumentException::class.java) { first.correct(id,jan,"CNY",BigDecimal.ONE,emptyList(),mar) }
        val fixed = first.correct(id,jan,"CNY",BigDecimal("8"),emptyList(),mar)
        assertEquals(1,fixed.paid.single().changes.size)
        assertEquals("¥5.00",fixed.netSummary())
    }

    @Test fun correctionReassignsOnlyTheChosenPeriodAndKeepsThePlan() {
        val paid = s.record(listOf(feb),feb,"CNY",BigDecimal("13"),mar)
        val fixed = paid.correct(paid.paid.last().id,mar,"USD",BigDecimal.ONE,listOf(mar),mar)
        assertNotNull(fixed.billAt(feb))
        assertNull(fixed.billAt(mar))
        assertEquals(paid.nextBill(apr),fixed.nextBill(apr))
        assertThrows(IllegalArgumentException::class.java) { fixed.record(listOf(apr),apr,"USD",BigDecimal.ONE,mar) }
    }

    @Test fun undoLegacyOnlyRestoresTheRecordedBill() {
        val old = s.copy(due=apr,paid=listOf(Paid(feb,"CNY",BigDecimal.TEN,feb,id="old-0")))
        val undone=old.undoPayment("old-0")
        assertEquals(listOf(feb,apr),undone.bills(jan,apr).map { it.date })
        assertEquals(1,undone.pendingCount(mar))
        assertEquals(feb,old.correct("old-0",feb,"CNY",BigDecimal.TEN,emptyList(),mar).nextBill(jan)?.day)
    }

    @Test fun correctingUnlinkedPaymentCanConfirmTrial() {
        val unlinked = Paid(feb,"CNY",BigDecimal.TEN)
        val trial = s.copy(renewal=Renewal.TRIAL,paid=listOf(unlinked))
        val fixed = trial.correct(unlinked.id,feb,"CNY",BigDecimal.TEN,listOf(feb),mar)
        assertEquals(Renewal.AUTO,fixed.renewal)
        assertEquals(mar,fixed.nextBill(feb)?.date)
        assertEquals(Renewal.TRIAL,fixed.undoPayment(unlinked.id).renewal)
    }
}
