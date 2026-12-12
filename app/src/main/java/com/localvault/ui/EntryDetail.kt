package com.localvault.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.localvault.data.autofill.InstalledApp
import kotlinx.coroutines.launch
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.localvault.domain.model.VaultEntry
import kotlinx.coroutines.CancellationException

@Composable
internal fun EntryDetail(
    model: VaultContentViewModel,
    id: String,
    back: () -> Unit,
    edit: () -> Unit,
    delete: () -> Unit,
) {
    var entry by remember(id) { mutableStateOf<VaultEntry?>(null) }
    var visible by remember(id) { mutableStateOf(false) }
    var favorite by remember(id) { mutableStateOf(false) }
    var linking by remember(id) { mutableStateOf(false) }
    var linked by remember(id) { mutableStateOf<String?>(null) }
    var changing by remember(id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(id) {
        try {
            entry = requireNotNull(model.get(id))
            favorite = entry!!.favorite
            linked = model.fillAccounts.linked(id)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            model.report("无法读取条目，请重新解锁。")
            back()
        }
    }
    val record = entry
    DisposableEffect(record) { onDispose { record?.close() } }
    Column(Modifier.fillMaxSize()) {
        var showMenu by remember { mutableStateOf(false) }
        EntryPageHeader("条目详情", back) {
            Box {
                IconButton(onClick = { showMenu = true }, enabled = record != null) {
                    VaultIcon(Glyph.MORE, "更多条目操作")
                }
                DropdownMenu(showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(text = { Text("编辑条目") }, leadingIcon = { VaultIcon(Glyph.EDIT) },
                        onClick = { showMenu = false; edit() })
                    DropdownMenuItem(text = { Text("删除条目", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { VaultIcon(Glyph.TRASH) }, onClick = { showMenu = false; delete() })
                }
            }
        }
        if (record == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                VaultPanel {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CategoryBadge(record.category.glyph())
                        Column(Modifier.weight(1f)) {
                            Text(record.title, style = MaterialTheme.typography.titleLarge)
                            Text(record.category.label(), style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = favorite, enabled = !changing, onClick = {
                            changing = true
                            scope.launch {
                                try { if (model.favorite(id, !favorite)) favorite = !favorite }
                                finally { changing = false }
                            }
                        }, label = { Text(if (favorite) "已收藏" else "收藏") })
                    }
                }
                VaultPanel {
                    if (record.username.isNotBlank()) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { DetailValue("用户名", record.username) }
                        IconButton(onClick = { model.copy(record.username) }) { VaultIcon(Glyph.COPY, "复制用户名") }
                    }
                    Text("密码", style = MaterialTheme.typography.labelLarge)
                    Text(if (visible) record.password.toString(Charsets.UTF_8) else "••••••••",
                        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { model.copyEntry(id) }) { Text("复制密码") }
                        OutlinedButton(onClick = { visible = !visible }) { Text(if (visible) "隐藏" else "显示") }
                    }
                    if (record.website.isNotBlank()) DetailValue("网址", record.website)
                    if (record.notes.isNotBlank()) DetailValue("备注", record.notes)
                }
                VaultPanel {
                    Text("自动填充", style = MaterialTheme.typography.titleMedium)
                    Text(linked ?: "尚未关联原生应用")
                    OutlinedButton(onClick = { linking = true }) { Text("关联应用") }
                }
            }
        }
    }
    if (linking) {
        var apps by remember { mutableStateOf<List<InstalledApp>?>(null) }
        var query by remember { mutableStateOf("") }
        var saving by remember { mutableStateOf(false) }
        var linkError by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            try { apps = model.fillAccounts.installed() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { model.report("无法读取应用列表。"); linking = false }
        }
        fun bind(pkg: String?) {
            saving = true
            linkError = false
            scope.launch {
                try {
                    model.fillAccounts.bind(id, pkg)
                    linked = pkg
                    linking = false
                    model.confirm(if (pkg == null) "已取消关联" else "已关联应用")
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { linkError = true }
                finally { saving = false }
            }
        }
        VaultDialog(
            title = "选择接收此账号的应用",
            glyph = Glyph.PHONE,
            dismiss = { linking = false },
            busy = saving,
            confirm = DialogAction("关闭") { linking = false },
            secondary = linked?.let { DialogAction("取消关联") { bind(null) } },
        ) {
            OutlinedTextField(query, { query = it }, label = { Text("搜索应用或包名") },
                singleLine = true, enabled = !saving, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small)
            if (linkError) DialogError("关联失败，请重试。")
            val results = apps?.filter { it.label.contains(query, true) || it.pkg.contains(query, true) }
            when {
                results == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                results.isEmpty() -> Text("没有匹配的应用", style = MaterialTheme.typography.bodyMedium)
                else -> LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(results, key = { it.pkg }) { app ->
                        TextButton(onClick = { bind(app.pkg) }, enabled = !saving,
                            shape = MaterialTheme.shapes.small, contentPadding = PaddingValues(8.dp)) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(app.label, color = MaterialTheme.colorScheme.onSurface)
                                Text(app.pkg, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailValue(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

