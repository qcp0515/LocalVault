package com.localvault.ui

import androidx.compose.ui.graphics.Color
import com.localvault.data.local.WalletRow
import com.localvault.domain.subscription.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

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
internal fun transactionId() = UUID.randomUUID().toString()

internal interface RenewalSnapshot {
    val id: String
    val priorExpiry: LocalDate?
    val newExpiry: LocalDate?
    val priorAnchor: Int?
    val priorPrice: String?
    val priorCurrency: String?
    val appliedPrice: String?
    val appliedCurrency: String?
}

internal data class Paid(
    val date: LocalDate, val code: String, val amount: BigDecimal, val bill: LocalDate? = null,
    override val id: String = transactionId(), val label: String = "续费", val extraBills: List<LocalDate> = emptyList(),
    val plan: String = "", val changes: List<String> = emptyList(),
    override val priorExpiry: LocalDate? = null, override val newExpiry: LocalDate? = null,
    val priorPurchase: PurchaseState? = null,
    // True for a billing boundary, false for an independent end date. Legacy receipts have no marker.
    val billingExpiry: Boolean? = null,
    override val priorAnchor: Int? = null, override val priorPrice: String? = null, override val priorCurrency: String? = null,
    // A correction can change the bank amount without changing the saved tariff.
    override val appliedPrice: String? = null, override val appliedCurrency: String? = null,
) : RenewalSnapshot {
    val bills get() = listOfNotNull(bill) + extraBills
    override fun toString() = "Paid(REDACTED)"
}

internal data class UnknownPaid(
    val date: LocalDate, val code: String, val bills: List<LocalDate>, override val id: String = transactionId(),
    val label: String = "续费", val plan: String = "",
    override val newExpiry: LocalDate? = null, override val priorExpiry: LocalDate? = null,
    override val priorAnchor: Int? = null, override val priorPrice: String? = null, override val priorCurrency: String? = null,
    override val appliedPrice: String? = null, override val appliedCurrency: String? = null,
) : RenewalSnapshot {
    override fun toString() = "UnknownPaid(REDACTED)"
}

internal data class Refund(val paymentId: String, val date: LocalDate, val code: String, val amount: BigDecimal)
internal data class Bill(
    val date: LocalDate, val code: String, val amount: BigDecimal?, val day: LocalDate = date,
    val failed: Boolean = false, val plan: String = "",
)
internal data class PlanWindow(
    val schedule: Schedule, val code: String, val amount: BigDecimal?, val plan: String, val until: LocalDate,
    val settledExpiry: LocalDate? = null,
)
internal data class QuotaPurchase(val start: LocalDate?, val total: String, val measure: String,
                                  val finished: LocalDate?, val depleted: Boolean)
internal val lastBillDate: LocalDate = LocalDate.of(9999,12,31)

// Only a fresh editor uses this preset. Legacy rows and drafts retain their stored schedule.
internal fun newSubscription(today: LocalDate, currency: String) = Sub(
    start = today, unit = BillingUnit.DAY, interval = "30", due = today.plusDays(30),
    anchor = today.dayOfMonth, currency = currency,
)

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
    val used: String = "",
    val measure: String = "GB",
    val paid: List<Paid> = emptyList(),
    val start: LocalDate? = LocalDate.now(),
    val finished: LocalDate? = null,
    val depletedWithoutDate: Boolean = false,
    val beganWithTrial: Boolean = false,
    val archived: Boolean = false,
    val cardColor: String = "",
    val planName: String = "",
    val trialEnd: LocalDate? = null,
    val rule: MonthRule = MonthRule.FIXED,
    val prior: List<PlanWindow> = emptyList(),
    val skipped: Set<LocalDate> = emptySet(),
    val retries: Map<LocalDate,LocalDate> = emptyMap(),
    val refunds: List<Refund> = emptyList(),
    val unknown: List<UnknownPaid> = emptyList(),
    val packages: List<QuotaPurchase> = emptyList(),
    val missingDue: Boolean = false,
    val archivedOn: LocalDate? = null,
    // New-subscription form fields. Never infer a purchase from the recurring price on read.
    val existing: Boolean = false,
    val initialPrice: String? = null,
    val initialCurrency: String? = null,
    val cardInk: CardInk = CardInk.AUTO,
) {
    override fun toString() = "Sub(REDACTED)"
    val amount get() = parseAmount(price, decimals(currency))
    val schedule get() = Schedule(unit, interval.toIntOrNull()?.coerceIn(1,9999) ?: 1, renewal,
        due.takeIf { unit.timed }, anchor, rule)
    val quotaTotal get() = parseAmount(total, 6)?.takeIf { it.signum() > 0 }
    val quotaEnded get() = unit == BillingUnit.QUOTA && (finished != null || depletedWithoutDate)
    val trialStart get() = unit.timed && (renewal.trial || beganWithTrial)
    val trialPending get() = unit.timed && !missingDue && renewal == Renewal.TRIAL && due <= LocalDate.now()
    val startLabel get() = if (trialStart) "试用开始" else "购买日期"
    val firstPayment get() = paid.firstOrNull { it.label == "首购" }
    val fixedTerm get() = unit.timed && renewal in setOf(Renewal.STOP,Renewal.ENDED)
    val purchasePriced get() = fixedTerm || !unit.timed
    // A purchase date alone is not proof of a debit. Offer to record it without
    // turning today's recurring price into an inferred historical transaction.
    val unrecordedPurchase: LocalDate? get() = start?.takeIf { day ->
        !trialStart && !beganWithTrial && firstPayment == null && day !in covered &&
            paid.none { it.date <= day || it.label == "转付费" || it.label == "再次购买" } &&
            unknown.none { it.date <= day || it.label == "首购" || it.label == "转付费" }
    }
    val payments get() = paid
    val period get() = when {
        !unit.timed -> unit.label
        unit == BillingUnit.MONTH && interval == "1" -> when {
            !renewal.recurring || missingDue -> "每月按指定日期"
            rule == MonthRule.END -> "每月最后一天"
            rule == MonthRule.CLAMP -> "每月沿用调整日"
            else -> "每月 $anchor 日"
        }
        unit == BillingUnit.MONTH && interval == "3" -> "每季度"
        unit == BillingUnit.MONTH && interval == "6" -> "每半年"
        interval == "1" -> "每${unit.label}"
        else -> "每 $interval ${unit.label}"
    }
    val dueLabel get() = when (renewal) {
        Renewal.ENDED -> "到期日"
        Renewal.TRIAL -> "首次扣费"
        Renewal.FREE -> "试用结束"
        Renewal.MANUAL, Renewal.STOP -> "有效至"
        Renewal.PAUSED -> "暂停日期"
        Renewal.AUTO -> "下次续费"
    }
    val canNotify get() = !archived && !missingDue && schedule.active &&
        (renewal == Renewal.AUTO || !due.isBefore(LocalDate.now()))
    val payment get() = if (unit.timed && renewal == Renewal.FREE) "免费" else amount?.money(currency) ?: "待定"
    val expired get() = unit.timed && !missingDue && (renewal == Renewal.ENDED ||
        renewal in listOf(Renewal.MANUAL,Renewal.FREE,Renewal.STOP) && due < LocalDate.now())
    val expiry: LocalDate? get() = when {
        archived || !unit.timed || missingDue -> null
        renewal == Renewal.TRIAL -> trialEnd?.takeUnless { it == due }
        renewal in listOf(Renewal.STOP,Renewal.MANUAL,Renewal.FREE,Renewal.ENDED) -> due
        else -> null
    }
    val currentPlan get() = PlanWindow(schedule, currency, amount, planName, lastBillDate.plusDays(1))
    val covered by lazy { (paid.flatMap { it.bills } + unknown.flatMap { it.bills } + skipped).toSet() }

    fun error(today: LocalDate = LocalDate.now()): String? = when {
        title.isBlank() -> "请填写服务名称"
        unit.timed && missingDue -> "请补充$dueLabel"
        unit.timed && interval.toIntOrNull() !in 1..9999 -> "请输入 1 至 9999 的周期"
        price.isNotBlank() && amount == null -> "请检查金额，$currency 支持 ${decimals(currency)} 位小数"
        unit == BillingUnit.QUOTA && quotaTotal == null -> "请填写大于零的总流量"
        start != null && start > today -> "${startLabel}不能晚于今天"
        unit.timed && start != null && due < start -> "${dueLabel}不能早于${startLabel}"
        unit.timed && renewal == Renewal.TRIAL && trialEnd != null && start != null && trialEnd < start ->
            "试用结束不能早于试用开始"
        unit.timed && due.year !in 1..9999 -> "请检查日期"
        schedule.recurring && schedule.advance().year > 9999 -> "周期超出可记录的日期范围"
        schedule.recurring && firstPayment?.let { it.date == due && due !in it.bills } == true -> "续费日须晚于购买日期"
        unit.timed && renewal == Renewal.ENDED && due > today -> "已过期的订阅到期日不能晚于今天"
        unit == BillingUnit.QUOTA && finished != null && finished > today -> "用完日期不能晚于今天"
        unit == BillingUnit.QUOTA && finished != null && start != null && finished < start -> "用完日期不能早于购买日期"
        unit.timed && alert && days.toIntOrNull() !in 0..9999 -> "提醒天数须为 0 至 9999"
        else -> null
    }
}

internal fun subCard(row: WalletRow, color: Color): WalletCard {
    val s = row.subscription()
    val today = LocalDate.now()
    val pending = s.pendingCount(today)
    // Q2: retain the existing retry-day display until the product decision.
    val next = s.nextBill(today.plusDays(1))
    val status = when {
        s.unit == BillingUnit.QUOTA -> "${s.quotaTotal?.quantity() ?: "—"} ${s.measure}"
        s.unit == BillingUnit.LIFETIME -> "长期有效"
        s.missingDue || s.renewal == Renewal.PAUSED || s.archived -> "—"
        else -> (next?.day ?: s.due).stamp()
    }
    val label = when {
        s.unit == BillingUnit.QUOTA -> "总流量"
        s.unit == BillingUnit.LIFETIME -> "权益"
        s.expired -> "已过期"
        else -> s.dueLabel
    }
    val subtitle = when {
        s.archived -> "已归档"
        s.quotaEnded -> "不限时流量包 · 已用完"
        s.trialPending -> "待确认转付费"
        pending > 0 -> "$pending 期待确认"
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
    val price = if (next == null) s.payment else next.amount?.money(next.code) ?: "待定"
    return WalletCard(row.id, s.title, listOf(s.planName,subtitle).filter { it.isNotBlank() }.joinToString(" · "),
        priceLabel, price, label, status, color, s.cardInk)
}

internal fun subReminder(row: WalletRow): LocalDate? {
    if (row.id == "draft:sub") return null
    val s = row.subscription()
    if (!s.alert) return null
    val today = LocalDate.now()
    return s.nextDate(today)?.minusDays(s.days.toLongOrNull()?.coerceIn(0,9999) ?: 3)?.coerceAtLeast(today)
}

internal fun subSort(rows: List<WalletRow>, amount: Boolean): List<WalletRow> {
    val now = LocalDate.now()
    val parsed = rows.map { it to it.subscription() }
    return (if (amount) parsed.sortedWith(
        compareBy<Pair<WalletRow,Sub>> { it.second.currency }.thenByDescending { it.second.amount }
    ) else parsed.sortedWith(compareBy<Pair<WalletRow,Sub>> {
        when {
            it.second.pendingCount(now) > 0 -> 0
            it.second.expired || it.second.quotaEnded -> 2
            else -> 1
        }
    }.thenBy { it.second.nextDate(now) ?: LocalDate.MAX })).map { it.first }
}
