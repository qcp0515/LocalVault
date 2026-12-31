package com.localvault.ui

import java.time.LocalDate

// The ring always counts transactions, never amounts from different currencies.
internal class WidgetMonthSummary(today: LocalDate, periods: List<MoneyPeriod>?, amounts: Boolean) {
    private val lines = periods.orEmpty().flatMap { it.lines }
    private val period = periods?.firstOrNull()?.takeIf { amounts }
    private val paid = lines.count { it.type == EventType.PAID || it.type == EventType.UNKNOWN }
    private val pending = lines.count { it.type == EventType.PENDING }
    private val expected = lines.count { it.type == EventType.EXPECTED }
    val counts = listOf(paid, pending, expected)
    val title = "${today.monthValue} 月 · " + when {
        periods == null -> "订阅概览"
        period == null -> "已付"
        period.unknown > 0 -> "已知净支出"
        else -> "净支出"
    }
    val total = when {
        periods == null -> "解锁刷新"
        period != null -> period.net.money(period.code)
        else -> "$paid 笔"
    }
    val detail = when {
        period == null -> ""
        periods.orEmpty().size > 1 -> period.code + " · 另有 " + periods.orEmpty().drop(1).joinToString("、") { it.code }
        period.unknown > 0 -> "${period.unknown} 笔金额待补"
        period.refunds.signum() > 0 -> "退款 " + period.refunds.money(period.code)
        else -> ""
    }
    val pendingText = if (periods == null) "查看待确认" else "待确认 $pending 笔"
    val expectedText = when {
        periods == null -> "查看预计"
        period != null && periods.size == 1 && expected > 0 -> "预计 " + period.amountText(period.expected)
        else -> "预计 $expected 笔"
    }
    val countText = if (periods == null) "—" else "${counts.sum()} 笔"
    val description = if (periods == null) "解锁刷新" else
        "共$countText，已付 $paid 笔，待确认 $pending 笔，预计 $expected 笔"
}
