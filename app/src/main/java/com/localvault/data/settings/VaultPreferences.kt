package com.localvault.data.settings

import android.content.Context
import android.app.UiModeManager
import android.os.Build
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.localvault.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

enum class ThemeMode(val label: String) { SYSTEM("跟随系统"), LIGHT("浅色"), DARK("深色") }
enum class ThemeAccent(val label: String) {
    GREEN("松绿"), INDIGO("靛蓝"), VIOLET("紫罗兰"), AMBER("琥珀"), GRAPHITE("石墨灰"),
}

data class VaultSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val lockMinutes: Int = 0,
    val accent: ThemeAccent = ThemeAccent.INDIGO,
    val lastBackup: Long = 0L,
    val backupRevision: Long = 0L,
    val haptics: Boolean = true,
    val allowScreenCapture: Boolean = false,
)

@Singleton
class VaultPreferences @Inject constructor(
    @param:ApplicationContext context: Context,
    @param:ApplicationScope scope: CoroutineScope,
) {
    private val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(scope.coroutineContext + Dispatchers.IO)) {
        context.preferencesDataStoreFile("settings")
    }
    private var appliedMode: ThemeMode? = null
    val settings = store.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }.map { prefs ->
        VaultSettings(
            ThemeMode.entries.firstOrNull { it.name == prefs[THEME] } ?: ThemeMode.SYSTEM,
            (prefs[MINUTES] ?: 0).takeIf { it in ALLOWED_MINUTES } ?: 0,
            ThemeAccent.entries.firstOrNull { it.name == prefs[ACCENT] } ?: ThemeAccent.INDIGO,
            prefs[BACKUP_TIME] ?: 0L, prefs[BACKUP_REVISION] ?: 0L,
            haptics = prefs[HAPTICS] ?: true,
            allowScreenCapture = prefs[ALLOW_SCREEN_CAPTURE] ?: false,
        )
    }.onEach { saved ->
        // Sync only real DataStore emissions, never the temporary SYSTEM initial state.
        // Android draws the next cold-start splash before this process can read settings.
        if (Build.VERSION.SDK_INT >= 31 && saved.theme != appliedMode) {
            val night = when (saved.theme) {
                ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
                ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
                ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
            }
            try {
                context.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(night)
                appliedMode = saved.theme
            } catch (_: RuntimeException) {
                // A vendor may reject the override. Compose still uses the saved palette.
            }
        }
    }.stateIn(scope, SharingStarted.Eagerly, VaultSettings())

    suspend fun recordBackup(revision: Long) {
        store.edit {
            if (revision >= (it[BACKUP_REVISION] ?: 0L)) {
                it[BACKUP_TIME] = System.currentTimeMillis()
                it[BACKUP_REVISION] = revision
            }
        }
    }

    suspend fun setHaptics(enabled: Boolean) { store.edit { it[HAPTICS] = enabled } }
    suspend fun setScreenCapture(enabled: Boolean) { store.edit { it[ALLOW_SCREEN_CAPTURE] = enabled } }
    suspend fun setTheme(theme: ThemeMode) { store.edit { it[THEME] = theme.name } }
    suspend fun setAccent(accent: ThemeAccent) { store.edit { it[ACCENT] = accent.name } }
    suspend fun setLockMinutes(minutes: Int) {
        require(minutes in ALLOWED_MINUTES)
        store.edit { it[MINUTES] = minutes }
    }
    companion object {
        val ALLOWED_MINUTES = listOf(0, 1, 2, 5)
        private val BACKUP_TIME = longPreferencesKey("last_successful_backup")
        private val BACKUP_REVISION = longPreferencesKey("exported_revision")
        private val HAPTICS = booleanPreferencesKey("haptic_feedback")
        private val ALLOW_SCREEN_CAPTURE = booleanPreferencesKey("allow_screen_capture")
        private val THEME = stringPreferencesKey("theme")
        private val ACCENT = stringPreferencesKey("theme_accent")
        private val MINUTES = intPreferencesKey("lock_minutes")
    }
}
