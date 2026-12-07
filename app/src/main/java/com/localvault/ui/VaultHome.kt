package com.localvault.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.launch
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localvault.data.settings.ThemeAccent
import com.localvault.data.settings.ThemeMode
import com.localvault.data.settings.VaultPreferences
import com.localvault.domain.model.EntryCategory
import com.localvault.domain.model.EntrySummary
import com.localvault.domain.security.GeneratorOptions
import com.localvault.domain.security.PasswordStrength
import com.localvault.domain.security.StrengthEvaluator
import com.localvault.ui.theme.swatch
import kotlin.math.roundToInt

internal fun EntryCategory.label() = when (this) {
    EntryCategory.WEBSITE -> "网站"
    EntryCategory.APP -> "应用"
    EntryCategory.BANK_CARD -> "银行卡"
    EntryCategory.OTHER -> "其他"
}

internal fun EntryCategory.glyph() = when (this) {
    EntryCategory.WEBSITE -> Glyph.WEB
    EntryCategory.APP -> Glyph.PHONE
    EntryCategory.BANK_CARD -> Glyph.CARD
    EntryCategory.OTHER -> Glyph.BOX
}

private sealed interface Page {
    data class Tab(val index: Int) : Page
    data class Detail(val entry: EntrySummary) : Page
    data class Editor(val entry: EntrySummary?, val fromDetail: Boolean = false) : Page
}

private val Page.depth get() = when (this) {
    is Page.Tab -> 0
    is Page.Detail -> 1
    is Page.Editor -> 2
}

@Composable
fun VaultHome(
    model: VaultContentViewModel, entries: List<EntrySummary>, tab: Int, selectTab: (Int) -> Unit, lock: () -> Unit,
    biometric: (Boolean) -> Unit, export: () -> Unit, import: () -> Unit, verify: () -> Unit,
) {
    var child by remember { mutableStateOf<Page?>(null) }
    val destination = child ?: Page.Tab(tab)
    val listState = rememberLazyListState()
    var revealEntry by remember { mutableStateOf<String?>(null) }
    var actionsForId by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var deleting by remember { mutableStateOf<EntrySummary?>(null) }
    var showExport by remember { mutableStateOf(false) }
    var showPin by remember { mutableStateOf(false) }
    val importUri by model.importUri.collectAsStateWithLifecycle()
    BackHandler(child is Page.Detail) { child = null }
    val density = LocalDensity.current
    val showDock = destination is Page.Tab && WindowInsets.ime.getBottom(density) == 0
    val backdrop = if (showDock && android.os.Build.VERSION.SDK_INT >= 31) rememberGraphicsLayer() else null
    var sourceOrigin by remember { mutableStateOf(Offset.Zero) }
    var dockHeight by remember { mutableStateOf(62.dp) }
    val clearance = if (showDock) dockHeight + 28.dp else 20.dp
    val capture = if (backdrop == null) Modifier else Modifier
        .onGloballyPositioned { sourceOrigin = it.positionInRoot() }
        .drawWithContent {
            backdrop.record { this@drawWithContent.drawContent() }
            drawLayer(backdrop)
        }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).imePadding()) {
        AnimatedContent(destination, modifier = Modifier.fillMaxSize().clipToBounds().then(capture), label = "vaultPages",
            transitionSpec = {
                val from = initialState
                val to = targetState
                val forward = if (from is Page.Tab && to is Page.Tab) to.index > from.index else to.depth > from.depth
                val sign = if (forward) 1 else -1
                (slideInHorizontally(tween(290)) { sign * it / 4 } + fadeIn(tween(230)))
                    .togetherWith(slideOutHorizontally(tween(245)) { -sign * it / 5 } + fadeOut(tween(175)))
            }, contentAlignment = Alignment.TopCenter) { page ->
            val input = if (page == destination) Modifier else Modifier
                .clearAndSetSemantics {}
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                }
            Column(Modifier.widthIn(max = 720.dp).fillMaxSize().then(input).padding(horizontal = 20.dp)) {
                when (page) {
                    is Page.Editor -> EntryEditor(model, page.entry?.id, active = page == destination, createdEntry = { id ->
                        if (page == destination) {
                            revealEntry = id
                            child = null
                        }
                    }) {
                        if (page == destination) child = if (page.fromDetail) page.entry?.let { Page.Detail(it) } else null
                    }
                    is Page.Detail -> EntryDetail(model, page.entry.id,
                        { if (page == destination) child = null },
                        { if (page == destination) child = Page.Editor(page.entry, fromDetail = true) },
                        { if (page == destination) deleting = page.entry })
                    is Page.Tab -> {
                        VaultHeader(listOf("密码库", "密码生成器", "设置")[page.index], lock)
                        when (page.index) {
                            0 -> EntryList(model, entries, listState, clearance, revealEntry, actionsForId,
                                onRevealed = { revealEntry = null }, create = { child = Page.Editor(null) }, open = { child = Page.Detail(it) }, actions = { actionsForId = it.id })
                            1 -> GeneratorPanel(model, clearance)
                            else -> SettingsPanel(model, clearance, biometric, { showExport = true }, import, verify, { showPin = true })
                        }
                    }
                }
            }
        }
        if (showDock) {
            VaultNavigation(tab, selectTab, backdrop, { sourceOrigin },
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp, vertical = 10.dp)
                    .widthIn(max = 388.dp).fillMaxWidth()
                    .onSizeChanged { dockHeight = with(density) { it.height.toDp() } })
        }
    }
    entries.firstOrNull { it.id == actionsForId }?.let { entry ->
        EntryActions(entry, dismiss = { actionsForId = null },
            copyUser = { model.copy(entry.username) }, copyPassword = { model.copyEntry(entry.id) },
            favorite = { scope.launch { model.favorite(entry.id, !entry.favorite) } },
            edit = { child = Page.Editor(entry) }, delete = { deleting = entry })
    }
    deleting?.let { entry ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("删除条目？") },
            text = { Text("将删除「${entry.title}」。此操作不能撤销。") },
            confirmButton = { TextButton(onClick = {
                model.delete(entry.id); deleting = null; child = null
            }) { Text("删除", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } })
    }
    if (showExport) BackupDialog(false, onDismiss = { showExport = false }) { pass, _ ->
        if (model.prepareExport(pass)) { showExport = false; export(); true } else false
    }
    if (importUri != null && !model.gateClosed()) BackupDialog(true, verify = model.verifyOnly, onDismiss = { model.queueImport(null) }) { pass, overwrite ->
        model.importBackup(pass, overwrite)
    }
    if (showPin) ChangePinDialog(model) { showPin = false }
}

@Composable
private fun VaultHeader(title: String, lock: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 18.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        FilledTonalIconButton(onClick = lock) { VaultIcon(Glyph.LOCK, "锁定密码库") }
    }
}

@Composable
private fun ColumnScope.EntryList(model: VaultContentViewModel, entries: List<EntrySummary>, listState: LazyListState, clearance: Dp, revealEntry: String?, actionsForId: String?, onRevealed: () -> Unit, create: () -> Unit, open: (EntrySummary) -> Unit, actions: (EntrySummary) -> Unit) {
    val query by model.search.collectAsStateWithLifecycle()
    val category by model.category.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val filtered = query.isNotEmpty() || category != null
    TextField(query, { if (it.length <= 256) model.search.value = it },
        placeholder = { Text("搜索标题、用户名或域名") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        leadingIcon = { VaultIcon(Glyph.SEARCH) },
        trailingIcon = { if (query.isNotEmpty()) IconButton({ model.search.value = "" }) { VaultIcon(Glyph.CLOSE, "清空搜索") } },
        shape = RoundedCornerShape(22.dp), colors = TextFieldDefaults.colors(
            focusedContainerColor = colors.surfaceContainer, unfocusedContainerColor = colors.surfaceContainer,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ))
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Text("${entries.size} 个条目", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
        Button(onClick = create) {
            VaultIcon(Glyph.PLUS, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("新增")
        }
    }
    val groups = if (!filtered && entries.any { it.favorite })
        entries.groupBy { if (it.favorite) "常用" else "其他账号" } else mapOf("" to entries)
    val bottomSpace = with(LocalDensity.current) { clearance.roundToPx() }
    LaunchedEffect(revealEntry, entries, filtered) {
        val id = revealEntry ?: return@LaunchedEffect
        // Room can deliver the committed row after the editor has already closed.
        var index = 1 // The first lazy item holds the category filters.
        for ((section, rows) in groups) {
            if (section.isNotEmpty()) index++
            val rowIndex = rows.indexOfFirst { it.id == id }
            if (rowIndex >= 0) {
                val layout = listState.layoutInfo
                val visible = layout.visibleItemsInfo.firstOrNull { it.key == id }
                if (visible == null || visible.offset < 0 ||
                    visible.offset + visible.size > layout.viewportEndOffset - bottomSpace) {
                    listState.scrollToItem(index + rowIndex)
                }
                onRevealed()
                break
            }
            index += rows.size
        }
    }
    LazyColumn(Modifier.weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = clearance)) {
        item(key = "entry-filters") {
            Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (listOf(null) + EntryCategory.entries).forEach { value ->
                    FilterChip(category == value, { model.category.value = value },
                        label = { Text(value?.label() ?: "全部") }, shape = CircleShape)
                }
            }
        }
        if (entries.isEmpty()) item {
            VaultPanel {
                CategoryBadge(if (filtered) Glyph.SEARCH else Glyph.VAULT)
                Text(if (filtered) "没有找到条目" else "密码库还是空的", style = MaterialTheme.typography.titleLarge)
                Text(if (filtered) "试试其他关键词或分类。" else "点击「新增」保存第一条记录。", color = colors.onSurfaceVariant)
            }
        }
        groups.forEach { (group, rows) ->
            if (group.isNotEmpty()) item(key = "section-$group") {
                Text(group, style = MaterialTheme.typography.titleMedium, color = colors.primary)
            }
            items(rows, key = { it.id }) { entry ->
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                val scale by animateFloatAsState(if (pressed) .982f else 1f, tween(115), label = "entryPress")
                val focused = actionsForId == entry.id
                Surface(modifier = Modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale }, shape = RoundedCornerShape(21.dp),
                    color = if (focused) colors.primaryContainer else colors.surfaceContainerLow,
                    border = BorderStroke(1.dp, if (focused) colors.primary else colors.outlineVariant.copy(alpha = .45f))) {
                    Row(Modifier.clip(RoundedCornerShape(21.dp)).combinedClickable(interactionSource = interaction, hapticFeedbackEnabled = true, onClickLabel = "查看条目",
                        onLongClickLabel = "条目快捷操作", onLongClick = { actions(entry) }, onClick = { open(entry) })
                        .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 5.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CategoryBadge(entry.category.glyph())
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(entry.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(entry.username.ifBlank { entry.category.label() }, style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { model.copyEntry(entry.id) }) { VaultIcon(Glyph.COPY, "复制 ${entry.title} 的密码") }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CategoryBadge(glyph: Glyph) {
    Surface(shape = RoundedCornerShape(15.dp), color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
        Box(Modifier.size(45.dp), contentAlignment = Alignment.Center) { VaultIcon(glyph, modifier = Modifier.size(22.dp)) }
    }
}

@Composable
internal fun VaultPanel(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f))) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun GeneratorPanel(model: VaultContentViewModel, clearance: Dp) {
    var options by remember { mutableStateOf(GeneratorOptions()) }
    var password by remember { mutableStateOf(model.generate(options)) }
    var generatedWith by remember { mutableStateOf(options) }
    val valid = options.uppercase || options.lowercase || options.digits || options.symbols
    val stale = generatedWith != options
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = clearance),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Surface(shape = RoundedCornerShape(28.dp), color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
            Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VaultIcon(Glyph.SPARK, modifier = Modifier.size(19.dp))
                    Text("生成结果", style = MaterialTheme.typography.titleSmall)
                }
                Text(password, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.headlineSmall)
                StrengthMeter(StrengthEvaluator.evaluate(password))
                Button(onClick = { model.copy(password) }, enabled = !stale) {
                    VaultIcon(Glyph.COPY, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("复制密码")
                }
            }
        }
        VaultPanel {
            Text("长度 · ${options.length} 位", style = MaterialTheme.typography.titleMedium)
            Slider(options.length.toFloat(), { options = options.copy(length = it.roundToInt()) },
                valueRange = 8f..64f, steps = 55)
            ToggleRow("大写字母 A–Z", options.uppercase) { options = options.copy(uppercase = it) }
            ToggleRow("小写字母 a–z", options.lowercase) { options = options.copy(lowercase = it) }
            ToggleRow("数字 0–9", options.digits) { options = options.copy(digits = it) }
            ToggleRow("特殊符号", options.symbols) { options = options.copy(symbols = it) }
        }
        Button(onClick = { password = model.generate(options); generatedWith = options }, enabled = valid,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            VaultIcon(Glyph.REFRESH, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp))
            Text("重新生成")
        }
        if (!valid) Text("请至少选择一种字符。", color = colors.error)
        else if (stale) Text("选项已修改，重新生成后即可复制。", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun StrengthMeter(strength: PasswordStrength) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(PasswordStrength.entries.size) { index ->
            Box(Modifier.weight(1f).height(5.dp).background(
                if (index <= strength.ordinal) colors.primary else colors.outlineVariant, CircleShape))
        }
    }
    Text("强度 · ${strength.label}", style = MaterialTheme.typography.labelMedium)
}

@Composable
private fun SettingsPanel(model: VaultContentViewModel, clearance: Dp, biometric: (Boolean) -> Unit,
    export: () -> Unit, import: () -> Unit, verify: () -> Unit, changePin: () -> Unit) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val enabled by model.biometric.enabled.collectAsStateWithLifecycle()
    val available = remember { model.biometric.available() }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = clearance),
        verticalArrangement = Arrangement.spacedBy(15.dp)) {
        VaultPanel {
            Text("外观", style = MaterialTheme.typography.titleLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { theme ->
                    FilterChip(settings.theme == theme, { model.theme(theme) }, label = { Text(theme.label) }, shape = CircleShape)
                }
            }
            Text("主题色", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeAccent.entries.forEach { accent ->
                    val selected = accent == settings.accent
                    Column(Modifier.width(52.dp).selectable(selected, role = Role.RadioButton,
                        onClick = { model.accent(accent) }).padding(vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(Modifier.size(36.dp), shape = CircleShape, color = accent.swatch(), contentColor = Color.White) {
                            if (selected) Box(contentAlignment = Alignment.Center) {
                                VaultIcon(Glyph.CHECK, modifier = Modifier.size(19.dp))
                            }
                        }
                        Text(accent.label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
        }
        VaultPanel {
            Text("安全", style = MaterialTheme.typography.titleLarge)
            Text("后台自动锁定", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VaultPreferences.ALLOWED_MINUTES.forEach { minutes ->
                    FilterChip(settings.lockMinutes == minutes, { model.timeout(minutes) },
                        label = { Text(if (minutes == 0) "立即" else "$minutes 分钟") }, shape = CircleShape)
                }
            }
            Text("息屏和重新启动时始终需要解锁。", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = changePin, modifier = Modifier.fillMaxWidth()) { Text("修改 PIN") }
            if (available) FilledTonalButton(onClick = { biometric(true) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (enabled) "重新启用生物识别" else "启用生物识别")
            } else Text("当前设备未配置可用的强生物识别。", style = MaterialTheme.typography.bodySmall)
            if (enabled) TextButton(onClick = { model.disableBiometric() }) { Text("关闭生物识别") }
        }
        VaultPanel {
            val changes by model.backupChanges.collectAsStateWithLifecycle()
            Text("加密备份", style = MaterialTheme.typography.titleLarge)
            Text(if (settings.lastBackup == 0L) "尚无本版本的成功备份记录" else
                "上次备份 · " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(settings.lastBackup)))
            if (settings.lastBackup > 0L) Text("自上次备份后，$changes 个条目有变更")
            Text("备份使用独立口令。导入时默认跳过重复条目。", style = MaterialTheme.typography.bodySmall)
            Button(onClick = export, modifier = Modifier.fillMaxWidth()) { Text("导出加密备份") }
            OutlinedButton(onClick = verify, modifier = Modifier.fillMaxWidth()) { Text("校验备份文件") }
            OutlinedButton(onClick = import, modifier = Modifier.fillMaxWidth()) { Text("导入加密备份") }
        }
        VaultPanel {
            val context = LocalContext.current
            Text("系统自动填充", style = MaterialTheme.typography.titleLarge)
            Text("开启后，网页按 HTTPS 域名匹配；原生应用可在条目详情中关联。")
            OutlinedButton(onClick = {
                try {
                    context.startActivity(Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE,
                        Uri.parse("package:" + context.packageName)))
                } catch (_: android.content.ActivityNotFoundException) { model.report("请在系统设置中选择自动填充服务。") }
            }) { Text("设置自动填充服务") }
        }
        Text("复制的密码将在 30 秒后尝试清除；系统限制可能导致延迟。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun ToggleRow(label: String, checked: Boolean, changed: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = changed).heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onCheckedChange = null)
    }
}

