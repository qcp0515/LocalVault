package com.localvault.data.security

import android.os.SystemClock
import com.localvault.data.settings.VaultPreferences
import com.localvault.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SessionLifecycle @Inject constructor(
    private val session: VaultSession,
    private val preferences: VaultPreferences,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    private var backgroundAt: Long? = null
    private var timeoutMillis = 0L
    private var timeout: Job? = null
    fun onBackground() {
        if (backgroundAt != null) return // onUserLeaveHint and onStop may describe the same departure.
        backgroundAt = SystemClock.elapsedRealtime()
        timeoutMillis = preferences.settings.value.lockMinutes * 60_000L
        timeout?.cancel()
        if (timeoutMillis == 0L) session.lock()
        else timeout = scope.launch(Dispatchers.Main.immediate) { delay(timeoutMillis); session.lock() }
    }
    fun onForeground() {
        timeout?.cancel()
        val since = backgroundAt
        if (since != null && SystemClock.elapsedRealtime() - since >= timeoutMillis) session.lock()
        backgroundAt = null
    }
}
