package com.localvault.ui

import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.Indication
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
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

internal fun switchEffect(on: Boolean, sdk: Int, haptics: Boolean, hapticsControl: Boolean): Int? = when {
    !haptics && !hapticsControl -> null
    sdk < 34 -> Haptics.CLOCK_TICK
    on -> Haptics.TOGGLE_ON
    else -> Haptics.TOGGLE_OFF
}

// The whole row is one switch. Only user input requests feedback, never recomposition,
// the animated thumb, a database refresh or a confirmation dialog's result.
@Composable
internal fun Modifier.vaultSwitch(
    checked: Boolean,
    enabled: Boolean = true,
    hapticsControl: Boolean = false,
    indication: Indication? = null,
    change: (Boolean) -> Unit,
): Modifier {
    val feedback = LocalContent.current.feedback
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return toggleable(checked, interactionSource = null, indication = indication, enabled = enabled, role = Role.Switch) { on ->
        if (enabled && on != checked) {
            // Use the pressed window before changing the feedback preference itself.
            if (view.isAttachedToWindow && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                switchEffect(on, Build.VERSION.SDK_INT, feedback.enabled, hapticsControl)?.let {
                    view.performHapticFeedback(it)
                }
            }
            change(on)
        }
    }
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
