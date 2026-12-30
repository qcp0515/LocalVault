package com.localvault.ui

import com.localvault.domain.subscription.BillingUnit
import com.localvault.domain.subscription.Renewal
import com.localvault.domain.subscription.Schedule
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ReminderPlanTest {
    private val date = LocalDate.of(2027, 1, 31)
    private val monthly = Schedule(BillingUnit.MONTH, 1, Renewal.AUTO, date)
    private val month = requireNotNull(ReminderRule.create(monthly, 3))
    private val oneShot = requireNotNull(ReminderRule.create(monthly.copy(renewal = Renewal.STOP), 3))

    @Test fun notificationKindsFollowRenewalAndIgnoreEndedPlans() {
        assertEquals(ReminderKind.RENEW, ReminderKind.forSubscription(Renewal.AUTO))
        assertEquals(ReminderKind.STOP, ReminderKind.forSubscription(Renewal.STOP))
        assertEquals(ReminderKind.CONVERT, ReminderKind.forSubscription(Renewal.TRIAL))
        assertEquals(ReminderKind.FREE, ReminderKind.forSubscription(Renewal.FREE))
        assertNull(ReminderKind.forSubscription(Renewal.ENDED))
    }

    @Test fun oldSchedulesKeepTimingAndAcknowledgementBeforeUnlock() {
        val old = requireNotNull(ReminderSlot.decode(month.encode(date)))
        assertEquals(month, old.rule)
        assertEquals(date, old.through)
        assertEquals(setOf(ReminderKind.OLD_RECURRING), old.kinds)
        val once = requireNotNull(ReminderSlot.decode(oneShot.encode(null)))
        assertEquals(setOf(ReminderKind.OLD_ONCE), once.kinds)
        assertNull(once.through)
        assertNull(ReminderSlot.decode("bad|r"))
        assertEquals(old, ReminderSlot.decode(old.encode()))
    }

    @Test fun coincidentDeadlinesPreserveAllDistinctPhrasesAfterBoot() {
        val slot = ReminderSlot(oneShot, null, setOf(ReminderKind.DOCUMENT, ReminderKind.STOP, ReminderKind.FREE))
        assertEquals(slot, ReminderSlot.decode(slot.encode()))
        val batch = mapOf(month to setOf(ReminderKind.RENEW, ReminderKind.CONVERT), slot.rule to slot.kinds)
        val text = reminderText(batch, date.minusDays(3), emptyMap())
        assertTrue(text.contains("有订阅即将续费"))
        assertTrue(text.contains("有订阅即将到期"))
        assertTrue(text.contains("结束试用并转为付费"))
        assertTrue(text.contains("结束试用，到期后不续费"))
        assertTrue(text.contains("有证件或资料即将到期"))
        assertFalse(text.contains(date.toString()))
    }

    @Test fun trialConversionIsAnnouncedOnlyForTheFirstOccurrence() {
        val batch = mapOf(month to setOf(ReminderKind.CONVERT))
        assertTrue(reminderText(batch, date, emptyMap()).contains("结束试用并转为付费"))
        assertEquals("有订阅即将续费。解锁后查看。", reminderText(batch, date.plusDays(27), emptyMap()))
        // With a long lead, the next period can be announced before the trial actually ends.
        assertEquals("有订阅即将续费。解锁后查看。", reminderText(batch, date, mapOf(month to date)))
    }

    @Test fun refreshingTodaysNotificationKeepsTheTrialStage() {
        val rule = requireNotNull(ReminderRule.create(Schedule(BillingUnit.DAY, 7, Renewal.TRIAL, date), 7))
        val kinds = setOf(ReminderKind.CONVERT)
        val first = ReminderSlot.updated(rule, date, kinds, null)
        assertFalse(ReminderSlot.updated(rule, date, kinds, first).afterConversion)
        val next = ReminderSlot.updated(rule, date.plusDays(7), kinds, first)
        val restored = requireNotNull(ReminderSlot.decode(next.encode()))
        assertTrue(ReminderSlot.updated(rule, next.through, kinds, restored).afterConversion)
    }

    @Test fun untimedEndedOrInvalidInputsNeverSchedule() {
        for (unit in listOf(BillingUnit.LIFETIME, BillingUnit.QUOTA)) {
            assertNull(ReminderRule.create(monthly.copy(unit = unit, due = null), 0))
            assertNull(ReminderRule.create(monthly.copy(unit = unit), 3))
        }
        assertNull(ReminderRule.create(monthly.copy(renewal = Renewal.ENDED), 7))
        assertNull(ReminderRule.create(monthly, -1))
        assertNull(ReminderRule.create(monthly, 10000))
        assertNull(ReminderRule.decode("invalid"))
        assertNull(ReminderRule.decode("0:YEAR:0:15:5:-"))
    }

    @Test fun aggregateOnceAndRestoreWithoutVaultMetadata() {
        val morning = date.minusDays(3)
        val rules = setOf(month, oneShot)
        val wait = planReminders(rules, emptyMap(), morning, false, null) { error("too early") }
        assertEquals(morning, wait.nextDay)
        var count = 0
        val delivered = planReminders(rules, wait.rules, morning, true, null) { ++count; true }
        assertEquals(1, count)
        assertEquals(LocalDate.of(2027, 2, 25), delivered.nextDay)
        assertEquals(morning, delivered.lastPost)
        val restored = delivered.rules.map { (rule, through) ->
            requireNotNull(ReminderRule.decode(rule.encode(through)))
        }.toMap()
        assertEquals(delivered.rules, restored)
        val afterBoot = planReminders(restored.keys, restored, morning.plusDays(1), true, delivered.lastPost) {
            error("Do not send the same reminder on reboot")
        }
        assertEquals(delivered.nextDay, afterBoot.nextDay)
        val feb = planReminders(rules, afterBoot.rules, requireNotNull(afterBoot.nextDay), true, morning) { ++count; true }
        assertEquals(2, count)
        assertEquals(LocalDate.of(2027, 3, 28), feb.nextDay)
        assertEquals(setOf(month), feb.rules.keys)
    }

    @Test fun stoppedTrialAndDocumentRetainOnlyOneDeadline() {
        val trial = ReminderRule.create(monthly.copy(renewal = Renewal.FREE), 3)
        val document = ReminderRule.create(Schedule(BillingUnit.DAY, 1, Renewal.STOP, date), 3)
        assertEquals(oneShot, trial)
        assertEquals(oneShot, document)
        assertEquals(month, ReminderRule.create(monthly.copy(renewal = Renewal.TRIAL), 3))
        val today = date.minusDays(2)
        val first = planReminders(setOf(oneShot), emptyMap(), today, true, null) { true }
        assertNull(first.nextDay)
        val again = planReminders(setOf(oneShot), first.rules, date, true, today) { error("duplicate") }
        assertNull(again.nextDay)
        val expired = planReminders(again.rules.keys, again.rules, date.plusDays(1), true, today) { error("expired") }
        assertTrue(expired.rules.isEmpty())
    }

    @Test fun deniedPermissionDoesNotAcknowledgeAnyReminder() {
        val rules = setOf(month, oneShot)
        val now = date.minusDays(1)
        var attempts = 0
        val blocked = planReminders(rules, emptyMap(), now, true, null) { ++attempts; false }
        assertEquals(1, attempts)
        assertNull(blocked.lastPost)
        assertEquals(date, blocked.nextDay)
        assertTrue(blocked.rules.values.all { it == null })
        val granted = planReminders(rules, blocked.rules, now, true, null) { ++attempts; true }
        assertEquals(2, attempts)
        assertEquals(now, granted.lastPost)
        assertEquals(LocalDate.of(2027, 2, 25), granted.nextDay)
    }

    @Test fun removalAndChangingDateCancelOldRule() {
        val before = mapOf(month to null, oneShot to null)
        val disabled = planReminders(emptySet(), before, date, true, null) { error("disabled") }
        assertNull(disabled.nextDay)
        assertTrue(disabled.rules.isEmpty())
        val newRule = requireNotNull(ReminderRule.create(monthly.copy(due = date.plusDays(12)), 7))
        val moved = planReminders(setOf(newRule), before, date, true, null) { error("stale schedule") }
        assertEquals(date.plusDays(5), moved.nextDay)
        assertEquals(setOf(newRule), moved.rules.keys)
    }

    @Test fun repeatWithALeadLongerThanThePeriodSkipsCoveredOccurrences() {
        val weekly = requireNotNull(ReminderRule.create(Schedule(BillingUnit.DAY, 7, Renewal.AUTO, date), 10))
        val initial = planReminders(setOf(weekly), emptyMap(), date, true, null) { true }
        assertEquals(date.plusDays(4), initial.nextDay)
        val second = planReminders(initial.rules.keys, initial.rules, date.plusDays(4), true, date) { true }
        assertEquals(date.plusDays(11), second.nextDay)
        val sameDay = planReminders(setOf(weekly, oneShot), second.rules,
            date.plusDays(4), true, date.plusDays(4)) { error("duplicate") }
        assertEquals(second.nextDay, sameDay.nextDay)
    }

    @Test fun newRuleOnSameDayMergesAndRoutesToNextOccurrence() {
        val first = planReminders(setOf(oneShot), emptyMap(), date, true, null) { true }
        val merged = planReminders(setOf(month), first.rules, date, true, first.lastPost) { error("already posted today") }
        assertEquals(LocalDate.of(2027, 2, 25), merged.nextDay)
    }

    @Test fun timezoneChangesRetainNineAmLocalAcrossDst() {
        val newYork = ZoneId.of("America/New_York")
        val before = LocalDate.of(2027, 3, 13)
        val after = before.plusDays(1)
        val time = reminderMillis(after, newYork)
        assertEquals(9, Instant.ofEpochMilli(time).atZone(newYork).hour)
        assertEquals(23 * 3600000L, time - reminderMillis(before, newYork))
        val shanghai = ZoneId.of("Asia/Shanghai")
        assertEquals(9, Instant.ofEpochMilli(reminderMillis(after, shanghai)).atZone(shanghai).hour)
        assertNotEquals(time, reminderMillis(after, shanghai))
    }
}
