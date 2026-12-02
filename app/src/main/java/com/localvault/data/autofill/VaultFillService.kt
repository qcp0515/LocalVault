package com.localvault.data.autofill

import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Intent
import android.net.Uri
import android.os.CancellationSignal
import android.service.autofill.*
import android.text.InputType
import android.view.View
import android.view.autofill.AutofillId
import android.widget.RemoteViews
import com.localvault.domain.model.WebAddress
import com.localvault.ui.FillActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import java.util.UUID
import javax.inject.Inject

class LoginForm(val user: AutofillId?, val password: AutofillId?, val host: String?)

internal object LoginParser {
    private enum class Role { User, Password }
    fun parse(structure: AssistStructure, pkg: String, signer: String): LoginForm? {
        if (structure.windowNodeCount != 1) return null
        val browser = pkg in BrowserTrust.pins
        if (browser && BrowserTrust.pins[pkg] != signer) return null
        val fields = mutableMapOf<Role, AutofillId>()
        val hosts = mutableSetOf<String>()
        var count = 0
        fun visit(node: AssistStructure.ViewNode, parentHost: String?, depth: Int) {
            require(++count <= 4000 && depth <= 80)
            val html = node.htmlInfo
            val domain = node.webDomain
            val scheme = node.webScheme
            val webNode = html != null || domain != null || scheme != null || node.className == "android.webkit.WebView"
            require(browser || !webNode)
            var host = parentHost
            if (domain != null || scheme != null) {
                require(scheme.equals("https", true) && domain != null && domain.isNotEmpty())
                require(domain.none { it in "/@?#\\:" })
                host = requireNotNull(WebAddress.host(domain, true))
                hosts.add(host)
                require(hosts.size == 1)
            }
            // Never inherit the parent origin across an unverified embedded document.
            if (html?.tag?.lowercase() in setOf("iframe", "frame")) return
            val id = node.autofillId
            if (id != null && node.autofillType == View.AUTOFILL_TYPE_TEXT && (!browser || host != null)) {
                val attrs = html?.attributes.orEmpty().associate { it.first.lowercase() to it.second.orEmpty().lowercase() }
                val hints = node.autofillHints.orEmpty().map { it.lowercase() } + attrs["autocomplete"].orEmpty().split(' ')
                val variation = node.inputType and InputType.TYPE_MASK_VARIATION
                val cls = node.inputType and InputType.TYPE_MASK_CLASS
                val name = (attrs["name"] ?: node.idEntry).orEmpty().lowercase()
                val skip = hints.any { it in setOf("new-password","newpassword","newusername","one-time-code","smsotpcode") } ||
                    listOf("confirm","repeat","otp","new_password","newpassword").any { it in name }
                val role = when {
                    skip -> null
                    "password" in hints || "current-password" in hints || attrs["type"] == "password" ||
                        (cls == InputType.TYPE_CLASS_TEXT && variation in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,
                            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)) -> Role.Password
                    hints.any { it in setOf("username","emailaddress","email") } || attrs["type"] == "email" ||
                        name in setOf("username","email","login","user","account","user_name","loginname") ||
                        (cls == InputType.TYPE_CLASS_TEXT && variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS) -> Role.User
                    else -> null
                }
                if (role != null) require(fields.put(role, id) == null)
            }
            for (i in 0 until node.childCount) visit(node.getChildAt(i), host, depth + 1)
        }
        visit(structure.getWindowNodeAt(0).rootViewNode, null, 0)
        if (fields.isEmpty() || (browser && hosts.size != 1)) return null
        return LoginForm(fields[Role.User], fields[Role.Password], hosts.singleOrNull())
    }
}

@AndroidEntryPoint
@Suppress("DEPRECATION")
class VaultFillService : AutofillService() {
    @Inject lateinit var accounts: FillAccounts
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        val job = scope.launch {
            val response = try {
                val structure = request.fillContexts.last().structure
                val pkg = structure.activityComponent.packageName
                val signer = if (pkg == packageName) null else accounts.signer(pkg)
                val form = signer?.let { LoginParser.parse(structure, pkg, it) }
                if (form == null) null else {
                    val intent = Intent(this@VaultFillService, FillActivity::class.java)
                        .setData(Uri.parse("localvault-fill:" + UUID.randomUUID()))
                        .putExtra("pkg", pkg).putExtra("signer", signer).putExtra("host", form.host)
                        .putExtra("userField", form.user).putExtra("passwordField", form.password)
                    val auth = PendingIntent.getActivity(this@VaultFillService, 0, intent,
                        PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE)
                    val label = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
                        setTextViewText(android.R.id.text1, "从本地密码库填写")
                    }
                    val locked = Dataset.Builder(label)
                    form.user?.let { locked.setValue(it, null) }
                    form.password?.let { locked.setValue(it, null) }
                    FillResponse.Builder().addDataset(locked.setAuthentication(auth.intentSender).build()).build()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
            if (!cancellationSignal.isCanceled && isActive) callback.onSuccess(response)
        }
        cancellationSignal.setOnCancelListener { job.cancel() }
    }
    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) = callback.onSuccess()
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}

