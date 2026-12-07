package com.localvault.ui

import androidx.compose.foundation.horizontalScroll
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.localvault.domain.model.EntryCategory
import com.localvault.domain.model.VaultEntry
import com.localvault.domain.security.GeneratorOptions
import com.localvault.domain.security.PinPolicy
import com.localvault.domain.security.StrengthEvaluator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
internal fun EntryEditor(model: VaultContentViewModel, existingId: String?, active: Boolean, createdEntry: (String) -> Unit, dismiss: () -> Unit) {
    var id by remember { mutableStateOf(existingId ?: UUID.randomUUID().toString()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var website by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(EntryCategory.WEBSITE) }
    var created by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var visible by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var prompt by remember { mutableStateOf(false) }
    var hadDraft by remember { mutableStateOf(false) }
    LaunchedEffect(existingId) {
        try {
            val record = if (existingId == null) model.readDraft() else requireNotNull(model.get(existingId))
            record?.use {
                id = it.id
                title = it.title; username = it.username; password = it.password.toString(Charsets.UTF_8)
                website = it.website; notes = it.notes; category = it.category; created = it.createdAt
                hadDraft = existingId == null
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { model.report("无法读取内容，请重新解锁。"); dismiss() }
        finally { loading = false }
    }

    fun entry(trimTitle: Boolean) = VaultEntry(id, if (trimTitle) title.trim() else title, username,
        password.toByteArray(Charsets.UTF_8), website, notes, category, created, maxOf(created, System.currentTimeMillis()))

    fun leave(keep: Boolean) {
        if (busy || !active) return
        if (!keep && !hadDraft) { dismiss(); return }
        busy = true
        scope.launch {
            try {
                val done = if (keep) model.keepDraft(entry(false)) else model.clearDraft()
                if (done) { prompt = false; dismiss() }
            } finally { busy = false }
        }
    }

    fun requestBack() {
        if (busy || !active) return
        if (loading || existingId != null) { dismiss(); return }
        if (title.isNotEmpty() || username.isNotEmpty() || password.isNotEmpty() ||
            website.isNotEmpty() || notes.isNotEmpty() || category != EntryCategory.WEBSITE) prompt = true
        else leave(false)
    }

    BackHandler(active) { requestBack() }
    if (prompt && active) AlertDialog(onDismissRequest = { if (!busy) prompt = false },
        title = { Text("保留这份草稿？") },
        text = { Text("下次点「新增」时可以继续填写。草稿仅保存在此设备上。") },
        confirmButton = { TextButton(onClick = { leave(true) }, enabled = !busy) { Text("保留草稿") } },
        dismissButton = {
            Row {
                TextButton(onClick = { leave(false) }, enabled = !busy) { Text("放弃草稿") }
                TextButton(onClick = { prompt = false }, enabled = !busy) { Text("继续编辑") }
            }
        })
    Column(Modifier.fillMaxSize().imePadding()) {
        EntryPageHeader(if (existingId == null) "新增条目" else "编辑条目", ::requestBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (loading) CircularProgressIndicator() else {
                EntryText("标题", title, 256, !busy) { title = it }
                EntryText("用户名", username, 1024, !busy) { username = it }
                OutlinedTextField(password, { if (it.toByteArray(Charsets.UTF_8).size <= 16_384) password = it },
                    label = { Text("密码") }, singleLine = true, enabled = !busy,
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                Row {
                    TextButton(onClick = { visible = !visible }) { Text(if (visible) "隐藏" else "显示") }
                    TextButton(onClick = { model.copy(password) }, enabled = password.isNotEmpty()) { Text("复制") }
                    TextButton(onClick = { password = model.generate(GeneratorOptions()) }, enabled = !busy) { Text("生成") }
                }
                if (password.isNotEmpty()) StrengthMeter(StrengthEvaluator.evaluate(password))
                EntryText("网址", website, 2048, !busy) { website = it }
                OutlinedTextField(notes, { if (it.length <= 32_768) notes = it }, label = { Text("备注") },
                    minLines = 2, enabled = !busy, modifier = Modifier.fillMaxWidth())
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EntryCategory.entries.forEach { value ->
                        FilterChip(category == value, { category = value }, label = { Text(value.label()) }, enabled = !busy)
                    }
                }
            }
        }
        Button(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).heightIn(min = 50.dp),
            enabled = !loading && !busy && title.isNotBlank() && password.isNotEmpty(), onClick = {
            busy = true
            scope.launch {
                try {
                    if (model.save(entry(true), finishDraft = existingId == null)) {
                        if (existingId == null) createdEntry(id) else dismiss()
                    }
                } finally { busy = false }
            }
        }) { Text(if (busy) "保存中…" else "保存") }
    }
}

@Composable
internal fun EntryPageHeader(title: String, back: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FilledTonalIconButton(onClick = back) { VaultIcon(Glyph.BACK, "返回") }
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
        actions()
    }
}

@Composable
private fun EntryText(label: String, value: String, max: Int, enabled: Boolean, change: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length <= max) change(it) }, label = { Text(label) },
        singleLine = true, enabled = enabled, modifier = Modifier.fillMaxWidth())
}

@Composable
internal fun BackupDialog(importing: Boolean, verify: Boolean = false, onDismiss: () -> Unit,
    action: suspend (CharArray, Boolean) -> Boolean) {
    var passphrase by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var overwrite by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (verify) "校验加密备份" else if (importing) "恢复加密备份" else "设置备份口令") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("使用 12–64 字符的独立长口令；它与应用 PIN 无关。")
                PasswordInput("备份口令", passphrase, !busy) { passphrase = it; error = false }
                if (!importing) PasswordInput("再次输入", repeat, !busy) { repeat = it; error = false }
                if (verify) Text("只检查文件和条目数量，不写入密码库。")
                if (importing && !verify) ToggleRow("覆盖同 ID 条目（默认跳过）", overwrite) { overwrite = it }
                if (error) Text("口令不匹配，或操作失败。请查看提示后重试。", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && passphrase.length in 12..64, onClick = {
                if (!importing && passphrase != repeat) error = true
                else {
                    val owned = passphrase.toCharArray()
                    passphrase = ""; repeat = ""; busy = true
                    scope.launch {
                        try { if (action(owned, overwrite)) onDismiss() else error = true }
                        finally { owned.fill('\u0000'); busy = false }
                    }
                }
            }) { Text(if (busy) "处理中…" else if (verify) "校验" else if (importing) "导入" else "选择保存位置") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") } })
}

@Composable
internal fun ChangePinDialog(model: VaultContentViewModel, dismiss: () -> Unit) {
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) dismiss() }, title = { Text("修改 PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PasswordInput("原 PIN", old, !busy, true) { old = it }
                PasswordInput("新 PIN（至少 6 位）", new, !busy, true) { new = it }
                PasswordInput("再次输入新 PIN", repeat, !busy, true) { repeat = it }
                if (error) Text("两次新 PIN 不一致。", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && old.length >= PinPolicy.MIN_LENGTH && new.length >= PinPolicy.MIN_LENGTH, onClick = {
                if (new != repeat) error = true else {
                    val oldChars = old.toCharArray(); val newChars = new.toCharArray()
                    old = ""; new = ""; repeat = ""; busy = true
                    scope.launch {
                        try { if (model.changePin(oldChars, newChars)) dismiss() }
                        finally { oldChars.fill('\u0000'); newChars.fill('\u0000'); busy = false }
                    }
                }
            }) { Text(if (busy) "处理中…" else "修改") }
        },
        dismissButton = { TextButton(onClick = dismiss, enabled = !busy) { Text("取消") } })
}

@Composable
private fun PasswordInput(label: String, value: String, enabled: Boolean, numeric: Boolean = false, change: (String) -> Unit) {
    OutlinedTextField(value, {
        if (it.length <= 64 && (!numeric || it.all { char -> char in '0'..'9' })) change(it)
    }, label = { Text(label) }, singleLine = true, enabled = enabled,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.NumberPassword else KeyboardType.Password),
        modifier = Modifier.fillMaxWidth())
}
