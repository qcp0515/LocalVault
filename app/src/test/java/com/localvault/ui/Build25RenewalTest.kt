package com.localvault.ui

import com.localvault.domain.subscription.Renewal
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class Build25RenewalTest {
    private val jan = LocalDate.of(2027,1,31)
    private val feb = LocalDate.of(2027,2,28)
    private val day = jan.withDayOfMonth(20)
    private val base = Sub(start = jan.minusMonths(3),price = "20.00",due = jan,renewal = Renewal.MANUAL)

    private fun Sub.renew(pending: Boolean = false, extend: Boolean = true, tariff: String? = null): Sub {
        val code = if (tariff == null) currency else "USD"
        val cash = if (pending) null else (tariff ?: price).toBigDecimal()
        val added = record(emptyList(),day,code,cash,day,"手动续费")
        return applyManualRenewal(added,day,manualExpiry(day,extend),extend,false,tariff,code)
    }

    @Test fun stopUndoKeepsStopAndRestoresJanuary() {
        val s = base.renew(extend = false)
        assertEquals(20,s.anchor)
        val undone = s.stop(s.due,day).undoPayment(s.paid.single().id)
        assertEquals(base.copy(renewal = Renewal.STOP),undone)
    }

    @Test fun pauseUndoKeepsPauseAndRestoresJanuary() {
        val s = base.renew()
        val undone = s.stop(feb,feb,pause = true).undoPayment(s.paid.single().id)
        assertEquals(base.copy(renewal = Renewal.PAUSED),undone)
    }

    @Test fun stoppedUndoThenResumeUsesOriginalAnchor() {
        val s = base.renew(extend = false)
        val undone = s.stop(s.due,day).undoPayment(s.paid.single().id)
        val resumed = undone.restore(undone.due,Renewal.MANUAL).renew()
        assertEquals(feb,resumed.due)
        assertEquals(jan.plusMonths(2),resumed.renew().due)
    }

    @Test fun twoRenewalsUndoNewestFirstAfterStop() {
        val one = base.renew()
        val two = one.renew()
        val stopped = two.stop(two.due,day)
        assertTrue(stopped.hasLaterPurchase(one.paid.single().id))
        val first = stopped.undoPayment(two.paid.last().id)
        assertEquals(one.copy(renewal = Renewal.STOP),first)
        assertEquals(base.copy(renewal = Renewal.STOP),first.undoPayment(first.paid.single().id))
    }

    @Test fun independentlyMovedStopOrPauseIsPreserved() {
        val s = base.renew(extend = false,tariff = "12")
        for (pause in listOf(false,true)) {
            val moved = s.stop(feb,day,pause)
            assertEquals(moved.copy(paid = emptyList()),moved.undoPayment(s.paid.single().id))
        }
    }

    @Test fun pendingExtensionUndoRestoresJanuary() {
        val s = base.renew(pending = true)
        assertEquals(feb,s.due)
        assertEquals(base,s.undoPayment(s.unknown.single().id))
    }

    @Test fun pendingPaymentDayUndoRestoresAnchor() {
        val s = base.renew(pending = true,extend = false)
        assertEquals(20,s.anchor)
        assertEquals(base,s.undoPayment(s.unknown.single().id))
    }

    @Test fun pendingUndoThenRenewUsesOriginalGrid() {
        val s = base.renew(pending = true,extend = false)
        val renewed = s.undoPayment(s.unknown.single().id).renew()
        assertEquals(feb,renewed.due)
        assertEquals(31,renewed.anchor)
    }

    @Test fun twoPendingRenewalsUndoNewestFirst() {
        val one = base.renew(pending = true)
        val two = one.renew(pending = true)
        assertTrue(two.hasLaterPurchase(one.unknown.single().id))
        assertTrue(runCatching { two.undoPayment(one.unknown.single().id) }.isFailure)
        val first = two.undoPayment(two.unknown.last().id)
        assertEquals(one,first)
        assertEquals(base,first.undoPayment(first.unknown.single().id))
    }

    @Test fun filledRenewalKeepsSnapshotAndOrder() {
        val s = base.renew(pending = true,extend = false,tariff = "12").renew()
        val p = s.unknown.single()
        assertTrue(s.hasLaterPurchase(p.id))
        val filled = s.fillPayment(p,day,"EUR","8".toBigDecimal(),p.newExpiry)
        assertEquals(p.id,filled.paid.first().id)
        assertTrue(filled.hasLaterPurchase(p.id))
        val earlier = filled.undoPayment(s.paid.single().id)
        assertEquals(base,earlier.undoPayment(p.id))
    }

    @Test fun pendingSuccessorFollowsCorrectedPredecessor() {
        val s = base.renew().renew(pending = true)
        val id = s.paid.single().id
        assertTrue(s.hasLaterPurchase(id))
        val moved = s.withPaymentExpiry(id,feb.minusDays(1))
        val earlier = moved.undoPayment(s.unknown.single().id)
        assertEquals(feb.minusDays(1),earlier.due)
        assertEquals(27,earlier.anchor)
        assertEquals(jan.plusMonths(2).withDayOfMonth(27),earlier.manualExpiry(day,true))
        assertEquals(base,earlier.undoPayment(id))
    }

    @Test fun fillPendingChainBeforePaidRenewalInEitherOrder() {
        val s = base.renew(pending = true).renew(pending = true).renew()
        val ids = s.unknown.map { it.id } + s.paid.single().id
        for (order in listOf(s.unknown,s.unknown.reversed())) {
            var result = s
            for (p in order) result = result.fillPayment(p,day,p.code,"15".toBigDecimal(),p.newExpiry)
            assertEquals(ids,result.paid.map { it.id })
            for (id in ids.asReversed()) {
                assertFalse(result.hasLaterPurchase(id))
                assertTrue(result.paid.dropLast(1).all { result.hasLaterPurchase(it.id) })
                result = result.undoPayment(id)
            }
            assertEquals(base,result)
        }
    }

    @Test fun pendingStopAndPauseOnlyRollBackMatchingDates() {
        val s = base.renew(pending = true,extend = false)
        for (pause in listOf(true,false)) {
            val stopped = s.stop(s.due,day,pause)
            val id = s.unknown.single().id
            assertEquals(base.copy(renewal = stopped.renewal),stopped.undoPayment(id))
            assertEquals(feb,stopped.copy(due = feb).undoPayment(id).due)
        }
    }

    @Test fun legacyPendingWithoutSnapshotDoesNotGuessPriorDate() {
        val legacy = UnknownPaid(day,"CNY",emptyList(),label = "手动续费")
        val s = base.copy(unknown = listOf(legacy),due = feb,anchor = 20)
        assertEquals(s.copy(unknown = emptyList()),s.undoPayment(legacy.id))
    }

    private fun Sub.edit(price: String = this.price, code: String = currency) =
        replan(copy(price = price,currency = code),day.plusDays(1))

    @Test fun independentlyRestoredPriceSurvivesUndo() {
        val s = base.renew(tariff = "12").edit("42").edit("12.00")
        val undone = s.undoPayment(s.paid.single().id)
        assertEquals(base.copy(price = "12.00",currency = "USD"),undone)
    }

    @Test fun independentlyRestoredCurrencySurvivesUndo() {
        val s = base.renew(tariff = "12").edit(code = "EUR").edit(code = "USD")
        assertEquals(base.copy(price = "12",currency = "USD"),s.undoPayment(s.paid.single().id))
    }

    @Test fun formattingOnlyAndChainedRenewalsKeepRollback() {
        val s = base.renew(tariff = "12").edit("12.00").renew(tariff = "18")
        val first = s.undoPayment(s.paid.last().id)
        assertEquals("12.00",first.price)
        assertEquals(base,first.undoPayment(first.paid.single().id))
    }

    @Test fun editInvalidatesEarlierPaidAndPendingTariffsOnly() {
        val s = base.renew(tariff = "12").renew(pending = true,tariff = "18")
            .edit("42").edit("12").renew(tariff = "15")
        val edited = s.undoPayment(s.paid.last().id)
        assertNull(edited.paid.single().appliedPrice)
        assertNull(edited.unknown.single().appliedCurrency)
        val first = edited.undoPayment(edited.unknown.single().id)
        assertEquals(base.copy(price = "12",currency = "USD"),first.undoPayment(first.paid.single().id))
    }

    @Test fun reopenWithNewPriceInvalidatesEarlierTariff() {
        val s = base.renew(tariff = "12").stop(feb,day)
        val reopened = s.restore(feb,Renewal.MANUAL).copy(price = "42").afterTariffEdit(s)
        assertNull(reopened.paid.single().appliedPrice)
        val edited = reopened.edit("12")
        assertEquals("12",edited.undoPayment(edited.paid.single().id).price)
    }
}
