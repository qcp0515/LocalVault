package com.localvault.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localvault.data.autofill.InstalledApp
import com.localvault.data.local.WalletRow
import com.localvault.domain.model.EntrySummary
import com.localvault.domain.model.VaultEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class AccountAction { BIND_APP, SUBSCRIPTIONS, DELETE }

@Composable
internal fun AccountDetails(entry: EntrySummary, model: VaultContentViewModel, close: ()->Unit) = key(entry.id) {
    val scope = rememberCoroutineScope()
    val rows = LocalRows.current
    val fields = remember(rows) { rows.find { it.id=="pass:${entry.id}" }?.fields() }
    val purpose = fields?.optString("purpose").orEmpty()
    val alias = fields?.optString("alias").orEmpty()
    val linked = remember(rows) {
        rows.filter { it.kind=="sub" && !it.id.startsWith("draft:") && it.fields().optString("account")==entry.id }
    }
    val hidden = remember(rows) { rows.find { it.id=="prefs" }?.fields()?.optBoolean("hidden",true) ?: true }
    val preview = LocalWalletPreview.current
    var showName by remember(hidden,entry.updatedAt,preview) { mutableStateOf(!hidden) }
    var showPassword by remember(entry.updatedAt,preview) { mutableStateOf(false) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_PAUSE) {
        showPassword = false
        if (hidden) showName = false
    }
    var action by remember { mutableStateOf<AccountAction?>(null) }
    var changing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var record by remember(entry.updatedAt) { mutableStateOf<VaultEntry?>(null) }
    if (!preview) LaunchedEffect(entry.updatedAt) {
        if (record != null) return@LaunchedEffect
        try {
            record = requireNotNull(model.get(entry.id))
        } catch (cancelled:CancellationException) { throw cancelled }
        catch (_:Exception) { error="无法读取账号，请重新解锁。" }
    }
    DisposableEffect(entry.updatedAt) { onDispose { record?.close() } }

    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        error?.let { DialogError(it) }
        val r=record
        if (error != null && r == null) return@Column
        // The summary supplies the same layout while dragging and while the
        // committed entry loads. Its password never enters the summary.
        val username = r?.username ?: entry.username
        val website = r?.website ?: entry.website
        SubGroup {
            if (username.isNotEmpty()) {
                SecretValue("账号",if (showName) username else "••••••",showName,
                    { showName=!showName },{ model.copyAccount(username) })
                SubLine()
            }
            SecretValue("密码",if(showPassword && r != null) r.password.toString(Charsets.UTF_8) else "••••••••••••",showPassword,
                { showPassword=!showPassword },{ model.copyEntry(entry.id) }, enabled = r != null)
            SubLine()
            SubSelect("分类",fields.accountCategories(entry.category).categoryNames())
            if (purpose.isNotEmpty()) { SubLine(); SubSelect("用途",purpose) }
            if (alias.isNotEmpty()) { SubLine(); SubSelect("别名",alias) }
            if (website.isNotEmpty()) { SubLine(); SubSelect("网址",website) }
            if (r != null && r.notes.isNotEmpty()) { SubLine(); SubSelect("备注",r.notes) }
        }
        SubGroup {
            SubToggle("常用账号",entry.favorite,!changing) { value ->
                changing=true
                scope.launch {
                    try { if (!model.favorite(entry.id,value)) error="常用状态未保存" }
                    finally { changing=false }
                }
            }
            if(purpose!="设备解锁" || entry.appPackage!=null) {
                SubLine()
                SubSelect(if(purpose=="设备解锁")"已暂停自动填充" else "关联应用",entry.appPackage ?: "未关联") {
                    action=AccountAction.BIND_APP
                }
            }
            SubLine()
            SubSelect("关联订阅",when(linked.size) {
                0->"未关联"
                1->linked.first().fields().optString("title")
                else->"${linked.size} 项"
            }) { action=AccountAction.SUBSCRIPTIONS }
        }
        SubGroup {
            TextButton({action=AccountAction.DELETE},Modifier.fillMaxWidth().heightIn(min=52.dp)) {
                Text("删除密码",fontSize=16.sp,color=MaterialTheme.colorScheme.error)
            }
        }
    }
    val dismiss={action=null}
    when(action) {
        AccountAction.DELETE -> VaultDialog(
            title="删除「${entry.title}」？",glyph=Glyph.TRASH,description=if(linked.isEmpty()) "删除后无法恢复。"
                else "此账号与密码将永久删除，关联的订阅会保留。",
            dismiss=dismiss,confirm=DialogAction("删除",destructive=true) {
                model.delete(entry.id)
                close()
            }
        )
        AccountAction.BIND_APP -> BindApplication(entry,model,purpose=="设备解锁",dismiss)
        AccountAction.SUBSCRIPTIONS -> LinkSubscriptions(entry,model,dismiss)
        null -> Unit
    }
}

@Composable
private fun SecretValue(label:String, text:String, shown:Boolean, reveal:()->Unit, copy:()->Unit, enabled:Boolean = true) {
    Row(Modifier.fillMaxWidth().heightIn(min=54.dp).padding(start=16.dp,end=4.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text(label,fontSize=16.sp)
        Spacer(Modifier.width(12.dp))
        Text(text,Modifier.weight(1f).padding(vertical=12.dp),
            fontFamily=if(label=="密码")FontFamily.Monospace else FontFamily.Default,
            fontSize=15.sp,color=if(shown) MaterialTheme.colorScheme.onSurface else subDim)
        CompositionLocalProvider(LocalContentColor provides subBlue) {
            IconButton(reveal,enabled=enabled) { VaultIcon(if(shown)Glyph.HIDE else Glyph.EYE,(if(shown)"隐藏" else "显示")+label) }
            IconButton(copy,enabled=enabled) { VaultIcon(Glyph.COPY,"复制"+label,Modifier.size(21.dp)) }
        }
    }
}

@Composable
private fun BindApplication(entry:EntrySummary, model:VaultContentViewModel,device:Boolean,close:()->Unit) {
    var apps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<InstalledApp?>(null) }
    val scope=rememberCoroutineScope()
    LaunchedEffect(Unit) {
        if (!device) {
            try { apps=model.fillAccounts.installed() }
            catch(c:CancellationException) { throw c }
            catch(_:Exception) { error="无法读取应用列表。"; apps=emptyList() }
        }
    }
    fun bind(pkg:String?) {
        if (busy) return
        busy=true
        scope.launch {
            try {
                model.fillAccounts.bind(entry.id,pkg)
                close()
            } catch(c:CancellationException) { throw c }
            catch(_:Exception) { error="关联失败，请重试。"; confirm=null }
            finally { busy=false }
        }
    }
    val results=remember(query,apps) {
        val text=query.trim()
        apps?.filter { it.label.contains(text,true) || it.pkg.contains(text,true) }
    }
    SubSheet("关联应用",{if(!busy)close()},confirmDiscard=busy) {
        error?.let { DialogError(it) }
        if(entry.appPackage!=null) {
            SubGroup {
                SubSelect("已关联",entry.appPackage)
                SubLine()
                TextButton({bind(null)},Modifier.fillMaxWidth(),enabled=!busy){ Text("取消关联") }
            }
            Spacer(Modifier.height(12.dp))
        }
        if(!device) {
            SubGroup { SubInput("",query,"搜索应用或包名"){query=it} }
            Spacer(Modifier.height(12.dp))
            if(results==null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if(results.isEmpty()) Text("没有匹配的应用",Modifier.padding(16.dp),color=subDim)
            else LazyColumn(Modifier.weight(1f,false).heightIn(max=470.dp).clip(MaterialTheme.shapes.medium)) {
                items(results,key={it.pkg}) { app ->
                    SubGroup {
                        Row(Modifier.fillMaxWidth().clickable(enabled=!busy) { confirm=app }.padding(12.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            ServiceLogo(app.label,"pkg:"+app.pkg,Modifier.size(37.dp))
                            Column(Modifier.weight(1f)) {
                                Text(app.label,fontWeight=FontWeight.Medium)
                                Text(app.pkg,color=subDim,fontSize=12.sp)
                            }
                            if(entry.appPackage==app.pkg) VaultIcon(Glyph.CHECK,"已关联")
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
    confirm?.let { app ->
        VaultDialog(title="允许向「${app.label}」自动填充？",glyph=Glyph.PHONE,busy=busy,
            description=app.pkg + if(entry.appPackage!=null && entry.appPackage!=app.pkg) "\n将替换原关联应用。" else "",
            dismiss={confirm=null},confirm=DialogAction("关联"){bind(app.pkg)})
    }
}

@Composable
private fun LinkSubscriptions(entry:EntrySummary,model:VaultContentViewModel,close:()->Unit) {
    val rows=LocalRows.current
    val subs=remember(rows) {
        rows.filter { it.kind=="sub" && !it.id.startsWith("draft:") }.sortedBy { it.fields().optString("title") }
    }
    val ids=remember(subs) { subs.filter{it.fields().optString("account")==entry.id}.map{it.id}.toSet() }
    var selected by remember { mutableStateOf(ids) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    SubSheet("关联订阅",{if(!busy) close()},ok={
        val updates=subs.filter { (it.id in selected)!=(it.id in ids) }.map { row ->
            row.changed { put("account",if(row.id in selected)entry.id else "") }
        }
        if(updates.isEmpty()) close() else {
            busy=true
            scope.launch {
                if(model.putRows(updates)) close() else error=true
                busy=false
            }
        }
    },enabled=!busy,confirmDiscard=busy) {
        if(error) DialogError("保存失败，请重试。")
        if(subs.isEmpty()) Text("暂无订阅",Modifier.padding(18.dp),color=subDim)
        else LazyColumn(Modifier.weight(1f,false).heightIn(max=510.dp)) {
            items(subs,key={it.id}) { row ->
                val j=row.fields()
                val bound=j.optString("account")
                val other=bound.isNotEmpty() && bound!=entry.id
                val checked=row.id in selected
                SubGroup {
                    Row(Modifier.fillMaxWidth().clickable(enabled=!busy&&!other) {
                        selected=if(checked)selected-row.id else selected+row.id
                    }.padding(13.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
                        ServiceLogo(j.optString("title"),j.optString("icon"),Modifier.size(34.dp))
                        Text(j.optString("title"),Modifier.weight(1f),maxLines=2,overflow=TextOverflow.Ellipsis)
                        if(checked) CompositionLocalProvider(LocalContentColor provides subBlue) { VaultIcon(Glyph.CHECK,"已选") }
                        if(other) Text("已关联其他账号",color=subDim,fontSize=12.sp)
                    }
                }
                Spacer(Modifier.height(5.dp))
            }
        }
    }
}

