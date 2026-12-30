package com.localvault.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localvault.data.local.WalletRow
import com.localvault.domain.model.EntryCategory
import com.localvault.domain.model.EntrySummary
import com.localvault.domain.model.VaultEntry
import com.localvault.domain.model.WebAddress
import com.localvault.domain.security.GeneratorOptions
import com.localvault.domain.security.StrengthEvaluator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val purposes = listOf("个人","工作","学习","科研","游戏","家庭","备用","设备解锁")
private enum class EditPicker { CATEGORY, PURPOSE, CUSTOM, GENERATE }

/** This state only exists in the unlocked composition, never in a Bundle. */
private class AccountForm(base: VaultEntry?, val metadata: WalletRow?) {
    val id = base?.id ?: UUID.randomUUID().toString()
    val createdAt = base?.createdAt ?: System.currentTimeMillis()
    var title by mutableStateOf(base?.title.orEmpty())
    var username by mutableStateOf(base?.username.orEmpty())
    var password by mutableStateOf(base?.password?.toString(Charsets.UTF_8).orEmpty())
    var website by mutableStateOf(base?.website.orEmpty())
    var notes by mutableStateOf(base?.notes.orEmpty())
    var categories by mutableStateOf(metadata?.fields().accountCategories(base?.category ?: EntryCategory.WEBSITE))
    private val previousCategory = base?.category
    var choseCategories = base != null

    // Keep the original four-value column readable by earlier clients and backup readers.
    private val legacyCategory get() =
        previousCategory?.takeIf { old -> categories.any { it.legacy == old } }
            ?: categories.firstNotNullOfOrNull { it.legacy } ?: EntryCategory.OTHER
    var favorite by mutableStateOf(base?.favorite ?: false)
    var alias by mutableStateOf(metadata?.fields()?.optString("alias").orEmpty())
    var purpose by mutableStateOf(metadata?.fields()?.optString("purpose").orEmpty())
    var icon by mutableStateOf(metadata?.fields()?.optString("icon").orEmpty())
    var cardColor by mutableStateOf(metadata?.fields()?.optString("cardColor")?.rgbColor()?.rgb().orEmpty())
    var cardInk by mutableStateOf(metadata?.fields().cardInk())
    var touched by mutableStateOf(false)
    val isDevice get() = purpose == "设备解锁"

    fun store(draft: Boolean) = VaultEntry(id, if (draft) title else title.trim(), username,
        password.toByteArray(Charsets.UTF_8), website, notes, legacyCategory, createdAt,
        maxOf(createdAt,System.currentTimeMillis()), favorite)

    fun extras(draft: Boolean) = WalletRow(if (draft) "draft:pass" else "pass:$id", "pass",
        (metadata?.fields() ?: JSONObject()).apply {
            put("alias",alias)
            put("purpose",purpose)
            put("icon",icon)
            if (cardColor.isEmpty()) remove("cardColor") else put("cardColor",cardColor)
            putCardInk(cardInk)
            put("categories", JSONArray(categories.map { it.name }))
        }.toString())
}

@Composable
internal fun AccountEditor(entry: EntrySummary?, model: VaultContentViewModel,
                          created: (String)->Unit, close: ()->Unit) = key(entry?.id) {
    val scope = rememberCoroutineScope()
    val rows = LocalRows.current
    val adding = entry == null
    var initialDraft by remember { mutableStateOf(false) }
    var form by remember { mutableStateOf<AccountForm?>(null) }
    var busy by remember { mutableStateOf(false) }
    var prompt by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var picker by remember { mutableStateOf<EditPicker?>(null) }
    LaunchedEffect(Unit) {
        try {
            val base = if (entry == null) model.readDraft() else requireNotNull(model.get(entry.id))
            base.use {
                initialDraft = adding && it != null
                val meta = if (adding) "draft:pass" else "pass:${entry?.id}"
                form = AccountForm(it, rows.firstOrNull { row -> row.id == meta })
            }
        } catch (c: CancellationException) { throw c }
        catch (_: Exception) { model.report("无法读取账号，请重新解锁。"); close() }
    }
    val motion = remember { SheetController() }
    val f = form
    fun dismiss() {
        if (busy) return
        // Decide before the exit animation. A draft can finish loading during that animation.
        if (initialDraft || f?.touched == true) prompt = true else motion.finish(close)
    }
    fun persist(draft: Boolean) {
        if (f == null || busy) return
        if (!draft) {
            error = when {
                f.title.isBlank() -> "请填写服务名称"
                f.password.isEmpty() -> "请填写密码"
                else -> null
            }
            if (error != null) return
        }
        busy = true
        scope.launch {
            try {
                val ok = if (draft) model.keepDraft(f.store(true), f.extras(true))
                         else model.save(f.store(false), finishDraft = adding, metadata = f.extras(false))
                if (ok) {
                    prompt = false
                    motion.finish { if (adding && !draft) created(f.id) else close() }
                } else {
                    prompt = false
                    error = "保存失败，请重新尝试"
                }
            } finally { busy = false }
        }
    }
    SubSheet(if (adding) "新增密码" else "编辑密码", ::dismiss, { persist(false) }, confirmDiscard = true, controller = motion,
        done = "保存", enabled = !busy && f != null) {
        error?.let { DialogError(it) }
        if (f == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else key(f.id) {
            fun changed() { f.touched = true; error = null }
            val books = LocalBooks.current
            val icon = f.icon.ifEmpty {
                if (f.isDevice) "computer"
                else entry?.appPackage?.let { "pkg:$it" } ?: books.resolve(f.title,url=f.website)?.id.orEmpty()
            }
            Column(Modifier.fillMaxWidth().weight(1f,false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(15.dp)) {
                SubGroup {
                    SubInput("服务名称",f.title,"必填",length = 256) { f.title = it; changed() }
                    SubLine()
                    ChooseIcon(f.title,icon) { f.icon = it; changed() }
                    SubLine()
                    CardColorRow(f.cardColor,f.cardInk,f.title,icon) { color,ink ->
                        f.cardColor = color
                        f.cardInk = ink
                        changed()
                    }
                    SubLine()
                    SubSelect("分类",f.categories.categoryNames()) { picker = EditPicker.CATEGORY }
                }
                SubGroup {
                    SubInput("账号",f.username,if (f.isDevice) "可留空" else "用户名或邮箱",length = 1024) { f.username = it; changed() }
                    SubLine()
                    PasswordRow(f.password,!busy) { f.password = it; changed() }
                    if (f.password.isNotEmpty()) {
                        val strength = remember(f.password) { StrengthEvaluator.evaluate(f.password) }
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) { StrengthMeter(strength) }
                    }
                    SubLine()
                    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp),verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ picker = EditPicker.GENERATE }) {
                            VaultIcon(Glyph.SPARK,modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("生成随机密码",fontSize = 15.sp)
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton({ model.copy(f.password) },enabled = f.password.isNotEmpty()) { Text("复制") }
                    }
                }
                SubGroup {
                    SubSelect("用途",f.purpose.ifEmpty { "未设置" }) { picker = EditPicker.PURPOSE }
                    SubLine()
                    SubInput("别名", f.alias, "区分其他账号") { f.alias = it; changed() }
                    if (!f.isDevice || f.website.isNotBlank()) {
                        SubLine()
                        SubInput("网址",f.website,"可选",KeyboardType.Uri,2048) { f.website = it; changed() }
                    }
                    if (adding) {
                        SubLine()
                        SubToggle("常用账号",f.favorite) { f.favorite = it; changed() }
                    }
                }
                if (f.isDevice) Text("设备解锁密码不参与自动填充。",color = subDim,fontSize = 13.sp)
                else if (f.website.isNotBlank() && WebAddress.host(f.website,true) == null)
                    Text("此网址不能用于自动填充，请检查 HTTPS 登录地址。",color = subDim,fontSize = 13.sp)
                SubGroup { SubInput("备注",f.notes,"可选",length = 32_768,multiline = true) { f.notes = it; changed() } }
                Button({ persist(false) },Modifier.fillMaxWidth().heightIn(min = 52.dp),enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = subBlue,contentColor = androidx.compose.ui.graphics.Color.White)) {
                    Text("保存",fontSize = 17.sp,fontWeight = FontWeight.SemiBold)
                }
            }
            val back = { picker = null }
            when (picker) {
                EditPicker.CATEGORY -> AccountCategoryPicker(f.categories, back) { selected ->
                    f.choseCategories = true
                    if (selected != f.categories) { f.categories = selected; changed() }
                }
                EditPicker.PURPOSE -> SubscriptionChoice("用途",
                    listOf("" to "未设置") + purposes.map { it to it } + ("custom" to "自定义"),
                    if (f.purpose.isEmpty() || f.purpose in purposes) f.purpose else "custom",back,{ p ->
                        if (p == "custom") picker = EditPicker.CUSTOM
                        else {
                            f.purpose = p
                            if (f.isDevice && adding && !f.choseCategories && f.website.isBlank())
                                f.categories = listOf(AccountCategory.DEVICE)
                            changed(); back()
                        }
                    })
                EditPicker.CUSTOM -> {
                    var text by remember { mutableStateOf(f.purpose.takeUnless { it in purposes }.orEmpty()) }
                    SubSheet("自定义用途",back,{ f.purpose = text.trim(); changed(); back() },enabled = text.isNotBlank(),finishOnOk = true) {
                        SubGroup { SubInput("用途",text,"自定义名称",length = 48) { text = it } }
                    }
                }
                EditPicker.GENERATE -> AccountGenerator(model,back) { f.password = it; changed(); back() }
                null -> Unit
            }
        }
    }
    if (prompt) VaultDialog(
        title = if (adding) "保留这份草稿？" else "放弃本次修改？",
        glyph = Glyph.EDIT, dismiss = { prompt = false }, busy = busy,
        secondary = DialogAction("继续编辑") { prompt = false },
        extra = if (!adding) null else DialogAction("放弃草稿",destructive = true) {
            if (!initialDraft) { prompt=false; motion.finish(close) }
            else {
                busy = true
                scope.launch {
                    if (model.clearDraft()) motion.finish(close) else error = "草稿清除失败，请重试。"
                    prompt = false; busy = false
                }
            }
        },
        confirm = if (adding) DialogAction("保存草稿") { persist(true) }
                  else DialogAction("放弃修改",destructive = true) { prompt=false; motion.finish(close) }
    )
}

@Composable
private fun PasswordRow(value: String, enabled: Boolean, change: (String)->Unit) {
    var visible by remember { mutableStateOf(false) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_PAUSE) { visible = false }
    Row(Modifier.fillMaxWidth().heightIn(min=52.dp).padding(start=16.dp,end=5.dp),
        horizontalArrangement=Arrangement.spacedBy(10.dp), verticalAlignment=Alignment.CenterVertically) {
        Text("密码",fontSize=16.sp)
        BasicTextField(value,{ next ->
            val bytes = next.toByteArray(Charsets.UTF_8)
            try { if (bytes.size <= 16_384) change(next) } finally { bytes.fill(0) }
        }, Modifier.weight(1f).semantics { contentDescription = "密码" }.padding(vertical=14.dp),
            enabled=enabled,singleLine=true,
            textStyle=TextStyle(fontSize=16.sp,color=MaterialTheme.colorScheme.onSurface,
                textAlign=TextAlign.End,fontFamily=FontFamily.Monospace),
            visualTransformation=if(visible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password,autoCorrectEnabled=false),
            cursorBrush=SolidColor(subBlue),
            decorationBox={ field ->
                Box(contentAlignment=Alignment.CenterEnd) {
                    if(value.isEmpty()) Text("必填",fontSize=15.sp,color=subDim)
                    field()
                }
            })
        IconButton({visible=!visible},enabled=enabled) {
            CompositionLocalProvider(LocalContentColor provides subBlue) {
                VaultIcon(if(visible)Glyph.HIDE else Glyph.EYE,if(visible)"隐藏密码" else "显示密码")
            }
        }
    }
}

@Composable
private fun AccountGenerator(model: VaultContentViewModel, close: () -> Unit, use: (String)->Unit) {
    var options by remember { mutableStateOf(GeneratorOptions()) }
    val valid = options.uppercase || options.lowercase || options.symbols || options.digits
    var revision by remember { mutableIntStateOf(0) }
    val word = remember(options, revision) { if (valid) model.generate(options) else "" }
    SubSheet("密码生成器", close, { if (valid) use(word) }, done = "使用",enabled = valid,finishOnOk = true) {
        Column(Modifier.fillMaxWidth().weight(1f,false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(15.dp)) {
            SubGroup {
                Column(Modifier.padding(16.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (valid) {
                        Text(word,fontFamily=FontFamily.Monospace,fontSize=21.sp)
                        StrengthMeter(StrengthEvaluator.evaluate(word))
                    } else Text("请至少选择一种字符",color=MaterialTheme.colorScheme.error)
                }
                SubLine()
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                    TextButton({revision++},enabled=valid) { Text("重新生成") }
                    TextButton({model.copy(word)},enabled=valid) { Text("复制密码") }
                }
            }
            SubGroup {
                Box(Modifier.padding(horizontal=16.dp,vertical=12.dp)) {
                    PasswordLengthSlider(options.length) { options=options.copy(length=it) }
                }
                SubLine()
                SubToggle("大写字母",options.uppercase) { options=options.copy(uppercase=it) }
                SubLine()
                SubToggle("小写字母",options.lowercase) { options=options.copy(lowercase=it) }
                SubLine()
                SubToggle("数字",options.digits) { options=options.copy(digits=it) }
                SubLine()
                SubToggle("特殊符号",options.symbols) { options=options.copy(symbols=it) }
            }
        }
    }
}

