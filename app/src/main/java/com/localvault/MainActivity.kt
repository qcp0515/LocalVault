package com.localvault

import android.os.Bundle
import android.content.Intent
import com.localvault.ui.LocalWidgetRoute
import com.localvault.ui.WidgetRoute
import android.os.Build
import android.app.ActivityManager
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import android.view.WindowManager
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.localvault.data.security.VaultSession
import com.localvault.data.security.SessionLifecycle
import com.localvault.data.security.SensitiveClipboard
import com.localvault.ui.VaultContentViewModel
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.luminance
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.localvault.domain.security.VaultState
import com.localvault.ui.CaptureWindows
import com.localvault.ui.LocalCaptureWindows
import com.localvault.ui.HapticHost
import com.localvault.ui.VaultScreen
import com.localvault.ui.VaultViewModel
import com.localvault.ui.theme.VaultTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    @Inject lateinit var session: VaultSession
    private val viewModel: VaultViewModel by viewModels()
    private val contentModel: VaultContentViewModel by viewModels()
    @Inject lateinit var sessionLifecycle: SessionLifecycle
    @Inject lateinit var clipboard: SensitiveClipboard
    private var foreground by mutableStateOf(false)
    private val capture by lazy {
        CaptureWindows(window, activeGeneration = {
            if (foreground) (session.state.value as? VaultState.Unlocked)?.generation else null
        }, captureEnabled = { contentModel.settings.value.allowScreenCapture })
    }

    private val widgetRoute = WidgetRoute()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        widgetRoute.accept(intent.action)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) widgetRoute.accept(intent.action)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        lifecycleScope.launch { session.state.collect { capture.refresh() } }
        lifecycleScope.launch { contentModel.settings.collect { capture.refresh() } }
        window.decorView.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        enableEdgeToEdge()
        setContent {
            val settings by contentModel.settings.collectAsStateWithLifecycle()
            VaultTheme(settings.theme, settings.accent) {
                val lightBackground = MaterialTheme.colorScheme.surface.luminance() > .5f
                LaunchedEffect(lightBackground) {
                    if (Build.VERSION.SDK_INT >= 33) {
                        val shade = if (lightBackground) 0xFFDDE6F4.toInt() else 0xFF121E31.toInt()
                        setTaskDescription(ActivityManager.TaskDescription.Builder()
                            .setLabel(getString(R.string.app_name)).setIcon(R.mipmap.ic_launcher)
                            .setPrimaryColor(shade).setBackgroundColor(shade)
                            .setStatusBarColor(shade).setNavigationBarColor(shade).build())
                    }
                }
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = lightBackground
                        isAppearanceLightNavigationBars = lightBackground
                    }
                }
                if (foreground) HapticHost(viewModel.feedback)
                CompositionLocalProvider(LocalCaptureWindows provides capture,LocalWidgetRoute provides widgetRoute) {
                    VaultScreen(viewModel, contentModel, foreground) { enroll ->
                        contentModel.biometric.authenticate(this, enroll,
                            onUnlocked = viewModel.feedback::biometricUnlocked,
                            onEnrolled = { contentModel.confirm("已启用生物识别") },
                            message = contentModel::report,
                        )
                    }
                }
            }
        }
    }

    override fun onUserLeaveHint() {
        foreground = false
        capture.refresh()
        super.onUserLeaveHint()
        sessionLifecycle.onBackground()
    }

    override fun onStop() {
        sessionLifecycle.onBackground()
        contentModel.biometric.cancelPrompt()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        sessionLifecycle.onForeground()
        foreground = true
        capture.refresh()
        clipboard.clearIfExpired()
    }

    override fun onPause() {
        foreground = false
        capture.refresh()
        viewModel.clearInput()
        super.onPause()
    }

    override fun onDestroy() {
        contentModel.biometric.cancelPrompt()
        super.onDestroy()
    }
}
