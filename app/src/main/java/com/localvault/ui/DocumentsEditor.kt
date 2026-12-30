package com.localvault.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localvault.data.local.WalletRow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID

private enum class DocumentField { TYPE, OWNER, DATE, ALERT, NEW_TYPE, NEW_OWNER }
private val reminderChoices = listOf(0,1,3,7,14,30,60,90).map { it.toString() to leadLabel(it) }

@Composable
internal fun DocumentsEditor(
    row: WalletRow?, draft: WalletRow?, model: VaultContentViewModel, returning: Boolean = false, close: () -> Unit,
) {
    val sourceId = row?.id ?: "draft:doc"
    val rows = LocalRows.current
    val transfer = LocalTransfer.current
    // The picker may return a newer, unsaved form. Compare it with the actual persisted
    // record so cancelling an edit never releases any of the saved record's attachments.
    val persisted = remember(sourceId) { rows.find { it.id == sourceId }?.documentInfo() }
    val seed = remember(sourceId) { (row ?: draft)?.documentInfo() ?: DocumentInfo() }
    val targetId = remember(sourceId) { row?.id ?: UUID.randomUUID().toString() }
    var doc by remember(sourceId) { mutableStateOf(seed) }
    val scope = rememberCoroutineScope()
    var field by remember { mutableStateOf<DocumentField?>(null) }
    var prompt by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var customLead by remember { mutableStateOf(reminderChoices.none { it.first == doc.days }) }
    val formScroll = rememberScrollState(if (returning) transfer.state.docScroll else 0)
    val motion = remember { SheetController() }
    val promptRequired = doc != (persisted ?: DocumentInfo()) || (row == null && persisted != null)
    val busy = saving || transfer.state.picking
    fun dismiss() {
        if (busy) return
        if (!promptRequired) close()
        else prompt = true
    }
    fun persist(asDraft: Boolean) {
        if (busy) return
        error = if (asDraft) null else doc.validationError()
        if (error != null) return
        saving = true
        scope.launch {
            val saved = doc.saved(if (asDraft) "draft:doc" else targetId)
            if (model.putRow(saved,clearDraft = row == null && !asDraft)) {
                model.feedback.success()
                prompt = false
                motion.finish(close)
            } else {
                error = "保存失败，原记录未更改。请检查存储空间或缩减字段。"
                prompt = false
            }
            saving = false
        }
    }
    fun discard() {
        if (busy) return
        saving = true
        scope.launch {
            val success = row != null || persisted == null || model.removeRow("draft:doc")
            if (success) {
                val owned = persisted?.files.orEmpty().toSet()
                doc.files.filterNot(owned::contains).forEach { model.discardFile(it) }
                prompt = false
                motion.finish(close)
            } else {
                prompt = false
                error = "草稿未能清除，请重试"
            }
            saving = false
        }
    }
    SubSheet(if (row == null) "新增证件与资料" else "编辑证件与资料",::dismiss,
        { persist(false) },done = "保存",enabled = !busy,confirmDiscard = busy || promptRequired, instant = returning, controller = motion) {
        error?.let { Text(it,Modifier.padding(bottom = 10.dp),color = MaterialTheme.colorScheme.error) }
        Column(Modifier.fillMaxWidth().weight(1f,false).verticalScroll(formScroll),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SubGroup {
                SubSelect("证件类型",doc.type) { field = DocumentField.TYPE }
                SubLine()
                DocumentColorRow(doc.cardColor,doc.cardInk,doc.title,doc.type) { color,ink ->
                    doc = doc.copy(cardColor = color,cardInk = ink)
                }
                SubLine()
                SubInput("名称",doc.title,doc.type,length = 128) { doc = doc.copy(title = it); error = null }
                SubLine()
                SubSelect("归属人",doc.owner) { field = DocumentField.OWNER }
                SubLine()
                SubInput("号码 / 编号",doc.number,"可选",length = 256) { doc = doc.copy(number = it); error = null }
            }
            SubGroup(Modifier.animateContentSize()) {
                SubSelect("有效期",doc.due?.stamp() ?: "长期有效") { field = DocumentField.DATE }
                if (doc.due != null) {
                    SubLine()
                    SubSelect("到期提醒",when {
                        !doc.alert -> "关闭"
                        customLead -> "自定义"
                        else -> leadLabel(doc.days.toIntOrNull() ?: 30)
                    }) { field = DocumentField.ALERT }
                    if (doc.alert && customLead) {
                        SubLine()
                        SubInput("提前天数",doc.days,"0–9999",KeyboardType.Number,4) {
                            doc = doc.copy(days = it); error = null
                        }
                    }
                }
                SubLine()
                SubToggle("常用证件",doc.pin,!busy) { doc = doc.copy(pin = it) }
            }
            SubGroup {
                if (doc.pages.isNotEmpty()) {
                    DocumentPages(doc,model) { updated ->
                        val removed = doc.files.toSet() - updated.files.toSet()
                        doc = updated
                        // Only unclaimed blocks can be discarded. A shared PDF source remains
                        // referenced until the last page from that source has been removed.
                        scope.launch { removed.forEach { model.discardFile(it) } }
                    }
                    SubLine()
                }
                TextButton(onClick = {
                    transfer.state.docScroll = formScroll.value
                    transfer.attach(doc.saved(sourceId,pending = true),close)
                },enabled = !busy && doc.pages.size < 512,modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    VaultIcon(Glyph.PLUS,modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (doc.pages.size >= 512) "已达 512 页上限" else "添加照片或 PDF",fontSize = 16.sp)
                }
            }
            SubGroup {
                doc.custom.forEachIndexed { index, item ->
                    CustomField(item,
                        change = { value ->
                            doc = doc.copy(custom = doc.custom.toMutableList().apply { set(index,value) })
                            error = null
                        },
                        remove = { doc = doc.copy(custom = doc.custom.toMutableList().apply { removeAt(index) }) }
                    )
                    SubLine()
                }
                TextButton(onClick = { doc = doc.copy(custom = doc.custom + ("" to "")) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),enabled = doc.custom.size < 64) {
                    VaultIcon(Glyph.PLUS,modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("添加自定义字段",fontSize = 16.sp)
                }
            }
            SubGroup {
                SubInput("备注",doc.notes,"可选",length = 4096,multiline = true) { doc = doc.copy(notes = it) }
            }
            Button({ persist(false) },Modifier.fillMaxWidth().heightIn(min = 52.dp),enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = subBlue,contentColor = androidx.compose.ui.graphics.Color.White)) {
                Text("保存",fontSize = 17.sp,fontWeight = FontWeight.SemiBold)
            }
        }
    }

    val back = { field = null }
    when (field) {
        DocumentField.TYPE, DocumentField.OWNER -> {
            val isType = field == DocumentField.TYPE
            val existing = remember(rows,isType) {
                val existing = rows.filter { it.kind == "doc" && it.id != "draft:doc" }
                    .map { it.fields().optString(if (isType) "type" else "owner") }
                ((if (isType) documentTypes else documentOwners) + existing).filter { it.isNotBlank() }.distinct()
            }
            val current = if (isType) doc.type else doc.owner
            val options = (existing + current).distinct().map { it to it } + ("" to if (isType) "自定义类型" else "自填归属人")
            SubscriptionChoice(if (isType) "证件类型" else "归属人",options,current,back,{ value ->
                if (value.isBlank()) field = if (isType) DocumentField.NEW_TYPE else DocumentField.NEW_OWNER
                else {
                    doc = if (isType) doc.copy(type = value) else doc.copy(owner = value)
                    back()
                }
            },searchable = existing.size > 16)
        }
        DocumentField.NEW_TYPE, DocumentField.NEW_OWNER -> {
            val isType = field == DocumentField.NEW_TYPE
            var value by remember(field) { mutableStateOf("") }
            SubSheet(if (isType) "自定义类型" else "自填归属人",back,{
                doc = if (isType) doc.copy(type = value.trim()) else doc.copy(owner = value.trim())
                back()
            },enabled = value.isNotBlank(),finishOnOk = true) {
                SubGroup { SubInput(if (isType) "类型" else "归属人",value,"必填",length = 48) { value = it } }
            }
        }
        DocumentField.DATE -> SubscriptionDatePicker("有效期至",doc.due ?: LocalDate.now(),back,{ date ->
            doc = doc.copy(due = date,alert = date != null && doc.alert)
            back()
        },allowForever = true)
        DocumentField.ALERT -> SubscriptionChoice("到期提醒",
            listOf("off" to "关闭") + reminderChoices + ("custom" to "自定义天数"),
            when { !doc.alert -> "off"; customLead -> "custom"; else -> doc.days },back,{ selected ->
                customLead = selected == "custom"
                doc = doc.copy(alert = selected != "off",days = selected.toIntOrNull()?.toString() ?: doc.days)
                back()
            })
        null -> Unit
    }
    if (prompt) VaultDialog(
        title = if (row == null) "保留这份草稿？" else "放弃本次修改？",
        description = if (row == null) "放弃后将移除草稿及其附件。" else "放弃后将丢失未保存的修改和新增附件。",
        glyph = Glyph.EDIT,dismiss = { prompt = false },busy = saving,
        secondary = DialogAction("继续编辑") { prompt = false },
        extra = if (row != null) null else DialogAction("放弃草稿",destructive = true,onClick = ::discard),
        confirm = if (row == null) DialogAction("保存草稿") { persist(true) }
                  else DialogAction("放弃修改",destructive = true,onClick = ::discard),
    )
}

@Composable
private fun CustomField(item: Pair<String,String>,change: (Pair<String,String>) -> Unit,remove: () -> Unit) {
    var confirm by remember(item) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            SubInput("字段",item.first,"字段名称",length = 64) { change(it to item.second) }
            SubInput("内容",item.second,"可选",length = 1024,multiline = true) { change(item.first to it) }
        }
        IconButton({ if (item.first.isEmpty() && item.second.isEmpty()) remove() else confirm = true }) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.error) {
                VaultIcon(Glyph.TRASH,"移除字段",Modifier.size(19.dp))
            }
        }
    }
    if (confirm) VaultDialog("移除此字段？",Glyph.TRASH,{confirm = false},
        DialogAction("移除",destructive = true) { confirm = false; remove() },
        description = "保存后此字段及其内容将被移除。")
}

