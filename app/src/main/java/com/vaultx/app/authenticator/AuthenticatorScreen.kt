package com.vaultx.app.authenticator

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vaultx.app.passwords.VaultEntry
import com.vaultx.app.passwords.VaultEntryType
import com.vaultx.app.security.SecureClipboard
import com.vaultx.app.ui.AnimatedCopyIconButton
import com.vaultx.app.ui.EmptyStateFloat
import com.vaultx.app.ui.InsetGroupCard
import com.vaultx.app.ui.InsetHairline
import com.vaultx.app.ui.InsetSectionFooter
import com.vaultx.app.ui.ProtectDialogWindow
import com.vaultx.app.ui.SiteMonogramBadge
import com.vaultx.app.ui.VXColors
import com.vaultx.app.ui.VaultLargeHeader
import com.vaultx.app.ui.tabular
import kotlinx.coroutines.delay

@Composable
fun AuthenticatorDialog(
    entries: List<VaultEntry>,
    flagSecureEnabled: Boolean = true,
    onAddTotp: (VaultEntry) -> Unit,
    onCopied: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val colors = VXColors
    val totpEntries = entries.filter { !it.isDeleted && it.totpSecret.isNotBlank() }
    var nowSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000L) }
    var showAdd by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            nowSec = System.currentTimeMillis() / 1000L
            delay(500L)
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ProtectDialogWindow(flagSecureEnabled)
        Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
            Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                VaultLargeHeader(
                    title = "Codes",
                    backLabel = "Passwords",
                    onBack = onDismiss,
                    trailing = {
                        IconButton(onClick = { showAdd = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = "Add code", tint = colors.accentBlue, modifier = Modifier.size(28.dp))
                        }
                    }
                )

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (totpEntries.isEmpty()) {
                        item {
                            InsetGroupCard {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    EmptyStateFloat {
                                        Icon(Icons.Rounded.Schedule, contentDescription = null, tint = colors.accentIndigo, modifier = Modifier.size(38.dp))
                                    }
                                    Text("No Verification Codes", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
                                    Text(
                                        "Add a Base32 setup key or otpauth:// link. Codes are generated offline using RFC 6238.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.textMuted
                                    )
                                    Button(onClick = { showAdd = true }) { Text("Add Verification Code") }
                                }
                            }
                        }
                    } else {
                        item {
                            InsetGroupCard {
                                totpEntries.forEachIndexed { idx, entry ->
                                    val config = TotpConfig(
                                        secretBase32 = entry.totpSecret,
                                        issuer = entry.title,
                                        account = entry.username.ifBlank { entry.email },
                                        digits = entry.totpDigits,
                                        periodSeconds = entry.totpPeriod,
                                        algorithm = TotpAlgorithm.fromLabel(entry.totpAlgorithm)
                                    )
                                    val code = remember(entry.id, entry.totpSecret, nowSec / config.periodSeconds) {
                                        runCatching { TotpEngine.generateCode(config, nowSec) }.getOrNull() ?: "------"
                                    }
                                    val remaining = TotpEngine.remainingSeconds(config.periodSeconds, nowSec)
                                    val progress = remaining.toFloat() / config.periodSeconds.toFloat()
                                    val urgent = remaining <= 5
                                    val formatted = if (code.length == 6) "${code.substring(0, 3)} ${code.substring(3)}" else code

                                    var justCopied by remember(entry.id) { mutableStateOf(false) }
                                    LaunchedEffect(justCopied) {
                                        if (justCopied) {
                                            delay(com.vaultx.app.ui.VaultXMotionSpecs.COPY_CONFIRM_MS)
                                            justCopied = false
                                        }
                                    }
                                    val copyCodeAction = {
                                        SecureClipboard.copySensitive(context, "Verification code", code, sensitive = true, clearAfterMs = 20_000L)
                                        justCopied = true
                                        onCopied("Code copied (clears in 20s)")
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { copyCodeAction() }
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        SiteMonogramBadge(entry.title, size = 38.dp)
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(entry.title, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            val sub = entry.username.ifBlank { entry.email }
                                            if (sub.isNotBlank()) {
                                                Text(sub, style = MaterialTheme.typography.bodyMedium, color = colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            Text(
                                                text = formatted,
                                                fontSize = 24.sp,
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 1.4.sp,
                                                color = if (urgent) colors.dangerRed else colors.textPrimary,
                                                style = MaterialTheme.typography.headlineSmall.tabular()
                                            )
                                        }
                                        TotpRingBadge(remaining = remaining, progress = progress, urgent = urgent)
                                        AnimatedCopyIconButton(
                                            onCopy = copyCodeAction,
                                            contentDescription = "Copy verification code",
                                            tint = colors.accentBlue,
                                            copiedOverride = justCopied
                                        )
                                    }
                                    if (idx < totpEntries.lastIndex) InsetHairline(startIndent = 66.dp)
                                }
                            }
                            InsetSectionFooter("Tap any row to copy its code. Do not store banking OTP secrets here.")
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        AddTotpDialog(
            flagSecureEnabled = flagSecureEnabled,
            onDismiss = { showAdd = false },
            onSave = { entry ->
                onAddTotp(entry)
                showAdd = false
            }
        )
    }
}

@Composable
fun TotpRingBadge(remaining: Int, progress: Float, urgent: Boolean) {
    val colors = VXColors
    val smoothProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 480, easing = LinearEasing),
        label = "TotpSmoothRing"
    )
    val ringColor by animateColorAsState(
        targetValue = if (urgent) colors.dangerRed else colors.accentBlue,
        animationSpec = tween(durationMillis = 220),
        label = "TotpRingColor"
    )
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(34.dp)) {
        CircularProgressIndicator(
            progress = { smoothProgress },
            modifier = Modifier.size(32.dp),
            strokeWidth = 2.7.dp,
            color = ringColor,
            trackColor = colors.outlineSubtle
        )
        Text(
            text = remaining.toString(),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (urgent) colors.dangerRed else colors.textMuted,
            style = MaterialTheme.typography.labelSmall.tabular()
        )
    }
}

@Composable
private fun AddTotpDialog(
    flagSecureEnabled: Boolean = true,
    onDismiss: () -> Unit,
    onSave: (VaultEntry) -> Unit
) {
    val colors = VXColors
    var title by remember { mutableStateOf("") }
    var account by remember { mutableStateOf("") }
    var secretOrUri by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            ProtectDialogWindow(flagSecureEnabled)
            Text("Add Verification Code", color = colors.textPrimary)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(title, { title = it.take(60); error = null }, label = { Text("Service name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(account, { account = it.take(100) }, label = { Text("Account / email (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(secretOrUri, { secretOrUri = it; error = null }, label = { Text("Base32 key or otpauth:// link") }, maxLines = 2, modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = colors.dangerRed, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            Button(onClick = {
                val input = secretOrUri.trim()
                val parsed = if (input.startsWith("otpauth://", ignoreCase = true)) {
                    TotpEngine.parseOtpAuthUri(input)
                } else {
                    runCatching {
                        TotpEngine.decodeBase32(input)
                        TotpConfig(secretBase32 = input.uppercase().replace(" ", ""), issuer = title.trim(), account = account.trim())
                    }.getOrNull()
                }
                if (parsed == null) {
                    error = "Enter a valid Base32 secret or otpauth://totp URI."
                } else {
                    onSave(
                        VaultEntry(
                            type = VaultEntryType.TOTP,
                            title = title.trim().ifBlank { parsed.issuer.ifBlank { "Authenticator" } },
                            username = account.trim().ifBlank { parsed.account },
                            totpSecret = parsed.secretBase32,
                            totpDigits = parsed.digits,
                            totpPeriod = parsed.periodSeconds,
                            totpAlgorithm = parsed.algorithm.label
                        )
                    )
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
