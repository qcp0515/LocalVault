package com.localvault.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.localvault.domain.security.PinPolicy
import kotlinx.coroutines.launch

@Composable
internal fun BackupDialog(importing: Boolean, verify: Boolean = false, onDismiss: () -> Unit,
    action: suspend (CharArray, Boolean) -> Boolean) {
    var passphrase by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var overwrite by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    VaultDialog(
        title = if (verify) "校验加密备份" else if (importing) "恢复加密备份" else "设置备份口令",
        glyph = if (verify) Glyph.CHECK else Glyph.VAULT,
        alwaysSecure = true,
        description = if (verify) "只校验文件和条目数量，不写入密码库。"
            else if (importing) "请输入导出时设置的备份口令。"
            else "使用 12–64 个字符的独立口令，与应用 PIN 分开。",
        dismiss = onDismiss,
        busy = busy,
        confirm = DialogAction(
            label = if (busy) "处理中…" else if (verify) "校验" else if (importing && overwrite) "覆盖并导入"
                else if (importing) "导入" else "选择保存位置",
            destructive = importing && !verify && overwrite,
            enabled = passphrase.length in 12..64,
        ) {
            if (!importing && passphrase != repeat) error = "两次输入的备份口令不一致。"
            else {
                val owned = passphrase.toCharArray()
                passphrase = ""; repeat = ""; busy = true
                scope.launch {
                    try {
                        if (action(owned, overwrite)) onDismiss()
                        else error = if (importing) "读取失败，请检查口令、备份文件和密码库解锁状态。"
                            else "备份失败，请检查条目数量和大小，或重新解锁后重试。"
                    }
                    finally { owned.fill('\u0000'); busy = false }
                }
            }
        },
    ) {
        PasswordInput("备份口令", passphrase, !busy) { passphrase = it; error = null }
        if (!importing) PasswordInput("再次输入", repeat, !busy) { repeat = it; error = null }
        if (importing && !verify) {
            SubToggle("覆盖同 ID 条目", overwrite, !busy) { overwrite = it }
            if (overwrite) DialogError("备份中的同 ID 记录及附件将替换本机内容，无法撤销。")
        }
        error?.let { DialogError(it) }
    }
}

@Composable
internal fun ChangePinDialog(model: VaultContentViewModel, dismiss: () -> Unit) {
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    VaultDialog(
        title = "修改 PIN",
        glyph = Glyph.LOCK,
        alwaysSecure = true,
        dismiss = dismiss,
        busy = busy,
        confirm = DialogAction(
            label = if (busy) "处理中…" else "修改",
            enabled = old.length >= PinPolicy.MIN_LENGTH && new.length >= PinPolicy.MIN_LENGTH,
        ) {
            if (new != repeat) error = "两次新 PIN 不一致。" else {
                val oldChars = old.toCharArray(); val newChars = new.toCharArray()
                old = ""; new = ""; repeat = ""; busy = true
                scope.launch {
                    try {
                        if (model.changePin(oldChars, newChars)) dismiss()
                        else error = "修改失败，请检查原 PIN，并避免将新 PIN 设为重复或连续数字。"
                    }
                    finally { oldChars.fill('\u0000'); newChars.fill('\u0000'); busy = false }
                }
            }
        },
    ) {
        PasswordInput("原 PIN", old, !busy, true) { old = it; error = null }
        PasswordInput("新 PIN（至少 6 位）", new, !busy, true) { new = it; error = null }
        PasswordInput("再次输入新 PIN", repeat, !busy, true) { repeat = it; error = null }
        error?.let { DialogError(it) }
    }
}

@Composable
internal fun DialogError(message: String) {
    Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun PasswordInput(label: String, value: String, enabled: Boolean, numeric: Boolean = false, change: (String) -> Unit) {
    TextField(value, {
        if (it.length <= 64 && (!numeric || it.all { char -> char in '0'..'9' })) change(it)
    }, label = { Text(label) }, singleLine = true, enabled = enabled, shape = MaterialTheme.shapes.small,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.NumberPassword else KeyboardType.Password,
            autoCorrectEnabled = false),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = subPaper, unfocusedContainerColor = subPaper,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent),
        modifier = Modifier.fillMaxWidth())
}
