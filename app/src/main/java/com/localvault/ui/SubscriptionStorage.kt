package com.localvault.ui

import com.localvault.data.local.WalletRow
import com.localvault.domain.subscription.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

private fun LocalDate.validDate() = takeIf { year in 1..9999 }
private fun String.asDate() = runCatching { LocalDate.parse(this).validDate() }.getOrNull()
private fun JSONObject.date(key: String) = optString(key).asDate()
private inline fun <reified E : Enum<E>> JSONObject.enum(key: String, default: E) =
    enumValues<E>().firstOrNull { it.name == optString(key) } ?: default
private fun JSONObject.list(key: String): List<JSONObject> {
    val a = optJSONArray(key) ?: return emptyList()
    return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
}
private fun JSONObject.strings(key: String): List<String> {
    val a = optJSONArray(key) ?: return emptyList()
    return List(a.length()) { a.optString(it) }
}
private fun JSONObject.dates(key: String) = strings(key).mapNotNull { it.asDate() }
private fun JSONObject.putDays(key: String, dates: Collection<LocalDate>) {
    if (dates.isNotEmpty()) put(key,JSONArray(dates.map { it.toString() }))
}
private fun <T> JSONObject.putItems(key: String, data: List<T>, write: JSONObject.(T) -> Unit) {
    if (data.isNotEmpty()) put(key,JSONArray().apply {
        data.forEach { item -> put(JSONObject().apply { write(item) }) }
    })
}

private fun JSONObject.putSnapshot(p: RenewalSnapshot) {
    p.priorExpiry?.let { put("oldExpiry",it.toString()) }
    p.newExpiry?.let { put("newExpiry",it.toString()) }
    p.priorAnchor?.let { put("oldAnchor",it) }
    p.priorPrice?.let { put("oldPrice",it) }
    p.priorCurrency?.let { put("oldCurrency",it) }
    p.appliedPrice?.let { put("appliedPrice",it) }
    p.appliedCurrency?.let { put("appliedCurrency",it) }
}

internal fun Sub.saved(id: String): WalletRow {
    val draft = id == "draft:sub"
    val receipts = if (draft) this else withPaymentSnapshots()
    return WalletRow(id, "sub", JSONObject().apply {
        put("ledger",2)
        put("title", if (draft) title else title.trim())
        put("icon", icon)
        put("cardColor",cardColor)
        putCardInk(cardInk)
        put("planName",planName)
        put("pin",pin)
        put("order",order)
        put("archived",archived)
        archivedOn?.let { put("archivedOn",it.toString()) }
        put("account",account)
        put("notes",notes)
        put("price",if (draft) price else amount?.setScale(decimals(currency))?.toPlainString() ?: price)
        put("currency",currency)
        put("unit",unit.name)
        start?.let { put("start",it.toString()) }
        if (draft) {
            put("existing",existing)
            initialPrice?.let { put("initialPrice",it) }
            initialCurrency?.let { put("initialCurrency",it) }
        }
        if (beganWithTrial) put("beganWithTrial",true)
        if (unit.timed || draft) {
            put("interval",if (draft) interval else interval.toIntOrNull()?.toString() ?: interval)
            put("renewal",renewal.name)
            if (!missingDue) put("due",due.toString())
            trialEnd?.let { put("trialEnd",it.toString()) }
            put("anchor",anchor)
            put("rule",rule.name)
            put("alert",alert)
            put("days",if (draft) days else (days.toIntOrNull() ?: 3))
        }
        if (unit == BillingUnit.QUOTA || draft) {
            put("total",total)
            if (used.isNotEmpty()) put("used",used)
            finished?.let { put("finished",it.toString()) }
            put("depletedWithoutDate",finished == null && depletedWithoutDate)
            put("measure",measure)
        }
        putItems("packages",packages) { q ->
            q.start?.let { put("start",it.toString()) }
            put("total",q.total)
            put("measure",q.measure)
            q.finished?.let { put("finished",it.toString()) }
            put("depleted",q.depleted)
        }
        putItems("paid",receipts.paid) { p ->
            put("id",p.id)
            put("label",p.label)
            put("date",p.date.toString())
            put("currency",p.code)
            put("amount",p.amount.toPlainString())
            if (p.plan.isNotEmpty()) put("plan",p.plan)
            p.bill?.let { put("bill",it.toString()) }
            putDays("more",p.extraBills)
            if (p.changes.isNotEmpty()) put("changes",JSONArray(p.changes))
            putSnapshot(p)
            p.billingExpiry?.let { put("billingExpiry",it) }
            p.priorPurchase?.let { before ->
                put("beforePurchase",JSONObject().apply {
                    before.start?.let { put("start",it.toString()) }
                    put("price",before.price)
                    put("currency",before.code)
                    put("renewal",before.renewal.name)
                    put("anchor",before.anchor)
                    put("trial",before.fromTrial)
                    put("unit",before.unit.name)
                    before.paymentId?.let { put("paymentId",it) }
                    before.trialEnd?.let { put("trialEnd",it.toString()) }
                    if (before.used.isNotEmpty()) put("used",before.used)
                })
            }
        }
        putItems("unknown",receipts.unknown) { p ->
            put("id",p.id)
            put("date",p.date.toString())
            put("currency",p.code)
            put("label",p.label)
            put("plan",p.plan)
            putSnapshot(p)
            putDays("bills",p.bills)
        }
        putItems("refunds",refunds) { r ->
            put("paymentId",r.paymentId)
            put("date",r.date.toString())
            put("currency",r.code)
            put("amount",r.amount.toPlainString())
        }
        putItems("prior",prior) { old ->
            val s = old.schedule
            put("unit",s.unit.name)
            put("interval",s.interval)
            put("renewal",s.renewal.name)
            put("due",s.due.toString())
            put("anchor",s.anchorDay)
            put("rule",s.monthRule.name)
            put("until",old.until.toString())
            old.settledExpiry?.let { put("settledExpiry",it.toString()) }
            put("currency",old.code)
            old.amount?.let { put("amount",it.toPlainString()) }
            put("plan",old.plan)
        }
        putDays("skipped",skipped)
        putItems("retries",retries.entries.toList()) { (date,retry) ->
            put("date",date.toString())
            put("retry",retry.toString())
        }
    }.toString())
}

internal fun WalletRow.subscription(): Sub {
    val j = runCatching { JSONObject(content) }.getOrElse { JSONObject() }
    val draft = id == "draft:sub"
    val unit = j.enum("unit",BillingUnit.MONTH)
    val renewal = j.enum("renewal",Renewal.AUTO)
    val start = j.date("start")
    val actualDue = j.date("due")
    val due = actualDue ?: LocalDate.now()
    val wasEmpty = parseAmount(j.optString("total"),6)?.let { full ->
        full.signum() > 0 && parseAmount(j.optString("used"),6)?.compareTo(full) == 0
    } ?: false
    val history = j.list("paid").mapIndexedNotNull { index,p ->
        val code = p.optString("currency")
        val value = parseAmount(p.optString("amount"),decimals(code)) ?: return@mapIndexedNotNull null
        Paid(p.date("date") ?: return@mapIndexedNotNull null,code,value,p.date("bill"),
            p.optString("id","old-$index"),p.optString("label","续费"),p.dates("more"),
            p.optString("plan"),p.strings("changes"),p.date("oldExpiry"),p.date("newExpiry"),
            p.optJSONObject("beforePurchase")?.let { before ->
                PurchaseState(before.date("start"),before.optString("price"),before.optString("currency",code),
                    before.enum("renewal",Renewal.STOP),before.optInt("anchor",1).coerceIn(1,31),before.optBoolean("trial"),
                    before.enum("unit",unit),before.date("trialEnd"),before.optString("used"),
                    before.optString("paymentId").ifBlank { null })
            },billingExpiry = p.opt("billingExpiry") as? Boolean,
            priorAnchor = p.optInt("oldAnchor",0).takeIf { it in 1..31 },
            priorPrice = p.opt("oldPrice") as? String,priorCurrency = p.opt("oldCurrency") as? String,
            appliedPrice = p.opt("appliedPrice") as? String,appliedCurrency = p.opt("appliedCurrency") as? String)
    }
    val currency = j.optString("currency","CNY")
    val price = j.optString("price")
    // Reproduce build 18's *display* rule exactly once, before any edits. A legacy
    // row with a confirmed payment but no bill date must not gain a duplicate purchase.
    val purchase = if (!draft && !j.has("ledger") && start != null &&
        !(unit.timed && (renewal.trial || j.optBoolean("beganWithTrial")))) {
        val code = j.optString("initialCurrency",currency)
        parseAmount(j.optString("initialPrice",price),decimals(code))?.takeUnless { amount ->
            history.any { it.bill == null && it.date == start && it.code == code && it.amount.compareTo(amount) == 0 }
        }?.let { Paid(start,code,it,id = "old-start",label = "首购") }
    } else null
    val result = Sub(
        title = j.optString("title"), icon = j.optString("icon"), account = j.optString("account"),
        notes = j.optString("notes"), pin = j.optBoolean("pin"), order = j.optInt("order", Int.MAX_VALUE),
        archived = j.optBoolean("archived"), archivedOn = j.date("archivedOn"),
        cardColor = j.optString("cardColor"), planName = j.optString("planName"),
        cardInk = j.cardInk(),
        currency = currency,price = price,unit = unit,
        interval = j.optString("interval","1"),renewal = renewal,
        due = due,anchor = j.optInt("anchor",due.dayOfMonth).coerceIn(1,31),
        missingDue = unit.timed && actualDue == null, rule = j.enum("rule",MonthRule.FIXED),
        alert = j.optBoolean("alert"), days = j.optString("days","3"),
        start = start, finished = j.date("finished"), trialEnd = j.date("trialEnd"),
        depletedWithoutDate = j.optBoolean("depletedWithoutDate",wasEmpty),
        beganWithTrial = j.optBoolean("beganWithTrial"),
        existing = draft && j.optBoolean("existing",start == null),
        initialPrice = if (draft && j.has("initialPrice")) j.optString("initialPrice") else null,
        initialCurrency = if (draft && j.has("initialCurrency")) j.optString("initialCurrency") else null,
        total = j.optString("total"), used = j.optString("used"), measure = j.optString("measure","GB"),
        paid = listOfNotNull(purchase) + history,
        skipped = j.dates("skipped").toSet(),
        retries = j.list("retries").mapNotNull {
            (it.date("date") ?: return@mapNotNull null) to (it.date("retry") ?: return@mapNotNull null)
        }.toMap(),
        packages = j.list("packages").map {
            QuotaPurchase(it.date("start"),it.optString("total"),it.optString("measure"),
                it.date("finished"),it.optBoolean("depleted"))
        },
        prior = j.list("prior").mapNotNull {
            val code = it.optString("currency")
            val plan = Schedule(it.enum("unit",BillingUnit.MONTH),it.optInt("interval",1).coerceIn(1,9999),
                it.enum("renewal",Renewal.AUTO),it.date("due") ?: return@mapNotNull null,
                it.optInt("anchor",1).coerceIn(1,31),it.enum("rule",MonthRule.FIXED))
            PlanWindow(plan,code,parseAmount(it.optString("amount"),decimals(code)),it.optString("plan"),
                it.date("until") ?: return@mapNotNull null,it.date("settledExpiry"))
        },
        unknown = j.list("unknown").mapNotNull {
            UnknownPaid(it.date("date") ?: return@mapNotNull null,it.optString("currency"),it.dates("bills"),
                it.optString("id"),it.optString("label","续费"),it.optString("plan"),it.date("newExpiry"),
                priorExpiry = it.date("oldExpiry"),priorAnchor = it.optInt("oldAnchor",0).takeIf { day -> day in 1..31 },
                priorPrice = it.opt("oldPrice") as? String,priorCurrency = it.opt("oldCurrency") as? String,
                appliedPrice = it.opt("appliedPrice") as? String,appliedCurrency = it.opt("appliedCurrency") as? String)
        },
        refunds = j.list("refunds").mapNotNull {
            val code = it.optString("currency")
            Refund(it.optString("paymentId"),it.date("date") ?: return@mapNotNull null,code,
                parseAmount(it.optString("amount"),decimals(code)) ?: return@mapNotNull null)
        }
    )
    if (draft) return result
    val recovered = if (j.optInt("ledger") == 1) result.recoverBuild19Purchase(LocalDate.now()) else result
    return recovered.withPaymentSnapshots()
}
