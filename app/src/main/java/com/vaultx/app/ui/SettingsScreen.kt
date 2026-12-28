package com.vaultx.app.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vaultx.app.BuildConfig
import com.vaultx.app.OrganizerUiState
import com.vaultx.app.data.SecurityTimeout
import com.vaultx.app.data.ThemeMode
import com.vaultx.app.passwords.passkeys.PasskeyProviderStatus
import com.vaultx.app.passwords.passkeys.PasskeyProviderSupport
import com.vaultx.app.data.readableSize

/**
 * Exact Apple Settings / Vaultly `12-settings.jpg` visual design:
 * Large title `Settings`, uppercase section headers, inset grouped white/dark cards,
 * 29dp rounded-square colored icon badges, right-aligned muted values, indented hairlines,
 * Apple-green switches.
 */
@Composable
fun SettingsDialog(
    state: OrganizerUiState,
    canUseBiometric: Boolean,
    pwUnlocked: Boolean = false,
    pwBiometricEnabled: Boolean = false,
    onTogglePwBiometric: (Boolean) -> Unit = {},
    flagSecureEnabled: Boolean = true,
    onSelectTheme: (ThemeMode) -> Unit,
    onSetGridView: (Boolean) -> Unit,
    onSetOcrEnabled: (Boolean) -> Unit,
    onSetAnimationsEnabled: (Boolean) -> Unit = {},
    onSetSnowfallEnabled: (Boolean) -> Unit = {},
    onSetEncryptionMode: (Boolean) -> Unit,
    onSetBiometricEnabled: (Boolean) -> Unit,
    onSetWalletLockEnabled: (Boolean) -> Unit = {},
    onSetPasswordsLockEnabled: (Boolean) -> Unit = {},
    onSetLockTimeoutSeconds: (Int) -> Unit = {},
    onSetFlagSecure: (Boolean) -> Unit,
    onEnableLockWithPin: (String, () -> Unit, (String) -> Unit) -> Unit,
    onDisableLockWithPin: (String, () -> Unit, (String) -> Unit) -> Unit,
    onChangePin: (String, String, () -> Unit, (String) -> Unit) -> Unit,
    onLockNow: () -> Unit,
    onClearCache: () -> Unit,
    onOpenBackup: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val colors = VXColors
    val settings = state.settings

    var showSetupPin by remember { mutableStateOf(false) }
    var showDisablePin by remember { mutableStateOf(false) }
    var showChangePin by remember { mutableStateOf(false) }
    var showThemePicker by remember { mutableStateOf(false) }
    var showTimeoutPicker by remember { mutableStateOf(false) }
    var showLicences by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ProtectDialogWindow(flagSecureEnabled)
        GlassAmbientBackdrop {
            Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                VaultLargeHeader(
                    title = "Settings",
                    backLabel = "Done",
                    onBack = onDismiss
                )

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 36.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp)
                ) {
                    // SECURITY
                    item {
                        Column {
                            InsetSectionHeader("Security")
                            InsetGroupCard {
                                SettingsToggleInsetRow(
                                    icon = Icons.Rounded.Lock,
                                    badgeColor = colors.accentBlue,
                                    title = "App Lock",
                                    checked = settings.appLockEnabled,
                                    onCheckedChange = { if (it) showSetupPin = true else showDisablePin = true }
                                )
                                if (settings.appLockEnabled && state.hasPin) {
                                    InsetHairline(startIndent = 59.dp)
                                    SettingsToggleInsetRow(
                                        icon = Icons.Rounded.Fingerprint,
                                        badgeColor = colors.accentIndigo,
                                        title = "Biometric Unlock",
                                        checked = settings.biometricEnabled && canUseBiometric,
                                        enabled = canUseBiometric,
                                        onCheckedChange = onSetBiometricEnabled
                                    )
                                    InsetHairline(startIndent = 59.dp)
                                    SettingsLinkInsetRow(
                                        icon = Icons.Rounded.Password,
                                        badgeColor = colors.accentAmber,
                                        title = "Change PIN",
                                        onClick = { showChangePin = true }
                                    )
                                    InsetHairline(startIndent = 59.dp)
                                    SettingsLinkInsetRow(
                                        icon = Icons.Rounded.Shield,
                                        badgeColor = colors.textMuted,
                                        title = "Lock Now",
                                        showChevron = false,
                                        onClick = {
                                            onDismiss()
                                            onLockNow()
                                        }
                                    )
                                }
                                InsetHairline(startIndent = 59.dp)
                                SettingsToggleInsetRow(
                                    icon = Icons.Rounded.CreditCard,
                                    badgeColor = colors.accentTeal,
                                    title = "Wallet Fingerprint Lock",
                                    checked = settings.walletLockEnabled,
                                    enabled = canUseBiometric || state.hasPin,
                                    onCheckedChange = onSetWalletLockEnabled
                                )
                                InsetHairline(startIndent = 59.dp)
                                SettingsToggleInsetRow(
                                    icon = Icons.Rounded.Key,
                                    badgeColor = colors.accentVioletSolid,
                                    title = "Passwords Fingerprint Lock",
                                    checked = settings.passwordsLockEnabled,
                                    enabled = canUseBiometric || state.hasPin,
                                    onCheckedChange = onSetPasswordsLockEnabled
                                )
                                InsetHairline(startIndent = 59.dp)
                                SettingsLinkInsetRow(
                                    icon = Icons.Rounded.Schedule,
                                    badgeColor = colors.accentAmber,
                                    title = "Auto-Lock Timeout",
                                    value = SecurityTimeout.labelFor(settings.lockTimeoutSeconds),
                                    onClick = { showTimeoutPicker = true }
                                )
                                if (pwUnlocked) {
                                    InsetHairline(startIndent = 59.dp)
                                    SettingsToggleInsetRow(
                                        icon = Icons.Rounded.Fingerprint,
                                        badgeColor = colors.accentMint,
                                        title = "Vault Key Biometric Bind",
                                        checked = pwBiometricEnabled && canUseBiometric,
                                        enabled = canUseBiometric,
                                        onCheckedChange = onTogglePwBiometric
                                    )
                                }
                                InsetHairline(startIndent = 59.dp)
                                SettingsToggleInsetRow(
                                    icon = Icons.Rounded.Screenshot,
                                    badgeColor = Color(0xFF636366),
                                    title = "Block Screenshots",
                                    checked = settings.flagSecureEnabled,
                                    onCheckedChange = onSetFlagSecure
                                )
                            }
                        }
                    }

                    // PRIVACY MODE (optional file encryption)
                    item {
                        Column {
                            InsetSectionHeader("Privacy Mode")
                            InsetGroupCard {
                                SettingsToggleInsetRow(
                                    icon = Icons.Rounded.EnhancedEncryption,
                                    badgeColor = colors.accentMint,
                                    title = "Encrypt Stored Files",
                                    checked = settings.encryptionEnabled,
                                    enabled = !state.migrationRunning && !state.busy,
                                    onCheckedChange = onSetEncryptionMode
                                )
                                if (state.migrationRunning) {
                                    val targetProgress = if (state.migrationTotal > 0) {
                                        (state.migrationDone.toFloat() / state.migrationTotal.toFloat()).coerceIn(0f, 1f)
                                    } else 0f
                                    val smoothProgress by animateFloatAsState(
                                        targetValue = targetProgress,
                                        animationSpec = tween(VaultXMotion.SMALL_MS),
                                        label = "MigrationProgress"
                                    )
                                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            "Migrating ${state.migrationDone}/${state.migrationTotal} files...",
                                            fontSize = 12.5.sp,
                                            color = colors.accentBlue,
                                            style = MaterialTheme.typography.labelMedium.tabular()
                                        )
                                        LinearProgressIndicator(
                                            progress = { smoothProgress },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(6.dp)
                                                .clip(CircleShape),
                                            color = colors.accentBlue,
                                            trackColor = colors.outlineSubtle
                                        )
                                    }
                                }
                            }
                            InsetSectionFooter("Optional AES-256-GCM streaming encryption for imported document files. Your Passwords & Wallet cards are always encrypted.")
                        }
                    }

                    // AUTOFILL & PASSKEYS
                    item {
                        val passkeyStatus = remember { PasskeyProviderSupport.getStatus(context) }
                        Column {
                            InsetSectionHeader("Autofill & Passkeys")
                            InsetGroupCard {
                                SettingsLinkInsetRow(
                                    icon = Icons.Rounded.Key,
                                    badgeColor = colors.accentTeal,
                                    title = "Autofill & Passkey Provider",
                                    value = when (passkeyStatus) {
                                        PasskeyProviderStatus.ACTIVE -> "Active"
                                        PasskeyProviderStatus.NOT_SELECTED -> "Enable"
                                        PasskeyProviderStatus.UNSUPPORTED_ANDROID_VERSION -> "Android 14+"
                                    },
                                    onClick = {
                                        runCatching {
                                            context.startActivity(PasskeyProviderSupport.createProviderSettingsIntent(context))
                                        }.onFailure {
                                            runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
                                        }
                                    }
                                )
                            }
                            InsetSectionFooter(
                                when (passkeyStatus) {
                                    PasskeyProviderStatus.ACTIVE -> "VAULTX is selected as a system credential provider. Passkey keys are device-bound (Android Keystore, ES256) and never exported in backups."
                                    PasskeyProviderStatus.NOT_SELECTED -> "Tap above to select VAULTX in Android Settings for Autofill and Android 14+ device-bound passkeys."
                                    PasskeyProviderStatus.UNSUPPORTED_ANDROID_VERSION -> "System passkey providers require Android 14 (API 34+). Enable VAULTX Autofill in Android Settings for login filling."
                                }
                            )
                        }
                    }

                    // APPEARANCE & SMART ORGANIZATION
                    item {
                        Column {
                            InsetSectionHeader("Appearance")
                            InsetGroupCard {
                                SettingsLinkInsetRow(
                                    icon = Icons.Rounded.Contrast,
                                    badgeColor = Color(0xFFAF52DE),
                                    title = "Theme",
                                    value = settings.themeMode.label,
                                    onClick = { showThemePicker = true }
                                )
                                InsetHairline(startIndent = 59.dp)
                                SettingsLinkInsetRow(
                                    icon = Icons.Rounded.GridView,
                                    badgeColor = colors.accentBlue,
                                    title = "Document Layout",
                                    value = if (settings.preferGridView) "Grid" else "List",
                                    showChevron = false,
                                    onClick = { onSetGridView(!settings.preferGridView) }
                                )
                                InsetHairline(startIndent = 59.dp)
                                SettingsToggleInsetRow(
                                    icon = Icons.Rounded.AutoAwesome,
                                    badgeColor = colors.accentMint,
                                    title = "Offline OCR Suggestions",
                                    checked = settings.ocrEnabled,
                                    onCheckedChange = onSetOcrEnabled
                                )
                                InsetHairline(startIndent = 59.dp)
                                val sysMotion = rememberSystemMotionState()
                                SettingsToggleInsetRow(
                                    icon = Icons.Rounded.AutoAwesome,
                                    badgeColor = colors.accentVioletSolid,
                                    title = "Animation Effects",
                                    checked = settings.animationsEnabled,
                                    onCheckedChange = onSetAnimationsEnabled
                                )
                                InsetHairline(startIndent = 59.dp)
                                val snowReason = MotionPolicy.disabledReason(
                                    effectsEnabled = settings.animationsEnabled,
                                    batterySaverActive = sysMotion.batterySaverActive,
                                    reduceMotion = sysMotion.reduceMotion
                                )
                                SettingsToggleInsetRow(
                                    icon = Icons.Rounded.AcUnit,
                                    badgeColor = colors.accentTeal,
                                    title = if (snowReason != null) "Snowfall (${snowReason.removePrefix("Paused ")})" else "Snowfall Effect",
                                    checked = settings.snowfallEnabled && snowReason == null,
                                    enabled = settings.animationsEnabled && !sysMotion.batterySaverActive && !sysMotion.reduceMotion,
                                    onCheckedChange = onSetSnowfallEnabled
                                )
                            }
                            InsetSectionFooter("Decorative animations and snowfall pause automatically when Battery Saver or system Reduce Motion is active.")
                        }
                    }

                    // BACKUP & TRANSFER
                    item {
                        Column {
                            InsetSectionHeader("Backup & Transfer")
                            InsetGroupCard {
                                SettingsLinkInsetRow(
                                    icon = Icons.Rounded.CloudUpload,
                                    badgeColor = colors.accentBlue,
                                    title = "Backup & Google Drive",
                                    onClick = onOpenBackup
                                )
                                InsetHairline(startIndent = 59.dp)
                                SettingsLinkInsetRow(
                                    icon = Icons.Rounded.Storage,
                                    badgeColor = Color(0xFF5AC8FA),
                                    title = "Stored Documents",
                                    value = readableSize(state.totalBytes),
                                    showChevron = false,
                                    onClick = {}
                                )
                                InsetHairline(startIndent = 59.dp)
                                SettingsLinkInsetRow(
                                    icon = Icons.Rounded.CleaningServices,
                                    badgeColor = colors.accentAmber,
                                    title = "Clear Temporary Cache",
                                    showChevron = false,
                                    onClick = onClearCache
                                )
                            }
                        }
                    }

                    // ABOUT
                    item {
                        Column {
                            InsetSectionHeader("About")
                            InsetGroupCard {
                                SettingsLinkInsetRow(
                                    icon = Icons.Rounded.Description,
                                    badgeColor = colors.textMuted,
                                    title = "Open-Source Licences",
                                    onClick = { showLicences = true }
                                )
                                InsetHairline(startIndent = 59.dp)
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Version", fontSize = 16.sp, color = colors.textPrimary)
                                    Text(BuildConfig.VERSION_NAME, fontSize = 16.sp, color = colors.textMuted, style = MaterialTheme.typography.bodyLarge.tabular())
                                }
                            }
                            InsetSectionFooter("VAULTX never stores CVV, ATM PIN, UPI PIN, or banking OTP secrets.")
                        }
                    }
                }
            }
        }
    }

    if (showThemePicker) {
        AlertDialog(
            onDismissRequest = { showThemePicker = false },
            containerColor = colors.surface,
            title = {
                ProtectDialogWindow(flagSecureEnabled)
                Text("Appearance", color = colors.textPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    VaultSegmentedControl(
                        options = ThemeMode.entries.map { it.label },
                        selectedIndex = ThemeMode.entries.indexOf(settings.themeMode),
                        onSelect = { onSelectTheme(ThemeMode.entries[it]) }
                    )
                }
            },
            confirmButton = { Button(onClick = { showThemePicker = false }) { Text("Done") } }
        )
    }

    if (showTimeoutPicker) {
        AlertDialog(
            onDismissRequest = { showTimeoutPicker = false },
            containerColor = colors.surface,
            title = {
                ProtectDialogWindow(flagSecureEnabled)
                Text("Auto-Lock Timeout", color = colors.textPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SecurityTimeout.OPTIONS.forEach { (secs, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSetLockTimeoutSeconds(secs)
                                    showTimeoutPicker = false
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(label, fontSize = 16.sp, color = colors.textPrimary)
                            if (settings.lockTimeoutSeconds == secs) {
                                Text("✓", fontSize = 16.sp, color = colors.accentVioletSoft)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTimeoutPicker = false }) { Text("Close") } }
        )
    }

    if (showSetupPin) {
        SetupPinDialog("Enable App Lock", state.authBusy, flagSecureEnabled, { showSetupPin = false }) { pin, onErr ->
            onEnableLockWithPin(pin, { showSetupPin = false }, onErr)
        }
    }
    if (showDisablePin) {
        VerifyPinDialog("Disable App Lock", "Enter your current PIN.", state.authBusy, flagSecureEnabled, { showDisablePin = false }) { pin, onErr ->
            onDisableLockWithPin(pin, { showDisablePin = false }, onErr)
        }
    }
    if (showChangePin) {
        ChangePinDialog(state.authBusy, flagSecureEnabled, { showChangePin = false }) { cur, next, onErr ->
            onChangePin(cur, next, { showChangePin = false }, onErr)
        }
    }
    if (showLicences) {
        LicencesDialog(flagSecureEnabled = flagSecureEnabled, onDismiss = { showLicences = false })
    }
}

@Composable
private fun SettingsLinkInsetRow(
    icon: ImageVector,
    badgeColor: Color,
    title: String,
    value: String? = null,
    showChevron: Boolean = true,
    onClick: () -> Unit
) {
    val colors = VXColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SettingsBadgeIcon(icon = icon, backgroundColor = badgeColor)
        Text(title, fontSize = 16.sp, color = colors.textPrimary, modifier = Modifier.weight(1f))
        if (value != null) {
            Text(value, fontSize = 15.5.sp, color = colors.textMuted)
        }
        if (showChevron) InsetChevron()
    }
}

@Composable
private fun SettingsToggleInsetRow(
    icon: ImageVector,
    badgeColor: Color,
    title: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SettingsBadgeIcon(icon = icon, backgroundColor = badgeColor)
        Text(title, fontSize = 16.sp, color = VXColors.textPrimary, modifier = Modifier.weight(1f))
        VaultSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun SetupPinDialog(title: String, busy: Boolean, flagSecureEnabled: Boolean = true, onDismiss: () -> Unit, onSubmit: (String, (String) -> Unit) -> Unit) {
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = VXColors.surface,
        title = {
            ProtectDialogWindow(flagSecureEnabled)
            Text(title, color = VXColors.textPrimary)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(pin, { if (it.length <= 12 && it.all(Char::isDigit)) { pin = it; error = null } }, label = { Text("6–12 digit PIN") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(confirm, { if (it.length <= 12 && it.all(Char::isDigit)) { confirm = it; error = null } }, label = { Text("Confirm PIN") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), singleLine = true, modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = VXColors.dangerRed, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            Button(enabled = !busy, onClick = {
                when {
                    pin.length < 6 -> error = "PIN must be at least 6 digits."
                    pin != confirm -> error = "PINs do not match."
                    else -> onSubmit(pin) { error = it }
                }
            }) { Text(if (busy) "Saving..." else "Enable") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun VerifyPinDialog(title: String, subtitle: String, busy: Boolean, flagSecureEnabled: Boolean = true, onDismiss: () -> Unit, onSubmit: (String, (String) -> Unit) -> Unit) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = VXColors.surface,
        title = {
            ProtectDialogWindow(flagSecureEnabled)
            Text(title, color = VXColors.textPrimary)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(subtitle, color = VXColors.textMuted, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(pin, { if (it.length <= 12 && it.all(Char::isDigit)) { pin = it; error = null } }, label = { Text("Current PIN") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), singleLine = true, modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = VXColors.dangerRed, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            Button(enabled = !busy && pin.length >= 6, onClick = { onSubmit(pin) { error = it } }) {
                Text(if (busy) "Checking..." else "Confirm")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun ChangePinDialog(busy: Boolean, flagSecureEnabled: Boolean = true, onDismiss: () -> Unit, onSubmit: (String, String, (String) -> Unit) -> Unit) {
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = VXColors.surface,
        title = {
            ProtectDialogWindow(flagSecureEnabled)
            Text("Change PIN", color = VXColors.textPrimary)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(current, { if (it.length <= 12 && it.all(Char::isDigit)) { current = it; error = null } }, label = { Text("Current PIN") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(next, { if (it.length <= 12 && it.all(Char::isDigit)) { next = it; error = null } }, label = { Text("New 6–12 digit PIN") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(confirm, { if (it.length <= 12 && it.all(Char::isDigit)) { confirm = it; error = null } }, label = { Text("Confirm new PIN") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), singleLine = true, modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = VXColors.dangerRed, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            Button(enabled = !busy, onClick = {
                when {
                    current.length < 6 -> error = "Enter your current PIN."
                    next.length < 6 -> error = "New PIN must be at least 6 digits."
                    next != confirm -> error = "New PINs do not match."
                    else -> onSubmit(current, next) { error = it }
                }
            }) { Text(if (busy) "Updating..." else "Update") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun LicencesDialog(flagSecureEnabled: Boolean = true, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = VXColors.surface,
        title = {
            ProtectDialogWindow(flagSecureEnabled)
            Text("Open-Source Licences", color = VXColors.textPrimary)
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Wallet card carousel and storage codec concepts were inspired by KartikSharma4448/My-Purse (MIT License):\nCopyright (c) 2026 My Purse contributors.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = VXColors.textMuted
                )
                HorizontalDivider(color = VXColors.separator)
                Text(
                    "Password manager, TOTP authenticator, generator, security audit, CSV importer, backup codec, Google Drive REST v3 client, AutofillService, and Compose UI are original Kotlin implementations. Architectural & visual language concepts were informed by AshkanWatson/Vaultly (CC BY-NC 4.0) without copying source code, wordlists, or assets.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = VXColors.textMuted
                )
                HorizontalDivider(color = VXColors.separator)
                Text(
                    "AndroidX (incl. ExifInterface), Jetpack Compose, Room, Biometric, Lifecycle, Google Tink, Kotlin Coroutines (Apache 2.0), Google ML Kit Text Recognition (bundled on-device model), and the Mozilla Public Suffix List (MPL-2.0, publicsuffix.org).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = VXColors.textMuted
                )
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Close") } }
    )
}
