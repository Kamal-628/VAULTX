package com.vaultx.app.passwords.passkeys

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import androidx.annotation.RequiresApi
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.CreateCredentialUnknownException
import androidx.credentials.exceptions.CreateCredentialUnsupportedException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.exceptions.NoCredentialException
import androidx.credentials.provider.AuthenticationAction
import androidx.credentials.provider.BeginCreateCredentialRequest
import androidx.credentials.provider.BeginCreateCredentialResponse
import androidx.credentials.provider.BeginCreatePasswordCredentialRequest
import androidx.credentials.provider.BeginCreatePublicKeyCredentialRequest
import androidx.credentials.provider.BeginGetCredentialRequest
import androidx.credentials.provider.BeginGetCredentialResponse
import androidx.credentials.provider.BeginGetPasswordOption
import androidx.credentials.provider.BeginGetPublicKeyCredentialOption
import androidx.credentials.provider.CreateEntry
import androidx.credentials.provider.CredentialProviderService
import androidx.credentials.provider.PasswordCredentialEntry
import androidx.credentials.provider.ProviderClearCredentialStateRequest
import androidx.credentials.provider.PublicKeyCredentialEntry
import com.vaultx.app.R
import com.vaultx.app.VaultXApplication
import java.time.Instant

/**
 * Android 14+ (API 34+) Credential Manager provider service for VAULTX.
 *
 * Security invariants:
 * - While `passwords.vaultx` is locked, NEVER leaks RP IDs, usernames, or credential counts;
 *   returns only a single [AuthenticationAction] ("Unlock VAULTX").
 * - Never serves metadata-only backup-restored passkeys whose non-exportable Android Keystore
 *   private key does not exist on this device.
 * - Never logs challenges, usernames, passkey IDs, signatures, or passwords.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class VaultXCredentialProviderService : CredentialProviderService() {

    override fun onBeginCreateCredentialRequest(
        request: BeginCreateCredentialRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginCreateCredentialResponse, CreateCredentialException>
    ) {
        if (cancellationSignal.isCanceled) return
        try {
            val icon = Icon.createWithResource(this, R.mipmap.ic_launcher)
            val entries = mutableListOf<CreateEntry>()

            when (request) {
                is BeginCreatePublicKeyCredentialRequest -> {
                    val options = runCatching { PasskeyWebAuthn.parseCreateOptions(request.requestJson) }.getOrNull()
                    if (options == null) {
                        callback.onError(CreateCredentialUnknownException("Invalid passkey creation request."))
                        return
                    }
                    if (!PasskeyWebAuthn.supportsEs256(options.pubKeyCredAlgorithms)) {
                        callback.onError(
                            CreateCredentialUnsupportedException("VAULTX passkeys support ES256 (EC P-256) only.")
                        )
                        return
                    }
                    val pi = createActivityPendingIntent(
                        requestCode = REQ_CREATE_PASSKEY,
                        action = PasskeyCredentialActivity.ACTION_CREATE_PASSKEY
                    )
                    entries += CreateEntry.Builder(
                        accountName = options.userName.ifBlank { "VAULTX Vault" },
                        pendingIntent = pi
                    )
                        .setDescription("Device-bound passkey · not exported")
                        .setIcon(icon)
                        .build()
                }
                is BeginCreatePasswordCredentialRequest -> {
                    val pi = createActivityPendingIntent(
                        requestCode = REQ_CREATE_PASSWORD,
                        action = PasskeyCredentialActivity.ACTION_CREATE_PASSWORD
                    )
                    entries += CreateEntry.Builder(
                        accountName = "VAULTX Vault",
                        pendingIntent = pi
                    )
                        .setDescription("Save encrypted password on this device")
                        .setIcon(icon)
                        .build()
                }
                else -> {
                    callback.onError(CreateCredentialUnsupportedException("Unsupported credential type."))
                    return
                }
            }
            callback.onResult(BeginCreateCredentialResponse(entries))
        } catch (e: Exception) {
            callback.onError(CreateCredentialUnknownException(e.message ?: "Unable to prepare credential request."))
        }
    }

    override fun onBeginGetCredentialRequest(
        request: BeginGetCredentialRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginGetCredentialResponse, GetCredentialException>
    ) {
        if (cancellationSignal.isCanceled) return
        try {
            val app = application as? VaultXApplication ?: run {
                callback.onError(GetCredentialUnknownException("VAULTX application unavailable."))
                return
            }
            val pwRepo = app.passwordVault
            val settings = app.preferences.settings.value
            val icon = Icon.createWithResource(this, R.mipmap.ic_launcher)

            // Locked vault or expired session: lock & return ONLY an unlock action (zero metadata leakage!)
            val sessionActive = PasskeyProviderSupport.isCredentialSessionActive(
                vaultUnlocked = pwRepo.unlocked.value,
                authSession = app.authSession,
                lockTimeoutSeconds = settings.lockTimeoutSeconds
            )
            if (!sessionActive) {
                if (pwRepo.unlocked.value) {
                    app.authSession.invalidate()
                    pwRepo.lock()
                }
                if (!pwRepo.vaultExists()) {
                    callback.onError(NoCredentialException("No VAULTX password vault created yet."))
                    return
                }
                val unlockPi = createActivityPendingIntent(
                    requestCode = REQ_UNLOCK_GET,
                    action = PasskeyCredentialActivity.ACTION_UNLOCK_AND_GET
                )
                val response = BeginGetCredentialResponse.Builder()
                    .addAuthenticationAction(AuthenticationAction("Unlock VAULTX", unlockPi))
                    .build()
                callback.onResult(response)
                return
            }

            val builder = BeginGetCredentialResponse.Builder()
            val payload = pwRepo.payload.value
            val callingPackage = request.callingAppInfo?.packageName.orEmpty()
            var entryCount = 0

            request.beginGetCredentialOptions.forEachIndexed { optIdx, option ->
                when (option) {
                    is BeginGetPublicKeyCredentialOption -> {
                        val parsed = runCatching { PasskeyWebAuthn.parseGetOptions(option.requestJson) }.getOrNull()
                            ?: return@forEachIndexed
                        val appInfo = request.callingAppInfo ?: return@forEachIndexed
                        val callerOrigin = if (option.clientDataHash != null) {
                            runCatching { appInfo.getOrigin(EMPTY_ALLOWLIST) }.getOrNull()
                        } else {
                            PasskeyKeystore.originFromSigningInfo(appInfo.signingInfo)
                        }
                        if (callerOrigin.isNullOrBlank() ||
                            !PasskeyWebAuthn.validateRpIdAndOrigin(parsed.rpId, callerOrigin)
                        ) {
                            return@forEachIndexed
                        }
                        val matches = PasskeyWebAuthn.filterUsableForRp(
                            records = payload.passkeys,
                            rpId = parsed.rpId,
                            allowIds = parsed.allowCredentialIds,
                            callerOrigin = callerOrigin
                        ).filter { PasskeyKeystore.hasKey(it.keystoreAlias) }

                        matches.forEachIndexed { idx, pk ->
                            val pi = createActivityPendingIntent(
                                requestCode = REQ_GET_PASSKEY_BASE + optIdx * 100 + idx,
                                action = PasskeyCredentialActivity.ACTION_GET_PASSKEY,
                                extraKey = PasskeyCredentialActivity.EXTRA_PASSKEY_ID,
                                extraValue = pk.id
                            )
                            val entryBuilder = PublicKeyCredentialEntry.Builder(
                                context = this,
                                username = pk.displaySubtitle(),
                                pendingIntent = pi,
                                beginGetPublicKeyCredentialOption = option
                            )
                                .setDisplayName(pk.displayTitle())
                                .setIcon(icon)
                                .setAutoSelectAllowed(false)
                            if (pk.lastUsedAt > 0L) {
                                entryBuilder.setLastUsedTime(Instant.ofEpochMilli(pk.lastUsedAt))
                            }
                            builder.addCredentialEntry(entryBuilder.build())
                            entryCount++
                        }
                    }
                    is BeginGetPasswordOption -> {
                        if (callingPackage.isNotBlank()) {
                            val matches = pwRepo.findMatchingLoginsForAutofill(
                                packageNameOrDomain = callingPackage,
                                isWebDomain = false
                            )
                            matches.take(5).forEachIndexed { idx, login ->
                                val pi = createActivityPendingIntent(
                                    requestCode = REQ_GET_PASSWORD_BASE + optIdx * 100 + idx,
                                    action = PasskeyCredentialActivity.ACTION_GET_PASSWORD,
                                    extraKey = PasskeyCredentialActivity.EXTRA_ENTRY_ID,
                                    extraValue = login.id
                                )
                                val entry = PasswordCredentialEntry.Builder(
                                    context = this,
                                    username = login.username.ifBlank { login.email.ifBlank { login.title } },
                                    pendingIntent = pi,
                                    beginGetPasswordOption = option
                                )
                                    .setDisplayName(login.title)
                                    .setIcon(icon)
                                    .setAutoSelectAllowed(false)
                                    .build()
                                builder.addCredentialEntry(entry)
                                entryCount++
                            }
                        }
                    }
                }
            }

            if (entryCount == 0) {
                callback.onError(NoCredentialException("No matching credentials stored in VAULTX."))
                return
            }
            callback.onResult(builder.build())
        } catch (e: Exception) {
            callback.onError(GetCredentialUnknownException(e.message ?: "Unable to query VAULTX credentials."))
        }
    }

    override fun onClearCredentialStateRequest(
        request: ProviderClearCredentialStateRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<Void?, ClearCredentialException>
    ) {
        callback.onResult(null)
    }

    private fun createActivityPendingIntent(
        requestCode: Int,
        action: String,
        extraKey: String? = null,
        extraValue: String? = null
    ): PendingIntent {
        val intent = Intent(this, PasskeyCredentialActivity::class.java).apply {
            this.action = action
            if (extraKey != null && extraValue != null) {
                putExtra(extraKey, extraValue)
            }
        }
        // Credential Manager framework requires FLAG_MUTABLE on explicit PendingIntents to attach request extras.
        return PendingIntent.getActivity(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    companion object {
        private const val REQ_CREATE_PASSKEY = 4101
        private const val REQ_CREATE_PASSWORD = 4102
        private const val REQ_UNLOCK_GET = 4200
        private const val REQ_GET_PASSKEY_BASE = 4300
        private const val REQ_GET_PASSWORD_BASE = 4800
        private const val EMPTY_ALLOWLIST = "{\"apps\":[]}"
    }
}
