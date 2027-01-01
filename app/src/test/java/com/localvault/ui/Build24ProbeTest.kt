package com.localvault.ui

import com.localvault.domain.subscription.MonthRule
import com.localvault.domain.subscription.Renewal
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class Build24ProbeTest {
    private val jan = LocalDate.of(2027,1,31)
    private val feb = jan.plusMonths(1)
    private val mar = jan.plusMonths(2)
    private val apr = jan.plusMonths(3)
    private val may = jan.plusMonths(4)
    private val plan = Sub(title = "月付",start = jan,due = feb,anchor = 31,price = "10")

    // P3-13. An unpaid period and a scheduled retry both precede the archive.
    @Test fun restoringArchiveClosesOldBillsAndRetriesButKeepsTransactions() {
        val first = plan.record(emptyList(),jan,"CNY",BigDecimal.TEN,jan,"首购")
        val old = first.refund(first.paid.single().id,feb,BigDecimal.ONE,feb)
            .copy(retries = mapOf(feb to apr))
        assertEquals(2,old.pendingCount(mar))
        val restored = old.archive(mar).restore(may,Renewal.AUTO).copy(price = "18")
        assertEquals(old.paid,restored.paid)
        assertEquals(old.refunds,restored.refunds)
        assertEquals(0,restored.pendingCount(apr))
        assertTrue(restored.pendingPage(apr,jan,10).isEmpty())
        assertEquals(listOf(may),restored.bills(jan,may).map { it.day })
        assertEquals(BigDecimal("18"),restored.billAt(may)?.amount)
    }

    @Test fun archivePreservesSettledWindowForLaterUndo() {
        val paid = plan.record(listOf(feb),feb,"CNY",BigDecimal.TEN,feb)
        val restored = paid.archive(mar).restore(may,Renewal.AUTO).copy(price = "18")
        assertTrue(restored.bills(jan,apr).isEmpty())
        val undone = restored.undoPayment(paid.paid.single().id)
        assertEquals(listOf(feb,may),undone.bills(jan,may).map { it.date })
        assertEquals(BigDecimal.TEN,undone.billAt(feb)?.amount)
        val earlyReturn = paid.archive(mar).restore(apr,Renewal.AUTO).undoPayment(paid.paid.single().id)
        val rebooked = earlyReturn.record(listOf(feb),feb,"CNY",BigDecimal.TEN,apr)
        assertEquals(mar,rebooked.paid.single().newExpiry)
    }

    @Test fun restoringWithoutArchiveRetainsOutstandingBillsBeforeStop() {
        val restored = plan.stop(mar,mar).restore(may,Renewal.AUTO)
        assertEquals(listOf(feb,may),restored.bills(jan,may).map { it.date })
        assertEquals(1,restored.pendingCount(apr))
    }

    // P3-14. A bill on the same date is a distinct event, never a second expiry.
    @Test fun independentFirstExpiryIsNotDuplicatedWhenAutoResumesOnItsDate() {
        val fixed = plan.copy(renewal = Renewal.STOP)
            .record(emptyList(),jan,"CNY",BigDecimal.TEN,jan,"首购")
        val receipt = fixed.paid.single()
        assertEquals(false,receipt.billingExpiry)
        fun expiries(s: Sub) = listOf("id" to s).events(feb,feb,mar).filter { it.type == EventType.EXPIRY }
        assertNull(fixed.historicalExpiry(receipt))
        assertNull(expiries(fixed).single().paymentId)
        val resumed = fixed.restore(feb,Renewal.AUTO)
        assertNull(resumed.expiry)
        assertNotNull(resumed.billAt(feb))
        assertEquals(receipt.id,expiries(resumed).single().paymentId)
        val stopped = resumed.stop(feb,feb)
        assertNull(expiries(stopped).single().paymentId)
    }

    // P3-15. The original purchase was matched to an existing plan's first bill.
    @Test fun reassigningOnlyPurchaseBillUpdatesSuccessorAndUndoExpiry() {
        val first = plan.copy(due = jan).recordPurchase(jan,"CNY",BigDecimal.TEN,jan)
        val p = first.paid.single()
        assertEquals(jan,p.bill)
        assertEquals(feb,p.newExpiry)
        val stopped = first.stop(feb,feb.plusDays(1))
        val bought = stopped.buyAgain(mar,"CNY",BigDecimal.TEN,apr,mar)
        assertEquals(p.id,bought.paid.last().priorPurchase?.paymentId)
        assertNotNull(bought.billAt(feb))
        val corrected = bought.correct(p.id,p.date,p.code,p.amount,listOf(feb),mar)
        assertEquals(mar,corrected.paid.first().newExpiry)
        assertEquals(apr,corrected.due)
        assertEquals(apr,corrected.paid.last().newExpiry)
        assertEquals(mar,corrected.paid.last().priorExpiry)
        assertEquals(mar,corrected.undoPayment(corrected.paid.last().id).due)
        val detached = bought.correct(p.id,p.date,p.code,p.amount,emptyList(),mar)
        val restored = detached.undoPayment(detached.paid.last().id)
        assertFalse(restored.missingDue)
        assertEquals(feb,restored.due)
        val short = stopped.buyAgain(feb.plusDays(1),"CNY",BigDecimal.TEN,feb.plusDays(15),mar)
        assertThrows(IllegalArgumentException::class.java) {
            short.correct(p.id,p.date,p.code,p.amount,listOf(feb),mar)
        }
    }

    // P3-16. Archived plans have no selectable effective bill until restored.
    @Test fun archivedAutoHasNoEffectiveBillUntilRestored() {
        assertNotNull(plan.billAt(feb))
        val archived = plan.archive(jan)
        assertNull(archived.nextBill(jan.plusDays(1)))
        assertNull(archived.billAt(feb))
        val restored = archived.restore(mar,Renewal.AUTO)
        assertEquals(mar,restored.billAt(mar)?.date)
    }

    @Test fun repurchaseFromShortMonthHonoursFixedAnchorOnlyWhenExtending() {
        val payment = feb.plusDays(5)
        for (mode in listOf(Renewal.STOP,Renewal.ENDED)) {
            val s = plan.stop(feb,feb).copy(renewal = mode)
            assertEquals(payment.plusMonths(1),s.manualExpiry(payment,false))
            assertEquals(feb.plusMonths(1),s.copy(rule = MonthRule.CLAMP).manualExpiry(payment,true))
            assertEquals(mode.name,mar,s.manualExpiry(payment,true))
            val january = s.copy(due = jan,start = jan.minusMonths(1))
            val bought = january.buyAgain(jan,"CNY",BigDecimal.TEN,feb,jan,extendFromDue = true)
            assertEquals(mar,bought.manualExpiry(feb,true))
        }
    }
}
