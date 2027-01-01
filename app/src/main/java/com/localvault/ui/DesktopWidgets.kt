package com.localvault.ui

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.View
import android.widget.RemoteViews
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.localvault.MainActivity
import com.localvault.R
import com.localvault.data.local.WalletRow
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Only a destination and public calendar date cross the launcher boundary.
private const val PREFIX = "com.localvault.widget."
private const val SETTINGS = "desktop_visibility"
private fun Context.visibility() = getSharedPreferences(SETTINGS,Context.MODE_PRIVATE)
private enum class WidgetSample(
    val title: Int, val height: Int,
    private val lightProvider: Class<out AppWidgetProvider>, private val darkProvider: Class<out AppWidgetProvider>,
    private val lightLayout: Int, private val darkLayout: Int,
) {
    QUICK(R.string.widget_quick_title, 72, QuickWidget::class.java, DarkQuickWidget::class.java,
        R.layout.widget_quick, R.layout.widget_quick_dark),
    WEEK(R.string.widget_week_title, 152, WeekWidget::class.java, DarkWeekWidget::class.java,
        R.layout.widget_week, R.layout.widget_week_dark),
    MONTH(R.string.widget_month_title, 136, MonthWidget::class.java, DarkMonthWidget::class.java,
        R.layout.widget_month, R.layout.widget_month_dark);

    fun provider(ctx:Context, dark:Boolean) = ComponentName(ctx, if (dark) darkProvider else lightProvider)
    fun layout(dark:Boolean) = if (dark) darkLayout else lightLayout
}

internal class WidgetRoute {
    var action by mutableStateOf("")
    fun accept(name: String?) {
        val dest = name?.takeIf { it.startsWith(PREFIX) && it.length <= 60 }?.removePrefix(PREFIX)
        action = when (dest) {
            "password","document","subscription","generate","stats","calendar" -> dest
            else -> dest?.takeIf { it.startsWith("date.") &&
                runCatching { LocalDate.parse(it.removePrefix("date.")).year in 1..9999 }.getOrDefault(false)
            }.orEmpty()
        }
    }
}
internal val LocalWidgetRoute = staticCompositionLocalOf<WidgetRoute?> { null }

private fun Context.target(dest:String): PendingIntent = PendingIntent.getActivity(this,0,
    Intent(this,MainActivity::class.java).setAction(PREFIX+dest)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

internal fun quickView(ctx:Context, dark:Boolean=false) = RemoteViews(ctx.packageName,WidgetSample.QUICK.layout(dark)).apply {
    setOnClickPendingIntent(R.id.widget_root,ctx.target("password"))
    setOnClickPendingIntent(R.id.quick_password,ctx.target("password"))
    setOnClickPendingIntent(R.id.quick_document,ctx.target("document"))
    setOnClickPendingIntent(R.id.quick_sub,ctx.target("subscription"))
    setOnClickPendingIntent(R.id.quick_generate,ctx.target("generate"))
}

private val dates = intArrayOf(R.id.day0,R.id.day1,R.id.day2,R.id.day3,R.id.day4,R.id.day5,R.id.day6)
private val icons = intArrayOf(R.id.event_icon0,R.id.event_icon1)
private val labels = intArrayOf(R.id.event_text0,R.id.event_text1)
private val eventDates = intArrayOf(R.id.event_date0,R.id.event_date1)
internal class DesktopItem(val day: LocalDate, val kind:String, val doc:Boolean=false,
                          val name:String="", val asset:String?=null, val price:String="", val expiry:Boolean=doc)

// Until the first edit, inherit both halves of build 22's combined opt-in.
internal data class WidgetVisibility(val names:Boolean=false, val icons:Boolean=names, val amounts:Boolean=false) {
    fun item(event:SubEvent, catalog:Catalog): DesktopItem {
        val title=event.sub.title
        val name=when {
            !names -> ""
            title.codePointCount(0,title.length) <= 6 -> title
            else -> title.take(title.offsetByCodePoints(0,6)) + "…"
        }
        return DesktopItem(event.day,if(event.label=="到期") "订阅到期" else event.label,
            name=name,
            asset=if (icons && !event.sub.icon.startsWith("pkg:"))
                catalog.resolve(title,event.sub.icon)?.takeIf { it.file == null }?.asset else null,
            price=if (amounts) event.text else "",expiry=event.type == EventType.EXPIRY)
    }
}

private fun SharedPreferences.widgetVisibility(): WidgetVisibility {
    val names=getBoolean("names",false)
    return WidgetVisibility(names,getBoolean("icons",names),getBoolean("amounts",false))
}

// Match the white tile behind bundled logos in ServiceLogo, including
// transparent black artwork that would disappear on a dark home screen.
private fun Context.widgetLogo(path:String): Bitmap? = runCatching {
    val logo = assets.open(path).use { input ->
        BitmapFactory.decodeStream(input,null,BitmapFactory.Options().apply {
            inSampleSize=if (path=="sakuracat.png") 16 else 2
        })
    } ?: return@runCatching null
    val tile=Bitmap.createBitmap(72,72,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(tile)
    val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    paint.color=android.graphics.Color.WHITE
    canvas.drawRoundRect(0f,0f,72f,72f,16f,16f,paint)
    val scale=64f/maxOf(logo.width,logo.height)
    canvas.translate((72f-logo.width*scale)/2f,(72f-logo.height*scale)/2f)
    canvas.scale(scale,scale)
    canvas.drawBitmap(logo,0f,0f,paint)
    tile
}.getOrNull()

internal fun weekTargets(today:LocalDate, lines:List<DesktopItem>): Map<Int,String> = buildMap {
    put(R.id.widget_root,"calendar")
    put(R.id.week_pending,"subscription")
    dates.forEachIndexed { index,id ->
        val day = today.plusDays(index.toLong())
        val due = lines.filter { it.day == day }
        put(id,if (due.isNotEmpty() && due.all { it.doc }) "document" else "date.$day")
    }
    for (i in labels.indices) {
        val item = lines.getOrNull(i)
        val dest = when {
            item == null -> "calendar"
            item.doc -> "document"
            else -> "date.${item.day}"
        }
        put(eventDates[i],dest)
        put(labels[i],dest)
        put(icons[i],dest)
    }
}

private val monthTargets = mapOf(R.id.widget_root to "stats", R.id.month_pending to "subscription",
    R.id.month_expected to "calendar")
private fun RemoteViews.bindTargets(ctx:Context,targets:Map<Int,String>) {
    targets.forEach { (id,dest) -> setOnClickPendingIntent(id,ctx.target(dest)) }
}

internal fun weekView(ctx:Context,today:LocalDate,lines:List<DesktopItem>,pending:Int?,dark:Boolean=false) =
    RemoteViews(ctx.packageName,WidgetSample.WEEK.layout(dark)).apply {
        bindTargets(ctx,weekTargets(today,lines))
        setTextViewText(R.id.week_pending, when(pending) {
            null -> "解锁刷新"
            0 -> "未来七天"
            else -> "待确认 $pending 笔"
        })
        dates.forEachIndexed { index,id ->
            val day = today.plusDays(index.toLong())
            val due = lines.filter { it.day == day }
            val title = "一二三四五六日"[day.dayOfWeek.value-1]
            setTextViewText(id,SpannableString("$title\n${day.dayOfMonth}").apply {
                setSpan(RelativeSizeSpan(0.8f),0,1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(StyleSpan(Typeface.BOLD),2,length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            })
            setContentDescription(id,day.stamp() + if (due.isEmpty()) "" else "，${due.size} 项")
            setInt(id,"setBackgroundResource",when {
                index==0 -> R.drawable.widget_today
                due.isNotEmpty() -> R.drawable.widget_marked
                else -> R.drawable.widget_plain
            })
        }
        for (i in labels.indices) {
            val item = lines.getOrNull(i)
            val whenText = when (val day = item?.day) {
                null -> ""
                today -> "今天"
                today.plusDays(1) -> "明天"
                else -> "${day.monthValue} 月 ${day.dayOfMonth} 日"
            }
            val title = if (item==null) {
                if (i==1) "查看订阅日历" else if (pending==null) "打开应用更新安排" else "近期暂无安排"
            } else {
                listOf(item.kind.removePrefix(whenText),item.price,item.name)
                    .filter(String::isNotBlank).joinToString("  ")
            }
            setTextViewText(labels[i],title)
            setTextViewText(eventDates[i],whenText)
            setViewVisibility(eventDates[i],if (item == null) View.GONE else View.VISIBLE)
            val bitmap = item?.asset?.let { ctx.widgetLogo(it) }
            if (bitmap!=null) setImageViewBitmap(icons[i],bitmap)
            else setImageViewResource(icons[i],if(item?.expiry==true)
                R.drawable.widget_due else R.drawable.widget_renew)
        }
    }

internal const val ringInset = 7f
internal const val ringStroke = 10f

private fun Context.monthRing(counts: List<Int>, dark: Boolean): Bitmap {
    val colors = intArrayOf(R.color.widget_paid, R.color.widget_pending, R.color.widget_expected)
    val total = counts.sum()
    val pieces = counts.count { it > 0 }
    val bitmap = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(3f, 3f)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ringStroke
    }
    if (pieces <= 1) {
        val neutral = if (dark) R.color.widget_dark_neutral else R.color.widget_neutral
        paint.color = getColor(if (total == 0) neutral else colors[counts.indexOfFirst { it > 0 }])
        canvas.drawCircle(50f, 50f, 50f - ringInset, paint)
    } else {
        // Thin slices cannot accommodate rounded ends without overlapping a neighbour.
        val smallest = 360f * counts.filter { it > 0 }.min() / total
        val rounded = smallest >= 20f
        paint.strokeCap = if (rounded) Paint.Cap.ROUND else Paint.Cap.BUTT
        val gap = if (rounded) 18f else minOf(4f, smallest * .4f)
        var angle = -90f
        counts.forEachIndexed { index, count ->
            if (count > 0) {
                paint.color = getColor(colors[index])
                val sweep = 360f * count / total
                canvas.drawArc(ringInset,ringInset,100f-ringInset,100f-ringInset,angle + gap / 2f,sweep - gap,false,paint)
                angle += sweep
            }
        }
    }
    return bitmap
}

internal fun monthView(ctx:Context,today:LocalDate,periods:List<MoneyPeriod>?,amounts:Boolean,dark:Boolean=false) =
    RemoteViews(ctx.packageName,WidgetSample.MONTH.layout(dark)).apply {
        val summary = WidgetMonthSummary(today,periods,amounts)
        setTextViewText(R.id.month_title,summary.title)
        setTextViewText(R.id.month_net,summary.total)
        setTextViewText(R.id.month_pending,summary.pendingText)
        setTextViewText(R.id.month_expected,summary.expectedText)
        setTextViewText(R.id.month_detail,summary.detail)
        setViewVisibility(R.id.month_detail,if (summary.detail.isEmpty()) View.GONE else View.VISIBLE)
        setImageViewBitmap(R.id.month_ring,ctx.monthRing(summary.counts,dark))
        setTextViewText(R.id.month_count,summary.countText)
        setContentDescription(R.id.month_count,summary.description)
        setContentDescription(R.id.month_net,"${summary.total}，查看月度明细")
        bindTargets(ctx,monthTargets)
    }

internal const val widgetPinned = "com.localvault.WIDGET_PINNED"

internal fun handlePinResult(action:String?,refresh:()->Unit):Boolean {
    if (action != widgetPinned) return false
    refresh()
    return true
}

open class QuickWidget(private val dark:Boolean=false) : AppWidgetProvider() {
    override fun onReceive(context:Context,intent:Intent) {
        if (!handlePinResult(intent.action) { desktopRevision.intValue++ }) super.onReceive(context,intent)
    }
    override fun onUpdate(context:Context, manager:AppWidgetManager, ids:IntArray) {
        manager.updateAppWidget(ids,quickView(context,dark))
    }
}
class DarkQuickWidget : QuickWidget(true)

// Retain only public click destinations in memory, never unlocked rows or bitmaps.
@Volatile private var lastWeekTargets: Map<Int,String>? = null

internal fun refreshTargets(updated:Long,today:LocalDate,week:Boolean,targets:Map<Int,String>?) =
    if (updated != today.toEpochDay()) null else if (week) targets else monthTargets

// The launcher owns the rendered view. No account, title, logo or amount is copied to disk here.
// Expire stale detail on the next system refresh. A fresh unlock supplies today's summary.
abstract class SummaryWidget(private val week:Boolean, private val dark:Boolean) : AppWidgetProvider() {
    override fun onUpdate(context:Context, manager:AppWidgetManager, ids:IntArray) {
        val today=LocalDate.now()
        val prefs=context.visibility()
        ids.forEach {
            // Force-stop cancels PendingIntents even for an up-to-date view.
            val targets = refreshTargets(prefs.getLong("updated_$it",-1),today,week,lastWeekTargets)
            if (targets != null) {
                val sample = if (week) WidgetSample.WEEK else WidgetSample.MONTH
                manager.partiallyUpdateAppWidget(intArrayOf(it),RemoteViews(context.packageName,sample.layout(dark))
                    .apply { bindTargets(context,targets) })
            } else manager.updateAppWidget(it,if(week) weekView(context,today,emptyList(),null,dark)
                else monthView(context,today,null,false,dark))
        }
    }
    override fun onDeleted(context:Context,ids:IntArray) {
        context.visibility().edit().also { edit -> ids.forEach { edit.remove("updated_$it") } }.apply()
    }
}
class WeekWidget : SummaryWidget(week=true, dark=false)
class DarkWeekWidget : SummaryWidget(week=true, dark=true)
class MonthWidget : SummaryWidget(week=false, dark=false)
class DarkMonthWidget : SummaryWidget(week=false, dark=true)

private fun AppWidgetManager.installed(ctx:Context, sample:WidgetSample) =
    listOf(false,true).associateWith { dark ->
        getAppWidgetIds(sample.provider(ctx,dark))
    }.filterValues { it.isNotEmpty() }

internal fun refreshDesktop(ctx:Context,rows:List<WalletRow>,catalog:Catalog,today:LocalDate) {
    val manager = AppWidgetManager.getInstance(ctx) ?: return
    val weeks = manager.installed(ctx,WidgetSample.WEEK)
    val months = manager.installed(ctx,WidgetSample.MONTH)
    if (weeks.isEmpty() && months.isEmpty()) return
    val prefs=ctx.visibility()
    val visibility=prefs.widgetVisibility()
    val subscriptions=rows.filter { it.kind=="sub" && !it.id.startsWith("draft:") }.map { it.id to it.subscription() }
    if (weeks.isNotEmpty()) {
        val end=today.plusDays(6)
        val upcoming=subscriptions.events(today,end,today).filter {
            it.type==EventType.EXPECTED || it.type==EventType.PENDING || it.type==EventType.EXPIRY
        }.map { e ->
            visibility.item(e,catalog)
        }
        val documents=rows.filter { it.kind=="doc" && !it.id.startsWith("draft:") }.mapNotNull {
            val date=it.fields().optString("due").takeIf(String::isNotBlank)?.let { text ->
                runCatching { LocalDate.parse(text) }.getOrNull()
            }
            if(date!=null && date in today..end) DesktopItem(date,"证件到期",true) else null
        }
        val lines=(upcoming+documents).sortedBy { it.day }
        lastWeekTargets = weekTargets(today,lines)
        val pending=subscriptions.sumOf { it.second.pendingCount(today) }
        weeks.forEach { (dark,ids) -> manager.updateAppWidget(ids,weekView(ctx,today,lines,pending,dark)) }
    }
    if (months.isNotEmpty()) {
        val month=YearMonth.from(today)
        val totals=subscriptions.events(month.atDay(1),month.atEndOfMonth(),today).moneyPeriods()
        months.forEach { (dark,ids) -> manager.updateAppWidget(ids,monthView(ctx,today,totals,visibility.amounts,dark)) }
    }
    prefs.edit().also { edit ->
        (weeks.values + months.values).forEach { ids ->
            ids.forEach { edit.putLong("updated_$it",today.toEpochDay()) }
        }
    }.apply()
}

private val desktopRevision = mutableIntStateOf(0)
private val desktopDispatcher = Dispatchers.IO.limitedParallelism(1)

// Serialize with any in-flight refresh. This work must survive the user going
// straight home after opting out, and must not capture the unlocked vault.
private fun clearDesktopDetails(ctx:Context, includeMonth:Boolean) {
    CoroutineScope(desktopDispatcher).launch {
        val manager=AppWidgetManager.getInstance(ctx) ?: return@launch
        val today=LocalDate.now()
        val prefs=ctx.visibility()
        val samples=if (includeMonth) listOf(WidgetSample.WEEK,WidgetSample.MONTH) else listOf(WidgetSample.WEEK)
        samples.forEach { sample ->
            runCatching { manager.installed(ctx,sample) }.getOrNull()?.forEach { (dark,ids) ->
                prefs.edit().also { edit -> ids.forEach { edit.remove("updated_$it") } }.apply()
                runCatching {
                    val blank=if (sample==WidgetSample.WEEK) weekView(ctx,today,emptyList(),null,dark)
                        else monthView(ctx,today,null,false,dark)
                    manager.updateAppWidget(ids,blank)
                }
            }
        }
    }
}

// Warm-up can have an unlocked generation while both data flows are still loading.
internal fun widgetsReady(homeReady:Boolean, foreground:Boolean) = homeReady && foreground

@Composable
internal fun HandleWidgetLaunch(selectTab:(Int)->Unit, calendar:CalendarNavigation, generator:()->Unit) {
    val request = LocalWidgetRoute.current ?: return
    if (LocalDialogGeneration.current == null) return
    val resumed = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value == Lifecycle.State.RESUMED
    val ctx=LocalContext.current.applicationContext
    val rows=LocalRows.current
    val catalog=LocalBooks.current
    val action=request.action
    LaunchedEffect(action,resumed) {
        if(!resumed || action.isBlank()) return@LaunchedEffect
        request.action=""
        when(action) {
            "password" -> selectTab(0)
            "document" -> selectTab(1)
            "subscription" -> { if(calendar.visible) calendar.toggle(); selectTab(2) }
            "generate" -> generator()
            "stats" -> {
                if(calendar.visible) calendar.goTo(LocalDate.now(),false)
                calendar.openStats=true
                selectTab(2)
            }
            "calendar" -> { calendar.goTo(LocalDate.now(),false); selectTab(2) }
            else -> if(action.startsWith("date.")) {
                val date=runCatching { LocalDate.parse(action.removePrefix("date.")) }.getOrNull()
                if(date!=null && date.year in 1..9999) { calendar.goTo(date); selectTab(2) }
            }
        }
    }
    LaunchedEffect(rows,catalog,resumed,desktopRevision.intValue) {
        if (!resumed) return@LaunchedEffect
        var last: LocalDate? = null
        while (isActive) {
            val now=LocalDate.now()
            if(last!=now) {
                withContext(desktopDispatcher) {
                    runCatching { refreshDesktop(ctx,rows,catalog,now) }
                }
                last=now
            }
            delay(60_000)
        }
    }
}

// In-app and pin previews share synthetic content. Never send vault data in pin extras.
private fun WidgetSample.preview(ctx:Context, dark:Boolean, visibility:WidgetVisibility) =
    RemoteViews(ctx.packageName,layout(dark)).apply {
        if (this@preview == WidgetSample.WEEK) {
            setTextViewText(R.id.event_text0,listOfNotNull("待确认",
                "¥12.00".takeIf { visibility.amounts }, "音乐会员".takeIf { visibility.names }).joinToString("  "))
            if (visibility.icons) ctx.widgetLogo("brands/spotify.webp")?.let { setImageViewBitmap(R.id.event_icon0,it) }
        }
        if (this@preview == WidgetSample.MONTH && visibility.amounts) {
            setTextViewText(R.id.month_title,"6 月 · 净支出")
            setTextViewText(R.id.month_net,"¥128.00")
            setTextViewText(R.id.month_expected,"预计 ¥36.00")
        }
    }

@Composable
private fun WidgetPreview(sample: WidgetSample, preview:RemoteViews) {
    key(preview) {
        AndroidView(
            modifier = Modifier.padding(horizontal = 12.dp).widthIn(max = 300.dp)
                .fillMaxWidth().height(sample.height.dp),
            factory = { context ->
                preview.apply(context,null).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                }
            },
        )
    }
}

@Composable
internal fun DesktopWidgetSettings() {
    val ctx = LocalContext.current
    val model = LocalContent.current
    var open by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    val prefs=remember(ctx) { ctx.visibility() }
    var visibility by remember { mutableStateOf(prefs.widgetVisibility()) }
    fun set(key:String,enabled:Boolean) {
        prefs.edit().putBoolean("icons",visibility.icons).putBoolean(key,enabled).apply()
        visibility=prefs.widgetVisibility()
        if (!enabled) clearDesktopDetails(ctx.applicationContext,key=="amounts")
        desktopRevision.intValue++
    }
    PreferenceRow("桌面小组件",Glyph.STACK,subBlue,action={open=true})
    if(open) SubSheet("桌面小组件",{open=false},cancel="关闭") {
        val manager=AppWidgetManager.getInstance(ctx)
        var dark by remember { mutableStateOf(prefs.getBoolean("pin_dark",false)) }
        val canPin = manager?.isRequestPinAppWidgetSupported == true
        Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            TwoWayPicker("浅色","深色",dark) {
                dark=it
                prefs.edit().putBoolean("pin_dark",it).apply()
            }
            Text(if (canPin) "配色仅用于新添加的小组件，添加后保持不变。" else
                "长按桌面空白处，在「密码证件夹」中选择对应的浅色或深色小组件。",
                Modifier.padding(horizontal=12.dp),color=subDim,fontSize=13.sp)
            SubGroup {
                WidgetSample.entries.forEachIndexed { index,sample ->
                    if (index>0) SubLine()
                    val preview = remember(ctx,sample,dark,visibility) { sample.preview(ctx,dark,visibility) }
                    val pin: (() -> Unit)? = if (canPin) ({
                        val extras = Bundle().apply {
                            putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, preview)
                        }
                        val accepted = runCatching {
                            val success = PendingIntent.getBroadcast(ctx,0,
                                Intent(ctx,QuickWidget::class.java).setAction(widgetPinned),PendingIntent.FLAG_IMMUTABLE)
                            manager.requestPinAppWidget(sample.provider(ctx,dark),extras,success)
                        }.getOrDefault(false)
                        if (!accepted) model.report("请长按桌面空白处添加小组件")
                    }) else null
                    SubSelect(ctx.getString(sample.title),if (canPin) "添加到桌面" else "",pin)
                    Box(Modifier.fillMaxWidth().padding(bottom=12.dp),contentAlignment=Alignment.Center) {
                        WidgetPreview(sample,preview)
                    }
                }
            }
            Text("跨日后桌面日期可能延迟更新，解锁应用即可刷新。",Modifier.padding(horizontal=12.dp),
                color=subDim,fontSize=13.sp)
            SubGroup {
                SubToggle("显示内置图标",visibility.icons) { if(it) confirm="icons" else set("icons",false) }
                SubLine()
                SubToggle("显示订阅名称",visibility.names) { if(it) confirm="names" else set("names",false) }
                SubLine()
                SubToggle("显示订阅金额",visibility.amounts) { if(it) confirm="amounts" else set("amounts",false) }
            }
            Text("图标和名称仅用于近期安排。解锁应用后刷新，锁定后桌面仍可见。",Modifier.padding(horizontal=12.dp),
                color=subDim,fontSize=13.sp)
        }
        confirm?.let { option ->
            val what=when(option) {
                "icons" -> "订阅的内置图标"
                "names" -> "订阅名称"
                else -> "订阅金额"
            }
            VaultDialog("在桌面显示$what？",Glyph.EYE,{confirm=null},
                DialogAction("允许显示") { set(option,true);confirm=null },
                description="桌面启动器会接收这些信息，应用锁定后也能看到。请确认仅在自己的设备上开启。")
        }
    }
}
