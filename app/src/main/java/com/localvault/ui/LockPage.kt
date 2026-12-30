package com.localvault.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localvault.data.security.BiometricAuth
import com.localvault.domain.security.PinPolicy

@Composable
internal fun LockPage(ui: GateUiState, opening: Boolean, bioEnabled: Boolean, auth: BiometricAuth,
    gate: VaultViewModel, biometric: (Boolean) -> Unit) {
    val biometricAvailable = bioEnabled && remember(auth, bioEnabled) { auth.available() }
    val palette = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize().background(palette.surface).imePadding(),
        contentAlignment = Alignment.Center) {
        val compact = maxHeight < 560.dp
        val busy = opening || ui.loading
        val scale by animateFloatAsState(if (busy) .88f else 1f, spring(.72f, 360f), label = "lock")
        val diameter = ((maxHeight - 286.dp) / 4).coerceIn(50.dp, 76.dp)
            .coerceAtMost(((maxWidth - 66.dp) / 3).coerceAtLeast(48.dp))
        Column(Modifier.widthIn(max = 426.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = if (compact) 10.dp else 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 18.dp)) {
            CompositionLocalProvider(LocalContentColor provides palette.primary) {
                VaultIcon(Glyph.LOCK, modifier = Modifier.size(if (compact) 36.dp else 54.dp)
                    .graphicsLayer { scaleX = scale; scaleY = scale })
            }
            Text(if (ui.needsSetup) "创建密码证件夹" else "密码证件夹",
                Modifier.semantics { heading() },
                fontSize = if (compact) 22.sp else 27.sp, lineHeight = 32.sp, letterSpacing = (-.6).sp,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            key(ui.needsSetup, ui.inputEpoch) {
                PinForm(ui, busy, biometricAvailable, { biometric(false) }, gate::submit, diameter, gate.feedback::pinKey)
            }
        }
    }
}

@Composable
private fun PinForm(ui: GateUiState, busy: Boolean, biometricAvailable: Boolean,
    biometric: () -> Unit, onSubmit: (CharArray) -> Unit, diameter: Dp, pinKey: () -> Unit) {
    val focus = LocalFocusManager.current
    val palette = MaterialTheme.colorScheme
    // Never save PIN input in Bundle state. inputEpoch discards both strings on pause.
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
    if (ui.needsSetup) {
        Text("设置 6–64 位数字 PIN，避免连续或重复的数字。", style = MaterialTheme.typography.bodyMedium,
            color = palette.onSurfaceVariant)
        @Composable fun field(value: String, label: String, last: Boolean, invalid: Boolean, change: (String) -> Unit) {
            TextField(value, {
                if (it.length <= 64 && it.all { c -> c in '0'..'9' }) { change(it); mismatch = false }
            }, modifier = Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
                enabled = enabled, isError = invalid, shape = MaterialTheme.shapes.medium,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = palette.surfaceContainer, unfocusedContainerColor = palette.surfaceContainer,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    errorContainerColor = palette.error.copy(alpha = .09f), errorIndicatorColor = Color.Transparent,
                ),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword,
                    imeAction = if (last) ImeAction.Done else ImeAction.Next),
                keyboardActions = KeyboardActions(onDone = { submit() }))
        }
        field(pin, "设置 PIN", false, ui.error != null) { pin = it }
        field(confirmation, "再次输入 PIN", true, mismatch) { confirmation = it }
    } else {
        BasicTextField(pin, { candidate ->
            if (candidate.length <= 64 && candidate.all { it in '0'..'9' }) pin = candidate
        }, Modifier.fillMaxWidth().heightIn(min = 40.dp).semantics { contentDescription = "解锁 PIN"; password() },
            singleLine = true, enabled = enabled,
            visualTransformation = PasswordVisualTransformation('●'),
            cursorBrush = SolidColor(palette.primary),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, showKeyboardOnFocus = false,
                imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            textStyle = MaterialTheme.typography.titleMedium.copy(
                color = palette.onSurface, textAlign = TextAlign.Center, letterSpacing = 7.sp),
            decorationBox = { input ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (pin.isEmpty()) Text("输入 PIN", color = palette.onSurfaceVariant, fontSize = 16.sp)
                    input()
                }
            })
    }
    if (error != null) Text(error, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = palette.error, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    if (!ui.needsSetup) {
        Column(Modifier.widthIn(max = diameter * 3 + 68.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(if (diameter < 60.dp) 8.dp else 14.dp)) {
            repeat(4) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    for (col in 0..2) {
                        val n = 3 * row + col + 1
                        when (n) {
                            10 -> if (!biometricAvailable) Spacer(Modifier.size(diameter))
                                else IconButton(biometric, Modifier.size(diameter), enabled = enabled) {
                                    CompositionLocalProvider(LocalContentColor provides palette.primary) {
                                        VaultIcon(Glyph.BIOMETRIC, "使用指纹或面部识别", Modifier.size(33.dp))
                                    }
                                }
                            12 -> IconButton({ pin = pin.dropLast(1); pinKey() }, Modifier.size(diameter),
                                enabled = enabled && pin.isNotEmpty()) {
                                VaultIcon(Glyph.BACK, "退格", Modifier.size(28.dp))
                            }
                            else -> {
                                val digit = if (n == 11) 0 else n
                                Surface(onClick = {
                                    if (pin.length < 64) {
                                        pin += digit.toString()
                                        pinKey()
                                    }
                                }, modifier = Modifier.size(diameter), enabled = enabled && pin.length < 64,
                                    shape = CircleShape, color = palette.surfaceContainer, contentColor = palette.onSurface) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(digit.toString(), fontSize = if (diameter < 60.dp) 23.sp else 28.sp,
                                            fontWeight = FontWeight.Medium, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    Button(submit, enabled = ready, modifier = Modifier.widthIn(max = if (ui.needsSetup) 396.dp else diameter * 3 + 68.dp)
        .fillMaxWidth().heightIn(min = 52.dp), shape = CircleShape) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
        }
        Text(when {
            ui.loading -> "正在载入"
            busy && ui.needsSetup -> "正在创建"
            busy -> "正在解锁"
            ui.needsSetup -> "创建密码证件夹"
            else -> "解锁"
        }, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}
