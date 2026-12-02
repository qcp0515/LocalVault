package com.localvault.data.security

import android.content.Context
import android.content.pm.PackageManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidDeviceKeyProtector @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val aes: AesGcm,
) : DeviceKeyProtector {
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun existing(): SecretKey =
        store().getKey(ALIAS, null) as? SecretKey
            ?: throw IllegalStateException("Device key unavailable; restore an encrypted backup")

    @Synchronized
    override fun sealNew(plaintext: ByteArray): ByteArray {
        // A key left by an interrupted first setup may safely be reused.
        if (!store().containsAlias(ALIAS)) {
            val strongBox = context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
            try { generate(strongBox) } catch (_: StrongBoxUnavailableException) { generate(false) }
        }
        return sealExisting(plaintext)
    }

    private fun generate(strongBox: Boolean) {
        val spec = KeyGenParameterSpec.Builder(
            ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        ).setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            // An app PIN cannot satisfy Android's device-credential authentication.
            // The separate PIN-derived encryption layer protects the key bundle.
            .setUserAuthenticationRequired(false)
            .setIsStrongBoxBacked(strongBox)
            .build()
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(spec)
            generateKey()
        }
    }

    override fun sealExisting(plaintext: ByteArray) = aes.encrypt(existing(), plaintext, AAD)
    override fun open(ciphertext: ByteArray) = aes.decrypt(existing(), ciphertext, AAD)

    companion object {
        private const val ALIAS = "localvault.device-wrapper.v1"
        private val AAD = "localvault/device-envelope/v1".toByteArray(Charsets.UTF_8)
    }
}
