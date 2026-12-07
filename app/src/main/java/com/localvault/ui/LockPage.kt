package com.localvault.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.localvault.data.security.BiometricAuth
import com.localvault.domain.security.PinPolicy

@Composable
internal fun LockPage(ui: GateUiState, opening: Boolean, bioEnabled: Boolean, auth: BiometricAuth,
    gate: VaultViewModel, biometric: (Boolean) -> Unit) {
    val biometricAvailable = bioEnabled && remember(auth, bioEnabled) { auth.available() }
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).imePadding(),
        contentAlignment = Alignment.Center) {
        val compact = maxHeight < 500.dp
        Column(Modifier.widthIn(max = 440.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = if (compact) 12.dp else 28.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 24.dp)) {
            VaultCover(if (ui.needsSetup) "创建密码库" else "解锁密码库", compact)
            key(ui.needsSetup, ui.inputEpoch) {
                PinForm(ui, opening || ui.loading, biometricAvailable, { biometric(false) }, gate::submit)
            }
        }
    }
}

@Composable
private fun VaultCover(title: String, compact: Boolean) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .5f
    val base = lerp(colors.primary, Color(0xFF13172E), if (dark) .62f else .52f)
    val edge = lerp(base, colors.primary, if (dark) .24f else .56f)
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
        .background(Brush.linearGradient(listOf(base, edge)))) {
        Canvas(Modifier.matchParentSize()) {
            // The engraved dial sits beyond the right edge of the cover.
            val hub = Offset(size.width * .96f, size.height * .49f)
            val radius = size.height * .62f
            for (scale in listOf(1.08f, .96f, .70f, .63f)) {
                drawCircle(Color.White.copy(alpha = .15f), radius * scale, hub, style = Stroke(1.dp.toPx()))
            }
            repeat(60) { tick ->
                val major = tick % 5 == 0
                rotate(tick * 6f - 18f, hub) {
                    drawLine(Color.White.copy(alpha = if (major) .56f else .23f),
                        Offset(hub.x, hub.y - radius * .90f),
                        Offset(hub.x, hub.y - radius * if (major) .75f else .84f),
                        if (major) 2.dp.toPx() else 1.dp.toPx())
                }
            }
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = .12f), Color.Transparent),
                center = hub, radius = radius * .62f), radius * .62f, hub)
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = if (compact) 14.dp else 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CompositionLocalProvider(LocalContentColor provides Color.White) {
                    VaultIcon(Glyph.LOCK, modifier = Modifier.size(18.dp))
                    Text("LocalVault", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(if (compact) 10.dp else 52.dp))
            Text(title, Modifier.semantics { heading() }, color = Color.White,
                style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PinForm(ui: GateUiState, busy: Boolean, biometricAvailable: Boolean,
    biometric: () -> Unit, onSubmit: (CharArray) -> Unit) {
    val focus = LocalFocusManager.current
    var pin by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var mismatch by remember { mutableStateOf(false) }
    LaunchedEffect(busy) { if (busy) { pin = ""; confirmation = ""; focus.clearFocus() } }
    val enabled = !busy && !ui.unavailable
    val ready = enabled && pin.length >= PinPolicy.MIN_LENGTH && (!ui.needsSetup || confirmation.isNotEmpty())
    val submit = {
        if (ready) {
            if (ui.needsSetup && pin != confirmation) mismatch = true
            else {
                val owned = pin.toCharArray()
                pin = ""
                confirmation = ""
                focus.clearFocus()
                onSubmit(owned)
            }
        }
    }
    val error = if (mismatch) "两次输入的 PIN 不一致。" else ui.error
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (ui.needsSetup) Text("设置 6–64 位数字 PIN，避免连续或重复的数字。", style = MaterialTheme.typography.bodyMedium)
        @Composable fun field(value: String, label: String, last: Boolean, invalid: Boolean, change: (String) -> Unit) {
            OutlinedTextField(value, {
                if (it.length <= 64 && it.all { c -> c in '0'..'9' }) { change(it); mismatch = false }
            }, modifier = Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
                enabled = enabled, isError = invalid, shape = RoundedCornerShape(16.dp),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword,
                    imeAction = if (last) ImeAction.Done else ImeAction.Next),
                keyboardActions = KeyboardActions(onDone = { submit() }))
        }
        field(pin, if (ui.needsSetup) "设置 PIN" else "解锁 PIN", !ui.needsSetup, ui.error != null) { pin = it }
        if (ui.needsSetup) field(confirmation, "再次输入 PIN", true, mismatch) { confirmation = it }
        if (error != null) Text(error, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        Button(submit, enabled = ready, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
            shape = RoundedCornerShape(16.dp)) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
            }
            Text(when {
                ui.loading -> "正在载入"
                busy && ui.needsSetup -> "正在创建密码库"
                busy -> "正在打开密码库"
                ui.needsSetup -> "创建密码库"
                else -> "解锁"
            }, style = MaterialTheme.typography.titleSmall)
            if (!busy) { Spacer(Modifier.width(8.dp)); VaultIcon(Glyph.ARROW, modifier = Modifier.size(18.dp)) }
        }
        if (!ui.needsSetup && biometricAvailable) OutlinedButton(biometric, enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp), shape = RoundedCornerShape(16.dp)) {
            VaultIcon(Glyph.BIOMETRIC, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text("使用指纹或面部识别")
        }
    }
}
