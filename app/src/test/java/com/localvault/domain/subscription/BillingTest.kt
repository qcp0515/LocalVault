package com.localvault.domain.subscription

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

class BillingTest {
    private val jan = YearMonth.of(2027,1)
    private val monthly = Schedule(BillingUnit.MONTH,1,Renewal.AUTO,jan.atEndOfMonth())

    @Test fun fixedSevenDaysCanChargeFiveTimesInAMonth() {
        val weekly = Schedule(BillingUnit.DAY,7,Renewal.AUTO,jan.atDay(1))
        assertEquals(listOf(1,8,15,22,29),weekly.datesIn(jan).map { it.dayOfMonth })
        assertEquals(weekly.datesIn(jan),weekly.copy(unit = BillingUnit.WEEK,interval = 1).datesIn(jan))
        assertEquals(jan.atDay(29),weekly.upcoming(jan.atDay(29)))
        assertEquals(jan.plusMonths(1).atDay(5),weekly.upcoming(jan.atDay(30)))
    }

    @Test fun monthlyClampIsTemporaryEvenAfterRecordingPayment() {
        val feb = jan.plusMonths(1)
        assertEquals(feb.atDay(28),monthly.advance())
        val moved = monthly.copy(due = monthly.advance())
        assertEquals(jan.plusMonths(2).atDay(31),moved.advance())
        assertEquals(listOf(moved.advance()),moved.datesIn(jan.plusMonths(2)))
        assertTrue(moved.datesIn(jan).isEmpty())
        assertEquals(jan.plusMonths(2).atDay(31),monthly.upcoming(jan.plusMonths(2).atDay(1)))
    }

    @Test fun thirtyDaysDoesNotMeanMonthly() {
        val fixed = monthly.copy(unit = BillingUnit.DAY,interval = 30)
        assertEquals(LocalDate.of(2027,3,2),fixed.advance())
        assertTrue(fixed.datesIn(jan.plusMonths(1)).isEmpty())
        assertEquals(jan.plusMonths(3).atDay(30),monthly.copy(interval = 3).advance())
    }

    @Test fun leapYearRenewalReturnsToFeb29() {
        val leap = Schedule(BillingUnit.YEAR,1,Renewal.AUTO,LocalDate.of(2024,2,29))
        assertEquals(LocalDate.of(2025,2,28),leap.advance())
        assertEquals(listOf(LocalDate.of(2028,2,29)),leap.datesIn(YearMonth.of(2028,2)))
        assertEquals(LocalDate.of(2028,2,29),leap.upcoming(LocalDate.of(2028,2,28)))
    }

    @Test fun cancellationKeepsOneEntitlementEventOnly() {
        for (state in listOf(Renewal.STOP, Renewal.FREE)) {
            val stopped = monthly.copy(renewal = state)
            assertFalse(stopped.recurring)
            assertEquals(listOf(stopped.due),stopped.datesIn(jan))
            assertTrue(stopped.datesIn(jan.plusMonths(1)).isEmpty())
            assertEquals(jan.atDay(24),stopped.reminder(jan.atDay(1),7))
            assertNull(stopped.reminder(jan.plusMonths(1).atDay(1),7))
        }
        val ended = monthly.copy(renewal = Renewal.ENDED)
        assertTrue(ended.datesIn(jan).isEmpty())
        assertNull(ended.reminder(jan.atDay(1),3))
    }

    @Test fun trialConversionBeginsAtTrialEndOnly() {
        val trial = monthly.copy(renewal = Renewal.TRIAL)
        assertTrue(trial.recurring)
        assertTrue(trial.datesIn(jan.minusMonths(1)).isEmpty())
        assertEquals(listOf(jan.atEndOfMonth()),trial.datesIn(jan))
        assertEquals(jan.atDay(29),trial.reminder(jan.atDay(29),7))
        assertEquals(jan.plusMonths(1).atDay(28),trial.reminder(jan.plusMonths(1).atDay(1),0))
    }

    @Test fun quotaAndLifetimeHaveNoDateAndNeverChargeAgain() {
        for (unit in listOf(BillingUnit.QUOTA, BillingUnit.LIFETIME)) {
            val plan = Schedule(unit,1,Renewal.AUTO,null)
            assertFalse(plan.recurring)
            assertNull(plan.upcoming(jan.atDay(1)))
            assertNull(plan.reminder(jan.atDay(1),3))
            assertTrue(plan.datesIn(jan).isEmpty())
            assertTrue(monthly.copy(unit = unit).datesIn(jan).isEmpty())
        }
    }

    @Test fun quotaCanBeDepletedWithoutExpiringOnADate() {
        val usage = Quota(BigDecimal("10.00"),BigDecimal("9.99"))
        assertEquals(BigDecimal("0.01"),usage.remaining)
        assertFalse(usage.depleted)
        assertTrue(usage.copy(used = BigDecimal.TEN).depleted)
        assertThrows(IllegalArgumentException::class.java) { usage.copy(used = BigDecimal("10.01")) }
        assertThrows(IllegalArgumentException::class.java) { usage.copy(used = BigDecimal("-1")) }
        assertThrows(IllegalArgumentException::class.java) { Quota(BigDecimal.ZERO,BigDecimal.ZERO) }
    }

    @Test fun paymentsRespectCurrencyDigitsAndRejectInvalidInput() {
        assertEquals(BigDecimal("3.01"),parseAmount("3.01",decimals("CNY")))
        assertNull(parseAmount("3.01",decimals("JPY")))
        assertEquals(BigDecimal("3.011"),parseAmount("3.011",decimals("KWD")))
        for (bad in listOf("","-1","0.00001","2e5","1.2.3","NaN","1e9999999")) assertNull(parseAmount(bad,2))
    }

    @Test fun boundedLargeIntervalsAndAncientSeries() {
        val daily = Schedule(BillingUnit.DAY,1,Renewal.AUTO,LocalDate.of(1900,1,1))
        assertEquals(31,daily.datesIn(jan).size)
        assertTrue(monthly.copy(unit = BillingUnit.YEAR,interval = 9999).datesIn(jan.plusYears(1)).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { daily.copy(interval = 0) }
        assertThrows(IllegalArgumentException::class.java) { daily.copy(interval = -1) }
    }
}
