package com.localvault.ui

import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class WidgetMonthSummaryTest {
    private val date = LocalDate.of(2026,12,31)
    private fun event(type: EventType, code: String = "CNY") =
        SubEvent("x",Sub(title="private"),date,type,"",code,BigDecimal.TEN)

    @Test fun noDataAndEmptyMonthDiffer() {
        assertEquals("解锁刷新",WidgetMonthSummary(date,null,true).total)
        assertEquals("0 笔",WidgetMonthSummary(date,emptyList(),false).total)
    }

    @Test fun privacyUsesCountsOnlyAndExcludesRefundsAndExpiry() {
        val items = EventType.entries.map { event(it) }.moneyPeriods()
        val w = WidgetMonthSummary(date,items,false)
        assertEquals(listOf(2,1,1),w.counts)
        assertEquals("4 笔",w.countText)
        assertEquals("2 笔",w.total)
        assertEquals("预计 1 笔",w.expectedText)
        assertEquals("",w.detail)
        assertFalse(w.description.contains("private"))
    }

    @Test fun oneCurrencySeparatesRefundsEstimatesAndUnknown() {
        val items = listOf(EventType.PAID,EventType.REFUND,EventType.EXPECTED).map { event(it) }
        val w = WidgetMonthSummary(date,items.moneyPeriods(),true)
        assertEquals("¥0.00",w.total)
        assertEquals("退款 ¥10.00",w.detail)
        assertEquals("预计 ¥10.00",w.expectedText)
        val u = WidgetMonthSummary(date,(items+event(EventType.UNKNOWN)).moneyPeriods(),true)
        assertTrue(u.title.contains("已知"))
        assertEquals("1 笔金额待补",u.detail)
    }

    @Test fun noCurrencyMixing() {
        val items = listOf(event(EventType.PAID),event(EventType.PAID,"USD"),event(EventType.EXPECTED,"USD"))
        val w = WidgetMonthSummary(date,items.moneyPeriods(),true)
        assertEquals("¥10.00",w.total)
        assertEquals("预计 1 笔",w.expectedText)
        assertEquals("CNY · 另有 USD",w.detail)
        assertEquals("3 笔",w.countText)
    }
}
