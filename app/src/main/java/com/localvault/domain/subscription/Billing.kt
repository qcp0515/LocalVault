package com.localvault.domain.subscription

import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.Currency

internal enum class BillingUnit(val label: String) {
    DAY("天"), WEEK("周"), MONTH("月"), YEAR("年"), LIFETIME("终身"), QUOTA("不限时流量包");
    val timed get() = this != LIFETIME && this != QUOTA
}

internal enum class Renewal(val label: String) {
    AUTO("自动续费"), MANUAL("手动续费"), STOP("到期不续"), TRIAL("试用后转付费"), FREE("试用后停止"),
    PAUSED("已暂停"), ENDED("已过期");
    val recurring get() = this == AUTO || this == TRIAL
    val trial get() = this == TRIAL || this == FREE
}

internal enum class MonthRule(val label: String) {
    FIXED("短月取月底，之后恢复"), END("每月最后一天"), CLAMP("沿用调整日")
}

internal data class Quota(val total: BigDecimal, val used: BigDecimal) {
    init { require(total.signum() > 0 && used.signum() >= 0 && used <= total) }
    val remaining: BigDecimal get() = total - used
    val depleted get() = remaining.signum() == 0
}

internal fun decimals(code: String): Int =
    runCatching { Currency.getInstance(code).defaultFractionDigits }.getOrDefault(2).coerceIn(0, 4)

private val decimalPattern = Regex("[0-9]{1,12}([.][0-9]{1,6})?")
internal fun parseAmount(value: String, places: Int): BigDecimal? =
    value.takeIf(decimalPattern::matches)?.toBigDecimalOrNull()?.takeIf { it.scale() <= places }

/** due is the first unconfirmed renewal or the actual end of a non-renewing entitlement.
 * Retain the billing day independently, e.g. Jan 31 -> Feb 28 -> Mar 31. */
internal data class Schedule(
    val unit: BillingUnit,
    val interval: Int,
    val renewal: Renewal,
    val due: LocalDate?,
    val anchorDay: Int = due?.dayOfMonth ?: 1,
    val monthRule: MonthRule = MonthRule.FIXED,
) {
    init {
        require(interval in 1..9999 && anchorDay in 1..31)
        require(!unit.timed || due != null)
    }

    val recurring get() = unit.timed && renewal.recurring
    val active get() = unit.timed && renewal != Renewal.ENDED && renewal != Renewal.PAUSED
    private val months get() = unit == BillingUnit.MONTH || unit == BillingUnit.YEAR
    private val step get() = interval.toLong() * when (unit) {
        BillingUnit.YEAR -> 12
        BillingUnit.WEEK -> 7
        else -> 1
    }

    private fun point(index: Long): LocalDate {
        val start = requireNotNull(due)
        if (index == 0L) return start
        if (!months) return start.plusDays(step * index)
        val ym = YearMonth.from(start).plusMonths(step * index)
        if (monthRule == MonthRule.END) return ym.atEndOfMonth()
        var day = anchorDay
        if (monthRule == MonthRule.CLAMP) {
            // A Gregorian cycle repeats after 4800 months, even for a large stride.
            day = minOf(day, start.dayOfMonth)
            var i = 1L
            while (day > 28 && i <= minOf(index, 4800L)) {
                day = minOf(day, YearMonth.from(start).plusMonths(i * step).lengthOfMonth())
                i++
            }
        }
        return ym.atDay(minOf(day, ym.lengthOfMonth()))
    }

    fun advance(): LocalDate {
        require(recurring)
        return point(1)
    }

    private fun firstIndex(date: LocalDate): Long {
        val start = requireNotNull(due)
        if (date <= start) return 0
        val elapsed = if (months) ChronoUnit.MONTHS.between(YearMonth.from(start), YearMonth.from(date))
                      else ChronoUnit.DAYS.between(start, date)
        val idx = elapsed / step
        return if (point(idx) < date) idx + 1 else idx
    }

    fun datesIn(month: YearMonth): List<LocalDate> {
        if (!active) return emptyList()
        if (!recurring) return listOfNotNull(due?.takeIf { YearMonth.from(it) == month })
        val start = firstIndex(month.atDay(1))
        val end = firstIndex(month.plusMonths(1).atDay(1))
        return (start until end).map(::point)
    }

    fun countThrough(day: LocalDate): Int = when {
        !active || requireNotNull(due) > day -> 0
        renewal != Renewal.AUTO -> 1
        else -> firstIndex(day.plusDays(1)).toInt()
    }

    fun upcoming(today: LocalDate): LocalDate? = when {
        !active -> null
        recurring -> point(firstIndex(today))
        else -> due?.takeUnless { it < today }
    }

    fun reminder(today: LocalDate, days: Int): LocalDate? {
        require(days in 0..9999)
        return upcoming(today)?.minusDays(days.toLong())?.coerceAtLeast(today)
    }
}
