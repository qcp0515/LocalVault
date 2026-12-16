package com.localvault

import android.os.Bundle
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
import com.localvault.ui.HapticHost
import com.localvault.ui.VaultScreen
import com.localvault.ui.VaultViewModel
import com.localvault.ui.theme.VaultTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    @Inject lateinit var session: VaultSession
    private val viewModel: VaultViewModel by viewModels()
    private val contentModel: VaultContentViewModel by viewModels()
    @Inject lateinit var sessionLifecycle: SessionLifecycle
    @Inject lateinit var clipboard: SensitiveClipboard
    private var foreground by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.decorView.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        enableEdgeToEdge()
        setContent {
            val settings by contentModel.settings.collectAsStateWithLifecycle()
            VaultTheme(settings.theme, settings.accent) {
                val lightBackground = MaterialTheme.colorScheme.surface.luminance() > .5f
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = lightBackground
                        isAppearanceLightNavigationBars = lightBackground
                    }
                }
                if (foreground) HapticHost(viewModel.feedback)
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

    override fun onUserLeaveHint() {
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
        clipboard.clearIfExpired()
    }

    override fun onPause() {
        foreground = false
        viewModel.clearInput()
        super.onPause()
    }

    override fun onDestroy() {
        contentModel.biometric.cancelPrompt()
        super.onDestroy()
    }
}
