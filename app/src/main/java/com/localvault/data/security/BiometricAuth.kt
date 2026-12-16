package com.localvault.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.os.SystemClock
import android.util.AtomicFile
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BiometricAuth @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val session: VaultSession,
) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "biometric-envelope.bin"))
    private val mutableEnabled = MutableStateFlow(file.baseFile.exists())
    val enabled = mutableEnabled.asStateFlow()
    private val mutableOpening = MutableStateFlow(false)
    val opening = mutableOpening.asStateFlow()
    private var prompt: BiometricPrompt? = null
    private var preparing = false
    private var requestId = 0L
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    fun available() = BiometricManager.from(context).canAuthenticate(
        BiometricManager.Authenticators.BIOMETRIC_STRONG,
    ) == BiometricManager.BIOMETRIC_SUCCESS

    fun authenticate(
        activity: FragmentActivity, enroll: Boolean, onEnrolled: () -> Unit = {},
        onUnlocked: (Long) -> Unit = {}, message: (String) -> Unit,
    ) {
        if (!available()) {
            message("设备未配置可用于加密的强生物识别，请使用 PIN。")
            return
        }
        if (prompt != null || preparing || mutableOpening.value) return
        preparing = true
        val request = ++requestId
        val ticket = session.unlockTicket()
        activity.lifecycleScope.launch {
            try {
                val prepared = withContext(Dispatchers.IO) { prepare(enroll) }
                if (request != requestId) return@launch
                val dialog = BiometricPrompt(activity, ContextCompat.getMainExecutor(context),
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationError(code: Int, error: CharSequence) {
                            if (request != requestId) return
                            prompt = null
                            message("生物识别已取消或不可用，可使用 PIN。")
                        }
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            if (request != requestId) return
                            prompt = null
                            val recognizedAt = SystemClock.elapsedRealtime()
                            if (!enroll) mutableOpening.value = true
                            activity.lifecycleScope.launch {
                                try {
                                    val cipher = requireNotNull(result.cryptoObject?.cipher)
                                    if (enroll) {
                                        session.requireGeneration(ticket)
                                        session.useKeyBundle { keys ->
                                            cipher.updateAAD(AAD)
                                            val encrypted = byteArrayOf(1) + cipher.iv + cipher.doFinal(keys)
                                            write(encrypted)
                                        }
                                        mutableEnabled.value = true
                                        onEnrolled()
                                    } else {
                                        withContext(Dispatchers.IO) {
                                            cipher.updateAAD(AAD)
                                            val raw = cipher.doFinal(prepared.second)
                                            val keys = try { KeyBundle.decode(raw) } finally { raw.fill(0) }
                                            session.unlockBiometric(keys, ticket)
                                        }
                                        if (request == requestId) onUnlocked(SystemClock.elapsedRealtime() - recognizedAt)
                                    }
                                } catch (cancelled: CancellationException) {
                                    session.lock()
                                    throw cancelled
                                } catch (_: Exception) {
                                    message("生物识别密钥失效或操作已过期，请用 PIN 解锁后重新启用。")
                                } finally {
                                    if (request == requestId) mutableOpening.value = false
                                }
                            }
                        }
                    })
                prompt = dialog
                dialog.authenticate(
                    BiometricPrompt.PromptInfo.Builder()
                        .setTitle(if (enroll) "启用生物识别" else "解锁本地密码库")
                        .setSubtitle("验证后解密此设备上的密码库密钥")
                        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                        .setNegativeButtonText(if (enroll) "取消" else "使用 PIN")
                        .build(),
                    BiometricPrompt.CryptoObject(prepared.first),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                prompt = null
                message("生物识别不可用，请用 PIN 解锁后重新启用。")
            } finally {
                if (request == requestId) preparing = false
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun prepare(enroll: Boolean): Pair<Cipher, ByteArray> {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        if (enroll) {
            // Re-enrollment invalidates the old wrapped copy, never the PIN wrapper.
            file.delete()
            mutableEnabled.value = false
            KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setUserAuthenticationRequired(true)
                    .setUserAuthenticationValidityDurationSeconds(-1)
                    .setInvalidatedByBiometricEnrollment(true).build())
                generateKey()
            }
            cipher.init(Cipher.ENCRYPT_MODE, store().getKey(ALIAS, null) as SecretKey)
            return cipher to byteArrayOf()
        }
        val envelope = file.openRead().use {
            require(it.channel.size() == 93L)
            it.readBytes()
        }
        require(envelope.size == 93 && envelope[0] == 1.toByte())
        val key = store().getKey(ALIAS, null) as? SecretKey ?: error("Biometric key unavailable")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, envelope, 1, 12))
        return cipher to envelope.copyOfRange(13, envelope.size)
    }

    fun cancelPrompt() {
        requestId++
        preparing = false
        mutableOpening.value = false
        prompt?.cancelAuthentication()
        prompt = null
    }

    suspend fun disable() = withContext(Dispatchers.IO) {
        file.delete()
        store().deleteEntry(ALIAS)
        mutableEnabled.value = false
    }

    private fun write(bytes: ByteArray) {
        val stream = file.startWrite()
        try { stream.write(bytes); file.finishWrite(stream) }
        catch (failure: Throwable) { file.failWrite(stream); throw failure }
    }

    companion object {
        private const val ALIAS = "localvault.biometric-wrapper.v1"
        private val AAD = "localvault/biometric-envelope/v1".toByteArray()
    }
}
