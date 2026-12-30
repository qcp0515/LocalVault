package com.localvault.ui

import android.view.Window
import android.view.View
import android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.SecureFlagPolicy

// Activity-owned, main thread only. A Compose dialog has a separate Window, and
// Inherit alone won't update an already open dialog synchronously at onPause.
internal class CaptureWindows(
    private val host: Window,
    private val activeGeneration: () -> Long?,
    private val captureEnabled: () -> Boolean,
) {
    private class Modal(val generation: Long?, val privateInput: Boolean)
    private val dialogs = mutableMapOf<Window, Modal>()
    private val ready = mutableStateOf<Long?>(null)
    var visibleGeneration: Long?
        get() = ready.value
        set(value) {
            ready.value = value
            refresh()
        }

    fun register(window: Window, generation: Long?, privateInput: Boolean) {
        dialogs[window] = Modal(generation, privateInput)
        refresh()
    }

    fun unregister(window: Window) {
        dialogs.remove(window)
    }

    fun refresh() {
        val active = activeGeneration()
        val secure = active == null || visibleGeneration != active || !captureEnabled()
        if ((host.attributes.flags and FLAG_SECURE != 0) != secure) {
            host.setFlags(if (secure) FLAG_SECURE else 0, FLAG_SECURE)
        }
        // Each dialog has its own Android surface above the activity cover.
        // Hide it synchronously on pause, even if Compose has stopped drawing.
        for ((window, modal) in dialogs) {
            val hidden = active == null || active != modal.generation || active != visibleGeneration
            val disabled = FLAG_NOT_TOUCHABLE or FLAG_NOT_FOCUSABLE
            val mask = FLAG_SECURE or disabled
            val flags = (if (secure || hidden || modal.privateInput) FLAG_SECURE else 0) or
                (if (hidden) disabled else 0)
            val params = window.attributes
            val opacity = if (hidden) 0f else 1f
            if (params.alpha != opacity || (params.flags and mask) != flags) {
                params.alpha = opacity
                params.flags = (params.flags and mask.inv()) or flags
                window.attributes = params
            }
            window.decorView.importantForAccessibility = if (hidden)
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        }
    }
}

internal val LocalCaptureWindows = staticCompositionLocalOf<CaptureWindows?> { null }
internal val LocalDialogGeneration = staticCompositionLocalOf<Long?> { null }

@Composable
internal fun CaptureReady(generation: Long) {
    val windows = LocalCaptureWindows.current ?: return
    DisposableEffect(windows, generation) {
        onDispose { windows.visibleGeneration = null }
    }
    LaunchedEffect(windows, generation) {
        // Wait until the lock overlay has left the screen before opting in.
        withFrameNanos { }
        windows.visibleGeneration = generation
    }
}

@Composable
internal fun CaptureDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest, properties) {
        val windows = LocalCaptureWindows.current
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val generation = LocalDialogGeneration.current
        if (windows != null && window != null) {
            DisposableEffect(windows, window, generation, properties.securePolicy) {
                windows.register(window, generation, properties.securePolicy != SecureFlagPolicy.Inherit)
                onDispose { windows.unregister(window) }
            }
        }
        // Form state may survive a brief pause, never a saved-state Bundle.
        CompositionLocalProvider(LocalSaveableStateRegistry provides null, content = content)
    }
}
