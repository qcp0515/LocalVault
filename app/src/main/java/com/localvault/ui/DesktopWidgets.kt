package com.localvault.ui

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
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
import android.view.LayoutInflater
import android.view.View
import android.widget.RemoteViews
import androidx.compose.foundation.isSystemInDarkTheme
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

// Only a destination and public calendar date cross the launcher boundary.
private const val PREFIX = "com.localvault.widget."
private const val SETTINGS = "desktop_visibility"
private fun Context.visibility() = getSharedPreferences(SETTINGS,Context.MODE_PRIVATE)
private enum class WidgetSample(
    val provider: Class<out AppWidgetProvider>, val title: Int, val layout: Int, val height: Int,
) {
    QUICK(QuickWidget::class.java, R.string.widget_quick_title, R.layout.widget_quick, 72),
    WEEK(WeekWidget::class.java, R.string.widget_week_title, R.layout.widget_week, 152),
    MONTH(MonthWidget::class.java, R.string.widget_month_title, R.layout.widget_month, 136)
}

internal class WidgetRoute {
    var action by mutableStateOf("")
    fun accept(intent: Intent) {
        val name = intent.action ?: return
        if (name.startsWith(PREFIX) && name.length <= 60) action = name.removePrefix(PREFIX)
    }
}
internal val LocalWidgetRoute = staticCompositionLocalOf<WidgetRoute?> { null }

private fun Context.target(dest:String): PendingIntent = PendingIntent.getActivity(this,0,
    Intent(this,MainActivity::class.java).setAction(PREFIX+dest)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

internal fun quickView(ctx:Context) = RemoteViews(ctx.packageName,R.layout.widget_quick).apply {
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
                          val name:String="", val asset:String?=null, val price:String="")

internal fun weekView(ctx:Context,today:LocalDate,lines:List<DesktopItem>,pending:Int?) =
    RemoteViews(ctx.packageName,R.layout.widget_week).apply {
        val calendar = ctx.target("calendar")
        setOnClickPendingIntent(R.id.widget_root,calendar)
        setTextViewText(R.id.week_pending, when(pending) {
            null -> "解锁刷新"
            0 -> "未来七天"
            else -> "待确认 $pending 笔"
        })
        setOnClickPendingIntent(R.id.week_pending,ctx.target("subscription"))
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
            setTextColor(id,ctx.getColor(if(index==0) R.color.widget_today_ink else R.color.widget_ink))
            setOnClickPendingIntent(id,ctx.target(if(due.isNotEmpty() && due.all{it.doc}) "document" else "date.$day"))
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
                listOf(item.kind.removePrefix(whenText),item.name,item.price)
                    .filter(String::isNotBlank).joinToString("  ")
            }
            val dest = when {
                item==null -> calendar
                item.doc -> ctx.target("document")
                else -> ctx.target("date.${item.day}")
            }
            setTextViewText(labels[i],title)
            setTextViewText(eventDates[i],whenText)
            setViewVisibility(eventDates[i],if (item == null) View.GONE else View.VISIBLE)
            setOnClickPendingIntent(eventDates[i],dest)
            setOnClickPendingIntent(labels[i],dest)
            setOnClickPendingIntent(icons[i],dest)
            val bitmap = item?.asset?.let { path ->
                runCatching { ctx.assets.open(path).use { input ->
                    BitmapFactory.decodeStream(input,null,BitmapFactory.Options().apply { inSampleSize=if(path=="sakuracat.png")16 else 2 })
                } }.getOrNull()
            }
            if (bitmap!=null) setImageViewBitmap(icons[i],bitmap)
            else setImageViewResource(icons[i],if(item?.doc==true || item?.kind?.contains("到期")==true || item?.kind=="已过期")
                R.drawable.widget_due else R.drawable.widget_renew)
        }
    }

private fun Context.monthRing(counts: List<Int>): Bitmap {
    val colors = intArrayOf(R.color.widget_paid, R.color.widget_pending, R.color.widget_expected)
    val total = counts.sum()
    val pieces = counts.count { it > 0 }
    val bitmap = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(3f, 3f)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 10f
    }
    if (pieces <= 1) {
        paint.color = getColor(if (total == 0) R.color.widget_neutral else colors[counts.indexOfFirst { it > 0 }])
        canvas.drawCircle(50f, 50f, 42f, paint)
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
                canvas.drawArc(8f,8f,92f,92f,angle + gap / 2f,sweep - gap,false,paint)
                angle += sweep
            }
        }
    }
    return bitmap
}

internal fun monthView(ctx:Context,today:LocalDate,periods:List<MoneyPeriod>?,amounts:Boolean) =
    RemoteViews(ctx.packageName,R.layout.widget_month).apply {
        val summary = WidgetMonthSummary(today,periods,amounts)
        setTextViewText(R.id.month_title,summary.title)
        setTextViewText(R.id.month_net,summary.total)
        setTextViewText(R.id.month_pending,summary.pendingText)
        setTextViewText(R.id.month_expected,summary.expectedText)
        setTextViewText(R.id.month_detail,summary.detail)
        setViewVisibility(R.id.month_detail,if (summary.detail.isEmpty()) View.GONE else View.VISIBLE)
        setImageViewBitmap(R.id.month_ring,ctx.monthRing(summary.counts))
        setTextViewText(R.id.month_count,summary.countText)
        setContentDescription(R.id.month_count,summary.description)
        setContentDescription(R.id.month_net,"${summary.total}，查看月度明细")
        setOnClickPendingIntent(R.id.widget_root,ctx.target("stats"))
        setOnClickPendingIntent(R.id.month_pending,ctx.target("subscription"))
        setOnClickPendingIntent(R.id.month_expected,ctx.target("calendar"))
    }

class QuickWidget : AppWidgetProvider() {
    override fun onUpdate(context:Context, manager:AppWidgetManager, ids:IntArray) {
        manager.updateAppWidget(ids,quickView(context))
    }
}

// The launcher owns the rendered view. No account, title, logo or amount is copied to disk here.
// Expire stale detail on the next system refresh. A fresh unlock supplies today's summary.
abstract class SummaryWidget : AppWidgetProvider() {
    override fun onUpdate(context:Context, manager:AppWidgetManager, ids:IntArray) {
        val today=LocalDate.now()
        val prefs=context.visibility()
        ids.filter { prefs.getLong("updated_$it",-1)!=today.toEpochDay() }.forEach {
            manager.updateAppWidget(it,if(this is WeekWidget) weekView(context,today,emptyList(),null)
                else monthView(context,today,null,false))
        }
    }
    override fun onDeleted(context:Context,ids:IntArray) {
        context.visibility().edit().also { edit -> ids.forEach { edit.remove("updated_$it") } }.apply()
    }
}
class WeekWidget : SummaryWidget()
class MonthWidget : SummaryWidget()

internal fun refreshDesktop(ctx:Context,rows:List<WalletRow>,catalog:Catalog,today:LocalDate) {
    val manager = AppWidgetManager.getInstance(ctx) ?: return
    val weeks = manager.getAppWidgetIds(ComponentName(ctx,WeekWidget::class.java))
    val months = manager.getAppWidgetIds(ComponentName(ctx,MonthWidget::class.java))
    if (weeks.isEmpty() && months.isEmpty()) return
    val prefs=ctx.visibility()
    val names=prefs.getBoolean("names",false)
    val amounts=prefs.getBoolean("amounts",false)
    val subscriptions=rows.filter { it.kind=="sub" && !it.id.startsWith("draft:") }.map { it.id to it.subscription() }
    if (weeks.isNotEmpty()) {
        val end=today.plusDays(6)
        val upcoming=subscriptions.events(today,end,today).filter {
            it.type==EventType.EXPECTED || it.type==EventType.PENDING || it.type==EventType.EXPIRY
        }.map { e ->
            DesktopItem(e.day,if(e.label=="到期") "订阅到期" else e.label,
                name=if(names)e.sub.title.take(20) else "",
                asset=if(names) catalog.resolve(e.sub.title,e.sub.icon)?.asset else null,
                price=if(amounts)e.text else "")
        }
        val documents=rows.filter { it.kind=="doc" && !it.id.startsWith("draft:") }.mapNotNull {
            val date=it.fields().optString("due").takeIf(String::isNotBlank)?.let { text ->
                runCatching { LocalDate.parse(text) }.getOrNull()
            }
            if(date!=null && date in today..end) DesktopItem(date,"证件到期",true) else null
        }
        val lines=(upcoming+documents).sortedBy { it.day }
        manager.updateAppWidget(weeks,weekView(ctx,today,lines,subscriptions.sumOf { it.second.pendingCount(today) }))
    }
    if (months.isNotEmpty()) {
        val month=YearMonth.from(today)
        val totals=subscriptions.events(month.atDay(1),month.atEndOfMonth(),today).moneyPeriods()
        manager.updateAppWidget(months,monthView(ctx,today,totals,amounts))
    }
    prefs.edit().also { edit -> (weeks+months).forEach { edit.putLong("updated_$it",today.toEpochDay()) } }.apply()
}

private val desktopRevision = mutableIntStateOf(0)
private val desktopDispatcher = Dispatchers.IO.limitedParallelism(1)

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

@Composable
private fun WidgetPreview(sample: WidgetSample, dark: Boolean) {
    // Use the same XML as the launcher. Only the sample strings are inflated here.
    key(sample, dark) {
        AndroidView(
            modifier = Modifier.padding(horizontal = 12.dp).widthIn(max = 300.dp)
                .fillMaxWidth().height(sample.height.dp),
            factory = { context ->
                val configuration = Configuration(context.resources.configuration).apply {
                    val mode = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                    uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
                }
                val themed = context.createConfigurationContext(configuration)
                LayoutInflater.from(context).cloneInContext(themed).inflate(sample.layout, null, false).apply {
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
    var names by remember { mutableStateOf(prefs.getBoolean("names",false)) }
    var amounts by remember { mutableStateOf(prefs.getBoolean("amounts",false)) }
    fun set(key:String,enabled:Boolean) {
        prefs.edit().putBoolean(key,enabled).apply()
        if(key=="names") names=enabled else amounts=enabled
        desktopRevision.intValue++
    }
    PreferenceRow("桌面小组件",Glyph.STACK,subBlue,action={open=true})
    if(open) SubSheet("桌面小组件",{open=false},cancel="关闭") {
        val manager=AppWidgetManager.getInstance(ctx)
        val systemDark = isSystemInDarkTheme()
        var darkPreview by remember { mutableStateOf(systemDark) }
        val canPin = manager?.isRequestPinAppWidgetSupported == true
        Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            SubGroup {
                SubToggle("深色预览",darkPreview) { darkPreview=it }
                if (!canPin) Text("长按桌面空白处，在小组件中选择「密码证件夹」。",
                    Modifier.padding(start=16.dp,end=16.dp,bottom=12.dp),color=subDim,fontSize=14.sp)
                WidgetSample.entries.forEach { sample ->
                    SubLine()
                    val pin: (() -> Unit)? = if (canPin) ({
                        val extras = Bundle().apply {
                            putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, RemoteViews(ctx.packageName,sample.layout))
                        }
                        val accepted = runCatching {
                            manager.requestPinAppWidget(ComponentName(ctx,sample.provider),extras,null)
                        }.getOrDefault(false)
                        if (!accepted) model.report("请长按桌面空白处添加小组件")
                    }) else null
                    SubSelect(ctx.getString(sample.title),if (canPin) "添加到桌面" else "",pin)
                    Box(Modifier.fillMaxWidth().padding(bottom=12.dp),contentAlignment=Alignment.Center) {
                        WidgetPreview(sample,darkPreview)
                    }
                }
            }
            SubGroup {
                SubToggle("显示订阅名称和内置图标",names) { if(it) confirm="names" else set("names",false) }
                SubLine()
                SubToggle("显示订阅金额",amounts) { if(it) confirm="amounts" else set("amounts",false) }
            }
            Text("桌面配色跟随系统，解锁应用后刷新。默认只展示日期、事项类型和笔数。",Modifier.padding(horizontal=12.dp),
                color=subDim,fontSize=13.sp)
        }
        confirm?.let { option ->
            val what=if(option=="names") "订阅名称和图标" else "订阅金额"
            VaultDialog("在桌面显示$what？",Glyph.EYE,{confirm=null},
                DialogAction("允许显示") { set(option,true);confirm=null },
                description="桌面启动器会接收这些信息，应用锁定后也能看到。请确认仅在自己的设备上开启。")
        }
    }
}
