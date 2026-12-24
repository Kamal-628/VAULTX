package com.vaultx.app.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM helper backed by a non-exportable Android Keystore key.
 * Actual protection level (StrongBox, TEE, or software Keystore) is inspected at runtime
 * via [KeystoreSecurityInspector] rather than assumed.
 *
 * When [requireUserAuth] is true (used for Password Vault biometric wrapping v2):
 * - Every encrypt/decrypt operation requires a fresh BiometricPrompt BIOMETRIC_STRONG CryptoObject.
 * - Enrollment changes invalidate the key safely (`setInvalidatedByBiometricEnrollment(true)`),
 *   without affecting the portable master-password envelope in `passwords.vaultx`.
 */
class VaultCrypto(
    private val alias: String = "vaultx_master_aes_v1",
    private val requireUserAuth: Boolean = false
) {
    data class Encrypted(val iv: ByteArray, val ciphertext: ByteArray)

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore"
        )
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .apply {
                if (requireUserAuth) {
                    setUserAuthenticationRequired(true)
                    setInvalidatedByBiometricEnrollment(true)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                    } else {
                        @Suppress("DEPRECATION")
                        setUserAuthenticationValidityDurationSeconds(-1)
                    }
                }
            }
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun hasKey(): Boolean {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return keyStore.getKey(alias, null) as? SecretKey != null
    }

    fun deleteKey() {
        runCatching {
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
        }
    }

    fun securityLevel(): KeySecurityLevel = KeystoreSecurityInspector.inspectSecretKey(alias)

    /** Creates an initialized ENCRYPT cipher for BiometricPrompt.CryptoObject (optional AAD). */
    fun createEncryptCipher(aad: ByteArray? = null): Cipher {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        if (aad != null && aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        return cipher
    }

    /** Creates an initialized DECRYPT cipher for BiometricPrompt.CryptoObject (optional AAD). Throws KeyPermanentlyInvalidatedException if biometrics changed. */
    fun createDecryptCipher(iv: ByteArray, aad: ByteArray? = null): Cipher {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        if (aad != null && aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        return cipher
    }

    fun encrypt(plain: ByteArray, aad: ByteArray? = null): Encrypted {
        val cipher = createEncryptCipher(aad)
        return Encrypted(cipher.iv, cipher.doFinal(plain))
    }

    fun decrypt(iv: ByteArray, ciphertext: ByteArray, aad: ByteArray? = null): ByteArray {
        val cipher = createDecryptCipher(iv, aad)
        return cipher.doFinal(ciphertext)
    }

    fun isKeyInvalidatedError(error: Throwable): Boolean =
        error is KeyPermanentlyInvalidatedException ||
            error.cause is KeyPermanentlyInvalidatedException
}
