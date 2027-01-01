package com.localvault.ui

import com.localvault.domain.subscription.Renewal
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class Build24LedgerTest {
    @Test fun yearlyNetUsesPaymentAndRefundDatesIndependently() {
        val s = listOf(dec.minusDays(1),dec,day,jan).fold(Sub()) { sub,date ->
            sub.record(emptyList(),date,"CNY",BigDecimal("20"),jan)
        }
        val refund = s.refund(s.paid.first().id,day,BigDecimal("5"),jan)
        assertEquals("已记录净支出",netTitle(null))
        assertEquals("2027 年净支出",netTitle(2027))
        assertEquals("¥75.00",refund.netSummary())
        assertEquals("¥40.00",refund.netSummary(2026))
        assertEquals("¥35.00",refund.netSummary(2027))
        assertEquals("—",refund.netSummary(2028))
    }

    @Test fun refundOnlyYearIsNegativeAndCurrenciesStaySeparate() {
        val s = Sub().record(emptyList(),dec,"CNY",BigDecimal.TEN,jan)
        val refunded = s.refund(s.paid.single().id,day,BigDecimal("5"),jan)
        assertEquals("−¥5.00",refunded.netSummary(2027))
        val mixed = refunded.record(emptyList(),day,"EUR",BigDecimal.ONE,jan)
        assertEquals("€1.00 · −¥5.00",mixed.netSummary(2027))
        assertEquals("¥5.00 · €1.00",mixed.netSummary())
    }

    private fun d(s: String) = LocalDate.parse(s)
    private val dec = d("2026-12-31")
    private val jan = d("2027-01-31")
    private val day = d("2027-01-20")

    @Test fun editorDefaultsToRetryAndKeepsOneLedgerKey() {
        val retry = dec.plusDays(4)
        val s = Sub(start = dec.minusMonths(1),due = dec,price = "10",retries = mapOf(dec to retry))
        assertEquals(retry,s.firstEffectiveDay(dec.plusDays(1)))
        assertEquals(dec,s.effectiveBill(retry)?.date)
        assertNull(s.effectiveBill(retry.plusDays(1)))
        val changed = s.editPlan(s.copy(due = retry,price = "18"),retry,null)
        val bill = changed.bills(dec,retry).single()
        assertEquals(dec,bill.date)
        assertEquals(retry,bill.day)
        assertEquals(BigDecimal("18"),bill.amount)
        assertEquals(jan,changed.nextDate(retry.plusDays(1)))
        val moved = s.editPlan(s.copy(due = retry.plusDays(1)),retry,jan)
        assertEquals(1,moved.pendingCount(dec.plusDays(1)))
        assertTrue(moved.billAt(dec)!!.failed)
        assertEquals(retry.plusDays(1),moved.billAt(dec)?.day)
        assertEquals(jan,moved.nextDate(retry.plusDays(2)))
    }

    @Test fun retryAcrossOtherBillsCannotRewriteInterveningCharges() {
        val first = dec.plusDays(1)
        val retry = first.plusDays(10)
        val s = Sub(due = first,unit = com.localvault.domain.subscription.BillingUnit.WEEK,
            retries = mapOf(first to retry),price = "10")
        for (date in listOf(retry,retry.plusDays(1))) {
            val change = s.copy(price = "18",due = date)
            assertNotNull(s.retryPlanIssue(change,retry,null))
            assertThrows(IllegalArgumentException::class.java) { s.editPlan(change,retry,null) }
        }
        val next = first.plusWeeks(2)
        val safe = s.editPlan(s.copy(price = "18",due = next),next,null)
        assertEquals(BigDecimal.TEN,safe.billAt(first.plusWeeks(1))?.amount)
        assertEquals(retry,safe.billAt(first)?.day)
    }

    @Test fun retryPresentationKeepsOriginalKeyAndRetryDay() {
        val retry = dec.plusDays(4)
        val s = Sub(due = dec,retries = mapOf(dec to retry))
        assertEquals(retry,s.nextBill(dec.plusDays(1))?.day)
        val pending = s.pendingPage(dec.plusDays(1),dec,10).single()
        assertEquals(dec,pending.date)
        assertEquals(retry,pending.day)
        assertEquals(1,s.pendingCount(dec.plusDays(1)))
    }

    private val manual = Sub(start = d("2026-10-01"),price = "20",due = jan,renewal = Renewal.MANUAL)
        .record(emptyList(),d("2026-10-01"),"CNY",BigDecimal("20"),day,"首购")

    private fun Sub.renew(on: LocalDate = day, extend: Boolean = true, custom: LocalDate? = null,
                          cost: String? = "12", permanent: Boolean = false, code: String = currency): Sub {
        val result = record(emptyList(),on,code,cost?.toBigDecimal(),on,"手动续费")
        return applyManualRenewal(result,on,custom ?: manualExpiry(on,extend),extend,custom != null,
            cost.takeIf { permanent },code)
    }

    @Test fun backfillDoesNotBlockManualRollback() {
        val base = manual.copy(due = dec)
        val renewed = base.renew(dec)
        val extra = renewed.record(emptyList(),d("2026-11-15"),"CNY",BigDecimal("8"),dec,"补录")
        assertEquals(jan,extra.due)
        val undone = extra.undoPayment(renewed.paid.last().id)
        assertEquals(dec,undone.due)
        assertEquals(listOf("首购","补录"),undone.paid.map { it.label })
    }

    @Test fun mixedManualAndRepurchaseChainsProtectTheirPredecessors() {
        val renewed = manual.renew(permanent = true)
        val stopped = renewed.stop(renewed.due,day)
        val purchase = stopped.buyAgain(jan,"CNY",BigDecimal.TEN,d("2027-03-31"),jan)
        assertThrows(IllegalArgumentException::class.java) { purchase.undoPayment(renewed.paid.last().id) }
        val corrected = purchase.withPaymentExpiry(renewed.paid.last().id,d("2027-02-25"))
        assertEquals(d("2027-02-25"),corrected.paid.last().priorExpiry)
        assertTrue(corrected.hasLaterPurchase(renewed.paid.last().id))
        val resumed = purchase.restore(purchase.due,Renewal.MANUAL).renew(on = purchase.due)
        assertThrows(IllegalArgumentException::class.java) { resumed.undoPayment(purchase.paid.last().id) }
    }

    @Test fun dependentManualRenewalsUndoNewestFirst() {
        val first = manual.renew()
        val second = first.renew(on = jan)
        assertThrows(IllegalArgumentException::class.java) { second.undoPayment(first.paid.last().id) }
        assertEquals(manual,second.undoPayment(second.paid.last().id).undoPayment(first.paid.last().id))
        val backfill = Paid(dec,"CNY",BigDecimal.ONE,bill = dec,label = "补录")
        val interrupted = second.copy(paid = first.paid + backfill + second.paid.last())
        assertTrue(interrupted.hasLaterPurchase(first.paid.last().id))
        assertFalse(interrupted.hasLaterPurchase(backfill.id))
    }

    @Test fun manualExtensionAndLegacyUndoRestoreDue() {
        val s = manual.renew()
        assertEquals(d("2027-02-28"),s.due)
        assertEquals(manual,s.undoPayment(s.paid.last().id))
        val legacy = s.paid.last().copy(priorAnchor = null)
        assertEquals(manual,s.copy(paid = manual.paid + legacy).undoPayment(legacy.id))
    }

    @Test fun paymentDayUndoRestoresFixedMonthGrid() {
        val s = manual.renew(extend = false)
        assertEquals(20,s.anchor)
        val undone = s.undoPayment(s.paid.last().id)
        assertEquals(manual,undone)
        assertEquals(d("2027-02-28"),undone.manualExpiry(day,true))
        assertEquals(d("2027-03-31"),undone.copy(renewal = Renewal.AUTO).nextDate(d("2027-03-01")))
    }

    @Test fun customExpiryUndoRestoresAnchor() {
        val s = manual.renew(custom = d("2027-03-15"))
        assertEquals(15,s.anchor)
        assertEquals(manual,s.undoPayment(s.paid.last().id))
    }

    @Test fun undoRevertsOnlyTariffSetByManualPayment() {
        for (code in listOf("CNY","USD")) {
            val s = manual.renew(permanent = true,code = code)
            assertEquals("12",s.price)
            assertEquals(code,s.currency)
            assertEquals(manual,s.undoPayment(s.paid.last().id))
        }
        val later = manual.renew().copy(price = "42")
        assertEquals("42",later.undoPayment(later.paid.last().id).price)
        val edited = manual.renew(permanent = true,code = "USD").copy(price = "42")
        val restored = edited.undoPayment(edited.paid.last().id)
        assertEquals("42",restored.price)
        assertEquals("USD",restored.currency)
    }

    @Test fun correctingCashAmountDoesNotChangeTariffRollbackBaseline() {
        val s = manual.renew(permanent = true,code = "USD")
        val id = s.paid.last().id
        val corrected = s.correct(id,day,"USD",BigDecimal("11"),emptyList(),day)
        assertEquals(manual,corrected.undoPayment(id))
        val separate = corrected.copy(price = "11.00").undoPayment(id)
        assertEquals("11.00",separate.price)
        assertEquals("USD",separate.currency)
    }

    @Test fun unpricedManualRenewalLeavesPurchaseUntouched() {
        val s = manual.renew(cost = null)
        assertEquals(manual.paid,s.paid)
        assertEquals("手动续费",s.unknown.single().label)
    }

    @Test fun unpricedManualRenewalWorksWithoutAnyReceipts() {
        val s = manual.copy(paid = emptyList(),price = "").renew(cost = null)
        assertTrue(s.paid.isEmpty())
        assertEquals(1,s.unknown.size)
    }

    @Test fun changedTariffKeepsPurchaseChainAndBlocksLegacyUndo() {
        val start = d("2026-10-05")
        val nov = d("2026-11-05")
        val next = d("2026-12-05")
        val paid = Sub(start = start,due = nov,price = "10")
            .record(emptyList(),start,"CNY",BigDecimal.TEN,dec,"首购")
            .record(listOf(nov),nov,"CNY",BigDecimal("18"),dec)
        val raised = paid.replan(paid.copy(price = "18",due = next),next)
        val stopped = raised.stop(d("2027-01-24"),dec.plusDays(1))
        val bought = stopped.buyAgain(dec,"CNY",BigDecimal("12"),d("2027-02-24"),dec)
        val first = bought.paid.first().id
        val last = bought.paid.last()
        val before = requireNotNull(last.priorPurchase)
        assertEquals(first,before.paymentId)
        val corrected = bought.correct(first,start,"CNY",BigDecimal("11"),emptyList(),dec)
            .withPaymentExpiry(first,nov.plusDays(1)).undoPayment(last.id)
        assertEquals("18",corrected.price)
        assertEquals(stopped.due,corrected.due)
        val legacy = bought.copy(paid = stopped.paid + last.copy(priorPurchase = before.copy(paymentId = null)))
        for (s in listOf(bought,legacy)) {
            assertThrows(IllegalArgumentException::class.java) { s.undoPayment(first) }
            assertEquals(stopped,s.undoPayment(last.id))
        }
    }
}
