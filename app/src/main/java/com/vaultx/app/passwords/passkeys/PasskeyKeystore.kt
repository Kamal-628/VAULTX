package com.vaultx.app.passwords.passkeys

import android.content.pm.SigningInfo
import android.os.Build
import androidx.annotation.RequiresApi
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import com.vaultx.app.security.KeySecurityLevel
import com.vaultx.app.security.KeystoreSecurityInspector
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

/**
 * Android Keystore manager for device-bound WebAuthn EC P-256 (ES256) passkeys.
 * Actual protection tier (StrongBox, TEE, or software Keystore) is inspected via [securityLevel].
 *
 * Security invariants:
 * - Private keys are generated inside Android Keystore and are non-exportable.
 * - On API 30+, signing requires strong biometric OR device screen lock authentication
 *   (`AUTH_BIOMETRIC_STRONG or AUTH_DEVICE_CREDENTIAL`) with per-use timeout `0`.
 * - Never writes private key bytes anywhere outside Android Keystore.
 */
object PasskeyKeystore {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val ALIAS_PREFIX = "vaultx_pk_"

    fun aliasForCredentialId(credentialId: ByteArray): String {
        val digest = PasskeyWebAuthn.sha256(credentialId)
        val hex = digest.take(12).joinToString("") { "%02x".format(it) }
        return "$ALIAS_PREFIX$hex"
    }

    fun generateKeyPair(alias: String, requireUserAuth: Boolean = true): ECPublicKey {
        require(alias.startsWith(ALIAS_PREFIX)) { "Invalid passkey keystore alias." }
        val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .apply {
                if (requireUserAuth) {
                    setUserAuthenticationRequired(true)
                    // Keep existing passkeys usable when user enrolls an additional fingerprint;
                    // every assertion still requires fresh UV via BiometricPrompt.
                    setInvalidatedByBiometricEnrollment(false)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        setUserAuthenticationParameters(
                            0,
                            KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        setUserAuthenticationValidityDurationSeconds(-1)
                    }
                }
            }
            .build()
        kpg.initialize(spec)
        return kpg.generateKeyPair().public as ECPublicKey
    }

    fun securityLevel(alias: String): KeySecurityLevel {
        if (!alias.startsWith(ALIAS_PREFIX)) return KeySecurityLevel.UNKNOWN
        return KeystoreSecurityInspector.inspectPrivateKey(alias)
    }

    fun hasKey(alias: String): Boolean {
        if (!alias.startsWith(ALIAS_PREFIX)) return false
        return runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            ks.containsAlias(alias) && ks.getKey(alias, null) is PrivateKey
        }.getOrDefault(false)
    }

    fun getPublicKey(alias: String): ECPublicKey? {
        if (!alias.startsWith(ALIAS_PREFIX)) return null
        return runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            ks.getCertificate(alias)?.publicKey as? ECPublicKey
        }.getOrNull()
    }

    /** Creates an initialized `SHA256withECDSA` Signature for `BiometricPrompt.CryptoObject`. */
    fun createSignSignature(alias: String): Signature {
        require(alias.startsWith(ALIAS_PREFIX)) { "Invalid passkey keystore alias." }
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val privateKey = ks.getKey(alias, null) as? PrivateKey
            ?: throw IllegalStateException("Device-bound passkey key not found on this device.")
        return Signature.getInstance("SHA256withECDSA").apply {
            initSign(privateKey)
        }
    }

    fun deleteKey(alias: String): Boolean {
        if (!alias.startsWith(ALIAS_PREFIX)) return false
        return runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(alias)) {
                ks.deleteEntry(alias)
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }

    fun isKeyInvalidated(error: Throwable): Boolean =
        error is KeyPermanentlyInvalidatedException ||
            error.cause is KeyPermanentlyInvalidatedException

    /**
     * Pure certificate selector preserving Android proof-of-rotation compatibility.
     *
     * Compatibility note:
     * - Single-signer non-rotated apps (the vast majority) have `history.size == 1`, so
     *   `firstOrNull()` and `lastOrNull()` are identical.
     * - For key-rotated apps (`hasMultipleSigners == false`, `history.size > 1`), Android
     *   orders `signingCertificateHistory` from oldest lineage anchor (`[0]`) to current
     *   signer (`last()`). Retaining `firstOrNull()` preserves existing passkey records and
     *   matches Android/FIDO2 lineage-anchor compatibility. Android verifies the cryptographic
     *   proof-of-rotation chain at install time.
     */
    fun selectPrimarySignerCert(
        hasMultipleSigners: Boolean,
        apkContentsSigners: List<ByteArray>?,
        signingCertificateHistory: List<ByteArray>?
    ): ByteArray? {
        val certs = if (hasMultipleSigners) apkContentsSigners else signingCertificateHistory
        return certs?.firstOrNull()?.takeIf { it.isNotEmpty() }
    }

    /** Extracts the primary APK signing certificate from [SigningInfo] as a WebAuthn Android origin. */
    @RequiresApi(Build.VERSION_CODES.P)
    fun originFromSigningInfo(signingInfo: SigningInfo?): String? {
        if (signingInfo == null) return null
        val firstCert = selectPrimarySignerCert(
            hasMultipleSigners = signingInfo.hasMultipleSigners(),
            apkContentsSigners = signingInfo.apkContentsSigners?.map { it.toByteArray() },
            signingCertificateHistory = signingInfo.signingCertificateHistory?.map { it.toByteArray() }
        ) ?: return null
        return PasskeyWebAuthn.computeAndroidOrigin(firstCert)
    }
}
