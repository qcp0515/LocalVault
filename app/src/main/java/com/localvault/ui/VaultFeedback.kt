package com.localvault.ui

import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.HapticFeedbackConstantsCompat as Haptics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.localvault.data.settings.VaultPreferences
import dagger.hilt.android.scopes.ActivityRetainedScoped
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject

internal enum class Cue { SUCCESS, FAILURE, TAB, PIN }

internal fun Cue.effect(sdk: Int): Int = when (this) {
    Cue.SUCCESS -> if (sdk >= 30) Haptics.CONFIRM else Haptics.VIRTUAL_KEY
    Cue.FAILURE -> if (sdk >= 30) Haptics.REJECT else Haptics.LONG_PRESS
    Cue.TAB -> if (sdk >= 34) Haptics.SEGMENT_TICK else Haptics.CLOCK_TICK
    Cue.PIN -> Haptics.KEYBOARD_TAP
}

// A fast biometric unlock can overlap the system prompt's own tactile confirmation.
internal fun needsAppConfirmation(elapsedSinceRecognition: Long) = elapsedSinceRecognition >= 350L

// Both view models of one activity share a non-replaying event stream. Never retain a View.
@ActivityRetainedScoped
class VaultFeedback @Inject constructor(private val preferences: VaultPreferences) {
    internal val enabled get() = preferences.settings.value.haptics
    private val events = MutableSharedFlow<Cue>(extraBufferCapacity = 4)
    internal val cues = events.asSharedFlow()

    private fun send(cue: Cue) {
        if (enabled) events.tryEmit(cue)
    }

    fun success() = send(Cue.SUCCESS)
    fun reject() = send(Cue.FAILURE)
    fun tick() = send(Cue.TAB)
    fun pinKey() = send(Cue.PIN)
    fun biometricUnlocked(elapsed: Long) {
        if (needsAppConfirmation(elapsed)) success()
    }
}

@Composable
internal fun HapticHost(feedback: VaultFeedback) {
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(view, feedback, lifecycle) {
        var lastTick = 0L
        feedback.cues.collect { cue ->
            // A single fast pointer sample can cross two destinations. Space their
            // requests slightly so the second one does not immediately replace the first.
            if (cue == Cue.TAB) delay(36L - (SystemClock.uptimeMillis() - lastTick))
            // An in-app dialog may own window focus while the activity remains resumed.
            if (feedback.enabled && view.isAttachedToWindow && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                view.performHapticFeedback(cue.effect(Build.VERSION.SDK_INT))
                if (cue == Cue.TAB) lastTick = SystemClock.uptimeMillis()
            }
        }
    }
}
