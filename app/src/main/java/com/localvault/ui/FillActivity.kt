package com.localvault.ui

import android.content.Intent
import android.os.Bundle
import android.service.autofill.Dataset
import android.view.View
import android.view.WindowManager
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.localvault.data.autofill.*
import com.localvault.data.security.BiometricAuth
import com.localvault.data.security.VaultSession
import com.localvault.data.settings.VaultPreferences
import com.localvault.domain.security.VaultState
import com.localvault.ui.theme.VaultTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Private, one-shot system authentication UI. No credentials in the launch intent. */
@AndroidEntryPoint
@Suppress("DEPRECATION")
class FillActivity : FragmentActivity() {
    @Inject lateinit var accounts: FillAccounts
    @Inject lateinit var auth: BiometricAuth
    @Inject lateinit var session: VaultSession
    @Inject lateinit var preferences: VaultPreferences
    private val gate: VaultViewModel by viewModels()
    private var resumed by mutableStateOf(false)
    private var delivering by mutableStateOf(false)
    private var message by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        val pkg = intent.getStringExtra("pkg") ?: return finish()
        val signer = intent.getStringExtra("signer") ?: return finish()
        val target = FillTarget(pkg, signer, intent.getStringExtra("host"))
        val userId = intent.getParcelableExtra<AutofillId>("userField")
        val passwordId = intent.getParcelableExtra<AutofillId>("passwordField")
        if (userId == null && passwordId == null) return finish()
        setContent {
            val prefs by preferences.settings.collectAsStateWithLifecycle()
            val state by session.state.collectAsStateWithLifecycle()
            val ui by gate.ui.collectAsStateWithLifecycle()
            val enabled by auth.enabled.collectAsStateWithLifecycle()
            val opening by auth.opening.collectAsStateWithLifecycle()
            VaultTheme(prefs.theme, prefs.accent) {
                if (resumed) HapticHost(gate.feedback)
                Surface(Modifier.fillMaxSize()) {
                    if (resumed) Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)) {
                        Text("填入 " + (target.host ?: pkg), style = MaterialTheme.typography.titleMedium)
                        if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error)
                        val active = state as? VaultState.Unlocked
                        if (active == null) {
                            if (ui.needsSetup) Text("请先打开本地密码库，创建 PIN 并保存账号。")
                            else LockPage(ui, opening || ui.busy, enabled, auth, gate) {
                                auth.authenticate(this@FillActivity, false, onUnlocked = gate.feedback::biometricUnlocked) { message = it }
                            }
                        } else key(active.generation) {
                            var choices by remember { mutableStateOf<List<AccountChoice>?>(null) }
                            LaunchedEffect(target) {
                                try { choices = accounts.choices(target) }
                                catch (cancelled: CancellationException) { throw cancelled }
                                catch (_: Exception) { message = "无法确认来源或读取账号。"; choices = emptyList() }
                            }
                            if (choices == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                            else if (choices!!.isEmpty()) {
                                Text(if (target.host == null) "没有已关联的账号。可在条目详情中关联此应用。"
                                    else "没有匹配此域名的账号。请检查条目中保存的网址。", Modifier.padding(vertical = 16.dp))
                            } else LazyColumn(Modifier.weight(1f, fill = false)) {
                                items(choices.orEmpty(), key = { it.id }) { choice ->
                                    TextButton(enabled = !delivering, onClick = {
                                        delivering = true
                                        lifecycleScope.launch {
                                            try {
                                                val (user, secret) = accounts.credential(target, choice.id)
                                                try {
                                                    if (!resumed) return@launch
                                                    session.requireGeneration(active.generation)
                                                    val dataset = Dataset.Builder(RemoteViews(packageName, android.R.layout.simple_list_item_1)
                                                        .apply { setTextViewText(android.R.id.text1, choice.title) })
                                                    userId?.let { dataset.setValue(it, AutofillValue.forText(user)) }
                                                    passwordId?.let { dataset.setValue(it, AutofillValue.forText(secret.toString(Charsets.UTF_8))) }
                                                    setResult(RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, dataset.build()))
                                                    finish()
                                                } finally { secret.fill(0) }
                                            } catch (cancelled: CancellationException) { throw cancelled }
                                            catch (_: Exception) { message = "填写已中止，请重新选择账号。" }
                                            finally { delivering = false }
                                        }
                                    }) { Column(Modifier.fillMaxWidth().padding(8.dp)) {
                                        Text(choice.title, style = MaterialTheme.typography.titleMedium)
                                        Text(choice.username)
                                    } }
                                }
                            }
                            TextButton(onClick = { finish() }) { Text("取消") }
                        }
                    }
                }
            }
        }
    }
    override fun onResume() { super.onResume(); resumed = true }
    override fun onPause() { resumed = false; gate.clearInput(); super.onPause() }
    override fun onStop() { session.lock(); auth.cancelPrompt(); super.onStop() }
}

