package com.localvault.ui

import androidx.compose.ui.graphics.Color
import com.localvault.domain.subscription.Renewal
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class SubscriptionSelectionTest {
    private val oct = LocalDate.of(2026,10,12)
    private val nov = oct.plusMonths(1)
    private val dec = nov.plusMonths(1)
    private val jan = dec.plusMonths(1)
    private val subscription = Sub(title = "Sample", planName = "Standard", price = "10",
        renewal = Renewal.STOP, start = dec, due = jan, paid = listOf(
            Paid(oct,"CNY",BigDecimal.ONE,label = "首购",id = "old-start"),
            Paid(nov,"CNY",BigDecimal("5"),label = "补录",plan = "Basic",id = "middle"),
            Paid(dec,"CNY",BigDecimal.TEN,label = "再次购买",newExpiry = jan,id = "current")
        ))
    private val card = WalletCard("x","Sample","Standard","价格","¥10.00","有效至",jan.stamp(),Color.Black)
    private fun Sub.entries(day: LocalDate) = listOf("x" to this).events(day,day,dec)

    @Test fun freshEditorUsesThirtyElapsedDaysEvenAcrossShortMonths() {
        for (year in listOf(2027,2028)) {
            val day = LocalDate.of(year,1,31)
            val sub = newSubscription(day,"USD")
            assertEquals("每 30 天",sub.period)
            assertEquals(day,sub.start)
            assertEquals(day.plusDays(30),sub.due)
            assertEquals(day.plusDays(60),sub.schedule.advance())
            assertEquals("USD",sub.currency)
            assertNotEquals(day.plusMonths(1),sub.due)
        }
    }

    @Test fun eachMonthResolvesItsOwnCardReceiptAndPlan() {
        val sub = subscription
        val a = sub.entries(oct).single()
        assertEquals("Standard",a.plan)
        val b = sub.entries(nov).single()
        val face = sub.calendarCard(card,b.focus())
        assertEquals("Basic · 补录",face.subtitle)
        assertEquals("¥5.00",face.leftValue)
        assertEquals("未记录",face.rightValue)
        assertEquals("middle",sub.paymentSelection(b.focus())?.id)
        assertEquals("current",sub.paymentSelection(null)?.id)
        val revised = sub.withPaymentExpiry("middle",dec)
        assertEquals(dec.stamp(),revised.calendarCard(card,b.focus()).rightValue)
        assertEquals(jan.stamp(),revised.calendarCard(card,sub.entries(dec).single().focus()).rightValue)
        assertEquals(sub.netSummary(),revised.netSummary())
    }

    @Test fun backfilledExpiryIsSelectableAlongsideTheNextPurchaseWithoutChargingTwice() {
        val s = subscription.withPaymentExpiry("old-start",nov).withPaymentExpiry("middle",dec)
        val today = dec.plusDays(1)
        val events = listOf("x" to s).events(nov,jan,today)
        assertEquals(listOf(nov,dec,jan),events.filter { it.type == EventType.EXPIRY }.map { it.day })
        val end = events.single { it.day == dec && it.type == EventType.EXPIRY }
        assertEquals("已过期",end.label)
        assertEquals("Basic",end.plan)
        assertEquals("",end.text)
        assertEquals(BigDecimal("15"),events.moneyPeriods().single().net)
        val selected = s.paymentSelection(end.focus())!!
        assertEquals("middle",selected.id)
        assertEquals(nov,selected.date)
        val face = s.calendarCard(card,end.focus(),today)
        assertEquals("¥5.00",face.leftValue)
        assertEquals("已过期",face.rightLabel)
        assertEquals(dec.stamp(),face.rightValue)
        val original = events.single { it.day == nov && it.type == EventType.PAID }
        assertEquals(face,s.calendarCard(card,original.focus(),today))
        val next = events.single { it.day == dec && it.type == EventType.PAID }
        assertEquals("有效至",s.calendarCard(card,next.focus(),today).rightLabel)
    }

    @Test fun changingOrRemovingAnExpiryInvalidatesOnlyItsOldCalendarEntry() {
        val first = nov.plusDays(4)
        val second = first.plusDays(2)
        val s = subscription.withPaymentExpiry("middle",first)
        val end = s.entries(first).single().focus()
        val original = s.entries(nov).single().focus()
        val corrected = s.withPaymentExpiry("middle",second)
        assertFalse(corrected.hasCalendarTarget(end))
        assertTrue(corrected.entries(first).isEmpty())
        assertEquals(second,corrected.paymentSelection(original)?.expiry)
        val newEnd = corrected.entries(second).single().focus()
        assertTrue(corrected.hasCalendarTarget(newEnd))
        val removed = corrected.undoPayment("middle")
        assertFalse(removed.hasCalendarTarget(newEnd))
        assertTrue(removed.entries(second).isEmpty())
        assertFalse(corrected.archive(dec).hasCalendarTarget(newEnd))
    }

    @Test fun currentExpiryIsShownOnceAndChangesStatusAfterTheLastValidDay() {
        val focus = subscription.entries(jan).single().focus()
        assertEquals("有效至",subscription.calendarCard(card,focus,jan).rightLabel)
        val later = jan.plusDays(1)
        val event = listOf("x" to subscription).events(jan,jan,later).single()
        assertEquals("已过期",event.label)
        assertEquals("已过期",subscription.calendarCard(card,event.focus(),later).rightLabel)
        assertEquals("已过期",subscription.copy(renewal = Renewal.ENDED).expiryCaption(jan,jan))
        assertEquals("有效至",subscription.expiryCaption(null,later))
        val prepaid = subscription.withPaymentExpiry("middle",dec.plusDays(2))
        assertTrue(prepaid.entries(dec.plusDays(2)).isEmpty())
    }

    @Test fun sameDayPaymentsStayDistinctAfterMovingAndUndoingOne() {
        val sub = subscription.record(emptyList(),dec,"USD",BigDecimal.ONE,dec,"补录")
        val entries = sub.entries(dec)
        assertEquals(2,entries.size)
        val focus = entries.last().focus()
        assertEquals(sub.paid.last().id,sub.paymentSelection(null)?.id)
        assertEquals("¥10.00",sub.calendarCard(card,entries.first().focus()).leftValue)
        assertEquals("$1.00",sub.calendarCard(card,focus).leftValue)
        val moved = sub.correct(sub.paid.last().id,nov,"USD",BigDecimal.ONE,emptyList(),dec)
        assertEquals(nov,moved.paymentSelection(focus)?.date)
        assertFalse(moved.undoPayment(moved.paid.last().id).hasCalendarTarget(focus))
    }

    @Test fun refundsNeverReplaceTheirOriginalPayments() {
        val sub = subscription.refund("middle",dec,BigDecimal.ONE,dec)
        val refund = sub.entries(dec).single { it.type == EventType.REFUND }
        assertEquals("Basic",refund.plan)
        val face = sub.calendarCard(card,refund.focus())
        assertEquals("−¥1.00",face.leftValue)
        assertEquals("middle",sub.paymentSelection(refund.focus())?.id)
        assertEquals("¥5.00",sub.calendarCard(card,sub.entries(nov).single().focus()).leftValue)
        assertFalse(subscription.hasCalendarTarget(refund.focus()))
    }

    @Test fun unknownAmountsCannotDisplayAnotherPayment() {
        val sub = subscription.copy(unknown = listOf(UnknownPaid(nov,"CNY",emptyList(),newExpiry = dec)))
        val focus = sub.entries(nov).single { it.type == EventType.UNKNOWN }.focus()
        assertEquals("金额待补",sub.paymentSelection(focus)?.summary)
        assertEquals("待补",sub.calendarCard(card,focus).leftValue)
        assertEquals(dec.stamp(),sub.calendarCard(card,focus).rightValue)
    }

    @Test fun selectedFutureAndSettledBillsAreNotLatestPaymentShortcuts() {
        val sub = subscription.copy(renewal = Renewal.AUTO)
        val next = jan.plusMonths(1)
        val target = sub.entries(next).single().focus()
        assertNull(sub.paymentSelection(target))
        assertEquals(next.stamp(),sub.calendarCard(card,target).rightValue)
        assertTrue(sub.hasCalendarTarget(target))
        assertFalse(sub.record(listOf(next),dec,"CNY",BigDecimal.TEN,dec).hasCalendarTarget(target))
        assertFalse(sub.copy(skipped = setOf(next)).hasCalendarTarget(target))
        val end = subscription.entries(jan).single().focus()
        assertTrue(subscription.hasCalendarTarget(end))
        assertFalse(subscription.copy(due = next).hasCalendarTarget(end))
    }
}
