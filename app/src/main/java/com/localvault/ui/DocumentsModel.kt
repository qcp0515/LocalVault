package com.localvault.ui

import androidx.compose.ui.graphics.Color
import com.localvault.data.local.WalletRow
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

internal val documentTypes = listOf("身份证","护照","港澳通行证","驾驶证","行驶证","银行卡","信用卡","学生证",
    "毕业证","资格证","租房合同","劳动合同","保单","其他文件")
internal val documentOwners = listOf("本人","配偶","父亲","母亲","子女","其他家人")
internal data class DocPage(val source: String,val thumb: String,val pdfIndex: Int = -1) {
    override fun toString() = "DocPage(REDACTED)"
    fun caption(index: Int, twoSides: Boolean): String = when {
        !twoSides || index > 1 -> "第 ${index+1} 页"
        index == 0 -> "正面"
        else -> "背面"
    }
}

internal data class DocumentInfo(
    val title: String = "",
    val type: String = "身份证",
    val owner: String = "本人",
    val number: String = "",
    val due: LocalDate? = null,
    val pin: Boolean = false,
    val order: Int = Int.MAX_VALUE,
    val alert: Boolean = false,
    val days: String = "30",
    val notes: String = "",
    val custom: List<Pair<String,String>> = emptyList(),
    val pages: List<DocPage> = emptyList(),
    val cardColor: String = "",
    val cardInk: CardInk = CardInk.AUTO,
) {
    override fun toString() = "DocumentInfo(REDACTED)"
    val twoSides get() = type in listOf("身份证","港澳通行证","驾驶证","行驶证","银行卡","信用卡","学生证")
    val files get() = pages.flatMap { listOf(it.source,it.thumb) }.distinct()
    val masked get() = when {
        number.isEmpty() -> "—"
        number.length < 7 -> "••••"
        else -> "••••  ••••  " + number.takeLast(4)
    }

    fun validationError(): String? = when {
        type.isBlank() -> "请填写证件类型"
        owner.isBlank() -> "请填写归属人"
        due != null && alert && days.toIntOrNull()?.let { it in 0..9999 } != true ->
            "提醒天数应为 0 至 9999 的整数"
        custom.any { it.first.isBlank() } -> "请填写自定义字段名称"
        custom.map { it.first.trim() }.distinct().size != custom.size -> "自定义字段名称不能重复"
        title.isBlank() && number.isBlank() && notes.isBlank() && pages.isEmpty() &&
            custom.none { it.second.isNotBlank() } && due == null -> "请填写名称、号码或添加附件"
        else -> null
    }

    fun moved(index: Int, destination: Int): DocumentInfo {
        require(index in pages.indices && destination in pages.indices)
        return copy(pages = pages.toMutableList().apply { add(destination,removeAt(index)) })
    }

    fun without(index: Int): DocumentInfo = copy(pages = pages.toMutableList().apply { removeAt(index) })

    fun saved(id: String, pending: Boolean = false): WalletRow {
        val draft = id == "draft:doc" || pending
        return WalletRow(id,"doc",JSONObject().apply {
            put("title",if (draft) title else title.trim().ifEmpty { type })
            put("type",type)
            if (cardColor.isNotEmpty()) put("cardColor",cardColor)
            putCardInk(cardInk)
            put("owner",owner)
            put("number",number)
            put("due",due?.toString().orEmpty())
            put("pin",pin)
            put("order",order)
            put("alert",alert && due != null)
            put("days",if (draft) days else days.toIntOrNull() ?: 30)
            put("notes",notes)
            put("custom",JSONArray().apply {
                custom.forEach { (k,v) -> put(JSONObject().put("name",k).put("value",v)) }
            })
            put("pages",JSONArray().apply {
                pages.forEach { p -> put(JSONObject().put("source",p.source).put("thumb",p.thumb).put("pdf",p.pdfIndex)) }
            })
            put("files",JSONArray(files))
        }.toString())
    }
}

internal fun WalletRow.documentInfo(): DocumentInfo {
    val j = JSONObject(content)
    val fields = j.optJSONArray("custom") ?: JSONArray()
    val files = j.optJSONArray("files") ?: JSONArray()
    val allowed = List(files.length()) { files.getString(it) }.toSet()
    val pages = j.optJSONArray("pages") ?: JSONArray()
    return DocumentInfo(
        title = j.optString("title"),type = j.optString("type","身份证"),owner = j.optString("owner","本人"),
        cardColor = j.optString("cardColor").rgbColor()?.rgb().orEmpty(),
        cardInk = j.cardInk(),
        number = j.optString("number"),due = runCatching { LocalDate.parse(j.optString("due")) }.getOrNull()
            ?.takeIf { it.year in 1..9999 },
        pin = j.optBoolean("pin"),order = j.optInt("order",Int.MAX_VALUE),alert = j.optBoolean("alert"),
        days = j.optString("days","30"),notes = j.optString("notes"),
        custom = List(fields.length()) { index ->
            val field = fields.optJSONObject(index)
            field?.optString("name").orEmpty() to field?.optString("value").orEmpty()
        },
        pages = (0 until pages.length()).mapNotNull { index ->
            val p = pages.optJSONObject(index) ?: return@mapNotNull null
            val file = p.optString("source")
            val thumb = p.optString("thumb")
            if (file in allowed && thumb in allowed) DocPage(file,thumb,p.optInt("pdf",-1)) else null
        },
    )
}

internal fun documentColor(type: String) = Color(when (type) {
    "身份证" -> 0xFF396F95
    "护照" -> 0xFFA12342
    "港澳通行证" -> 0xFFB83B61
    "驾驶证" -> 0xFF00845D
    "行驶证" -> 0xFF007C80
    "银行卡" -> 0xFF1B489A
    "信用卡" -> 0xFF593EC5
    "学生证" -> 0xFF35786F
    "毕业证" -> 0xFF773B99
    "资格证" -> 0xFFA96314
    "租房合同" -> 0xFFB45230
    "劳动合同" -> 0xFF385496
    "保单" -> 0xFFBC4126
    else -> 0xFF485372
})

internal fun docCard(row: WalletRow, hidden: Boolean): WalletCard {
    val doc = row.documentInfo()
    val color = doc.cardColor.rgbColor() ?: documentColor(doc.type)
    val title = doc.title.ifBlank { doc.type }
    val description = if (title == doc.type) doc.owner else "${doc.type} · ${doc.owner}"
    return WalletCard(row.id, title, description,doc.type,
        if (hidden) doc.masked else doc.number.ifEmpty { "—" },
        if (doc.due == null) "" else "有效至",doc.due?.stamp() ?: "长期有效",color,doc.cardInk)
}

internal fun documentGlyph(type: String): Glyph = when (type) {
    "身份证" -> Glyph.IDENTITY
    "护照" -> Glyph.PASSPORT
    "港澳通行证" -> Glyph.TRANSIT
    "驾驶证" -> Glyph.WHEEL
    "行驶证" -> Glyph.CAR
    "银行卡" -> Glyph.BANK
    "信用卡" -> Glyph.CARD
    "学生证" -> Glyph.STUDENT
    "毕业证" -> Glyph.DEGREE
    "资格证" -> Glyph.AWARD
    "租房合同" -> Glyph.HOUSE
    "劳动合同" -> Glyph.BRIEFCASE
    "保单" -> Glyph.POLICY
    else -> Glyph.PAPER
}
