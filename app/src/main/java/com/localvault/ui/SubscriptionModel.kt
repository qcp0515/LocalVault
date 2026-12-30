package com.localvault.ui

import androidx.compose.ui.graphics.Color
import com.localvault.data.local.WalletRow
import com.localvault.domain.subscription.*
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun BigDecimal.quantity() = stripTrailingZeros().toPlainString()
internal fun BigDecimal.money(code: String): String {
    val prefix = when (code) {
        "CNY" -> "¥"
        "USD" -> "$"
        "EUR" -> "€"
        "GBP" -> "£"
        "HKD" -> "HK$"
        "JPY" -> "JP¥"
        else -> "$code "
    }
    return prefix + setScale(decimals(code), RoundingMode.HALF_UP).toPlainString()
}

private val dateFmt = DateTimeFormatter.ofPattern("uuuu.MM.dd", Locale.ROOT)
internal fun LocalDate.stamp(): String = format(dateFmt)
internal fun leadLabel(days: Int) = if (days == 0) "当天" else "提前 ${days} 天"

internal data class Paid(val date: LocalDate, val code: String, val amount: BigDecimal, val bill: LocalDate? = null)

internal data class Sub(
    val title: String = "",
    val icon: String = "",
    val pin: Boolean = false,
    val order: Int = Int.MAX_VALUE,
    val account: String = "",
    val notes: String = "",
    val price: String = "",
    val currency: String = "CNY",
    val unit: BillingUnit = BillingUnit.MONTH,
    val interval: String = "1",
    val renewal: Renewal = Renewal.AUTO,
    val due: LocalDate = LocalDate.now().plusMonths(1),
    val anchor: Int = due.dayOfMonth,
    val alert: Boolean = false,
    val days: String = "3",
    val total: String = "",
    // Build 14 kept a meter. Preserve that metadata, but never infer a date from it.
    val used: String = "",
    val measure: String = "GB",
    val paid: List<Paid> = emptyList(),
    val start: LocalDate? = LocalDate.now(),
    val finished: LocalDate? = null,
    val depletedWithoutDate: Boolean = false,
    val beganWithTrial: Boolean = false,
    val initialPrice: String? = null,
    val initialCurrency: String? = null,
) {
    override fun toString() = "Sub(REDACTED)"
    val amount get() = parseAmount(price, decimals(currency))
    val schedule get() = Schedule(unit, interval.toIntOrNull()?.coerceIn(1,9999) ?: 1, renewal,
        due.takeIf { unit.timed }, anchor)
    val quotaTotal get() = parseAmount(total, 6)?.takeIf { it.signum() > 0 }
    val quotaEnded get() = unit == BillingUnit.QUOTA && (finished != null || depletedWithoutDate)
    val trialStart get() = unit.timed && (renewal.trial || beganWithTrial)
    val trialPending get() = unit.timed && renewal == Renewal.TRIAL && due < LocalDate.now()
    val startLabel get() = if (trialStart) "试用开始" else "购买日期"
    val firstPayment: Paid? get() {
        if (trialStart || start == null) return null
        val code = initialCurrency ?: currency
        val value = parseAmount(initialPrice ?: price, decimals(code)) ?: return null
        // Legacy confirmations had no billing date. Backfilling the same purchase
        // must not turn a single payment into two just because a start date was added.
        if (paid.any { it.bill == null && it.date == start && it.code == code && it.amount.compareTo(value) == 0 }) return null
        return Paid(start, code, value)
    }
    val payments get() = listOfNotNull(firstPayment) + paid
    // Preserve the initial charge when a later renewal has a different price or currency.
    fun renewed(date: LocalDate, bill: LocalDate, next: LocalDate, billingDay: Int) = copy(
        renewal = Renewal.AUTO, due = next, anchor = billingDay,
        beganWithTrial = trialStart, initialPrice = initialPrice ?: price, initialCurrency = initialCurrency ?: currency,
        paid = paid + Paid(date, currency, requireNotNull(amount), bill),
    )
    val period get() = when {
        !unit.timed -> unit.label
        unit == BillingUnit.MONTH && interval == "3" -> "每季度"
        unit == BillingUnit.MONTH && interval == "6" -> "每半年"
        interval == "1" -> "每${unit.label}"
        else -> "每 $interval ${unit.label}"
    }
    val dueLabel get() = when {
        renewal == Renewal.ENDED -> "到期日"
        renewal.trial -> "试用到期"
        renewal == Renewal.STOP -> "有效至"
        else -> "下次续费"
    }
    val canNotify get() = schedule.active && (renewal.recurring || !due.isBefore(LocalDate.now()))
    val payment get() = if (unit.timed && renewal == Renewal.FREE) "免费" else amount?.money(currency) ?: "—"
    val expired get() = unit.timed && (renewal == Renewal.ENDED || !renewal.recurring && due < LocalDate.now())
    fun error(): String? = when {
        title.isBlank() -> "请填写服务名称"
        unit.timed && interval.toIntOrNull() !in 1..9999 -> "请输入 1 至 9999 的周期"
        price.isBlank() && unit.timed && renewal.recurring -> "请填写续费金额"
        (!unit.timed || renewal != Renewal.FREE) && price.isNotBlank() && amount == null ->
            "请检查金额，$currency 支持 ${decimals(currency)} 位小数"
        unit == BillingUnit.QUOTA && quotaTotal == null -> "请填写大于零的总流量"
        start != null && start > LocalDate.now() -> "${startLabel}不能晚于今天"
        start != null && paid.any { it.date < start } -> "${startLabel}不能晚于首次续费"
        unit.timed && start != null && due < start -> "${dueLabel}不能早于${startLabel}"
        schedule.recurring && firstPayment?.date == due -> "续费日须晚于购买日期"
        schedule.recurring && paid.any { it.bill != null && it.bill >= due } -> "下次续费须晚于已记录的续费日"
        unit.timed && renewal == Renewal.ENDED && due > LocalDate.now() -> "已过期的订阅到期日不能晚于今天"
        unit == BillingUnit.QUOTA && finished != null && finished > LocalDate.now() -> "用完日期不能晚于今天"
        unit == BillingUnit.QUOTA && finished != null && start != null && finished < start -> "用完日期不能早于购买日期"
        unit.timed && alert && days.toIntOrNull() !in 0..9999 -> "提醒天数须为 0 至 9999"
        else -> null
    }

    fun saved(id: String): WalletRow {
        val timed = unit.timed
        val volume = unit == BillingUnit.QUOTA
        val draft = id == "draft:sub"
        return WalletRow(id, "sub", JSONObject().apply {
            put("title", if (draft) title else title.trim())
            put("icon", icon)
            put("pin", pin)
            put("order", order)
            put("account", account)
            put("notes", notes)
            put("price", if (draft) price else amount?.setScale(decimals(currency))?.toPlainString().orEmpty())
            put("currency", currency)
            put("unit", unit.name)
            start?.let { put("start", it.toString()) }
            initialPrice?.let { put("initialPrice", it) }
            initialCurrency?.let { put("initialCurrency", it) }
            if (beganWithTrial && timed) put("beganWithTrial", true)
            if (timed) {
                put("interval", if (draft) interval else interval.toInt().toString())
                put("renewal", renewal.name)
                put("due", due.toString())
                put("anchor", anchor)
                put("alert", alert && renewal != Renewal.ENDED)
                put("days", if (draft) days else (days.toIntOrNull() ?: 3))
            }
            if (volume) {
                put("total", total)
                if (used.isNotEmpty()) put("used", used)
                finished?.let { put("finished", it.toString()) }
                put("depletedWithoutDate", finished == null && depletedWithoutDate)
                put("measure", measure)
            }
            put("paid", JSONArray().apply {
                paid.forEach { p -> put(JSONObject().apply {
                    put("date", p.date.toString())
                    put("currency", p.code)
                    put("amount", p.amount.toPlainString())
                    p.bill?.let { put("bill",it.toString()) }
                }) }
            })
        }.toString())
    }
}

private inline fun <reified E : Enum<E>> enumOr(value: String, default: E) =
    enumValues<E>().firstOrNull { it.name == value } ?: default

internal fun WalletRow.subscription(): Sub {
    val j = runCatching { JSONObject(content) }.getOrElse { JSONObject() }
    fun date(key: String) = j.optString(key).takeIf { it.isNotEmpty() }?.let { value ->
        runCatching { LocalDate.parse(value) }.getOrNull()?.takeIf { it.year in 1..9999 }
    }
    val due = date("due") ?: LocalDate.now().plusMonths(1)
    val wasEmpty = parseAmount(j.optString("total"),6)?.let { full ->
        full.signum() > 0 && parseAmount(j.optString("used"),6)?.compareTo(full) == 0
    } ?: false
    val history = j.optJSONArray("paid")
    return Sub(
        title = j.optString("title"), icon = j.optString("icon"), account = j.optString("account"),
        notes = j.optString("notes"), pin = j.optBoolean("pin"), order = j.optInt("order", Int.MAX_VALUE),
        currency = j.optString("currency","CNY"), price = j.optString("price"),
        unit = enumOr(j.optString("unit"), BillingUnit.MONTH),
        interval = j.optString("interval","1"), renewal = enumOr(j.optString("renewal"), Renewal.AUTO),
        due = due, anchor = j.optInt("anchor",due.dayOfMonth).coerceIn(1,31),
        alert = j.optBoolean("alert"), days = j.optString("days","3"),
        start = date("start"), finished = date("finished"),
        depletedWithoutDate = j.optBoolean("depletedWithoutDate",wasEmpty),
        beganWithTrial = j.optBoolean("beganWithTrial"),
        initialPrice = if (j.has("initialPrice")) j.optString("initialPrice") else null,
        initialCurrency = if (j.has("initialCurrency")) j.optString("initialCurrency") else null,
        total = j.optString("total"), used = j.optString("used"), measure = j.optString("measure","GB"),
        paid = if (history == null) emptyList() else (0 until history.length()).mapNotNull { index ->
            val item = history.optJSONObject(index) ?: return@mapNotNull null
            val date = runCatching { LocalDate.parse(item.optString("date")) }.getOrNull() ?: return@mapNotNull null
            val code = item.optString("currency")
            val cost = parseAmount(item.optString("amount"),decimals(code)) ?: return@mapNotNull null
            val bill = item.optString("bill").takeIf { it.isNotEmpty() }?.let {
                runCatching { LocalDate.parse(it) }.getOrNull()
            }
            Paid(date, code, cost, bill)
        },
    )
}

internal fun subCard(row: WalletRow, color: Color): WalletCard {
    val s = row.subscription()
    val status = when {
        s.unit == BillingUnit.QUOTA -> "${s.quotaTotal?.quantity() ?: "—"} ${s.measure}"
        s.unit == BillingUnit.LIFETIME -> "长期有效"
        s.trialPending -> s.due.stamp()
        else -> s.schedule.upcoming(LocalDate.now())?.stamp() ?: s.due.stamp()
    }
    val label = when {
        s.unit == BillingUnit.QUOTA -> "总流量"
        s.unit == BillingUnit.LIFETIME -> "权益"
        s.expired -> "已过期"
        else -> s.dueLabel
    }
    val subtitle = when {
        s.quotaEnded -> "不限时流量包 · 已用完"
        s.trialPending -> "待确认转付费"
        s.expired -> "已过期"
        !s.unit.timed || s.renewal == Renewal.AUTO -> s.period
        s.renewal.trial -> "免费试用"
        else -> s.renewal.label
    }
    val priceLabel = when {
        !s.schedule.recurring -> "价格"
        s.renewal == Renewal.TRIAL -> "转付费金额"
        else -> "续费金额"
    }
    return WalletCard(row.id, s.title, subtitle, priceLabel, s.payment, label, status, color)
}

internal fun subReminder(row: WalletRow): LocalDate? {
    if (row.id == "draft:sub") return null
    val s = row.subscription()
    if (!s.alert) return null
    return s.schedule.reminder(LocalDate.now(),s.days.toIntOrNull()?.coerceIn(0,9999) ?: 3)
}

internal fun subSort(rows: List<WalletRow>, amount: Boolean): List<WalletRow> {
    val now = LocalDate.now()
    val parsed = rows.map { it to it.subscription() }
    return (if (amount) parsed.sortedWith(
        compareBy<Pair<WalletRow,Sub>> { it.second.currency }.thenByDescending { it.second.amount }
    ) else parsed.sortedBy { it.second.schedule.upcoming(now) ?: LocalDate.MAX }).map { it.first }
}

internal class SubEvent(val id: String, val sub: Sub, val day: LocalDate)
internal fun List<Pair<String,Sub>>.events(month: YearMonth) = flatMap { (id,s) ->
    s.schedule.datesIn(month).map { SubEvent(id,s,it) }
}.sortedBy { it.day }
