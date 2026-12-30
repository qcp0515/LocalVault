package com.localvault.ui

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.localvault.MainActivity
import com.localvault.R
import com.localvault.data.local.WalletRow
import com.localvault.domain.subscription.BillingUnit
import com.localvault.domain.subscription.Renewal
import com.localvault.domain.subscription.Schedule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZonedDateTime

private const val CHANNEL = "vault.deadlines"
internal const val REMINDER_TITLE = "续费与到期提醒"
private const val STATE = "anonymous_reminders"
private const val GROUP = "rules"
private const val LAST_POST = "last_post"
private const val PERMISSION_ASKED = "permission_asked"
private const val NOTIFICATION_ID = 781
private const val TICK = "com.localvault.action.REMIND"
private val alarmDispatcher = Dispatchers.IO.limitedParallelism(1)
private val alarmScope = CoroutineScope(SupervisorJob() + alarmDispatcher)

internal fun remindersAllowed(context: Context): Boolean {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return false
    return manager.areNotificationsEnabled() &&
        manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
}

internal fun reminderSettings(context: Context): Intent {
    val manager = context.getSystemService(NotificationManager::class.java)
    val blockedChannel = manager?.areNotificationsEnabled() == true &&
        manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE
    return Intent(if (blockedChannel) Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
        else Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        if (blockedChannel) putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL)
    }
}

private fun postReminder(
    context: Context, manager: NotificationManager, text: String, update: Notification? = null,
): Boolean {
    if (Build.VERSION.SDK_INT >= 33 &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return false
    if (!remindersAllowed(context)) return false
    val open = PendingIntent.getActivity(context, 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val notification = Notification.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_vault_monochrome)
        .setContentTitle(context.getString(R.string.app_name))
        .setContentText(text)
        .setStyle(Notification.BigTextStyle().bigText(text))
        .setVisibility(Notification.VISIBILITY_SECRET)
        .setCategory(Notification.CATEGORY_REMINDER)
        .setContentIntent(open)
        .setAutoCancel(true)
        .setWhen(update?.`when` ?: System.currentTimeMillis())
        .setOnlyAlertOnce(update != null)
        .setTimeoutAfter(24 * 60 * 60 * 1000L)
        .build()
    return try {
        manager.notify(NOTIFICATION_ID, notification)
        true
    } catch (_: SecurityException) {
        // Permission can be revoked between the check above and the system call.
        false
    }
}

private fun extractRules(rows: List<WalletRow>): Map<ReminderRule, Set<ReminderKind>> {
    val enabled = rows.firstOrNull { it.kind == "prefs" && it.id == "prefs" }
        ?.let { JSONObject(it.content).optBoolean("reminders", true) } ?: true
    if (!enabled) return emptyMap()
    return rows.asSequence()
        .filter { !it.id.startsWith("draft:") && (it.kind == "sub" || it.kind == "doc") }
        .mapNotNull { row ->
            runCatching {
                val data = JSONObject(row.content)
                if (!data.optBoolean("alert")) return@runCatching null
                val date = LocalDate.parse(data.optString("due"))
                require(date.year in 1..9999)
                val schedule = if (row.kind == "doc") Schedule(BillingUnit.DAY, 1, Renewal.STOP, date)
                    else Schedule(BillingUnit.valueOf(data.getString("unit")), data.getInt("interval"),
                        Renewal.valueOf(data.getString("renewal")), date, data.optInt("anchor", date.dayOfMonth))
                val rule = ReminderRule.create(schedule, data.optInt("days", if (row.kind == "doc") 30 else 3))
                    ?: return@runCatching null
                val kind = if (row.kind == "doc") ReminderKind.DOCUMENT
                    else ReminderKind.forSubscription(schedule.renewal) ?: return@runCatching null
                rule to kind
            }.getOrNull()
        }.groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() }
}

// Use one inexact system alarm with no payload. Both the UI and receiver dispatch
// serially so a simultaneous reboot/time change cannot post the same reminder twice.
private fun updateAlarm(context: Context, replacement: Map<ReminderRule, Set<ReminderKind>>? = null): Boolean {
    val alarms = context.getSystemService(AlarmManager::class.java) ?: return false
    val manager = context.getSystemService(NotificationManager::class.java) ?: return false
    val prefs = context.getSharedPreferences(STATE, Context.MODE_PRIVATE)
    val stored = prefs.getStringSet(GROUP, emptySet()).orEmpty().mapNotNull(ReminderSlot::decode)
    val byRule = stored.associateBy { it.rule }
    val old = byRule.mapValues { it.value.through }
    val oldKinds = stored.associate { it.rule to it.kinds }
    val rules = replacement ?: oldKinds
    val token = PendingIntent.getBroadcast(context, NOTIFICATION_ID,
        Intent(context, ReminderReceiver::class.java).setAction(TICK), PendingIntent.FLAG_IMMUTABLE)
    // Reuse the channel ID to preserve the user's system notification preferences.
    manager.createNotificationChannel(NotificationChannel(CHANNEL, REMINDER_TITLE, NotificationManager.IMPORTANCE_DEFAULT).apply {
        lockscreenVisibility = Notification.VISIBILITY_SECRET
    })
    if (rules.isEmpty()) {
        alarms.cancel(token)
        manager.cancel(NOTIFICATION_ID)
        prefs.edit().remove(GROUP).remove(LAST_POST).apply()
        return false
    }
    val now = ZonedDateTime.now()
    val today = now.toLocalDate()
    val last = if (prefs.contains(LAST_POST)) LocalDate.ofEpochDay(prefs.getLong(LAST_POST, 0L)) else null
    val plan = planReminders(rules.keys, old, today, now.toLocalTime() >= reminderTime, last) {
        val batch = rules.filterKeys { it.next(today, old[it]) == today }
        postReminder(context, manager, reminderText(batch, today, old))
    }
    val slots = plan.rules.map { (rule, through) ->
        ReminderSlot.updated(rule, through, rules.getValue(rule), byRule[rule])
    }
    val edit = prefs.edit().putStringSet(GROUP, slots.mapTo(mutableSetOf()) { it.encode() })
    if (plan.lastPost != null) edit.putLong(LAST_POST, plan.lastPost.toEpochDay())
    edit.apply()
    if (plan.nextDay == null) {
        alarms.cancel(token)
    } else {
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminderMillis(plan.nextDay, now.zone), token)
    }
    // Reconcile a still-visible notification if the user edits a status, disables a
    // reminder or unlocks after upgrading. Never re-post a dismissed notification.
    if (last == today && rules != oldKinds && remindersAllowed(context)) {
        val active = manager.activeNotifications.firstOrNull { it.id == NOTIFICATION_ID }?.notification
        if (active != null) {
            val batch = rules.filterKeys { plan.rules[it] == today.plusDays(it.lead.toLong()) }
            if (batch.isEmpty()) manager.cancel(NOTIFICATION_ID)
            else {
                val converted = slots.filter { it.afterConversion }.associate { it.rule to it.through }
                val text = reminderText(batch, today, converted)
                if (active.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() != text) {
                    postReminder(context, manager, text, active)
                }
            }
        }
    }
    return plan.rules.isNotEmpty() && !prefs.getBoolean(PERMISSION_ASKED, false)
}

@Composable
internal fun ReminderSchedule(rows: List<WalletRow>, foreground: Boolean) {
    val app = LocalContext.current.applicationContext
    val model = LocalContent.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) model.report("系统通知已关闭，仍可在应用内查看临期项目。")
        else alarmScope.launch { runCatching { updateAlarm(app) } }
    }
    // Stay registered across the system permission prompt. A return from
    // notification settings also needs to reschedule previously blocked rules.
    LaunchedEffect(rows, foreground) {
        if (!foreground) return@LaunchedEffect
        try {
            val shouldAsk = withContext(alarmDispatcher) { updateAlarm(app, extractRules(rows)) }
            if (shouldAsk && Build.VERSION.SDK_INT >= 33 &&
                app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                app.getSharedPreferences(STATE, Context.MODE_PRIVATE).edit().putBoolean(PERMISSION_ASKED, true).apply()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            model.report("暂时无法安排系统提醒，请在应用内查看临期项目。")
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            TICK, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED -> Unit
            else -> return
        }
        val result = goAsync()
        val app = context.applicationContext
        alarmScope.launch {
            try {
                updateAlarm(app)
            } catch (_: Exception) {
                // A fresh snapshot on the next unlock will reconcile the schedule.
            } finally {
                result.finish()
            }
        }
    }
}
