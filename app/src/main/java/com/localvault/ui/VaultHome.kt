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
import com.localvault.data.local.WalletRow
import org.json.JSONObject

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

@Composable
fun VaultHome(
    model: VaultContentViewModel, entries: List<EntrySummary>, tab: Int, selectTab: (Int) -> Unit, lock: () -> Unit,
    biometric: (Boolean) -> Unit, export: () -> Unit, import: () -> Unit, verify: () -> Unit,
) {
    val navigation=LocalVaultNavigation.current
    val rows=LocalRows.current
    val prefs=remember(rows){rows.find{it.id=="prefs"}?.fields() ?: JSONObject()}
    val scope=rememberCoroutineScope()
    fun toggle(key:String,value:Boolean) {
        scope.launch { model.putRow(WalletRow("prefs","prefs",JSONObject(prefs.toString()).put(key,value).toString())) }
    }
    var showExport by remember { mutableStateOf(false) }
    var showPin by remember { mutableStateOf(false) }
    var icons by navigation.library
    var generator by remember { mutableStateOf(false) }
    HandleWidgetLaunch(selectTab, navigation.calendar) { generator = true }
    val importUri by model.importUri.collectAsStateWithLifecycle()
    val density=LocalDensity.current
    val showDock=WindowInsets.ime.getBottom(density)==0
    val backdrop=if(showDock)rememberGraphicsLayer() else null
    var sourceOrigin by remember { mutableStateOf(Offset.Zero) }
    var dockHeight by remember { mutableStateOf(62.dp) }
    val clearance=if(showDock)dockHeight+30.dp else 20.dp
    val capture=if(backdrop==null)Modifier else Modifier.onGloballyPositioned { sourceOrigin=it.positionInRoot() }
        .drawWithContent { backdrop.record { this@drawWithContent.drawContent() };drawLayer(backdrop) }
    val lists=navigation.lists
    val state=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).imePadding()) {
        AnimatedContent(tab,modifier=Modifier.fillMaxSize().clipToBounds().then(capture),label="vaultPages",
            transitionSpec={
                val sign=if(targetState>initialState)1 else -1
                val d=if(prefs.optBoolean("reduced"))0 else 260
                (slideInHorizontally(tween(d)){ sign*it/5 }+fadeIn(tween(d*4/5)))
                    .togetherWith(slideOutHorizontally(tween(d)){ -sign*it/6 }+fadeOut(tween(d*2/3)))
            },contentAlignment=Alignment.TopCenter) { index->
            state.SaveableStateProvider(index) {
                val block=if(index==tab)Modifier else Modifier.clearAndSetSemantics{}.pointerInput(Unit){
                    awaitPointerEventScope{while(true)awaitPointerEvent(PointerEventPass.Initial).changes.forEach{it.consume()}}
                }
                Box(Modifier.widthIn(max=720.dp).fillMaxSize().then(block)) {
                    if(index==3)Appearance(model,clearance,biometric,{showExport=true},import,verify,{showPin=true},lock,
                        {icons=true},{generator=true},prefs,::toggle,navigation.settings)
                    else Records(index,entries,lists[index],clearance,prefs,{toggle("hidden",it)},{generator=true})
                }
            }
        }
        if(backdrop!=null)VaultNavigation(tab,selectTab,model.feedback,backdrop,{sourceOrigin},
            Modifier.align(Alignment.BottomCenter).padding(horizontal=dockSideMargin,vertical=dockBottomMargin)
                .widthIn(max=388.dp).fillMaxWidth().onSizeChanged{dockHeight=with(density){it.height.toDp()}}, reduced=prefs.optBoolean("reduced"))
        VaultNoticeHost(model,clearance)
    }
    if(icons)IconLibrary({icons=false; navigation.libraryQuery.value=""})
    if(generator)SubSheet("密码生成器",{generator=false},cancel="关闭"){GeneratorPanel(model,16.dp)}
    if(showExport)BackupDialog(false,onDismiss={showExport=false}) { pass,_->
        if(model.prepareExport(pass)){showExport=false;export();true}else false
    }
    if(importUri!=null&&!model.gateClosed())BackupDialog(true,verify=model.verifyOnly,onDismiss={model.queueImport(null)}){pass,overwrite->
        model.importBackup(pass,overwrite)
    }
    if(showPin)ChangePinDialog(model){showPin=false}
}

@Composable
internal fun CategoryBadge(glyph: Glyph) {
    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
        Box(Modifier.size(45.dp), contentAlignment = Alignment.Center) { VaultIcon(glyph, modifier = Modifier.size(22.dp)) }
    }
}

@Composable
internal fun VaultPanel(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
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
        Surface(shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainer, contentColor = colors.onSurface) {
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
            PasswordLengthSlider(options.length) { options = options.copy(length = it) }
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
internal fun ToggleRow(label: String, checked: Boolean, changed: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = changed).heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        PreferenceSwitch(checked)
    }
}



