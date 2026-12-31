package com.localvault.ui

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localvault.data.local.WalletRow
import com.localvault.ui.theme.ContinuousCorners
import kotlinx.coroutines.*
import org.json.JSONObject
import org.json.JSONArray
import java.util.UUID
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toBitmap
import com.localvault.domain.model.EntrySummary
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private class Record(val card:WalletCard,val row:WalletRow,val pin:Boolean,val order:Int,
    val icon:String,val hint:String,val side:String,val detail:String,val filter:Int,
    val haystack:String,val urgent:Boolean=false,val archived:Boolean=false,val account:EntrySummary?=null) {
    val id get()=card.id
}
private fun String.masked():String = when {
    isBlank()->"未设置账号"
    length<4->"••••"
    '@' in this->take(1)+"•••@"+substringAfter('@')
    else->take(2)+"•••"+takeLast(2)
}
private fun dueText(days:Long,verb:String)=when{
    days==0L->"今天"+verb
    days<0->"已过期"
    days==1L->"明天"+verb
    else->days.toString()+" 天后"+verb
}
private fun collectRecords(tab:Int,accounts:List<EntrySummary>,rows:List<WalletRow>,hidden:Boolean,books:Catalog,today:LocalDate,colors:Map<String,Color>):List<Record>{
    if(tab==0){
        val meta=rows.filter{it.kind=="pass"}.associateBy{it.id}
        return accounts.map { e->
            val row=meta["pass:"+e.id] ?: WalletRow("pass:"+e.id,"pass","{}")
            val j=row.fields()
            val icon=j.optString("icon").ifBlank { if(j.optString("purpose")=="设备解锁") "computer" else e.appPackage?.let{"pkg:"+it} ?: books.resolve(e.title,"",e.website)?.id.orEmpty() }
            val alias=j.optString("alias")
            val categories=j.accountCategories(e.category)
            val names=categories.categoryNames()
            val purpose=j.optString("purpose").ifBlank{names}
            val who=if(hidden)e.username.masked() else e.username.ifBlank{purpose}
            val subtitle=if(alias.isBlank()) names else "$names · $alias"
            val color=j.optString("cardColor").rgbColor() ?: books.cardBackground(e.title,icon,colors[icon])
            val card=WalletCard(e.id,e.title,subtitle,if(e.username.isBlank())"用途" else "账号",
                if(e.username.isBlank())purpose else who,"","",color,j.cardInk())
            Record(card,row,e.favorite,j.optInt("order",Int.MAX_VALUE),icon,
                if(alias.isNotEmpty())"$alias · $who" else who,"","",categories.categoryMask(),
                listOf(e.title,e.username,e.website,purpose,alias,names).joinToString(" "),account=e)
        }
    }
    return rows.filter{it.kind==if(tab==1)"doc" else "sub"}.filterNot{it.id.startsWith("draft:")}.map { row->
        if(tab==1){
            val d=row.documentInfo()
            val distance=d.due?.let{ChronoUnit.DAYS.between(today,it)}
            val filter=if(d.type in documentTypes.take(5)+documentTypes.slice(7..9))1 else 2
            Record(docCard(row,hidden),row,d.pin,d.order,"",d.owner+" · "+(d.due?.stamp()?:"长期有效"),d.type,
                distance?.let{dueText(it,"到期")}.orEmpty(),filter,
                listOf(d.title,d.owner,d.type,d.number,d.notes).joinToString(" "),distance!=null && distance<=maxOf(30,d.days.toIntOrNull()?:0))
        } else {
            val s=row.subscription()
            val c=subCard(row,s.cardColor.rgbColor() ?: books.cardBackground(s.title,s.icon,colors[s.icon]))
            val next=s.nextDate(today)
            val pending=s.pendingCount(today)
            val days=next?.let{ ChronoUnit.DAYS.between(today,it) }
            val hint=when {
                s.archived->"已归档"
                s.missingDue->"请补充日期"
                s.trialPending->"待确认转付费 · "+s.due.stamp()
                pending>0->"$pending 期待确认" + (s.nextBill(today.plusDays(1))?.let { " · 下次 "+it.day.stamp() } ?: "")
                s.renewal==com.localvault.domain.subscription.Renewal.PAUSED->"已暂停"
                s.expired->"已过期 · "+s.due.stamp()
                !s.unit.timed->if(s.quotaEnded)"已用完 · "+c.rightValue else c.rightValue
                next!=null && days!=null->dueText(days,if(s.renewal.trial)"试用结束" else if(s.renewal.recurring)"续费" else "到期")+" · "+next.stamp()
                else->c.rightValue
            }
            Record(c,row,s.pin,s.order,s.icon,hint,c.leftValue,c.subtitle,0,
                listOf(s.title,s.planName,s.notes,s.currency,c.subtitle).joinToString(" "),
                pending>0 || s.quotaEnded || days!=null && days<=maxOf(3,s.days.toIntOrNull()?:0),archived=s.archived)
        }
    }
}
@Composable
internal fun RoundTool(glyph:Glyph,label:String,click:()->Unit){
    IconButton(click,Modifier.size(44.dp).background(subPanel,CircleShape)){
        CompositionLocalProvider(LocalContentColor provides subBlue){VaultIcon(glyph,label,Modifier.size(23.dp))}
    }
}
@Composable
private fun Section(title:String,button:String,manage:Boolean=false,click:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
        Text(title,Modifier.weight(1f),fontSize=18.sp,fontWeight=FontWeight.Bold)
        Text(button,Modifier.clickable(onClick=click).padding(vertical=12.dp),color=if(manage)subBlue else subDim,fontSize=14.sp)
    }
}
@Composable
private fun RecordLogo(r:Record,tab:Int,modifier:Modifier){
    if(tab==1) DocumentLogo(r.card.leftLabel,r.card.color,modifier) else ServiceLogo(r.card.name,r.icon,modifier)
}
@Composable
private fun RecordLine(r:Record,tab:Int,open:()->Unit,hold:(()->Unit)?=null,select:Boolean?=null) {
    val model=LocalContent.current
    Row(Modifier.fillMaxWidth().clip(ContinuousCorners(21.dp)).background(subPanel)
        .combinedClickable(onClick=open,onLongClick=hold,hapticFeedbackEnabled=false).heightIn(min=70.dp)
        .padding(horizontal=14.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(11.dp)){
        RecordLogo(r,tab,Modifier.size(40.dp))
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
            Text(r.card.name,fontSize=17.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text(r.hint,color=if(r.urgent&&tab==2)MaterialTheme.colorScheme.error else subDim,fontSize=13.sp,
                lineHeight=17.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
        }
        if(select!=null)Box(Modifier.size(25.dp).background(if(select)subBlue else Color.Transparent,CircleShape)
            .border(1.dp,if(select)subBlue else subDim.copy(alpha=.4f),CircleShape),contentAlignment=Alignment.Center){
            if(select) CompositionLocalProvider(LocalContentColor provides Color.White){VaultIcon(Glyph.CHECK,"已选",Modifier.size(17.dp))}
        } else if(tab==0)IconButton({model.copyEntry(r.id)},colors=IconButtonDefaults.iconButtonColors(contentColor=subBlue)){
            VaultIcon(Glyph.COPY,"复制密码",Modifier.size(20.dp))
        } else Column(Modifier.widthIn(max=144.dp),horizontalAlignment=Alignment.End){
            Text(r.side,fontSize=if(tab==2)17.sp else 14.sp,fontWeight=if(tab==2)FontWeight.Bold else FontWeight.Medium,
                maxLines=2,overflow=TextOverflow.Ellipsis)
            if(r.detail.isNotEmpty())Text(r.detail,fontSize=13.sp,color=if(tab==1&&r.urgent)MaterialTheme.colorScheme.error else subDim)
        }
    }
}
@Composable
internal fun Records(tab:Int,entries:List<EntrySummary>,list:LazyListState,clearance:Dp,prefs:JSONObject,hide:(Boolean)->Unit,generate:()->Unit) {
    val model=LocalContent.current
    val rows=LocalRows.current
    val books=LocalBooks.current
    val hidden=prefs.optBoolean("hidden",true)
    val title=listOf("密码","证件","订阅")[tab]
    val scope=rememberCoroutineScope()
    val ctx=LocalContext.current
    var today by remember{mutableStateOf(LocalDate.now())}
    LaunchedEffect(Unit){while(isActive){delay(60000);today=LocalDate.now()}}
    val packages=remember(entries,rows){
        entries.mapNotNull{it.appPackage?.let{"pkg:"+it}} + rows.filter{it.kind in setOf("sub","pass")}.map{it.fields().optString("icon")}.filter{it.startsWith("pkg:")}
    }
    val appColors by produceState<Map<String,Color>>(emptyMap(),packages){
        value=withContext(Dispatchers.IO){packages.distinct().mapNotNull{ name->
            runCatching{ name to sampledColor(ctx.packageManager.getApplicationIcon(name.drop(4)).toBitmap(48,48)) }.getOrNull()
        }.toMap()}
    }
    val records=remember(tab,entries,rows,books,hidden,today,appColors){collectRecords(tab,entries,rows,hidden,books,today,appColors)}
    val byId=remember(records){records.associateBy{it.id}}
    val all=remember(records){records.filterNot { it.archived }}
    val archived=remember(records){records.filter { it.archived }}
    var showArchive by remember { mutableStateOf(false) }
    var focus by remember { mutableStateOf<CalendarFocus?>(null) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { today=LocalDate.now() }
    var expanded by remember{mutableStateOf<String?>(null)}
    var detail by remember{mutableStateOf<String?>(null)}
    var editor by remember{mutableStateOf<String?>(null)}
    var actions by remember{mutableStateOf<String?>(null)}
    var deleting by remember{mutableStateOf<String?>(null)}
    var manage by remember{mutableStateOf(false)}
    var search by remember{mutableStateOf(false)}
    var stats by remember{mutableStateOf(false)}
    val calendarState = LocalVaultNavigation.current.calendar
    LaunchedEffect(tab,calendarState.openStats) {
        if (tab==2 && calendarState.openStats) {
            stats=true
            calendarState.openStats=false
        }
    }
    val calendar = tab == 2 && calendarState.visible
    var filter by rememberSaveable{mutableIntStateOf(0)}
    var sort by rememberSaveable{mutableIntStateOf(0)}
    var sortSheet by remember{mutableStateOf(false)}
    var created by remember{mutableStateOf<String?>(null)}
    val sortNames=when(tab){0->listOf("默认排序","名称","最近修改","分类");1->listOf("默认排序","有效期","名称","归属人");else->listOf("续费日期","金额","名称")}
    val ordered=remember(all,sort,filter){
        val matches=all.filter{filter==0 || (if(tab==0) (it.filter and filter)!=0 else it.filter==filter)}
        when{
            tab==2&&sort!=2->subSort(matches.map{it.row},sort==1).mapNotNull{byId[it.id]}
            tab==1&&sort==1->matches.sortedBy{it.row.documentInfo().due?:LocalDate.MAX}
            tab==1&&sort==3->matches.sortedBy{it.row.documentInfo().owner}
            tab==0&&sort==2->matches.sortedByDescending{it.account?.updatedAt}
            tab==0&&sort==3->matches.sortedBy{Integer.numberOfTrailingZeros(it.filter)}
            sort!=0->matches.sortedBy{it.card.name.lowercase()}
            else->matches
        }
    }
    val pinned=remember(all,expanded){all.filter{it.pin||it.id==expanded}.sortedBy{it.order}}
    val allSubs=remember(records){records.map{it.row}}
    fun applyPins(ids:List<String>,done:()->Unit={}){
        val positions=ids.withIndex().associate{ it.value to it.index }
        val changed=all.filter{(it.id in positions)!=it.pin || it.pin&&positions[it.id]!=it.order}
        val updates=changed.map{r->r.row.changed{
            put("order",positions[r.id]?:Int.MAX_VALUE)
            if(tab!=0)put("pin",r.id in positions)
        }}
        val favs=if(tab==0)changed.filter{(it.id in positions)!=it.pin}.associate{it.id to !it.pin} else emptyMap()
        scope.launch{if(updates.isEmpty()||model.setPins(updates,favs))done()}
    }
    @Composable fun info(id:String,onClose:()->Unit){
        byId[id]?.let{ r->when(tab){
            0->AccountDetails(r.account!!,model,onClose)
            1->DocumentsDetails(r.row,model,onClose)
            else->SubscriptionDetails(r.row,model,entries,onClose,today,target=if (id==detail) focus else null)
        }}
    }
    FrostedPage(title, actions = {
        when(tab){
            0->RoundTool(Glyph.SPARK,"密码生成器",generate)
            1->RoundTool(if(hidden)Glyph.HIDE else Glyph.EYE,if(hidden)"显示证件号" else "隐藏证件号"){hide(!hidden)}
            else->{
                RoundTool(Glyph.CHART,"订阅统计"){stats=true}
                RoundTool(if(calendar)Glyph.STACK else Glyph.CALENDAR,if(calendar)"卡片" else "日历"){calendarState.toggle()}
            }
        }
        RoundTool(Glyph.SEARCH,"搜索"){search=true}
        RoundTool(Glyph.PLUS,"新增"+title){editor=""}
    }) { inset ->
        LazyColumn(Modifier.fillMaxSize(),state=if(calendar)calendarState.list else list,
            contentPadding=PaddingValues(top=inset,bottom=clearance)) {
            if(calendar)item("month"){
                SubscriptionCalendar(allSubs,calendarState,today,prefs.optBoolean("reduced"),
                    onLongPress={id->model.feedback.tick(); actions=id}){id,target->focus=target;detail=id}
            }
            else{
                item("cards"){
                    if(all.isNotEmpty()){
                        Section(listOf("常用账号","常用证件","主要订阅")[tab],"管理",true){manage=true}
                        if(pinned.isNotEmpty())WalletDeck(pinned.map{it.card},Modifier.fillMaxWidth(),prefs.optBoolean("tiled"),tab==1,
                            prefs.optBoolean("reduced"),expanded,{expanded=it},{applyPins(it)},
                            {card,mod->byId[card.id]?.let{RecordLogo(it,tab,mod)}},
                            {card->info(card.id){expanded=null}},{editor=it},inset,list,model.feedback)
                        else TextButton({manage=true},Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(subPanel)){Text("选择常用卡片")}
                        Spacer(Modifier.height(if(tab==1)6.dp else 12.dp))
                    }
                }
                item("filters"){
                    if(tab==1&&all.isNotEmpty()){
                        Row(Modifier.fillMaxWidth().clip(CircleShape).background(subPanel).padding(4.dp)){
                            listOf("全部","证照","卡片与资料").forEachIndexed{i,name->
                                Text(name,Modifier.weight(1f).clip(CircleShape).background(if(i==filter)subDim.copy(alpha=.17f) else Color.Transparent)
                                    .clickable{if(i!=filter){model.feedback.tick();filter=i}}.padding(vertical=9.dp),textAlign=TextAlign.Center,fontSize=14.sp,
                                    fontWeight=if(i==filter)FontWeight.SemiBold else FontWeight.Normal)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    if(all.isNotEmpty())Section(if(tab==1)"我的证件" else "所有"+title,
                        (if(tab==0&&filter!=0)accountFilterLabel(filter)+" · " else "")+sortNames[sort]+" ⇅"){sortSheet=true}
                }
                if(ordered.isEmpty())item("empty"){
                    Column(Modifier.fillMaxWidth().then(if(all.isEmpty()) Modifier.fillParentMaxHeight() else Modifier.padding(top=48.dp)),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally){
                        Box(Modifier.size(76.dp).background(subPanel,CircleShape),contentAlignment=Alignment.Center){
                            CompositionLocalProvider(LocalContentColor provides subBlue){
                                TabGlyph(listOf(Glyph.VAULT,Glyph.CARD,Glyph.BOX)[tab],Modifier.size(38.dp)){1f}
                            }
                        }
                        Spacer(Modifier.height(17.dp))
                        Text(if(all.isEmpty())"还没有"+title else "没有符合条件的记录",fontWeight=FontWeight.SemiBold,fontSize=19.sp)
                        TextButton({if(all.isEmpty())editor="" else filter=0}){Text(if(all.isEmpty())"新增"+title else "显示全部")}
                    }
                }
                if(archived.isNotEmpty() && all.isEmpty()) item {
                    SubSelect("已归档",archived.size.toString()){showArchive=true}
                }
                items(ordered,key={ "row:"+it.id }){r->
                    RecordLine(r,tab,{detail=r.id},{ model.feedback.tick(); actions=r.id })
                    Spacer(Modifier.height(9.dp))
                }
                if(archived.isNotEmpty() && all.isNotEmpty()) item {
                    SubSelect("已归档",archived.size.toString()){showArchive=true}
                }
            }
        }
    }
    LaunchedEffect(expanded,all) { if(expanded!=null && all.none { it.id==expanded }) expanded=null }
    if(showArchive) SubSheet("已归档",{showArchive=false},cancel="关闭") {
        val finish=LocalSheetFinish.current
        LazyColumn(Modifier.weight(1f,false)) {
            items(archived,key={it.id}){r->RecordLine(r,tab,{finish{showArchive=false;detail=r.id}})}
        }
    }
    LaunchedEffect(created,ordered){
        created?.let{id->val pos=ordered.indexOfFirst{it.id==id}
            if(pos>=0){list.scrollToItem(pos+2);detail=id;created=null}
        }
    }
    if(stats)SubscriptionStats(allSubs,today,if(calendar)calendarState.month else java.time.YearMonth.from(today),
        goTo={date->stats=false;calendarState.goTo(date);scope.launch{calendarState.list.scrollToItem(0)}}){stats=false}
    if(search||manage){
        val motion=remember { SheetController() }
        var q by remember{mutableStateOf("")}
        var chosen by remember{mutableStateOf(pinned.map{it.id})}
        val matches=remember(all,q){all.filter{it.haystack.contains(q.trim(),true)}}
        SubSheet(if(manage)"管理卡片" else "搜索"+title,{manage=false;search=false},
            ok=if(manage)({applyPins(chosen){motion.finish {manage=false}}})else null,controller=motion){
            SubGroup { SubInput("",q,if(tab==0)"名称、账号或网址" else "搜索"+title,length=256){q=it} }
            Spacer(Modifier.height(12.dp))
            LazyColumn(Modifier.weight(1f,false).heightIn(min=210.dp,max=570.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                if(matches.isEmpty())item{Text("没有匹配的记录",Modifier.padding(18.dp),color=subDim)}
                items(matches,key={it.id}){r->
                    RecordLine(r,tab,{
                        if(manage)chosen=if(r.id in chosen)chosen-r.id else chosen+r.id
                        else motion.finish {search=false;detail=r.id}
                    },select=if(manage)r.id in chosen else null)
                }
            }
        }
    }
    if(sortSheet && tab==0) AccountFilterSheet(sortNames,sort,filter,{sortSheet=false}) { s,mask ->
        sort=s
        filter=mask
    }
    else if(sortSheet)SubSheet("排序与筛选",{sortSheet=false},cancel="关闭"){
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            SubGroup{sortNames.forEachIndexed{i,name->ChoiceLine(name,i==sort){sort=i;sortSheet=false}}}
        }
    }
    detail?.let{ id->byId[id]?.let{ r->
        val target = focus.takeIf { tab == 2 }
        val face = remember(r,target,today) {
            if (target == null) r.card else r.row.subscription().calendarCard(r.card,target,today)
        }
        SubSheet(title+"详情",{detail=null; focus=null},ok={editor=id},cancel="关闭",
            done=if (target?.paymentId != null) "编辑订阅" else "编辑"){
            Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
                WalletFace(face,tab==1,Modifier.fillMaxWidth().height(if(tab==1)200.dp else if(tab==0)145.dp else 169.dp),
                    {_,m->RecordLogo(r,tab,m)})
                info(id){detail=null; focus=null}
            }
        }
    }}
    actions?.let{byId[it]?.account}?.let{e->
        EntryActions(e,{actions=null},{model.copyAccount(e.username)},{model.copyEntry(e.id)},
            {scope.launch{model.favorite(e.id,!e.favorite)}},{editor=e.id},{deleting=e.id})
    }
    if (tab != 0) actions?.let(byId::get)?.let { r ->
        val dismiss = { actions = null }
        SubSheet(title+"操作",dismiss) {
            Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(14.dp)){
                SubGroup {
                    Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                        RecordLogo(r,tab,Modifier.size(40.dp))
                        Text(r.card.name,fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
                    }
                    SubLine()
                    QuickAction("查看详情",Glyph.EYE,dismiss){ detail=r.id }
                    if (tab == 1) {
                        val number = r.row.documentInfo().number
                        if(number.isNotEmpty()) {
                            SubLine()
                            QuickAction("复制号码",Glyph.COPY,dismiss){model.copyDocumentNumber(number)}
                        }
                    }
                }
                SubGroup {
                    val name = if(tab==1) "常用" else "主要订阅"
                    QuickAction((if(r.pin)"移出" else "设为")+name,Glyph.STAR,dismiss){
                        val ids=pinned.map{it.id}
                        applyPins(if(r.pin) ids-r.id else ids+r.id)
                    }
                    SubLine()
                    QuickAction("编辑"+title,Glyph.EDIT,dismiss){editor=r.id}
                }
                SubGroup { QuickAction("删除"+title,Glyph.TRASH,dismiss){deleting=r.id} }
            }
        }
    }
    deleting?.let{id->VaultDialog("删除"+title+"？",Glyph.TRASH,{deleting=null},
        DialogAction("删除",destructive=true){
            if(tab==0)model.delete(id) else scope.launch{model.removeRow(id)}
            deleting=null
        },description=when(tab){
            1 -> "这份资料及其库内附件、到期提醒将被删除，无法恢复。"
            2 -> "将删除订阅记录、支付记录和提醒，无法恢复。此操作不会取消服务商的自动扣费。"
            else -> "删除后无法恢复。"
        })}
    editor?.let{id->
        val target=byId[id]
        val close={editor=null}
        if(id.isEmpty()||target!=null)when(tab){
            0->AccountEditor(target?.account,model,{newId->editor=null;filter=0;created=newId},close)
            1->DocumentsEditor(target?.row,rows.find{it.id=="draft:doc"},model,close=close)
            else->SubscriptionEditor(target?.row,rows.find{it.id=="draft:sub"},entries,model,close){name,key,set->ChooseIcon(name,key,set)}
        }
    }
}


