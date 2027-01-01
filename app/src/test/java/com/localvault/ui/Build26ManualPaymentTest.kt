package com.localvault.ui

import com.localvault.domain.subscription.Renewal
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class Build26ManualPaymentTest {
    private val day = LocalDate.of(2027,1,20)
    private val base = Sub(start = day.minusMonths(1),renewal = Renewal.MANUAL,
        due = day.withDayOfMonth(31),price = "20",planName = "Monthly")

    private fun Sub.manual(amount: String?, extend: Boolean): Sub {
        val added = record(emptyList(),day,currency,amount?.toBigDecimal(),day,"手动续费")
        return applyManualRenewal(added,day,manualExpiry(day,extend),extend,false)
    }

    @Test fun pendingUndoRenewAndFillPreservesOrderAndDates() {
        val first = base.manual(null,false)
        assertEquals(20,first.anchor)
        val undone = first.undoPayment(first.unknown.single().id)
        assertEquals(base,undone)
        val renewed = undone.manual(null,true)
        val p = renewed.unknown.single()
        assertEquals(base.due,p.priorExpiry)
        assertEquals(31,p.priorAnchor)
        assertEquals(LocalDate.of(2027,2,28),p.newExpiry)
        assertTrue(p.bills.isEmpty())
        val later = renewed.manual("20",true)
        val filled = later.fillPayment(p,day,p.code,"12".toBigDecimal(),p.newExpiry)
        assertEquals(listOf(p.id,later.paid.single().id),filled.paid.map { it.id })
        val receipt = filled.paid.first()
        assertEquals(day,receipt.date)
        assertEquals(p.plan,receipt.plan)
        assertEquals(p.priorExpiry,receipt.priorExpiry)
        assertEquals(p.priorAnchor,receipt.priorAnchor)
        assertEquals(p.newExpiry,receipt.newExpiry)
        assertEquals(base,filled.undoPayment(filled.paid.last().id).undoPayment(p.id))
    }

    @Test fun calendarNetAndWidgetCountUnknownOnceUntilFilled() {
        val sub = base.manual(null,true)
        val p = sub.unknown.single()
        fun Sub.month() = listOf("test" to this).events(day.withDayOfMonth(1),base.due,day).moneyPeriods()
        val periods = sub.month()
        val period = periods.single()
        val event = period.lines.single()
        assertEquals(EventType.UNKNOWN,event.type)
        assertEquals(day,event.day)
        assertEquals(p.id,event.focus().paymentId)
        assertEquals("金额待补",sub.paymentSelection(event.focus())?.summary)
        assertEquals("",sub.netSummary())
        assertEquals(1,period.unknown)
        assertEquals(0,period.net.signum())
        val widget = WidgetMonthSummary(day,periods,true)
        assertEquals(listOf(1,0,0),widget.counts)
        assertEquals("1 笔金额待补",widget.detail)
        assertEquals("",WidgetMonthSummary(day,periods,false).detail)
        assertTrue(sub.undoPayment(p.id).month().isEmpty())

        val value = "12.50".toBigDecimal()
        val filled = sub.fillPayment(p,p.date,p.code,value,p.newExpiry)
        val after = filled.month()
        assertEquals(0,after.single().unknown)
        assertEquals(value,after.single().net)
        assertEquals(value.money(p.code),filled.netSummary())
        assertEquals(EventType.PAID,after.single().lines.single().type)
        assertEquals(widget.counts,WidgetMonthSummary(day,after,true).counts)
        assertEquals("",WidgetMonthSummary(day,after,true).detail)
    }
}
