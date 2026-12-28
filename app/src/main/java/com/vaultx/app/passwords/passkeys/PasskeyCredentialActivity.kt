package com.vaultx.app.passwords.passkeys

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.annotation.RequiresApi
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CreatePasswordRequest
import androidx.credentials.CreatePasswordResponse
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.GetCredentialResponse
import androidx.credentials.GetPasswordOption
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PasswordCredential
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.CreateCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.exceptions.NoCredentialException
import androidx.credentials.exceptions.domerrors.InvalidStateError
import androidx.credentials.exceptions.domerrors.NotAllowedError
import androidx.credentials.exceptions.domerrors.NotSupportedError
import androidx.credentials.exceptions.domerrors.SecurityError
import androidx.credentials.exceptions.publickeycredential.CreatePublicKeyCredentialDomException
import androidx.credentials.exceptions.publickeycredential.GetPublicKeyCredentialDomException
import androidx.credentials.provider.PendingIntentHandler
import androidx.credentials.provider.ProviderCreateCredentialRequest
import androidx.credentials.provider.ProviderGetCredentialRequest
import androidx.fragment.app.FragmentActivity
import com.vaultx.app.VaultXApplication
import com.vaultx.app.passwords.VaultEntry
import com.vaultx.app.passwords.VaultEntryType
import com.vaultx.app.security.AuthMethod
import com.vaultx.app.ui.GlassButton
import com.vaultx.app.ui.GlassCard
import com.vaultx.app.ui.GlassStatusBadge
import com.vaultx.app.ui.InsetHairline
import com.vaultx.app.ui.VXColors
import com.vaultx.app.ui.VaultXTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.Signature
import javax.crypto.Cipher

/**
 * Translucent system-invoked Activity handling Android 14+ Credential Manager flows:
 * - Creating device-bound ES256 passkeys (Android Keystore non-exportable EC P-256 keys)
 * - Creating encrypted password logins
 * - Unlocking `passwords.vaultx` for `AuthenticationAction`
 * - Signing WebAuthn assertions with `BiometricPrompt.CryptoObject(Signature)`
 * - Returning password credentials after user verification
 *
 * Never fakes success, never returns metadata-only backup passkeys, and never logs secrets.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class PasskeyCredentialActivity : FragmentActivity() {

    private val app get() = application as VaultXApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (app.preferences.settings.value.flagSecureEnabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }

        val createReq = PendingIntentHandler.retrieveProviderCreateCredentialRequest(intent)
        val getReq = if (createReq == null) PendingIntentHandler.retrieveProviderGetCredentialRequest(intent) else null

        if (createReq == null && getReq == null) {
            finishWithError(isCreate = false, GetCredentialUnknownException("Missing credential request."), null)
            return
        }

        setContent {
            val settings by app.preferences.settings.collectAsState()
            VaultXTheme(themeMode = settings.themeMode) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        createReq != null -> HandleCreateFlow(createReq)
                        getReq != null -> HandleGetFlow(getReq)
                    }
                }
            }
        }
    }

    private fun isCredentialSessionActive(vaultUnlocked: Boolean = app.passwordVault.unlocked.value): Boolean =
        PasskeyProviderSupport.isCredentialSessionActive(
            vaultUnlocked = vaultUnlocked,
            authSession = app.authSession,
            lockTimeoutSeconds = app.preferences.settings.value.lockTimeoutSeconds
        )

    private fun lockExpiredCredentialSession() {
        app.authSession.invalidate()
        app.passwordVault.lock()
    }

    @Composable
    private fun HandleCreateFlow(request: ProviderCreateCredentialRequest) {
        val pwRepo = app.passwordVault
        val unlocked by pwRepo.unlocked.collectAsState()
        val sessionState by app.authSession.state.collectAsState()
        val settings by app.preferences.settings.collectAsState()
        val hasVault by pwRepo.hasVault.collectAsState()
        val pwPayload by pwRepo.payload.collectAsState()
        val scope = rememberCoroutineScope()
        val colors = VXColors
        var busy by remember { mutableStateOf(false) }
        var uiError by remember { mutableStateOf<String?>(null) }

        val sessionActive = PasskeyProviderSupport.isCredentialSessionActive(
            vaultUnlocked = unlocked,
            authSession = app.authSession,
            lockTimeoutSeconds = settings.lockTimeoutSeconds
        )
        LaunchedEffect(unlocked, sessionState, settings.lockTimeoutSeconds) {
            if (unlocked && !sessionActive) {
                lockExpiredCredentialSession()
            }
        }

        if (!sessionActive) {
            VaultUnlockCard(
                hasVault = hasVault,
                canBio = hasVault && pwRepo.hasBiometricKey() && canStrongBiometric(),
                busy = busy,
                error = uiError,
                onBioUnlock = {
                    val cipherRes = pwRepo.prepareBiometricUnlockCipher()
                    cipherRes.onFailure { uiError = it.message }
                        .onSuccess { cipher ->
                            authenticateCipher(
                                title = "Unlock VAULTX",
                                subtitle = "Verify fingerprint to access your encrypted vault",
                                cipher = cipher,
                                onSuccess = { authed ->
                                    scope.launch {
                                        val ok = authed != null && pwRepo.unlockWithBiometricCipher(authed)
                                        if (!ok) uiError = "Fingerprint unlock failed. Use master password."
                                        else app.authSession.markAuthenticated(AuthMethod.BIOMETRIC)
                                    }
                                },
                                onError = { msg -> uiError = msg }
                            )
                        }
                },
                onPasswordSubmit = { pw ->
                    busy = true
                    uiError = null
                    scope.launch {
                        val ok = if (hasVault) pwRepo.unlock(pw.toCharArray()) else runCatching {
                            pwRepo.createVault(pw.toCharArray()); true
                        }.getOrDefault(false)
                        busy = false
                        if (!ok) uiError = PasskeyProviderSupport.formatMasterPasswordError(
                            hasVault = hasVault,
                            remainingLockoutMs = pwRepo.remainingUnlockLockoutMs()
                        )
                        else app.authSession.markAuthenticated(AuthMethod.MASTER_PASSWORD)
                    }
                },
                onCancel = { cancelCreate("Cancelled by user.") }
            )
            return
        }

        when (val calling = request.callingRequest) {
            is CreatePublicKeyCredentialRequest -> {
                val options = remember(calling.requestJson) {
                    runCatching { PasskeyWebAuthn.parseCreateOptions(calling.requestJson) }.getOrNull()
                }
                if (options == null) {
                    FinishCreateErrorEffect(CreateCredentialUnknownException("Could not parse passkey request JSON."))
                    return
                }
                val originInfo = remember(calling.clientDataHash) {
                    resolveCreateOrigin(request, calling)
                }
                if (originInfo == null) {
                    FinishCreateErrorEffect(
                        CreatePublicKeyCredentialDomException(
                            SecurityError(),
                            "Unable to verify caller origin. Native Android apps are supported; browser passkeys require a verified privileged browser allowlist."
                        )
                    )
                    return
                }
                if (!PasskeyWebAuthn.supportsEs256(options.pubKeyCredAlgorithms)) {
                    FinishCreateErrorEffect(
                        CreatePublicKeyCredentialDomException(
                            NotSupportedError(),
                            "Only ES256 (EC P-256) device-bound passkeys are supported by VAULTX."
                        )
                    )
                    return
                }
                if (PasskeyWebAuthn.isExcluded(pwPayload.passkeys, options.rpId, options.excludeCredentialIds, originInfo.first)) {
                    FinishCreateErrorEffect(
                        CreatePublicKeyCredentialDomException(
                            InvalidStateError(),
                            "A matching passkey for this account already exists in VAULTX."
                        )
                    )
                    return
                }

                GlassCard(modifier = Modifier.widthIn(max = 400.dp).fillMaxWidth(), cornerRadius = 26.dp, accentGlow = colors.accentMint) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Rounded.Badge, contentDescription = null, tint = colors.accentMint, modifier = Modifier.size(38.dp))
                        Text("Create Passkey", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
                        GlassStatusBadge(label = "Device-bound · ES256 (P-256)", tint = colors.accentMint, icon = Icons.Rounded.Shield)
                        Text(
                            text = "${options.rpName}\n${options.rpId}",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.textPrimary,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = options.userName.ifBlank { options.userDisplayName },
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textMuted,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Caller: ${originInfo.second ?: originInfo.first.take(40)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textMuted,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Private key is generated inside Android Keystore and never exported in backups.",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textMuted,
                            textAlign = TextAlign.Center
                        )
                        uiError?.let { Text(it, color = colors.dangerRed, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), color = colors.accentViolet)
                        } else {
                            GlassButton(
                                text = "Create Passkey",
                                icon = Icons.Rounded.Fingerprint,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    if (!isCredentialSessionActive()) {
                                        lockExpiredCredentialSession()
                                        return@GlassButton
                                    }
                                    if (!PasskeyProviderSupport.hasDeviceUserVerification(this@PasskeyCredentialActivity)) {
                                        uiError = "Enable a device screen lock or fingerprint in Android Settings to create passkeys."
                                        return@GlassButton
                                    }
                                    authenticateUserVerification(
                                        title = "Create Passkey",
                                        subtitle = "Verify identity for ${options.rpId}",
                                        onSuccess = {
                                            busy = true
                                            uiError = null
                                            scope.launch {
                                                runCatching {
                                                    val responseJson = createAndStorePasskey(
                                                        options = options,
                                                        origin = originInfo.first,
                                                        androidPackage = originInfo.second,
                                                        providedClientDataHash = calling.clientDataHash
                                                    )
                                                    finishCreateSuccess(CreatePublicKeyCredentialResponse(responseJson))
                                                }.onFailure { err ->
                                                    busy = false
                                                    uiError = err.message ?: "Unable to create passkey."
                                                }
                                            }
                                        },
                                        onError = { msg -> uiError = msg }
                                    )
                                }
                            )
                            GlassButton(
                                text = "Cancel",
                                primary = false,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { cancelCreate("Passkey creation cancelled.") }
                            )
                        }
                    }
                }
            }
            is CreatePasswordRequest -> {
                val pkg = request.callingAppInfo.packageName
                GlassCard(modifier = Modifier.widthIn(max = 400.dp).fillMaxWidth(), cornerRadius = 26.dp, accentGlow = colors.accentBlue) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Rounded.Key, contentDescription = null, tint = colors.accentBlue, modifier = Modifier.size(36.dp))
                        Text("Save Password to VAULTX", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
                        Text(
                            text = "${calling.id}\n$pkg",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textMuted,
                            textAlign = TextAlign.Center
                        )
                        uiError?.let { Text(it, color = colors.dangerRed, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), color = colors.accentViolet)
                        } else {
                            GlassButton(
                                text = "Save Encrypted",
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    if (!isCredentialSessionActive()) {
                                        lockExpiredCredentialSession()
                                        return@GlassButton
                                    }
                                    busy = true
                                    scope.launch {
                                        runCatching {
                                            pwRepo.saveEntry(
                                                VaultEntry(
                                                    type = VaultEntryType.LOGIN,
                                                    title = pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() },
                                                    url = pkg,
                                                    username = calling.id,
                                                    password = calling.password
                                                )
                                            )
                                            finishCreateSuccess(CreatePasswordResponse())
                                        }.onFailure { err ->
                                            busy = false
                                            uiError = err.message ?: "Unable to save password."
                                        }
                                    }
                                }
                            )
                            GlassButton(
                                text = "Cancel",
                                primary = false,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { cancelCreate("Password save cancelled.") }
                            )
                        }
                    }
                }
            }
            else -> FinishCreateErrorEffect(CreateCredentialUnknownException("Unsupported create credential request."))
        }
    }

    @Composable
    private fun HandleGetFlow(request: ProviderGetCredentialRequest) {
        val pwRepo = app.passwordVault
        val unlocked by pwRepo.unlocked.collectAsState()
        val sessionState by app.authSession.state.collectAsState()
        val settings by app.preferences.settings.collectAsState()
        val hasVault by pwRepo.hasVault.collectAsState()
        val pwPayload by pwRepo.payload.collectAsState()
        val scope = rememberCoroutineScope()
        val colors = VXColors
        var busy by remember { mutableStateOf(false) }
        var uiError by remember { mutableStateOf<String?>(null) }

        val sessionActive = PasskeyProviderSupport.isCredentialSessionActive(
            vaultUnlocked = unlocked,
            authSession = app.authSession,
            lockTimeoutSeconds = settings.lockTimeoutSeconds
        )
        LaunchedEffect(unlocked, sessionState, settings.lockTimeoutSeconds) {
            if (unlocked && !sessionActive) {
                lockExpiredCredentialSession()
            }
        }

        if (!sessionActive) {
            VaultUnlockCard(
                hasVault = hasVault,
                canBio = hasVault && pwRepo.hasBiometricKey() && canStrongBiometric(),
                busy = busy,
                error = uiError,
                onBioUnlock = {
                    val cipherRes = pwRepo.prepareBiometricUnlockCipher()
                    cipherRes.onFailure { uiError = it.message }
                        .onSuccess { cipher ->
                            authenticateCipher(
                                title = "Unlock VAULTX",
                                subtitle = "Verify fingerprint to sign in",
                                cipher = cipher,
                                onSuccess = { authed ->
                                    scope.launch {
                                        val ok = authed != null && pwRepo.unlockWithBiometricCipher(authed)
                                        if (!ok) uiError = "Fingerprint unlock failed. Use master password."
                                        else app.authSession.markAuthenticated(AuthMethod.BIOMETRIC)
                                    }
                                },
                                onError = { msg -> uiError = msg }
                            )
                        }
                },
                onPasswordSubmit = { pw ->
                    busy = true
                    uiError = null
                    scope.launch {
                        val ok = pwRepo.unlock(pw.toCharArray())
                        busy = false
                        if (!ok) uiError = PasskeyProviderSupport.formatMasterPasswordError(
                            hasVault = true,
                            remainingLockoutMs = pwRepo.remainingUnlockLockoutMs()
                        )
                        else app.authSession.markAuthenticated(AuthMethod.MASTER_PASSWORD)
                    }
                },
                onCancel = { cancelGet("Cancelled by user.") }
            )
            return
        }

        val pkOption = request.credentialOptions.filterIsInstance<GetPublicKeyCredentialOption>().firstOrNull()
        val pwOption = request.credentialOptions.filterIsInstance<GetPasswordOption>().firstOrNull()
        val requestedPasskeyId = intent.getStringExtra(EXTRA_PASSKEY_ID)
        val requestedEntryId = intent.getStringExtra(EXTRA_ENTRY_ID)

        if (pkOption != null && (requestedEntryId == null)) {
            val getOpts = remember(pkOption.requestJson) {
                runCatching { PasskeyWebAuthn.parseGetOptions(pkOption.requestJson) }.getOrNull()
            }
            if (getOpts == null) {
                FinishGetErrorEffect(GetCredentialUnknownException("Invalid passkey sign-in request."))
                return
            }
            val originInfo = remember(pkOption.clientDataHash) {
                resolveGetOrigin(request, pkOption)
            }
            if (originInfo == null) {
                FinishGetErrorEffect(
                    GetPublicKeyCredentialDomException(
                        SecurityError(),
                        "Unable to verify caller origin. Browser passkeys require a verified privileged browser allowlist."
                    )
                )
                return
            }
            val matching = remember(pwPayload.passkeys, getOpts, requestedPasskeyId, originInfo.first) {
                val base = PasskeyWebAuthn.filterUsableForRp(
                    records = pwPayload.passkeys,
                    rpId = getOpts.rpId,
                    allowIds = getOpts.allowCredentialIds,
                    callerOrigin = originInfo.first
                ).filter { PasskeyKeystore.hasKey(it.keystoreAlias) }
                if (requestedPasskeyId != null) base.filter { it.id == requestedPasskeyId } else base
            }

            if (matching.isEmpty()) {
                GlassCard(modifier = Modifier.widthIn(max = 400.dp).fillMaxWidth(), cornerRadius = 26.dp) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Rounded.Badge, contentDescription = null, tint = colors.accentAmber, modifier = Modifier.size(36.dp))
                        Text("No Usable Passkey", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
                        Text(
                            "No device-bound passkey for ${getOpts.rpId} exists in Android Keystore on this device.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textMuted,
                            textAlign = TextAlign.Center
                        )
                        GlassButton(
                            text = "Close",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { finishGetError(NoCredentialException("No matching device-bound passkey.")) }
                        )
                    }
                }
                return
            }

            val performSign: (PasskeyRecord) -> Unit = performSign@{ record ->
                if (!isCredentialSessionActive()) {
                    lockExpiredCredentialSession()
                    return@performSign
                }
                val sigRes = runCatching { PasskeyKeystore.createSignSignature(record.keystoreAlias) }
                sigRes.onFailure { err ->
                    uiError = if (PasskeyKeystore.isKeyInvalidated(err)) {
                        "This passkey key was invalidated by device security changes."
                    } else {
                        err.message ?: "Unable to access passkey key."
                    }
                }.onSuccess { signature ->
                    authenticateSignature(
                        title = "Sign In with Passkey",
                        subtitle = "${record.displayTitle()} · ${record.displaySubtitle()}",
                        signature = signature,
                        onSuccess = { authedSig ->
                            busy = true
                            scope.launch {
                                runCatching {
                                    val json = signAssertion(
                                        record = record,
                                        options = getOpts,
                                        signature = authedSig,
                                        origin = originInfo.first,
                                        androidPackage = originInfo.second,
                                        providedClientDataHash = pkOption.clientDataHash
                                    )
                                    finishGetSuccess(GetCredentialResponse(PublicKeyCredential(json)))
                                }.onFailure { err ->
                                    busy = false
                                    uiError = err.message ?: "Failed to sign passkey assertion."
                                }
                            }
                        },
                        onError = { msg -> uiError = msg }
                    )
                }
            }

            GlassCard(modifier = Modifier.widthIn(max = 400.dp).fillMaxWidth(), cornerRadius = 26.dp, accentGlow = colors.accentMint) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Rounded.Fingerprint, contentDescription = null, tint = colors.accentMint, modifier = Modifier.size(38.dp))
                    Text("Sign In with Passkey", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
                    Text(getOpts.rpId, style = MaterialTheme.typography.bodyMedium, color = colors.textMuted)
                    Text(
                        text = "Caller: ${originInfo.second ?: originInfo.first.take(40)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textMuted,
                        textAlign = TextAlign.Center
                    )
                    uiError?.let { Text(it, color = colors.dangerRed, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
                    if (busy) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), color = colors.accentViolet)
                    } else {
                        matching.forEachIndexed { idx, pk ->
                            if (idx > 0) InsetHairline(startIndent = 0.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { performSign(pk) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(Icons.Rounded.Badge, contentDescription = null, tint = colors.accentMint)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pk.displaySubtitle(), color = colors.textPrimary, fontWeight = FontWeight.SemiBold)
                                    Text(pk.displayTitle(), color = colors.textMuted, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                        GlassButton(
                            text = "Cancel",
                            primary = false,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { cancelGet("Passkey sign-in cancelled.") }
                        )
                    }
                }
            }
            return
        }

        if (pwOption != null) {
            val pkg = request.callingAppInfo.packageName
            val matches = remember(pwPayload.entries, pkg, requestedEntryId) {
                val base = pwRepo.findMatchingLoginsForAutofill(pkg, isWebDomain = false)
                if (requestedEntryId != null) base.filter { it.id == requestedEntryId }
                else base
            }
            if (matches.isEmpty()) {
                FinishGetErrorEffect(NoCredentialException("No matching password found in VAULTX."))
                return
            }
            GlassCard(modifier = Modifier.widthIn(max = 400.dp).fillMaxWidth(), cornerRadius = 26.dp, accentGlow = colors.accentBlue) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Rounded.Key, contentDescription = null, tint = colors.accentBlue, modifier = Modifier.size(36.dp))
                    Text("Use Saved Password", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
                    uiError?.let { Text(it, color = colors.dangerRed, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
                    matches.take(5).forEachIndexed { idx, entry ->
                        if (idx > 0) InsetHairline(startIndent = 0.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (!isCredentialSessionActive()) {
                                        lockExpiredCredentialSession()
                                        return@clickable
                                    }
                                    authenticateUserVerification(
                                        title = "Use Saved Password",
                                        subtitle = "Fill login for ${entry.title}",
                                        onSuccess = {
                                            val cred = PasswordCredential(
                                                id = entry.username.ifBlank { entry.email },
                                                password = entry.password
                                            )
                                            finishGetSuccess(GetCredentialResponse(cred))
                                        },
                                        onError = { msg -> uiError = msg }
                                    )
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Rounded.Key, contentDescription = null, tint = colors.accentBlue)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.title, color = colors.textPrimary, fontWeight = FontWeight.SemiBold)
                                Text(entry.username.ifBlank { entry.email }, color = colors.textMuted, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    GlassButton(
                        text = "Cancel",
                        primary = false,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { cancelGet("Password sign-in cancelled.") }
                    )
                }
            }
            return
        }

        FinishGetErrorEffect(NoCredentialException("No supported credential options requested."))
    }

    private suspend fun createAndStorePasskey(
        options: CreatePasskeyOptions,
        origin: String,
        androidPackage: String?,
        providedClientDataHash: ByteArray?
    ): String = withContext(Dispatchers.IO) {
        val credentialId = PasskeyWebAuthn.generateCredentialId(32)
        val alias = PasskeyKeystore.aliasForCredentialId(credentialId)
        val publicKey = PasskeyKeystore.generateKeyPair(
            alias = alias,
            requireUserAuth = true
        )
        val coseKey = PasskeyWebAuthn.encodeCoseEs256Key(publicKey)
        val authData = PasskeyWebAuthn.buildAuthenticatorData(
            rpId = options.rpId,
            userPresent = true,
            userVerified = true,
            signCount = 0L,
            credentialId = credentialId,
            cosePublicKey = coseKey
        )
        val attestationObject = PasskeyWebAuthn.buildAttestationObjectNone(authData)
        val clientDataJson = if (providedClientDataHash != null) {
            // Browser callers verify signature over their own clientDataHash and substitute their exact clientDataJSON.
            PasskeyWebAuthn.buildClientDataJson("webauthn.create", options.challengeB64Url, origin)
        } else {
            PasskeyWebAuthn.buildClientDataJson("webauthn.create", options.challengeB64Url, origin, androidPackage)
        }
        val responseJson = PasskeyWebAuthn.buildRegistrationResponseJson(
            credentialId = credentialId,
            clientDataJson = clientDataJson,
            attestationObject = attestationObject,
            authenticatorData = authData,
            publicKeySpkiDer = publicKey.encoded
        )
        val record = PasskeyRecord(
            credentialIdB64Url = PasskeyWebAuthn.b64UrlEncode(credentialId),
            rpId = options.rpId,
            rpName = options.rpName,
            userIdB64Url = options.userIdB64Url,
            userName = options.userName,
            userDisplayName = options.userDisplayName,
            publicKeySpkiB64Url = PasskeyWebAuthn.b64UrlEncode(publicKey.encoded),
            algorithm = PasskeyRecord.COSE_ALG_ES256,
            keystoreAlias = alias,
            origin = origin,
            signCount = 0L,
            isDeviceBound = true,
            isBackupRestoredMetadataOnly = false
        )
        try {
            app.passwordVault.savePasskey(record)
        } catch (e: Exception) {
            PasskeyKeystore.deleteKey(alias)
            throw e
        }
        responseJson
    }

    private suspend fun signAssertion(
        record: PasskeyRecord,
        options: GetPasskeyOptions,
        signature: Signature,
        origin: String,
        androidPackage: String?,
        providedClientDataHash: ByteArray?
    ): String = withContext(Dispatchers.IO) {
        // Reserve and persist the next strictly monotonic counter atomically BEFORE signing authData.
        val nextCount = app.passwordVault.reserveNextPasskeySignCount(record.id)
        val authData = PasskeyWebAuthn.buildAuthenticatorData(
            rpId = options.rpId,
            userPresent = true,
            userVerified = true,
            signCount = nextCount
        )
        val clientDataJson = if (providedClientDataHash != null) {
            PasskeyWebAuthn.buildClientDataJson("webauthn.get", options.challengeB64Url, origin)
        } else {
            PasskeyWebAuthn.buildClientDataJson("webauthn.get", options.challengeB64Url, origin, androidPackage)
        }
        val clientDataHash = providedClientDataHash ?: PasskeyWebAuthn.sha256(clientDataJson)
        signature.update(authData)
        signature.update(clientDataHash)
        val sigDer = signature.sign()

        PasskeyWebAuthn.buildAuthenticationResponseJson(
            credentialId = PasskeyWebAuthn.b64UrlDecode(record.credentialIdB64Url),
            clientDataJson = clientDataJson,
            authenticatorData = authData,
            signatureDer = sigDer,
            userIdB64Url = record.userIdB64Url
        )
    }

    /**
     * Resolves verified `(origin, androidPackageName?)`.
     * - Native Android apps: computes `android:apk-key-hash:...` directly from `callingAppInfo.signingInfo`.
     * - Privileged browsers (`clientDataHash != null`): requires a verified `callingAppInfo.origin` from the OS
     *   (never blindly trusts unverified callers).
     */
    private fun resolveCreateOrigin(
        request: ProviderCreateCredentialRequest,
        calling: CreatePublicKeyCredentialRequest
    ): Pair<String, String?>? {
        val appInfo = request.callingAppInfo
        val verifiedWebOrigin = runCatching { appInfo.getOrigin(EMPTY_ALLOWLIST) }.getOrNull()
        val rpId = runCatching { PasskeyWebAuthn.parseCreateOptions(calling.requestJson).rpId }.getOrNull() ?: return null
        return if (calling.clientDataHash != null) {
            if (!verifiedWebOrigin.isNullOrBlank() && PasskeyWebAuthn.validateRpIdAndOrigin(rpId, verifiedWebOrigin)) {
                verifiedWebOrigin to null
            } else null
        } else {
            val nativeOrigin = PasskeyKeystore.originFromSigningInfo(appInfo.signingInfo) ?: return null
            if (PasskeyWebAuthn.validateRpIdAndOrigin(rpId, nativeOrigin)) nativeOrigin to appInfo.packageName else null
        }
    }

    private fun resolveGetOrigin(
        request: ProviderGetCredentialRequest,
        option: GetPublicKeyCredentialOption
    ): Pair<String, String?>? {
        val appInfo = request.callingAppInfo
        val verifiedWebOrigin = runCatching { appInfo.getOrigin(EMPTY_ALLOWLIST) }.getOrNull()
        val rpId = runCatching { PasskeyWebAuthn.parseGetOptions(option.requestJson).rpId }.getOrNull() ?: return null
        return if (option.clientDataHash != null) {
            if (!verifiedWebOrigin.isNullOrBlank() && PasskeyWebAuthn.validateRpIdAndOrigin(rpId, verifiedWebOrigin)) {
                verifiedWebOrigin to null
            } else null
        } else {
            val nativeOrigin = PasskeyKeystore.originFromSigningInfo(appInfo.signingInfo) ?: return null
            if (PasskeyWebAuthn.validateRpIdAndOrigin(rpId, nativeOrigin)) nativeOrigin to appInfo.packageName else null
        }
    }

    private fun canStrongBiometric(): Boolean =
        BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS

    private fun authenticateUserVerification(
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onError: (String?) -> Unit
    ) {
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode == BiometricPrompt.ERROR_USER_CANCELED || errorCode == BiometricPrompt.ERROR_CANCELED) onError(null)
                    else onError(errString.toString().ifBlank { "Authentication failed." })
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
        prompt.authenticate(info)
    }

    private fun authenticateSignature(
        title: String,
        subtitle: String,
        signature: Signature,
        onSuccess: (Signature) -> Unit,
        onError: (String?) -> Unit
    ) {
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val authed = result.cryptoObject?.signature
                    if (authed != null) onSuccess(authed)
                    else onError("Keystore signature verification failed.")
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode == BiometricPrompt.ERROR_USER_CANCELED || errorCode == BiometricPrompt.ERROR_CANCELED) onError(null)
                    else onError(errString.toString().ifBlank { "Authentication failed." })
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
        prompt.authenticate(info, BiometricPrompt.CryptoObject(signature))
    }

    private fun authenticateCipher(
        title: String,
        subtitle: String,
        cipher: Cipher,
        onSuccess: (Cipher?) -> Unit,
        onError: (String?) -> Unit
    ) {
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess(result.cryptoObject?.cipher)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                        errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                        errorCode == BiometricPrompt.ERROR_CANCELED
                    ) onError(null)
                    else onError(errString.toString().ifBlank { "Authentication failed." })
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText("Use Master Password")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()
        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }

    private fun finishCreateSuccess(response: androidx.credentials.CreateCredentialResponse) {
        val result = Intent()
        PendingIntentHandler.setCreateCredentialResponse(result, response)
        setResult(Activity.RESULT_OK, result)
        finish()
    }

    private fun finishCreateError(error: CreateCredentialException) {
        val result = Intent()
        PendingIntentHandler.setCreateCredentialException(result, error)
        setResult(Activity.RESULT_OK, result)
        finish()
    }

    private fun cancelCreate(message: String) {
        finishCreateError(CreateCredentialCancellationException(message))
    }

    private fun finishGetSuccess(response: GetCredentialResponse) {
        val result = Intent()
        PendingIntentHandler.setGetCredentialResponse(result, response)
        setResult(Activity.RESULT_OK, result)
        finish()
    }

    private fun finishGetError(error: GetCredentialException) {
        val result = Intent()
        PendingIntentHandler.setGetCredentialException(result, error)
        setResult(Activity.RESULT_OK, result)
        finish()
    }

    private fun cancelGet(message: String) {
        finishGetError(GetCredentialCancellationException(message))
    }

    @Composable
    private fun FinishCreateErrorEffect(error: CreateCredentialException) {
        LaunchedEffect(Unit) {
            if (!isFinishing) finishCreateError(error)
        }
    }

    @Composable
    private fun FinishGetErrorEffect(error: GetCredentialException) {
        LaunchedEffect(Unit) {
            if (!isFinishing) finishGetError(error)
        }
    }

    private fun finishWithError(isCreate: Boolean, getErr: GetCredentialException?, createErr: CreateCredentialException?) {
        val result = Intent()
        if (isCreate && createErr != null) {
            PendingIntentHandler.setCreateCredentialException(result, createErr)
        } else if (getErr != null) {
            PendingIntentHandler.setGetCredentialException(result, getErr)
        }
        setResult(Activity.RESULT_CANCELED, result)
        finish()
    }

    companion object {
        const val ACTION_CREATE_PASSKEY = "com.vaultx.app.action.CREATE_PASSKEY"
        const val ACTION_CREATE_PASSWORD = "com.vaultx.app.action.CREATE_PASSWORD"
        const val ACTION_UNLOCK_AND_GET = "com.vaultx.app.action.UNLOCK_AND_GET"
        const val ACTION_GET_PASSKEY = "com.vaultx.app.action.GET_PASSKEY"
        const val ACTION_GET_PASSWORD = "com.vaultx.app.action.GET_PASSWORD"
        const val EXTRA_PASSKEY_ID = "extra_passkey_id"
        const val EXTRA_ENTRY_ID = "extra_entry_id"
        // Empty privileged browser allowlist: native Android apps work via CallingAppInfo.signingInfo.
        // Browser web-origin delegation requires configuring verified browser signing certificates.
        private const val EMPTY_ALLOWLIST = "{\"apps\":[]}"
    }
}

@Composable
private fun VaultUnlockCard(
    hasVault: Boolean,
    canBio: Boolean,
    busy: Boolean,
    error: String?,
    onBioUnlock: () -> Unit,
    onPasswordSubmit: (String) -> Unit,
    onCancel: () -> Unit
) {
    val colors = VXColors
    var pass by remember { mutableStateOf("") }

    GlassCard(modifier = Modifier.widthIn(max = 380.dp).fillMaxWidth(), cornerRadius = 26.dp, accentGlow = colors.accentViolet) {
        Column(
            modifier = Modifier.padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Rounded.Lock, contentDescription = null, tint = colors.accentVioletSoft, modifier = Modifier.size(36.dp))
            Text(
                if (hasVault) "Unlock VAULTX Vault" else "Create VAULTX Vault",
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary
            )
            Text(
                if (hasVault) "Enter your master password or fingerprint to access your encrypted passkeys."
                else "Set an 8+ character master password to encrypt passkeys and logins on this device.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textMuted,
                textAlign = TextAlign.Center
            )
            OutlinedTextField(
                value = pass,
                onValueChange = { pass = it },
                label = { Text("Master password") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            )
            error?.let {
                Text(it, color = colors.dangerRed, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            }
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp), color = colors.accentViolet)
            } else {
                GlassButton(
                    text = if (hasVault) "Unlock" else "Create & Continue",
                    enabled = pass.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onPasswordSubmit(pass) }
                )
                if (canBio) {
                    GlassButton(
                        text = "Use Fingerprint",
                        icon = Icons.Rounded.Fingerprint,
                        primary = false,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onBioUnlock
                    )
                }
                GlassButton(
                    text = "Cancel",
                    primary = false,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onCancel
                )
            }
        }
    }
}
