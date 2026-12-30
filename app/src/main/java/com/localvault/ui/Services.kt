package com.localvault.ui

import androidx.compose.runtime.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localvault.data.local.WalletRow
import com.localvault.ui.theme.ContinuousCorners
import kotlinx.coroutines.*
import org.json.JSONObject
import org.json.JSONArray
import androidx.compose.ui.graphics.*
import androidx.core.graphics.drawable.toBitmap
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.text.Normalizer
import java.util.UUID
import com.localvault.domain.model.WebAddress

internal fun WalletRow.fields() = JSONObject(content)
internal fun WalletRow.changed(edit:JSONObject.()->Unit) = copy(content=fields().apply(edit).toString())
internal val LocalRows = compositionLocalOf<List<WalletRow>> { emptyList() }
internal val LocalContent = staticCompositionLocalOf<VaultContentViewModel> { error("No session") }
internal val LocalBooks = compositionLocalOf { Catalog(emptyList()) }
internal fun normalized(s:String) = Normalizer.normalize(s,Normalizer.Form.NFKC).lowercase().filter(Char::isLetterOrDigit)

private const val OVERRIDE = "icon:builtin:"

internal class Service(
    val id:String, val title:String, val aliases:String, val color:Color,
    val asset:String?=null, val file:String?=null, val rowId:String?=null,
    val ink:Color?=null,
) {
    val labels = listOf(title)+aliases.split('|').filter(String::isNotBlank)
    val keys = labels.map(::normalized).filter(String::isNotEmpty)
}
internal class Catalog(val items:List<Service>) {
    private val byKey = items.associateBy { it.id }
    private val exact = items.flatMap { s -> s.keys.map { it to s } }.asReversed().toMap()
    private val hosts = items.flatMap { s -> s.labels.filter { '.' in it }.map { it.lowercase() to s } }.asReversed().toMap()
    private val fragments = exact.entries.filter { (key,_) -> key.length>=4 || key.length>=2 && key.any { it.code>127 } }
        .sortedByDescending { it.key.length }
    fun resolve(title:String,icon:String="",url:String=""):Service? {
        byKey[icon]?.let { return it }
        if(icon=="-") return null
        InitialColors.parse(icon)?.let { return Service(icon, "", "", it.paper, ink = it.ink) }
        if(url.isNotBlank()) hosts[WebAddress.host(url)]?.let { return it }
        if(title.contains('.') || title.contains("://")) hosts[WebAddress.host(title)]?.let { return it }
        val q=normalized(title)
        exact[q]?.let { return it }
        val first=fragments.firstOrNull { it.key in q } ?: return null
        if(fragments.any { it.value!=first.value && it.key !in first.key && it.key in q }) return null
        return first.value
    }
}
// Only immutable APK resources may be cached outside the unlocked session.
@Volatile private var baseCatalog:List<Service>?=null
private val packagedImages = android.util.LruCache<String,Bitmap>(48)

private fun mergeCatalog(base:List<Service>, rows:List<WalletRow>):Catalog {
    val bundled = base.associateBy { it.id }
    val local = rows.map { row ->
        val data = row.fields()
        val id = row.id.removePrefix(OVERRIDE)
        val original = bundled[id]
        val file = data.optJSONArray("files")?.optString(0)?.takeIf { it.isNotEmpty() }
        Service(id, data.optString("title"), data.optString("aliases"),
            if (file == null && original != null) original.color else Color(data.optInt("color",0xFF4268C0.toInt())),
            asset = original?.asset, file = file, rowId = row.id)
    }
    val overrides = local.associateBy { it.id }
    // Existing records always reference the stable service ID, even after edit or reset.
    return Catalog((local.filter { it.id !in bundled } + base.map { overrides[it.id] ?: it }).distinctBy { it.id })
}

@Composable
internal fun WithServices(rows:List<WalletRow>,model:VaultContentViewModel,body:@Composable ()->Unit) {
    val context=LocalContext.current
    val custom=remember(rows){ rows.filter { it.kind=="icon" } }
    val initial = remember { mergeCatalog(baseCatalog.orEmpty(),custom) }
    val catalog by produceState(initial,custom) {
        value=withContext(Dispatchers.IO) {
            val base=baseCatalog ?: run {
                val list=JSONArray(context.assets.open("brands.json").bufferedReader().use { it.readText() })
                List(list.length()){i-> val j=list.getJSONObject(i)
                    Service(j.getString("id"),j.getString("title"),j.optString("aliases"),
                        Color(android.graphics.Color.parseColor("#"+j.getString("color"))),
                        asset = j.optString("asset").takeIf { it.isNotBlank() })
                }.also { baseCatalog=it }
            }
            mergeCatalog(base,custom)
        }
    }
    CompositionLocalProvider(LocalBooks provides catalog,LocalContent provides model,LocalRows provides rows,content=body)
}
internal fun sampledColor(b:Bitmap):Color {
    val v=FloatArray(3)
    val votes=IntArray(36)
    for(y in 0 until b.height step maxOf(1,b.height/40)) for(x in 0 until b.width step maxOf(1,b.width/40)) {
        val c=b.getPixel(x,y)
        if(android.graphics.Color.alpha(c)<120)continue
        android.graphics.Color.colorToHSV(c,v)
        if(v[1]>.22 && v[2]>.24) votes[(v[0]/10).toInt().coerceIn(0,35)]++
    }
    val best=votes.indices.maxBy { votes[it] }
    return if(votes[best]<3)Color(0xFF404657) else Color.hsv(best*10f+5f,.74f,.72f)
}
private suspend fun customImage(model:VaultContentViewModel, file:String):Bitmap? {
    // The picker produces a small PNG. Do not allow a document-sized attachment
    // from a malformed backup to be buffered as an icon.
    val data = object : ByteArrayOutputStream() {
        override fun write(bytes:ByteArray, offset:Int, length:Int) {
            require(size() + length <= 2 * 1024 * 1024)
            super.write(bytes,offset,length)
        }
    }
    if (!model.readFile(file,data)) return null
    val bytes = data.toByteArray()
    return try {
        val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true }
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
        if(opts.outWidth in 1..512 && opts.outHeight in 1..512) BitmapFactory.decodeByteArray(bytes,0,bytes.size) else null
    } finally { bytes.fill(0) }
}

@Composable
internal fun ServiceLogo(title:String,icon:String,modifier:Modifier) {
    val books = LocalBooks.current
    val s = remember(books,title,icon) { books.resolve(title,icon) }
    val context = LocalContext.current
    val file = s?.file
    val model = if (file != null) LocalContent.current else null
    val pkg = icon.takeIf { it.startsWith("pkg:") }?.removePrefix("pkg:")
    val asset = s?.asset
    val bitmap by key(pkg,file,asset) {
        val initial = if(pkg==null && file==null && asset!=null) packagedImages.get(asset) else null
        produceState<Bitmap?>(initial) {
            if(initial == null) value=withContext(Dispatchers.IO) {
                val installed = pkg?.let { runCatching { context.packageManager.getApplicationIcon(it).toBitmap(144,144) }.getOrNull() }
                installed ?: (if (model != null && file != null) customImage(model,file) else null)
                    ?: asset?.let { path ->
                        packagedImages.get(path) ?: runCatching { context.assets.open(path).use { stream ->
                            val options = BitmapFactory.Options().apply { if (path=="sakuracat.png") inSampleSize=4 }
                            BitmapFactory.decodeStream(stream,null,options)?.also { packagedImages.put(path,it) }
                        } }.getOrNull()
                    }
            }
        }
    }
    val paper = if(bitmap!=null || asset!=null || file!=null || pkg!=null) Color.White else s?.color ?: Color(0xFF4778C8)
    Box(modifier.clip(ContinuousCorners(10.dp)).background(paper),contentAlignment=Alignment.Center) {
        val image = bitmap
        when {
            image!=null -> Image(image.asImageBitmap(),title,Modifier.fillMaxSize())
            s?.id=="computer" || s?.id=="phone" -> CompositionLocalProvider(LocalContentColor provides Color.White) {
                VaultIcon(if(s?.id=="computer")Glyph.DESKTOP else Glyph.PHONE,title,Modifier.fillMaxSize(.66f))
            }
            else -> Text(remember(title) { firstLetter(title) },maxLines=1,
                color=s?.ink ?: if(paper.luminance()>.55f)Color.Black else Color.White,
                fontSize=15.sp,lineHeight=17.sp,fontWeight=FontWeight.Bold)
        }
    }
}
@Composable
internal fun ChooseIcon(title:String,icon:String,set:(String)->Unit) {
    var shown by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable { shown=true }.padding(horizontal=16.dp,vertical=9.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text("图标",Modifier.weight(1f))
        ServiceLogo(title,icon,Modifier.size(35.dp))
        Text("  ›",color=subDim,fontSize=22.sp)
    }
    if(shown)IconLibrary({shown=false},title=title,icon=icon) { set(it);shown=false }
}
@Composable
internal fun IconLibrary(close:()->Unit, title:String="", icon:String="", appsOnly:Boolean=false, pick:((String)->Unit)?=null) {
    val books = LocalBooks.current
    val model = LocalContent.current
    val navigation = LocalVaultNavigation.current
    var query by if(pick == null) navigation.libraryQuery else remember { mutableStateOf("") }
    var customOnly by if(pick == null) navigation.customOnly else remember { mutableStateOf(false) }
    var apps by remember { mutableStateOf(appsOnly) }
    var initial by remember { mutableStateOf(InitialColors.parse(icon) != null && !appsOnly) }
    var colors by remember { mutableStateOf(InitialColors.parse(icon) ?: InitialColors.default) }
    val listState = if(pick == null && !apps) navigation.libraryList else rememberLazyListState()
    var edit by remember { mutableStateOf<WalletRow?>(null) }
    val rows = LocalRows.current
    val local = remember(rows) { rows.filter { it.kind == "icon" } }
    // History only exists while its source records exist. Don't cache package choices outside this vault.
    val uses by produceState<Map<String,Int>>(emptyMap(), rows) {
        value = withContext(Dispatchers.Default) {
            rows.asSequence().filter { it.kind=="pass" || it.kind=="sub" }
                .map { it.fields().optString("icon") }
                .filter { it.isNotBlank() }
                .groupingBy { it }.eachCount()
        }
    }
    val used = remember(uses) {
        uses.entries.sortedByDescending { it.value }.mapNotNull { InitialColors.parse(it.key) }.distinct().take(24)
    }
    val installed by produceState<List<Service>?>(null, apps) {
        if (apps && value == null) {
            value = try {
                withContext(Dispatchers.IO) {
                    model.fillAccounts.installed(includeBrowsers=true).map { Service("pkg:"+it.pkg,it.label,it.pkg,Color.Gray) }
                }
            } catch (c:CancellationException) { throw c }
              catch (_:Exception) { emptyList() }
        }
    }
    val files = LocalTransfer.current
    val list = remember(books,query,apps,installed,customOnly,uses) {
        val all = if(apps) installed.orEmpty() else books.items.filter { !customOnly || it.rowId != null }
        val q = normalized(query)
        all.filter { s -> s.keys.any { q in it } }.sortedWith(
            compareByDescending<Service> { q in it.keys }.thenByDescending { uses[it.id] ?: 0 })
    }
    val returning = remember { files.state.result?.first == "icon" }
    val ok: (() -> Unit)? = when {
        appsOnly -> null
        pick == null -> ({ files.image(null) })
        initial -> ({ pick(colors.key) })
        else -> ({ pick("") })
    }
    SubSheet(if (appsOnly) "本机应用" else "图标库",close,cancel=if (appsOnly) "取消" else "关闭",
        instant=returning,finishOnOk=pick!=null,ok=ok,done=if(pick==null)"添加" else if(initial)"完成" else "自动") {
        val finish = LocalSheetFinish.current
        if (!initial) SubGroup {
            SubInput("",query,if(apps)"搜索应用或包名" else "搜索名称或别名") {
                if (query != it) {
                    query = it
                    listState.requestScrollToItem(0)
                }
            }
        }
        if (!appsOnly) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement=Arrangement.SpaceBetween) {
            @Composable fun Tab(label:String, active:Boolean, action:()->Unit) {
                TextButton(action,Modifier.semantics { selected=active },
                    contentPadding=PaddingValues(horizontal=6.dp,vertical=8.dp)) {
                    Text(label,color=if(active)subBlue else MaterialTheme.colorScheme.onSurface,fontSize=14.sp)
                }
            }
            Tab("全部 (${books.items.size})",!apps&&!customOnly&&!initial){apps=false;customOnly=false;initial=false}
            Tab("自定义",customOnly){apps=false;customOnly=true;initial=false}
            Tab("本机应用",apps){apps=true;customOnly=false;initial=false}
            if(pick!=null)Tab("首字",initial){apps=false;customOnly=false;initial=true}
        } else Spacer(Modifier.height(12.dp))
        val contentSize = Modifier.weight(1f,false).heightIn(min=130.dp,max=555.dp)
        if (initial) {
            InitialEditor(title,colors,used,{colors=it},contentSize)
        } else LazyColumn(contentSize.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(subPanel),state=listState) {
            if (list.isEmpty()) item {
                val message = when {
                    apps && installed == null -> "正在读取应用…"
                    customOnly && local.isEmpty() && pick!=null -> "在设置的图标库中添加或修改图标后，会显示在这里。"
                    customOnly && local.isEmpty() -> "点右上角添加图片，或在「全部」中修改内置图标。"
                    apps -> "没有匹配的应用"
                    else -> "没有匹配的图标"
                }
                Text(message,Modifier.padding(20.dp),color=subDim)
            }
            items(list,key={it.id}){s->
                Row(Modifier.fillMaxWidth().clickable {
                    if(pick!=null)finish {pick(s.id)}
                    else if(apps)files.app(s.id.removePrefix("pkg:"),s.title)
                    else edit=local.find{it.id==s.rowId}
                        ?: WalletRow(OVERRIDE+s.id,"icon",JSONObject().put("title",s.title)
                            .put("aliases",s.aliases).toString())
                }.padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                    ServiceLogo(s.title,s.id,Modifier.size(38.dp));Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)){
                        Text(s.title,fontWeight=FontWeight.Medium)
                        if(s.aliases.isNotEmpty())Text(s.aliases.replace("|"," · "),color=subDim,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    if(s.rowId?.startsWith(OVERRIDE)==true) Text("已修改",fontSize=12.sp,color=subDim)
                    if(s.id in uses && s.rowId?.startsWith(OVERRIDE)!=true) Text("用过",fontSize=12.sp,color=subDim)
                    if(pick==null && !apps) Text("  ›",color=subDim,fontSize=22.sp)
                };SubLine()
            }
        }
    }
    edit?.let { row->IconEdit(row,null){edit=null} }
}
@Composable
internal fun IconEdit(row:WalletRow,image:Bitmap?,close:()->Unit) {
    val model=LocalContent.current
    val context=LocalContext.current
    val data=remember(row){row.fields()}
    val files = LocalTransfer.current
    val motion = remember { SheetController() }
    val builtin = row.id.startsWith(OVERRIDE)
    val stored = LocalRows.current.firstOrNull { it.kind=="icon" && it.id==row.id }
    var name by remember(row){ mutableStateOf(data.optString("title")) }
    var aliases by remember(row){ mutableStateOf(data.optString("aliases").replace("|","，")) }
    var delete by remember{ mutableStateOf(false) }
    var busy by remember{ mutableStateOf(false) }
    var choosingApp by remember { mutableStateOf(false) }
    var preview by remember(row,image) { mutableStateOf(image) }
    var error by remember { mutableStateOf<String?>(null) }
    val blocked = busy || files.state.picking
    val scope=rememberCoroutineScope()
    fun edited() = row.changed {
        put("title",name.trim())
        put("aliases",aliases.split('，',',','|','、',';','；').map { it.trim() }
            .filter(String::isNotBlank).distinct().joinToString("|"))
    }
    fun save() {
        if (blocked || name.isBlank()) return
        val selected = preview
        val editedRow = edited()
        error=null
        busy=true
        scope.launch {
            try {
                val file=selected?.let { UUID.randomUUID().toString() }
                val updated=if (selected!=null && file!=null) {
                    val ready=withContext(Dispatchers.IO){
                        val bytes=ByteArrayOutputStream()
                        if (!selected.compress(Bitmap.CompressFormat.PNG,100,bytes)) false else {
                            val png = bytes.toByteArray()
                            try { model.storeFile(file,png.inputStream()) } finally { png.fill(0) }
                        }
                    }
                    if(!ready) {
                        error="无法保存图标，请检查可用空间。"
                        return@launch
                    }
                    editedRow.changed {
                        put("color",sampledColor(selected).toArgb())
                        put("files",JSONArray().put(file))
                    }
                } else editedRow
                if(model.putRow(updated)) motion.finish(close)
                else {
                    error="图标保存失败，请重试。"
                    if(file!=null) model.discardFile(file)
                }
            } finally { busy=false }
        }
    }
    SubSheet(if(builtin)"编辑内置图标" else if(stored==null)"添加图标" else "编辑图标",
        {if(!blocked)close()},ok=::save,done="保存",enabled=name.isNotBlank()&&!blocked,controller=motion,confirmDiscard=blocked) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment=Alignment.CenterHorizontally){
            Spacer(Modifier.height(10.dp))
            val selected = preview
            if(selected!=null) Image(selected.asImageBitmap(),null,Modifier.size(68.dp).clip(MaterialTheme.shapes.medium).background(Color.White))
            else ServiceLogo(name,row.id.removePrefix(OVERRIDE),Modifier.size(68.dp))
            Row(verticalAlignment=Alignment.CenterVertically) {
                if (selected !== image) TextButton(enabled=!blocked,onClick={preview=image;error=null}) {
                    Text("撤销更换", color=subBlue)
                } else if(image==null) TextButton(enabled=!blocked,onClick={
                    files.image(edited(),close)
                }) { Text("更换图片",color=subBlue) }
                TextButton(enabled=!blocked,onClick={choosingApp=true}) { Text("选本机应用",color=subBlue) }
            }
            error?.let { DialogError(it) }
            SubGroup {
                SubInput("名称",name,"服务名"){name=it}
                SubLine()
                SubInput("别名",aliases,"用逗号分隔",length=512,multiline=true){aliases=it}
            }
            if(stored!=null) TextButton(enabled=!blocked,onClick={delete=true}) {
                Text(if(builtin)"恢复内置图标" else "删除图标",
                    color=if(builtin)subBlue else MaterialTheme.colorScheme.error)
            }
        }
    }
    if (choosingApp) IconLibrary({ choosingApp=false },appsOnly=true) { key ->
        choosingApp=false
        busy=true
        error=null
        scope.launch {
            try {
                preview=withContext(Dispatchers.IO) { appIcon(context,key.removePrefix("pkg:")) }
            } catch (c:CancellationException) { throw c }
              catch (_:Exception) { error="无法读取这个应用的图标，请重新选择。" }
              finally { busy=false }
        }
    }
    if(delete)VaultDialog(if(builtin)"恢复内置图标？" else "删除图标？",
        glyph=if(builtin)Glyph.REFRESH else Glyph.TRASH,
        description=if(builtin)"将移除自定义图片、名称和别名，恢复内置版本。" else "已使用此图标的记录将恢复自动匹配。",
        dismiss={delete=false},confirm=DialogAction(if(builtin)"恢复" else "删除",destructive=true){
            delete=false
            busy=true
            scope.launch {
                try { if(model.removeRow(row.id))motion.finish(close) } finally { busy=false }
            }
        })
}

