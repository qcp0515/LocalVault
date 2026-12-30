package com.localvault.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import com.localvault.BuildConfig
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localvault.data.settings.ThemeMode
import com.localvault.data.settings.VaultPreferences
import com.localvault.ui.theme.ContinuousCorners
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

@Composable
internal fun Appearance(
    model: VaultContentViewModel, clearance: Dp, biometric: (Boolean) -> Unit,
    export: () -> Unit, import: () -> Unit, verify: () -> Unit, changePin: () -> Unit,
    lock: () -> Unit, icons: () -> Unit, generate: () -> Unit, prefs: JSONObject,
    toggle: (String, Boolean) -> Unit, scroll: ScrollState,
) {
    val context = LocalContext.current
    val settings by model.settings.collectAsStateWithLifecycle()
    val bioEnabled by model.biometric.enabled.collectAsStateWithLifecycle()
    val available = remember(bioEnabled) { model.biometric.available() }
    val changes by model.backupChanges.collectAsStateWithLifecycle()
    val reduced = prefs.optBoolean("reduced", false)
    val tiled = prefs.optBoolean("tiled", false)
    val reminders = prefs.optBoolean("reminders", true)
    var notifications by remember(context) { mutableStateOf(remindersAllowed(context)) }
    androidx.lifecycle.compose.LifecycleResumeEffect(context) {
        notifications = remindersAllowed(context)
        onPauseOrDispose { }
    }
    val blue = Color(0xFF167DFF)
    val gray = Color(0xFF737A89)
    var pickingTimeout by remember { mutableStateOf(false) }
    var confirmingCapture by remember { mutableStateOf(false) }
    fun timeoutLabel(m: Int) = if (m == 0) "立即" else "$m 分钟"
    fun openSettings(intent: Intent, failure: String) {
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            model.report(failure)
        } catch (_: SecurityException) {
            model.report(failure)
        }
    }
    FrostedPage("设置", actions = { RoundTool(Glyph.LOCK, "立即锁定", lock) }) { inset ->
        Column(Modifier.fillMaxSize().verticalScroll(scroll)
            .padding(top = inset, bottom = clearance + 16.dp)) {
            GroupTitle("外观", 11.dp)
            Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.SYSTEM).forEach { mode ->
                    PreviewTile(mode.label, mode == settings.theme, Modifier.weight(1f), reduced,
                        { model.theme(mode) }) { themeSample(mode) }
                }
            }
            GroupTitle("卡片布局", 20.dp)
            Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(false, true).forEach { flat ->
                    PreviewTile(if (flat) "平铺" else "堆叠", tiled == flat, Modifier.weight(1f), reduced,
                        { toggle("tiled", flat) }) { layoutSample(flat) }
                }
            }
            GroupTitle("安全与隐私")
            SubGroup {
                PreferenceRow("隐藏账号与证件号", Glyph.HIDE, gray,
                    checked = prefs.optBoolean("hidden", true), reduced = reduced,
                    change = { toggle("hidden", it) })
                SubLine()
                PreferenceRow("允许截屏和录屏", Glyph.DESKTOP, Color(0xFF5269C4),
                    checked = settings.allowScreenCapture, reduced = reduced,
                    change = { if (it) confirmingCapture = true else model.screenCapture(false) })
                SubLine()
                PreferenceRow("后台自动锁定", Glyph.REFRESH, Color(0xFF4E76CB),
                    summary = timeoutLabel(settings.lockMinutes), action = { pickingTimeout = true })
                SubLine()
                PreferenceRow("修改 PIN", Glyph.EDIT, Color(0xFF5A58CA), action = changePin)
                SubLine()
                if (available || bioEnabled) {
                    PreferenceRow("生物识别", Glyph.BIOMETRIC, Color(0xFF1FA769),
                        checked = bioEnabled, reduced = reduced, change = {
                            if (it) biometric(true) else model.disableBiometric()
                        })
                    if (bioEnabled && available) {
                        SubLine()
                        PreferenceRow("重新启用生物识别", Glyph.BIOMETRIC, Color(0xFF1FA769), action = { biometric(true) })
                    }
                } else {
                    PreferenceRow("强生物识别", Glyph.BIOMETRIC, gray, summary = "设备未配置或不可用")
                }
                SubLine()
                PreferenceRow("系统自动填充", Glyph.WEB, blue, action = {
                    openSettings(Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE,
                        Uri.parse("package:" + context.packageName)), "请在系统设置中选择自动填充服务。")
                })
            }
            Footnote("息屏或重启后需解锁。复制密码后会在 30 秒后尝试清除，系统限制可能导致延迟。")
            GroupTitle("偏好设置")
            SubGroup {
                PreferenceRow(REMINDER_TITLE, null, Color(0xFFFF4740), checked = reminders,
                    reduced = reduced, change = { toggle("reminders", it) })
                SubLine()
                PreferenceRow("系统通知", Glyph.SETTINGS, Color(0xFFE75F56),
                    summary = if (notifications) "已允许" else "未开启",
                    action = {
                        openSettings(reminderSettings(context), "请在系统设置中管理通知。")
                    })
                SubLine()
                DesktopWidgetSettings()
                SubLine()
                PreferenceRow("减弱动态效果", Glyph.STACK, Color(0xFF8158DA), checked = reduced, reduced = reduced,
                    change = { toggle("reduced", it) })
                SubLine()
                PreferenceRow("振动反馈", Glyph.PHONE, Color(0xFF26A4AB), checked = settings.haptics,
                    reduced = reduced, change = { model.haptics(it) })
                SubLine()
                PreferenceRow("密码生成器", Glyph.SPARK, Color(0xFFED8B20), action = generate)
                SubLine()
                PreferenceRow("图标库", Glyph.BOX, Color(0xFF6578DD), action = icons)
            }
            GroupTitle("加密备份")
            SubGroup {
                PreferenceRow("导出加密备份", Glyph.ARROW, blue, action = export)
                SubLine()
                PreferenceRow("校验备份文件", Glyph.CHECK, Color(0xFF22AA73), action = verify)
                SubLine()
                PreferenceRow("导入加密备份", Glyph.BACK, blue, action = import)
            }
            if (settings.lastBackup == 0L) {
                Footnote("尚无成功备份记录。备份使用独立口令。")
            } else {
                val previous = remember(settings.lastBackup) {
                    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(settings.lastBackup))
                }
                Footnote("上次备份  $previous\n此后有 $changes 条记录变更")
            }
            Text("密码证件夹  ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", Modifier.fillMaxWidth().padding(top = 24.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
    }
    if (confirmingCapture) {
        VaultDialog(
            title = "允许截屏和录屏？",
            glyph = Glyph.DESKTOP,
            description = "解锁后，屏幕上显示的密码、证件照片等可能被截取、录制或共享。此设置会保留，建议用完后关闭。",
            dismiss = { confirmingCapture = false },
            confirm = DialogAction("允许") {
                confirmingCapture = false
                model.screenCapture(true)
            },
        )
    }
    if (pickingTimeout) {
        SubscriptionChoice("后台自动锁定",
            VaultPreferences.ALLOWED_MINUTES.map { it.toString() to timeoutLabel(it) },
            settings.lockMinutes.toString(), onDismiss = { pickingTimeout = false },
            onPick = { model.timeout(it.toInt()); pickingTimeout = false })
    }
}

@Composable
private fun GroupTitle(text: String, before: Dp = 23.dp) {
    Text(text, Modifier.padding(top = before, bottom = 9.dp).semantics { heading() },
        fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun Footnote(text: String) {
    Text(text, Modifier.padding(start = 13.dp, end = 12.dp, top = 8.dp),
        fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun PreferenceRow(
    title: String, icon: Glyph?, color: Color, summary: String = "",
    checked: Boolean? = null, reduced: Boolean = false,
    change: ((Boolean) -> Unit)? = null, action: (() -> Unit)? = null,
) {
    val interaction = when {
        checked != null && change != null -> Modifier.toggleable(checked, interactionSource = null, indication = null, role = Role.Switch, onValueChange = change)
        action != null -> Modifier.clickable(role = Role.Button, onClick = action)
        else -> Modifier
    }
    Row(Modifier.fillMaxWidth().then(interaction).heightIn(min = 58.dp)
        .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        Box(Modifier.size(31.dp).background(color, ContinuousCorners(9.dp)), contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                if (icon != null) VaultIcon(icon, modifier = Modifier.size(20.dp)) else ReminderBell()
            }
        }
        Text(title, Modifier.weight(1f), fontSize = 16.sp, lineHeight = 22.sp)
        if (summary.isNotEmpty()) Text(summary, Modifier.widthIn(max = 123.dp), fontSize = 15.sp,
            lineHeight = 20.sp, textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurfaceVariant)
        when {
            checked != null -> PreferenceSwitch(checked, reduced)
            action != null -> {
                val tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .62f)
                Canvas(Modifier.width(9.dp).height(17.dp)) {
                    val a = Offset(1.dp.toPx(), 3.dp.toPx())
                    val b = Offset(size.width - 1.dp.toPx(), center.y)
                    drawLine(tint, a, b, 1.8.dp.toPx(), StrokeCap.Round)
                    drawLine(tint, b, Offset(a.x, size.height - a.y), 1.8.dp.toPx(), StrokeCap.Round)
                }
            }
        }
    }
}

@Composable
private fun ReminderBell() {
    val bell = remember {
        Path().apply {
            moveTo(10f, 1.5f)
            cubicTo(2f, 1.5f, 5.6f, 10.8f, 2.3f, 13.7f)
            lineTo(2.3f, 15f)
            lineTo(17.7f, 15f)
            lineTo(17.7f, 13.7f)
            cubicTo(14.4f, 10.8f, 18f, 1.5f, 10f, 1.5f)
            close()
            moveTo(8f, 17f)
            quadraticTo(10f, 20f, 12f, 17f)
        }
    }
    Canvas(Modifier.size(20.dp)) {
        withTransform({
            scale(size.width / 20f, size.height / 20f, Offset.Zero)
        }) { drawPath(bell, Color.White, style = androidx.compose.ui.graphics.drawscope.Stroke(1.7f,
            cap = StrokeCap.Round, join = StrokeJoin.Round)) }
    }
}

@Composable
internal fun PreferenceSwitch(checked: Boolean, reduced: Boolean = false) {
    val amount by animateFloatAsState(if (checked) 1f else 0f,
        if (reduced) snap() else spring(.8f, 530f), label = "preference-switch")
    val neutral = MaterialTheme.colorScheme.onSurface.copy(alpha = .16f)
    Box(Modifier.size(45.dp, 27.dp).background(lerp(neutral, Color(0xFF34C759), amount.coerceIn(0f, 1f)), CircleShape)
        .padding(2.dp)) {
        Spacer(Modifier.offset(x = 18.dp * amount).size(23.dp).shadow(2.dp, CircleShape).background(Color.White, CircleShape))
    }
}

@Composable
private fun PreviewTile(
    label: String, checked: Boolean, modifier: Modifier, reduced: Boolean,
    choose: () -> Unit, sample: DrawScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val focus by animateFloatAsState(if (checked) 1f else 0f,
        if (reduced) snap() else spring(.9f, 460f), label = "selected-tile")
    val border = colors.primary.copy(alpha = focus.coerceIn(0f, 1f))
    Column(modifier.selectable(checked, role = Role.RadioButton, onClick = choose,
        interactionSource = null, indication = null), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().border(2.5.dp, border, ContinuousCorners(23.dp)).padding(4.dp)) {
            Canvas(Modifier.fillMaxWidth().height(89.dp).clip(ContinuousCorners(19.dp))
                .background(colors.surfaceContainer).border(1.dp, colors.onSurface.copy(alpha = .07f),
                    ContinuousCorners(19.dp)), onDraw = sample)
        }
        Text(label, Modifier.padding(top = 5.dp), fontSize = 14.sp, maxLines = 2,
            color = if (checked) colors.primary else colors.onSurface, textAlign = TextAlign.Center,
            fontWeight = if (checked) FontWeight.Medium else FontWeight.Normal)
    }
}

private fun DrawScope.tilePath(origin: Offset, extent: Size, radius: Dp): Path {
    val outline = ContinuousCorners(radius).createOutline(extent, layoutDirection, this)
    return (outline as Outline.Generic).path.apply { translate(origin) }
}

private fun DrawScope.themeSample(mode: ThemeMode) {
    fun drawPage(dark: Boolean) {
        val ink = if (dark) Color(0xFFF5F5F7) else Color(0xFF232325)
        drawRect(if (dark) Color(0xFF131315) else Color.White)
        val w = size.width
        val h = size.height
        drawPath(tilePath(Offset(.13f * w, .19f * h), Size(.46f * w, .13f * h), 5.dp), ink)
        repeat(2) { n ->
            drawPath(tilePath(Offset(.13f * w, (.44f + n * .235f) * h),
                Size(.74f * w, .17f * h), 5.dp), ink.copy(alpha = .16f))
        }
    }
    drawPage(mode == ThemeMode.DARK)
    if (mode == ThemeMode.SYSTEM) {
        val boundary = Path().apply {
            moveTo(size.width * .74f, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width, size.height)
            lineTo(size.width * .28f, size.height)
            close()
        }
        clipPath(boundary) { drawPage(true) }
    }
}

private fun DrawScope.layoutSample(flat: Boolean) {
    val w = size.width * .74f
    val h = size.height
    val left = (size.width - w) / 2f
    val tones = listOf(Color(0xFF0CA56E), Color(0xFF3560B9), Color(0xFFCF4150))
    repeat(3) { i ->
        val top = h * (.13f + (if (flat) .265f else .175f) * i)
        val height = h * if (flat) .21f else .39f
        val gradient = Brush.horizontalGradient(listOf(tones[i], lerp(tones[i], Color.White, .24f)))
        drawPath(tilePath(Offset(left, top), Size(w, height), 7.dp), gradient)
        val badge = 7.dp.toPx()
        val y = top + if (flat) (height - badge) / 2f else 4.dp.toPx()
        drawPath(tilePath(Offset(left + badge, y), Size(badge, badge), 2.dp), Color.White.copy(alpha = .91f))
        drawPath(tilePath(Offset(left + 2.6f * badge, y + badge / 4f),
            Size(w * .28f, badge / 2f), 2.dp), Color.White.copy(alpha = .83f))
    }
}
