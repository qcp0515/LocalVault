package com.localvault

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.localvault.data.security.AesGcm
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyStore
import java.util.UUID
import javax.crypto.KeyGenerator

@RunWith(AndroidJUnit4::class)
class KeystoreInstrumentedTest {
    @Test fun deviceKeyIsNonExportableAndCanAuthenticateCiphertext() {
        val alias = "localvault.instrumented.${UUID.randomUUID()}"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        try {
            val key = KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
                generateKey()
            }
            assertNull(key.encoded)
            val aes = AesGcm()
            val aad = "instrumented/test".toByteArray()
            val plain = "synthetic secret".toByteArray()
            assertArrayEquals(plain, aes.decrypt(key, aes.encrypt(key, plain, aad), aad))
        } finally { store.deleteEntry(alias) }
    }
}
