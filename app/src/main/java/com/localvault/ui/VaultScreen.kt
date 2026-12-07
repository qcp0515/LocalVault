package com.localvault.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import com.localvault.domain.model.EntrySummary
import com.localvault.domain.model.EntryCategory
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localvault.domain.security.VaultState



// Generic data solely for preparing the first list layout behind the opaque lock screen.
private val warmRows = listOf(EntrySummary("preview", "账号", "", EntryCategory.WEBSITE, 0))

@Composable
fun VaultScreen(
    gate: VaultViewModel,
    model: VaultContentViewModel,
    foreground: Boolean,
    biometric: (Boolean) -> Unit,
) {
    // Keep launchers registered while the external file picker has focus.
    val exportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"), model::writeExport,
    )
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { model.queueImport(it) }
    val verifyPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { model.queueImport(it, true) }
    val ui by gate.ui.collectAsStateWithLifecycle()
    val vault by gate.vaultState.collectAsStateWithLifecycle()
    val notice by model.message.collectAsStateWithLifecycle()
    val bioEnabled by model.biometric.enabled.collectAsStateWithLifecycle()
    val opening by model.biometric.opening.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(notice, foreground) {
        if (foreground && notice != null) {
            snackbar.showSnackbar(requireNotNull(notice))
            model.clearMessage()
        }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            if (!foreground) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface))
                return@Box
            }
            val unlocked = vault as? VaultState.Unlocked
            val data by model.page.collectAsStateWithLifecycle()
            val progress = remember { Animatable(0f) }
            var positioned by remember(unlocked) { mutableStateOf(false) }
            var reveal by remember(unlocked) { mutableStateOf(false) }
            var warmed by remember { mutableStateOf(false) }
            var prepare by remember { mutableStateOf(false) }
            LaunchedEffect(opening, ui.busy, unlocked) {
                if (!warmed && (opening || ui.busy) && tab == 0) {
                    withFrameNanos { }
                    prepare = true
                } else if (unlocked == null) prepare = false
            }
            val homeReady = unlocked != null && data?.generation == unlocked.generation
            LaunchedEffect(unlocked, positioned) {
                if (unlocked == null) {
                    progress.animateTo(0f, tween(230))
                } else if (positioned) {
                    // The first non-empty layout and initial list query finish before moving either layer.
                    withFrameNanos { }
                    warmed = true
                    reveal = true
                    progress.animateTo(1f, tween(300))
                }
            }
            if (homeReady || (prepare && !warmed && tab == 0)) {
                val input = if (reveal) Modifier else Modifier.clearAndSetSemantics {}.pointerInput(Unit) {
                    awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
                }
                Box(Modifier.fillMaxSize().then(input).onGloballyPositioned { if (homeReady) positioned = true }.graphicsLayer {
                    alpha = if (reveal) progress.value else 0f
                    translationY = (1f - progress.value) * size.height / 10f
                }) {
                    VaultHome(model, if (homeReady) data!!.entries else warmRows, tab, { if (homeReady) tab = it }, gate::lock, biometric,
                        export = { exportPicker.launch("localvault-backup.json") },
                        import = { importPicker.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) },
                        verify = { verifyPicker.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) })
                }
            }
            val lockVisible by remember { derivedStateOf { progress.value < 1f } }
            if (!homeReady || !reveal || lockVisible) {
                Box(Modifier.fillMaxSize().graphicsLayer {
                    alpha = if (unlocked != null && !reveal) 1f else 1f - progress.value
                    translationY = -progress.value * size.height / 12f
                }) {
                    LockPage(ui, opening || ui.busy || unlocked != null, bioEnabled, model.biometric, gate, biometric)
                }
            }
        }
    }
}
