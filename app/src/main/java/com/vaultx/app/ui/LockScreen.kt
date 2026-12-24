package com.vaultx.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vaultx.app.data.SecurityTimeout
import kotlinx.coroutines.delay

@Composable
fun LockOnBackground(
    enabled: Boolean,
    timeoutSeconds: Int,
    suppressLock: Boolean,
    onClearSuppress: () -> Unit,
    onBackgrounded: (suppressed: Boolean) -> Unit,
    onResumed: (timeoutSeconds: Int) -> Unit
) {
    val owner = LocalLifecycleOwner.current
    val currentEnabled by rememberUpdatedState(enabled)
    val currentTimeout by rememberUpdatedState(timeoutSeconds)
    val currentSuppress by rememberUpdatedState(suppressLock)
    val currentClear by rememberUpdatedState(onClearSuppress)
    val currentBackgrounded by rememberUpdatedState(onBackgrounded)
    val currentResumed by rememberUpdatedState(onResumed)

    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    val wasSuppressed = currentSuppress
                    if (wasSuppressed) {
                        currentClear()
                    }
                    if (currentEnabled) {
                        currentBackgrounded(wasSuppressed)
                    }
                }
                Lifecycle.Event.ON_START -> {
                    if (currentEnabled) {
                        currentResumed(currentTimeout)
                    }
                }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

@Composable
fun AppLockScreen(
    authBusy: Boolean,
    authError: String?,
    lockoutRemainingMs: Long,
    biometricAvailable: Boolean,
    onRefreshLockout: () -> Unit,
    onClearError: () -> Unit,
    onUnlockWithPin: (String) -> Unit,
    onRequestBiometric: () -> Unit
) {
    val colors = VXColors
    var pin by remember { mutableStateOf("") }
    var autoPrompted by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(biometricAvailable) {
        if (biometricAvailable && !autoPrompted) {
            autoPrompted = true
            onRequestBiometric()
        }
    }

    LaunchedEffect(lockoutRemainingMs) {
        if (lockoutRemainingMs > 0L) {
            delay(1000L)
            onRefreshLockout()
        }
    }

    val isLockedOut = lockoutRemainingMs > 0L
    val remainingSecs = ((lockoutRemainingMs + 999L) / 1000L).coerceAtLeast(1L)

    GlassAmbientBackdrop {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            GlassCard(
                modifier = Modifier.widthIn(max = 380.dp).fillMaxWidth(),
                cornerRadius = 28.dp,
                accentGlow = colors.accentViolet
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 30.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(13.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .size(96.dp)
                                .clip(CircleShape)
                                .background(colors.accentViolet.copy(alpha = if (colors.isDark) 0.16f else 0.10f))
                                .border(0.9.dp, colors.accentViolet.copy(alpha = 0.30f), CircleShape)
                        )
                        VaultXBrandMark(size = 58.dp)
                    }
                    Text(
                        text = "VAULTX",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.4.sp,
                        color = colors.textPrimary
                    )
                    Text(
                        text = "Verify with fingerprint or PIN to open your personal wallet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textMuted,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(2.dp))
                    OutlinedTextField(
                        value = pin,
                        onValueChange = {
                            if (it.length <= 12 && it.all(Char::isDigit)) {
                                pin = it
                                onClearError()
                            }
                        },
                        label = { Text("PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        enabled = !authBusy && !isLockedOut,
                        modifier = Modifier.fillMaxWidth()
                    )

                    authError?.let { msg ->
                        Text(
                            text = msg,
                            color = colors.dangerRed,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center
                        )
                    }

                    if (authBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), color = colors.accentViolet)
                    } else {
                        GlassButton(
                            text = if (isLockedOut) "Try again in ${remainingSecs}s" else "Unlock",
                            enabled = !isLockedOut && pin.length >= 6,
                            onClick = { onUnlockWithPin(pin) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (biometricAvailable) {
                        GlassButton(
                            text = "Use Fingerprint",
                            icon = Icons.Rounded.Fingerprint,
                            primary = false,
                            enabled = !authBusy,
                            onClick = onRequestBiometric,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}
