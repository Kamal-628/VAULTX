package com.vaultx.app.passwords.passkeys

import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.credentials.CredentialManager as SystemCredentialManager
import androidx.core.net.toUri
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.biometric.BiometricManager
import com.vaultx.app.security.AuthSessionManager

enum class PasskeyProviderStatus(val label: String) {
    UNSUPPORTED_ANDROID_VERSION("Requires Android 14+"),
    NOT_SELECTED("Not Enabled in Settings"),
    ACTIVE("Active System Provider")
}

/**
 * Capability checks and official system-settings routing for VAULTX's
 * Android 14+ `CredentialProviderService`.
 */
object PasskeyProviderSupport {

    fun isSupported(sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
        sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    /**
     * Fail-closed gate for Credential Manager: requires both an unlocked encrypted vault
     * and an active, non-expired monotonic auth session.
     */
    fun isCredentialSessionActive(
        vaultUnlocked: Boolean,
        authSession: AuthSessionManager,
        lockTimeoutSeconds: Int
    ): Boolean = vaultUnlocked && authSession.isSessionValid(lockTimeoutSeconds)

    /**
     * Formats a generic master-password unlock error, surfacing remaining lockout time
     * when password-unlock throttling is active.
     */
    fun formatMasterPasswordError(hasVault: Boolean, remainingLockoutMs: Long): String {
        if (remainingLockoutMs > 0L) {
            val secs = ((remainingLockoutMs + 999L) / 1000L).coerceAtLeast(1L)
            return "Too many attempts. Try again in ${secs}s."
        }
        return if (hasVault) "Incorrect master password." else "Use at least 8 characters."
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun serviceComponent(context: Context): ComponentName =
        ComponentName(context.applicationContext, VaultXCredentialProviderService::class.java)

    fun isEnabledAsProvider(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        return isEnabledAsProviderApi34(context)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun isEnabledAsProviderApi34(context: Context): Boolean = runCatching {
        val sysMgr = context.getSystemService(SystemCredentialManager::class.java) ?: return false
        sysMgr.isEnabledCredentialProviderService(serviceComponent(context))
    }.getOrDefault(false)

    fun getStatus(context: Context): PasskeyProviderStatus = when {
        !isSupported() -> PasskeyProviderStatus.UNSUPPORTED_ANDROID_VERSION
        isEnabledAsProvider(context) -> PasskeyProviderStatus.ACTIVE
        else -> PasskeyProviderStatus.NOT_SELECTED
    }

    /** Returns true when strong biometric or device PIN/pattern/password is enrolled. */
    fun hasDeviceUserVerification(context: Context): Boolean {
        val bio = BiometricManager.from(context)
        val res = bio.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        )
        if (res == BiometricManager.BIOMETRIC_SUCCESS) return true
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return km?.isDeviceSecure == true
    }

    /**
     * Opens Android's official system picker to select VAULTX as the preferred provider
     * for passwords, passkeys, and autofill.
     */
    fun createProviderSettingsIntent(context: Context): Intent {
        val pm = context.packageManager
        val requestAutofill = Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).apply {
            data = "package:${context.packageName}".toUri()
        }
        if (requestAutofill.resolveActivity(pm) != null) return requestAutofill

        val credSettings = Intent("android.settings.CREDENTIAL_PROVIDER")
        if (credSettings.resolveActivity(pm) != null) return credSettings

        return Intent(Settings.ACTION_SETTINGS)
    }
}
