package com.vaultx.app

import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vaultx.app.data.ThemeMode
import com.vaultx.app.ui.VaultXApp
import javax.crypto.Cipher

data class BiometricRequest(
    val title: String = "Unlock VAULTX",
    val subtitle: String = "Verify your identity to access your wallet",
    val negativeButtonText: String = "Use PIN",
    val cipher: Cipher? = null
)

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if ((application as VaultXApplication).preferences.settings.value.flagSecureEnabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        setContent {
            val vm: VaultViewModel = viewModel()
            val state by vm.state.collectAsStateWithLifecycle()
            val isDark = when (state.settings.themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }

            DisposableEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                )
                onDispose {}
            }

            LaunchedEffect(state.settings.flagSecureEnabled) {
                if (state.settings.flagSecureEnabled) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            VaultXApp(
                vm = vm,
                canUseBiometric = { canAuthenticateBiometric() },
                onRequestBiometric = { req, onSuccess, onError ->
                    showBiometricPrompt(req, onSuccess, onError)
                }
            )
        }
    }

    private fun canAuthenticateBiometric(): Boolean {
        val manager = BiometricManager.from(this)
        return manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun showBiometricPrompt(
        request: BiometricRequest,
        onSuccess: (Cipher?) -> Unit,
        onError: (String?) -> Unit
    ) {
        val manager = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG
        when (manager.canAuthenticate(authenticators)) {
            BiometricManager.BIOMETRIC_SUCCESS -> Unit
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> {
                onError("Enroll a fingerprint in Android Settings first.")
                return
            }
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> {
                onError("Biometric sensor is temporarily busy. Try again or use PIN.")
                return
            }
            else -> {
                onError("Strong biometric authentication is unavailable on this device.")
                return
            }
        }
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess(result.cryptoObject?.cipher)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    when (errorCode) {
                        BiometricPrompt.ERROR_USER_CANCELED,
                        BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                        BiometricPrompt.ERROR_CANCELED -> onError(null)
                        BiometricPrompt.ERROR_LOCKOUT ->
                            onError("Too many fingerprint attempts. Wait 30s or use PIN.")
                        BiometricPrompt.ERROR_LOCKOUT_PERMANENT ->
                            onError("Fingerprint locked until you unlock with your device PIN.")
                        else -> onError(errString.toString().ifBlank { "Fingerprint authentication failed." })
                    }
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(request.title)
            .setSubtitle(request.subtitle)
            .setNegativeButtonText(request.negativeButtonText)
            .setAllowedAuthenticators(authenticators)
            .setConfirmationRequired(false)
            .build()

        if (request.cipher != null) {
            prompt.authenticate(info, BiometricPrompt.CryptoObject(request.cipher))
        } else {
            prompt.authenticate(info)
        }
    }
}
