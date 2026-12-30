package com.localvault.ui

import com.localvault.domain.subscription.BillingUnit
import com.localvault.domain.subscription.Renewal
import com.localvault.domain.subscription.MonthRule
import com.localvault.domain.subscription.Schedule
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Keep the timing key independent of the wording. Old acknowledgements remain valid
 * even when several notification categories share a deadline. */
@ConsistentCopyVisibility
internal data class ReminderRule private constructor(
    val schedule: Schedule, val lead: Int,
    val until: LocalDate? = null, val excluded: Set<LocalDate> = emptySet(),
) {
    fun nextDue(from: LocalDate): LocalDate? {
        var day = schedule.upcoming(from) ?: return null
        while (day in excluded) day = schedule.upcoming(day.plusDays(1)) ?: return null
        return day.takeIf { it.year in 1..9999 && (until == null || it < until) }
    }
    fun next(today: LocalDate, coveredThrough: LocalDate?): LocalDate? {
        val from = if (coveredThrough != null && coveredThrough >= today) coveredThrough.plusDays(1) else today
        return nextDue(from)?.minusDays(lead.toLong())?.coerceAtLeast(today)
    }

    // Dates are local calendar days. The zone is resolved afresh after travel, clock changes and boot.
    fun encode(coveredThrough: LocalDate?): String = listOf(
        requireNotNull(schedule.due).toEpochDay(),
        if (schedule.recurring) schedule.unit.name else "ONCE",
        schedule.interval, schedule.anchorDay, lead, coveredThrough?.toEpochDay() ?: "-",
        schedule.monthRule.name, until?.toEpochDay() ?: "-", excluded.sorted().joinToString(",") { it.toEpochDay().toString() }.ifEmpty { "-" }
    ).joinToString(":")

    companion object {
        fun create(schedule: Schedule, days: Int, until: LocalDate? = null, excluded: Set<LocalDate> = emptySet()): ReminderRule? {
            if (!schedule.active || days !in 0..9999) return null
            val canonical = if (schedule.recurring) schedule.copy(renewal = Renewal.AUTO)
                else Schedule(BillingUnit.DAY, 1, Renewal.STOP, schedule.due)
            return ReminderRule(canonical, days, until, excluded)
        }

        fun decode(text: String): Pair<ReminderRule, LocalDate?>? = runCatching {
            val parts = text.split(':')
            require(parts.size == 6 || parts.size == 9)
            val base = LocalDate.ofEpochDay(parts[0].toLong())
            require(base.year in 1..9999)
            val once = parts[1] == "ONCE"
            val schedule = Schedule(
                if (once) BillingUnit.DAY else BillingUnit.valueOf(parts[1]), parts[2].toInt(),
                if (once) Renewal.STOP else Renewal.AUTO, base, parts[3].toInt(),
                parts.getOrNull(6)?.let(MonthRule::valueOf) ?: MonthRule.FIXED
            )
            val until = parts.getOrNull(7)?.takeUnless { it == "-" }?.let { LocalDate.ofEpochDay(it.toLong()) }
            val excluded = parts.getOrNull(8)?.takeUnless { it == "-" }?.split(',')?.mapTo(mutableSetOf()) {
                LocalDate.ofEpochDay(it.toLong())
            }.orEmpty()
            val rule = requireNotNull(create(schedule, parts[4].toInt(), until, excluded))
            val covered = parts[5].takeUnless { it == "-" }?.let { LocalDate.ofEpochDay(it.toLong()) }
            require(covered == null || covered.year in 1..10030)
            rule to covered
        }.getOrNull()
    }
}

/** Persist only the wording categories alongside each anonymous rule. The one-character
 * codes are stable across versions and do not depend on enum names or ordinals. */
internal enum class ReminderKind(val code: Char, val phrase: String) {
    RENEW('r', "有订阅即将续费"),
    CONVERT('c', "有订阅即将结束试用并转为付费"),
    STOP('s', "有订阅即将到期"),
    FREE('f', "有订阅即将结束试用，到期后不续费"),
    TRIAL_END('t', "有订阅即将结束试用"),
    RETRY('y', "有订阅需要核对扣款"),
    DOCUMENT('d', "有证件或资料即将到期"),
    // Build 17 had only the timing key. Don't infer a specific status before unlock.
    OLD_RECURRING('a', "有订阅即将续费或转为付费"),
    OLD_ONCE('o', "有订阅或证件即将到期");

    companion object {
        fun forSubscription(renewal: Renewal): ReminderKind? = when (renewal) {
            Renewal.AUTO -> RENEW
            Renewal.TRIAL -> CONVERT
            Renewal.STOP, Renewal.MANUAL -> STOP
            Renewal.FREE -> FREE
            Renewal.ENDED, Renewal.PAUSED -> null
        }
    }
}

internal data class ReminderSlot(
    val rule: ReminderRule, val through: LocalDate?, val kinds: Set<ReminderKind>,
    val afterConversion: Boolean = false,
) {
    fun encode() = rule.encode(through) + "|" + kinds.joinToString("") { it.code.toString() } +
        (if (afterConversion) "+" else "")

    companion object {
        // A long lead can put the second reminder on or before the trial end.
        // Preserve that distinction when another edit refreshes today's notification.
        fun updated(rule: ReminderRule, through: LocalDate?, kinds: Set<ReminderKind>, old: ReminderSlot?): ReminderSlot {
            val prior = old?.through
            val later = ReminderKind.CONVERT in kinds && prior != null && through != null &&
                (if (through == prior) old.afterConversion else through > prior && prior >= requireNotNull(rule.schedule.due))
            return ReminderSlot(rule, through, kinds, later)
        }

        fun decode(text: String): ReminderSlot? {
            val (rule, through) = ReminderRule.decode(text.substringBefore('|')) ?: return null
            val codes = text.substringAfter('|', "")
            val kinds = ReminderKind.entries.filterTo(mutableSetOf()) { it.code in codes }
            if (kinds.isEmpty()) kinds += if (rule.schedule.recurring) ReminderKind.OLD_RECURRING else ReminderKind.OLD_ONCE
            return ReminderSlot(rule, through, kinds, '+' in codes)
        }
    }
}

/** One message for all categories in today's batch. A trial converts only on its
 * first billing date. Later projected charges are regular renewal reminders. */
internal fun reminderText(
    batch: Map<ReminderRule, Set<ReminderKind>>, today: LocalDate,
    previous: Map<ReminderRule, LocalDate?>,
): String {
    val present = mutableSetOf<ReminderKind>()
    for ((rule, kinds) in batch) {
        val first = requireNotNull(rule.schedule.due)
        val pastTrial = first < today || previous[rule]?.let { it >= first } == true
        for (kind in kinds) {
            present += if (kind == ReminderKind.CONVERT && pastTrial) ReminderKind.RENEW else kind
        }
    }
    return ReminderKind.entries.filter { it in present }.joinToString("；") { it.phrase } + "。解锁后查看。"
}

internal val reminderTime: LocalTime = LocalTime.of(9, 0)

internal fun reminderMillis(day: LocalDate, zone: ZoneId): Long =
    day.atTime(reminderTime).atZone(zone).toInstant().toEpochMilli()

internal class ReminderPlan(
    val rules: Map<ReminderRule, LocalDate?>,
    val lastPost: LocalDate?,
    val nextDay: LocalDate?,
)

/** One aggregate notification per local day. If the system refuses delivery, don't
 * acknowledge those occurrences. Re-evaluate them on permission changes or next day.
 * A long lead can span many short cycles, so advance the entire covered interval. */
internal fun planReminders(
    rules: Set<ReminderRule>, previous: Map<ReminderRule, LocalDate?>,
    today: LocalDate, atOrAfterNine: Boolean, lastPost: LocalDate?,
    post: () -> Boolean,
): ReminderPlan {
    val keep = mutableMapOf<ReminderRule, LocalDate?>()
    var posted = lastPost
    var attempted = false
    var next: LocalDate? = null
    for (rule in rules) {
        var through = previous[rule]
        var date = rule.next(today, through)
        if (date == null) {
            // Keep the acknowledgement until the deadline. A fresh unlock can
            // supply the same one-shot rule again before its entitlement expires.
            if (through != null && rule.nextDue(today) != null) keep[rule] = through
            continue
        }
        if (date == today && (atOrAfterNine || posted == today)) {
            if (posted != today && !attempted) {
                attempted = true
                if (post()) posted = today
            }
            if (posted == today) {
                through = today.plusDays(rule.lead.toLong())
                keep[rule] = through
                date = rule.next(today, through) ?: continue
            } else {
                date = rule.next(today.plusDays(1), through) ?: today.plusDays(1)
            }
        }
        keep[rule] = through
        if (next == null || date < next) next = date
    }
    return ReminderPlan(keep, posted, next)
}
