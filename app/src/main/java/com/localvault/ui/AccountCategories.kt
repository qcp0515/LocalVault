package com.localvault.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localvault.domain.model.EntryCategory
import com.localvault.ui.theme.ContinuousCorners
import org.json.JSONObject

/** Stable names go into the encrypted pass row. Only the short-lived filter uses bits. */
internal enum class AccountCategory(private val title: String, val legacy: EntryCategory? = null) {
    WEBSITE("网站", EntryCategory.WEBSITE), APP("应用", EntryCategory.APP), BANK_CARD("银行卡", EntryCategory.BANK_CARD),
    EMAIL("邮箱"), SOCIAL("社交"), PAYMENT("支付"),
    SHOPPING("购物"), GAMES("游戏"), MEDIA("影音"),
    STUDY("教育"), RESEARCH("科研"), WORK("办公"),
    DEVELOPMENT("开发"), CLOUD("云服务"), AI("AI 工具"),
    GOVERNMENT("政务"), TRAVEL("出行"), LIFE("生活"),
    DEVICE("设备"), WIFI("Wi-Fi"), OTHER("其他", EntryCategory.OTHER);

    fun label() = title
    val bit get() = 1 shl ordinal
}

private val categoriesByName = AccountCategory.entries.associateBy { it.name }

internal fun JSONObject?.accountCategories(fallback: EntryCategory): List<AccountCategory> {
    val values = this?.optJSONArray("categories")
    if (values != null) {
        val selected = buildSet<AccountCategory> {
            for (index in 0 until minOf(values.length(), 64)) {
                categoriesByName[values.optString(index)]?.let { add(it) }
            }
        }
        if (selected.isNotEmpty()) return selected.sortedBy { it.ordinal }
    }
    return listOf(AccountCategory.entries.first { it.legacy == fallback })
}

internal fun List<AccountCategory>.categoryNames() = joinToString("、") { it.label() }
internal fun List<AccountCategory>.categoryMask() = fold(0) { mask, category -> mask or category.bit }

private fun categoriesFor(mask: Int) = AccountCategory.entries.filter { mask and it.bit != 0 }
internal fun accountFilterLabel(mask: Int) = when (val count = Integer.bitCount(mask)) {
    0 -> "所有分类"
    1 -> categoriesFor(mask).firstOrNull()?.label() ?: "所有分类"
    else -> "${count} 个分类"
}

@Composable
internal fun AccountCategoryPicker(
    initial: List<AccountCategory>, dismiss: () -> Unit, save: (List<AccountCategory>) -> Unit,
) {
    var mask by remember { mutableIntStateOf(initial.categoryMask()) }
    SubSheet("分类多选", dismiss, {
        save(categoriesFor(mask))
        dismiss()
    }, finishOnOk = true, enabled = mask != 0) {
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
            CategoryGrid(mask) { mask = it }
        }
    }
}

@Composable
internal fun AccountFilterSheet(
    sortNames: List<String>, sort: Int, filter: Int, dismiss: () -> Unit, apply: (Int, Int) -> Unit,
) {
    var order by remember { mutableIntStateOf(sort) }
    var mask by remember { mutableIntStateOf(filter) }
    SubSheet("排序与筛选", dismiss, {
        apply(order, if (Integer.bitCount(mask) == AccountCategory.entries.size) 0 else mask)
        dismiss()
    }, finishOnOk = true) {
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SubGroup {
                sortNames.forEachIndexed { index, name ->
                    if (index > 0) SubLine()
                    Row(Modifier.fillMaxWidth().selectable(order == index, role = Role.RadioButton) {
                        order = index
                    }.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f), fontSize = 16.sp)
                        if (order == index) CompositionLocalProvider(LocalContentColor provides subBlue) {
                            VaultIcon(Glyph.CHECK, null, Modifier.size(22.dp))
                        }
                    }
                }
            }
            CategoryGrid(mask, filter = true) { mask = it }
        }
    }
}

@Composable
private fun CategoryGrid(mask: Int, filter: Boolean = false, change: (Int) -> Unit) {
    SubGroup {
        if (filter) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("分类多选", Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Text(if (mask == 0) "所有分类" else "清除筛选",
                    Modifier.clickable(enabled = mask != 0) { change(0) }.padding(horizontal = 16.dp, vertical = 14.dp),
                    fontSize = 15.sp, color = if (mask == 0) subDim else subBlue)
            }
        }
        val reduced = LocalRows.current.find { it.id == "prefs" }?.fields()?.optBoolean("reduced") == true
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(
            top = if (filter) 0.dp else 12.dp, bottom = 12.dp)) {
            val columns = (maxWidth.value / (90 * LocalDensity.current.fontScale)).toInt().coerceIn(1, 4)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AccountCategory.entries.chunked(columns).forEach { group ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        group.forEach { category ->
                            val on = mask and category.bit != 0
                            val fill by animateColorAsState(
                                if (on) subBlue else subDim.copy(alpha = .10f),
                                tween(if (reduced) 0 else 130), label = "category"
                            )
                            Box(Modifier.weight(1f).clip(ContinuousCorners(13.dp)).background(fill)
                                .toggleable(on, role = Role.Checkbox) { change(mask xor category.bit) }
                                .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 9.dp),
                                contentAlignment = Alignment.Center) {
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    if (on) CompositionLocalProvider(LocalContentColor provides Color.White) {
                                        VaultIcon(Glyph.CHECK, null, Modifier.size(15.dp))
                                    }
                                    Text(category.label(), fontSize = 15.sp,
                                        color = if (on) Color.White else LocalContentColor.current,
                                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                                }
                            }
                        }
                        repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}
