package com.localvault.data.autofill

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.localvault.data.local.AppLink
import com.localvault.data.security.FieldCipher
import com.localvault.data.security.VaultSession
import com.localvault.domain.model.WebAddress
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import org.json.JSONObject
import javax.inject.Inject

data class InstalledApp(val label: String, val pkg: String)
data class FillTarget(val pkg: String, val signer: String, val host: String?)
class AccountChoice(val id: String, val title: String, val username: String, val alias: String)

private fun JSONObject?.deviceOnly() = this?.optString("purpose") == "设备解锁"

object BrowserTrust {
    // Release certificates from Google's published privileged browser list (see README).
    val pins = mapOf(
        "com.android.chrome" to "F0FD6C5B410F25CB25C3B53346C8972FAE30F8EE7411DF910480AD6B2D60DB83",
        "org.mozilla.firefox" to "A78B62A5165B4494B2FEAD9E76A280D22D937FEE6251AECE599446B2EA319B04",
        "com.microsoft.emmx" to "01E1999710A82C2749B4D50C445DC85D670B6136089D0A766A73827C82A1EAC9",
        "com.brave.browser" to "9C2DB70513515FDBFBBC585B3EDF3D7123D4DC67C94FFD306361C1D79BBF18AC",
        "com.sec.android.app.sbrowser" to "34DF0E7A9F1CF1892E45C056B4973CD81CCF148A4050D11AEA4AC5A65F900A42",
    )
}

@Suppress("DEPRECATION")
class FillAccounts @Inject constructor(@param:ApplicationContext private val context: Context,
    private val session: VaultSession, private val cipher: FieldCipher) {
    private val pm get() = context.packageManager

    fun signer(pkg: String): String? = try {
        val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
        info?.apkContentsSigners?.singleOrNull()?.let { signature ->
            MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString("") { "%02X".format(it) }
        }
    } catch (_: PackageManager.NameNotFoundException) { null }

    suspend fun installed(includeBrowsers: Boolean = false) = withContext(Dispatchers.IO) {
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { InstalledApp(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .distinctBy { it.pkg }.filter { it.pkg != context.packageName && (includeBrowsers || it.pkg !in BrowserTrust.pins) }
            .sortedBy { it.label.lowercase() }
    }
    suspend fun linked(id: String) = session.withVault { db, _ -> db.entries().linkFor(id)?.packageName }
    suspend fun bind(id: String, pkg: String?) = session.withVault { db, _ ->
        if (pkg == null) db.entries().unlink(id) else {
            require(pkg != context.packageName && pkg !in BrowserTrust.pins)
            require(!db.wallet().get("pass:$id")?.let { JSONObject(it.content) }.deviceOnly())
            db.entries().link(AppLink(id, pkg, requireNotNull(signer(pkg))))
        }
    }
    suspend fun choices(target: FillTarget) = session.withVault { db, _ ->
        require(signer(target.pkg) == target.signer)
        val dao = db.entries()
        val rows = if (target.host == null) {
                require(target.pkg !in BrowserTrust.pins)
                dao.nativeCandidates(target.pkg, target.signer)
            }
            else {
                require(BrowserTrust.pins[target.pkg] == target.signer)
                dao.websiteCandidates().filter { WebAddress.host(it.website, true) == target.host }
            }
        rows.mapNotNull { row ->
            val metadata = db.wallet().get("pass:${row.id}")?.let { JSONObject(it.content) }
            if (metadata.deviceOnly()) null
            else AccountChoice(row.id, row.title, row.username, metadata?.optString("alias").orEmpty())
        }
    }
    /** Recheck the binding inside the same session operation that releases the secret. */
    suspend fun credential(target: FillTarget, id: String) = session.withVault(discard = { it.second.fill(0) }) { db, key ->
        require(signer(target.pkg) == target.signer)
        val dao = db.entries()
        val row = requireNotNull(dao.get(id))
        require(!db.wallet().get("pass:$id")?.let { JSONObject(it.content) }.deviceOnly())
        if (target.host == null) {
            val link = requireNotNull(dao.linkFor(id))
            require(link.packageName == target.pkg && link.signer == target.signer && target.pkg !in BrowserTrust.pins)
        } else require(BrowserTrust.pins[target.pkg] == target.signer && WebAddress.host(row.website, true) == target.host)
        row.username to cipher.decrypt(key, id, row.passwordCiphertext)
    }
}

