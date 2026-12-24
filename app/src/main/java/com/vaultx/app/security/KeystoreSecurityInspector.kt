package com.vaultx.app.security

import android.os.Build
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import java.security.KeyFactory
import java.security.KeyStore
import java.security.PrivateKey
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory

/**
 * Verified runtime protection tier reported by Android Keystore [KeyInfo].
 * Never claims TEE or StrongBox hardware backing without direct [KeyInfo] evidence.
 */
enum class KeySecurityLevel(val label: String, val isHardwareBacked: Boolean) {
    STRONGBOX("StrongBox hardware", true),
    TEE("TEE hardware", true),
    SOFTWARE("Software-backed Keystore", false),
    UNKNOWN("Android Keystore (unverified)", false)
}

object KeystoreSecurityInspector {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"

    /**
     * Pure classification helper so API 31+ `KeyInfo.securityLevel` and API 26–30
     * `KeyInfo.isInsideSecureHardware` mapping can be unit-tested on the JVM.
     */
    fun classifySecurityLevel(
        sdkInt: Int,
        securityLevel: Int?,
        isInsideSecureHardware: Boolean?
    ): KeySecurityLevel = when {
        sdkInt >= Build.VERSION_CODES.S && securityLevel != null -> when (securityLevel) {
            KeyProperties.SECURITY_LEVEL_STRONGBOX -> KeySecurityLevel.STRONGBOX
            KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> KeySecurityLevel.TEE
            KeyProperties.SECURITY_LEVEL_UNKNOWN_SECURE -> KeySecurityLevel.TEE
            KeyProperties.SECURITY_LEVEL_SOFTWARE -> KeySecurityLevel.SOFTWARE
            else -> KeySecurityLevel.UNKNOWN
        }
        isInsideSecureHardware == true -> KeySecurityLevel.TEE
        isInsideSecureHardware == false -> KeySecurityLevel.SOFTWARE
        else -> KeySecurityLevel.UNKNOWN
    }

    /** Inspects an Android Keystore AES/HMAC [SecretKey] alias without exporting key material. */
    fun inspectSecretKey(alias: String): KeySecurityLevel = runCatching {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val key = ks.getKey(alias, null) as? SecretKey ?: return KeySecurityLevel.UNKNOWN
        val factory = SecretKeyFactory.getInstance(key.algorithm, ANDROID_KEYSTORE)
        val info = factory.getKeySpec(key, KeyInfo::class.java) as KeyInfo
        val level = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) info.securityLevel else null
        @Suppress("DEPRECATION")
        val insideHw = info.isInsideSecureHardware
        classifySecurityLevel(Build.VERSION.SDK_INT, level, insideHw)
    }.getOrDefault(KeySecurityLevel.UNKNOWN)

    /** Inspects an Android Keystore asymmetric [PrivateKey] alias without exporting key material. */
    fun inspectPrivateKey(alias: String): KeySecurityLevel = runCatching {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val key = ks.getKey(alias, null) as? PrivateKey ?: return KeySecurityLevel.UNKNOWN
        val factory = KeyFactory.getInstance(key.algorithm, ANDROID_KEYSTORE)
        val info = factory.getKeySpec(key, KeyInfo::class.java) as KeyInfo
        val level = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) info.securityLevel else null
        @Suppress("DEPRECATION")
        val insideHw = info.isInsideSecureHardware
        classifySecurityLevel(Build.VERSION.SDK_INT, level, insideHw)
    }.getOrDefault(KeySecurityLevel.UNKNOWN)
}
