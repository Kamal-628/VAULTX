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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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

/**
 * Centered violet glass fingerprint lock view shared by Wallet Lock & Passwords Lock.
 * Triggers auto-prompt at most ONCE per lock mount to prevent infinite biometric loops.
 */
@Composable
fun SectionLockOverlay(
    title: String,
    subtitle: String,
    biometricAvailable: Boolean,
    hasPinFallback: Boolean,
    authBusy: Boolean,
    lockoutRemainingMs: Long,
    onRequestBiometric: (onError: (String?) -> Unit) -> Unit,
    onVerifyPin: (pin: String, onError: (String) -> Unit) -> Unit,
    onCancel: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = VXColors
    var showPinForm by rememberSaveable { mutableStateOf(!biometricAvailable && hasPinFallback) }
    var pin by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var autoPrompted by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(biometricAvailable) {
        if (biometricAvailable && !autoPrompted && !showPinForm) {
            autoPrompted = true
            onRequestBiometric { err ->
                if (err != null) errorMsg = err
            }
        }
    }

    val isLockedOut = lockoutRemainingMs > 0L
    val remSecs = ((lockoutRemainingMs + 999L) / 1000L).coerceAtLeast(1L)

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(22.dp),
        contentAlignment = Alignment.Center
    ) {
        GlassCard(
            modifier = Modifier.widthIn(max = 380.dp).fillMaxWidth(),
            cornerRadius = 26.dp,
            accentGlow = colors.accentViolet
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .size(92.dp)
                            .clip(CircleShape)
                            .background(colors.accentViolet.copy(alpha = if (colors.isDark) 0.14f else 0.10f))
                            .border(0.9.dp, colors.accentViolet.copy(alpha = 0.28f), CircleShape)
                    )
                    Box(
                        modifier = Modifier
                            .size(66.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(colors.accentViolet, colors.accentIndigo)
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Fingerprint,
                            contentDescription = title,
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }

                Spacer(Modifier.height(2.dp))
                Text(
                    text = title,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textMuted,
                    textAlign = TextAlign.Center
                )

                errorMsg?.let { msg ->
                    Text(
                        text = msg,
                        color = colors.dangerRed,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center
                    )
                }

                if (showPinForm && hasPinFallback) {
                    OutlinedTextField(
                        value = pin,
                        onValueChange = {
                            if (it.length <= 12 && it.all(Char::isDigit)) {
                                pin = it
                                errorMsg = null
                            }
                        },
                        label = { Text("VAULTX PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        enabled = !authBusy && !isLockedOut,
                        modifier = Modifier.fillMaxWidth()
                    )
                    GlassButton(
                        text = if (isLockedOut) "Try again in ${remSecs}s" else if (authBusy) "Checking..." else "Unlock with PIN",
                        enabled = !authBusy && !isLockedOut && pin.length >= 6,
                        onClick = {
                            onVerifyPin(pin) { err -> errorMsg = err }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (biometricAvailable) {
                        TextButton(onClick = {
                            showPinForm = false
                            errorMsg = null
                            onRequestBiometric { err -> errorMsg = err }
                        }) {
                            Text("Use Fingerprint Instead", color = colors.accentVioletSoft)
                        }
                    }
                } else {
                    if (biometricAvailable) {
                        GlassButton(
                            text = "Unlock with Fingerprint",
                            icon = Icons.Rounded.Fingerprint,
                            onClick = {
                                errorMsg = null
                                onRequestBiometric { err -> errorMsg = err }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else if (authBusy) {
                        CircularProgressIndicator(color = colors.accentViolet)
                    }
                    if (hasPinFallback) {
                        GlassButton(
                            text = "Use PIN Instead",
                            primary = false,
                            onClick = { showPinForm = true; errorMsg = null },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else if (!biometricAvailable) {
                        Text(
                            text = "Enable a PIN in Settings → Security as a fallback unlock method.",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textMuted,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                if (onCancel != null) {
                    TextButton(onClick = onCancel) {
                        Text("Back to Home", color = colors.textMuted)
                    }
                }
            }
        }
    }
}
