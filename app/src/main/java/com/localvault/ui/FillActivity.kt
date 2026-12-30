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
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
        enableEdgeToEdge()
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
                    if (resumed) Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 18.dp)) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp),verticalAlignment = Alignment.CenterVertically) {
                            Text("自动填充",Modifier.weight(1f),fontSize = 25.sp,fontWeight = FontWeight.Bold)
                            TextButton({ finish() }, enabled = !delivering) { Text("取消",fontSize=16.sp) }
                        }
                        SubGroup {
                            Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically,
                                horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                if (target.host == null) ServiceLogo(pkg,"pkg:$pkg",Modifier.size(36.dp))
                                else CompositionLocalProvider(LocalContentColor provides subBlue) {
                                    VaultIcon(Glyph.WEB,modifier=Modifier.size(28.dp))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(if(target.host==null) "接收应用" else "接收网站",fontSize=13.sp,color=subDim)
                                    Text(target.host?.let { "https://$it" } ?: pkg,fontWeight=FontWeight.SemiBold)
                                }
                            }
                        }
                        if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error)
                        val active = state as? VaultState.Unlocked
                        if (active == null) {
                            if (ui.needsSetup) Text("请先打开密码证件夹，创建 PIN 并保存账号。",Modifier.padding(vertical=18.dp))
                            else LockPage(ui, opening || ui.busy, enabled, auth, gate) {
                                auth.authenticate(this@FillActivity, false, onUnlocked = gate.feedback::biometricUnlocked) { message = it }
                            }
                        } else key(active.generation) {
                            var choices by remember { mutableStateOf<List<AccountChoice>?>(null) }
                            var reveal by remember { mutableStateOf(false) }
                            LaunchedEffect(target) {
                                try { choices = accounts.choices(target).filter { passwordId != null || it.username.isNotBlank() } }
                                catch (cancelled: CancellationException) { throw cancelled }
                                catch (_: Exception) { message = "无法确认来源或读取账号。"; choices = emptyList() }
                            }
                            Row(Modifier.fillMaxWidth().padding(top=10.dp),verticalAlignment = Alignment.CenterVertically) {
                                Text("选择账号",Modifier.weight(1f),fontWeight=FontWeight.SemiBold,fontSize=18.sp)
                                IconButton({reveal=!reveal}) {
                                    CompositionLocalProvider(LocalContentColor provides subBlue) {
                                        VaultIcon(if(reveal)Glyph.HIDE else Glyph.EYE,if(reveal)"隐藏账号" else "显示账号")
                                    }
                                }
                            }
                            if (choices == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                            else if (choices!!.isEmpty()) {
                                Text(if (target.host == null) "没有已关联的账号。可在条目详情中关联此应用。"
                                    else "没有匹配此域名的账号。请检查条目中保存的网址。", Modifier.padding(vertical = 16.dp))
                            } else LazyColumn(Modifier.weight(1f, fill = false),verticalArrangement=Arrangement.spacedBy(9.dp),
                                contentPadding=PaddingValues(bottom=16.dp)) {
                                items(choices.orEmpty(), key = { it.id }) { choice ->
                                    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(subPanel)
                                        .clickable(enabled = !delivering, onClick = {
                                        delivering = true
                                        lifecycleScope.launch {
                                            try {
                                                val (user, secret) = accounts.credential(target, choice.id)
                                                try {
                                                    if (!resumed) return@launch
                                                    session.requireGeneration(active.generation)
                                                    val dataset = Dataset.Builder(RemoteViews(packageName, android.R.layout.simple_list_item_1)
                                                        .apply { setTextViewText(android.R.id.text1, choice.title) })
                                                    if(user.isNotBlank()) userId?.let { dataset.setValue(it, AutofillValue.forText(user)) }
                                                    passwordId?.let { dataset.setValue(it, AutofillValue.forText(secret.toString(Charsets.UTF_8))) }
                                                    setResult(RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, dataset.build()))
                                                    finish()
                                                } finally { secret.fill(0) }
                                            } catch (cancelled: CancellationException) { throw cancelled }
                                            catch (_: Exception) { message = "填写已中止，请重新选择账号。" }
                                            finally { delivering = false }
                                        }
                                    }).padding(16.dp), verticalAlignment=Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(listOf(choice.title,choice.alias).filter(String::isNotBlank).joinToString(" · "),
                                                fontWeight=FontWeight.SemiBold, maxLines=2,overflow=TextOverflow.Ellipsis)
                                            if (choice.username.isNotEmpty()) {
                                                val shown=when {
                                                    reveal -> choice.username
                                                    choice.username.length<=3 -> "•••"
                                                    else -> choice.username.take(2)+"•••"+choice.username.takeLast(1)
                                                }
                                                Text(shown,color=subDim,fontSize=14.sp)
                                            }
                                        }
                                        Text("›",color=subDim,fontSize=23.sp)
                                    }
                                }
                            }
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

