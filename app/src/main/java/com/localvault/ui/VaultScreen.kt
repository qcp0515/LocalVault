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



// Retain navigation in memory without saving decrypted forms to the instance state.
internal class VaultNavigationState(val calendar: CalendarNavigation = CalendarNavigation()) {
    val settings = androidx.compose.foundation.ScrollState(0)
    val lists = List(3) { androidx.compose.foundation.lazy.LazyListState() }
    val library = mutableStateOf(false)
    val libraryList = androidx.compose.foundation.lazy.LazyListState()
    val libraryQuery = mutableStateOf("")
    val customOnly = mutableStateOf(false)
}
internal val LocalVaultNavigation = staticCompositionLocalOf { VaultNavigationState() }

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
        ActivityResultContracts.CreateDocument("application/octet-stream"), model::writeExport,
    )
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { model.queueImport(it) }
    val verifyPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { model.queueImport(it, true) }
    val ui by gate.ui.collectAsStateWithLifecycle()
    // Observe revocation even while the activity is stopped. Do not restore a
    // cached unlocked value on resume after an elapsed-time lock.
    val vault by gate.vaultState.collectAsState()
    val bioEnabled by model.biometric.enabled.collectAsStateWithLifecycle()
    val opening by model.biometric.opening.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val transfer=rememberTransfer(model)
    // Sheets and form data live only in the generation-keyed composition.
    val calendar = rememberSaveable(saver = CalendarNavigation.Saver) { CalendarNavigation() }
    val navigation = remember(calendar) { VaultNavigationState(calendar) }
    LaunchedEffect(vault) { if (vault !is VaultState.Unlocked) navigation.libraryQuery.value = "" }
    var lastVisibleGeneration by remember { mutableStateOf<Long?>(null) }
    CompositionLocalProvider(LocalTransfer provides transfer, LocalVaultNavigation provides navigation) {
        Scaffold(contentWindowInsets = ScaffoldDefaults.contentWindowInsets.only(
            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
        )) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                val unlocked = (vault as? VaultState.Unlocked)?.takeIf(gate::isCurrent)
                val data by model.page.collectAsStateWithLifecycle()
                val returning = unlocked != null && unlocked.generation == lastVisibleGeneration
                val progress = remember { Animatable(if (returning) 1f else 0f) }
                var positioned by remember(unlocked) { mutableStateOf(false) }
                var reveal by remember(unlocked) { mutableStateOf(returning) }
                var warmed by remember { mutableStateOf(false) }
                var prepare by remember { mutableStateOf(false) }
                LaunchedEffect(opening, ui.busy, unlocked) {
                    if (!warmed && (opening || ui.busy) && tab == 0) {
                        withFrameNanos { }
                        prepare = true
                    } else if (unlocked == null) prepare = false
                }
                val wallet by model.wallet.collectAsStateWithLifecycle()
                val homeReady = unlocked != null && data?.generation == unlocked.generation && wallet?.generation==unlocked.generation
                LaunchedEffect(unlocked, positioned) {
                    if (unlocked == null) {
                        progress.animateTo(0f, tween(230))
                    } else if (positioned) {
                        // The first non-empty layout and initial list query finish before moving either layer.
                        withFrameNanos { }
                        lastVisibleGeneration = unlocked.generation
                        warmed = true
                        reveal = true
                        progress.animateTo(1f, tween(300))
                    }
                }
                if (homeReady || (prepare && !warmed && tab == 0)) {
                    val windows = LocalCaptureWindows.current
                    val interactive = foreground && reveal && homeReady &&
                        (windows == null || windows.visibleGeneration == unlocked?.generation)
                    val input = if (interactive) Modifier else Modifier.clearAndSetSemantics {}.pointerInput(Unit) {
                        awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
                    }
                    Box(Modifier.fillMaxSize().then(input).onGloballyPositioned { if (homeReady) positioned = true }.graphicsLayer {
                        alpha = if (foreground && reveal) progress.value else 0f
                        translationY = (1f - progress.value) * size.height / 10f
                    }) {
                        key(if (homeReady) unlocked?.generation else null) {
                            CompositionLocalProvider(LocalDialogGeneration provides unlocked?.generation) {
                                WithServices(if (homeReady) wallet!!.rows else emptyList(), model) {
                                    if (homeReady && reveal) ReminderSchedule(wallet!!.rows, foreground)
                                    VaultHome(model, if (homeReady) data!!.entries else warmRows,
                                        tab, { if (homeReady) tab = it }, gate::lock, biometric,
                                        export = { exportPicker.launch("LocalVault.lvbackup") },
                                        import = { importPicker.launch(arrayOf("*/*")) },
                                        verify = { verifyPicker.launch(arrayOf("*/*")) },
                                        widgetsReady = widgetsReady(homeReady,foreground))
                                    if (homeReady && reveal) TransferResults(transfer, model)
                                }
                            }
                        }
                    }
                }
                val lockVisible by remember { derivedStateOf { progress.value < 1f } }
                // Keep readiness across a pause. The activity independently gates
                // visibility and capture by foreground state and live generation.
                if (homeReady && reveal && !lockVisible) CaptureReady(unlocked!!.generation)
                if (!foreground) {
                    PrivacyCover(tab)
                } else if (!homeReady || !reveal || lockVisible) {
                    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).graphicsLayer {
                        alpha = if (unlocked != null && !reveal) 1f else 1f - progress.value
                        translationY = -progress.value * size.height / 12f
                    }) {
                        LockPage(ui, opening || ui.busy || unlocked != null, bioEnabled, model.biometric, gate, biometric)
                    }
                    if (!homeReady && !prepare) VaultNoticeHost(model)
                }
            }
        }
    }
}


