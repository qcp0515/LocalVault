package com.localvault.data.security

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import android.os.SystemClock
import com.localvault.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SensitiveClipboard @Inject constructor(
    @param:ApplicationContext context: Context,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    private val clipboard = context.getSystemService(ClipboardManager::class.java)
    private var token: String? = null
    private var expires = 0L
    private var timer: Job? = null

    /** Called on the main thread. Does not retain password text in the timer closure. */
    fun copy(password: String) {
        val id = UUID.randomUUID().toString()
        val clip = ClipData.newPlainText("密码证件夹", password)
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
            putString(OWNER, id)
        }
        clipboard.setPrimaryClip(clip)
        token = id
        expires = SystemClock.elapsedRealtime() + 30_000
        timer?.cancel()
        timer = scope.launch(Dispatchers.Main.immediate) {
            delay(30_000)
            clearIfExpired()
        }
    }

    fun clearIfExpired() {
        val expected = token ?: return
        if (SystemClock.elapsedRealtime() < expires) return
        // Android may deny background reads; keep the token for a foreground retry.
        try {
            val description = clipboard.primaryClipDescription ?: return
            if (description.extras?.getString(OWNER) == expected) clipboard.clearPrimaryClip()
            token = null
        } catch (_: SecurityException) {
            // Retry on a later foreground event; never erase content without checking ownership.
        }
    }

    companion object { private const val OWNER = "com.localvault.clip.owner" }
}
