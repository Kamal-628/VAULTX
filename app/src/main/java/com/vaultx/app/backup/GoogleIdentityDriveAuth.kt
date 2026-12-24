package com.vaultx.app.backup

import android.accounts.Account
import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

sealed interface IdentityAuthOutcome {
    data class Authorized(val email: String, val accessToken: String) : IdentityAuthOutcome
    data class NeedsConsent(val email: String, val intentSender: IntentSender) : IdentityAuthOutcome
    data class Failed(val message: String) : IdentityAuthOutcome
}

/**
 * Multi-user Google Identity Services authorization helper.
 *
 * - Every user explicitly chooses THEIR OWN Google account via Android's native chooser.
 * - Strictly requests only [GoogleDriveClient.DRIVE_FILE_SCOPE] (never broad `drive` access).
 * - Never embeds client secrets, shared refresh tokens, or developer credentials.
 */
object GoogleIdentityDriveAuth {
    private val driveFileScope = Scope(GoogleDriveClient.DRIVE_FILE_SCOPE)

    /** Builds Android's native Google account chooser (no GET_ACCOUNTS permission required on API 23+). */
    fun createAccountChooserIntent(currentEmail: String? = null): Intent {
        val selected = currentEmail?.takeIf { it.isNotBlank() }?.let { Account(it, "com.google") }
        return AccountManager.newChooseAccountIntent(
            selected,
            null,
            arrayOf("com.google"),
            null,
            null,
            null,
            null
        )
    }

    /** Extracts the user-selected email from the account chooser ActivityResult Intent. */
    fun extractChosenEmail(data: Intent?): String? =
        data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    /**
     * Requests an OAuth 2.0 access token strictly for [email] and `drive.file`.
     * Returns [IdentityAuthOutcome.NeedsConsent] if Google requires interactive user consent.
     */
    suspend fun authorizeForAccount(context: Context, email: String): IdentityAuthOutcome =
        suspendCancellableCoroutine { cont ->
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(driveFileScope))
                .setAccount(Account(email, "com.google"))
                .build()

            Identity.getAuthorizationClient(context)
                .authorize(request)
                .addOnSuccessListener { result ->
                    if (!cont.isActive) return@addOnSuccessListener
                    val pending = result.pendingIntent
                    val token = result.accessToken
                    when {
                        result.hasResolution() && pending != null ->
                            cont.resume(IdentityAuthOutcome.NeedsConsent(email, pending.intentSender))
                        !token.isNullOrBlank() ->
                            cont.resume(IdentityAuthOutcome.Authorized(email, token))
                        else ->
                            cont.resume(IdentityAuthOutcome.Failed("Google returned no access token for $email."))
                    }
                }
                .addOnFailureListener { err ->
                    if (!cont.isActive) return@addOnFailureListener
                    val msg = friendlyAuthError(err)
                    cont.resume(IdentityAuthOutcome.Failed(msg))
                }
        }

    /** Parses the AuthorizationResult after the user finishes Google's consent sheet. */
    fun handleConsentResult(context: Context, email: String, data: Intent?): IdentityAuthOutcome =
        try {
            val result: AuthorizationResult = Identity.getAuthorizationClient(context)
                .getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (!token.isNullOrBlank()) {
                IdentityAuthOutcome.Authorized(email, token)
            } else {
                IdentityAuthOutcome.Failed("Consent did not return an access token.")
            }
        } catch (err: Exception) {
            IdentityAuthOutcome.Failed(friendlyAuthError(err))
        }

    /** Best-effort invalidation of the cached OAuth access token when disconnecting/switching accounts. */
    suspend fun clearCachedToken(context: Context, token: String?) = withContext(Dispatchers.IO) {
        if (token.isNullOrBlank()) return@withContext
        runCatching { GoogleAuthUtil.clearToken(context.applicationContext, token) }
    }

    private fun friendlyAuthError(err: Throwable): String {
        val code = (err as? ApiException)?.statusCode
        return when (code) {
            10 -> "OAuth configuration mismatch (DEVELOPER_ERROR). Verify package com.vaultx.app and signing SHA-1 in Google Cloud Console."
            7 -> "Network error while contacting Google. Check your connection and retry."
            12501 -> "Google sign-in was cancelled."
            12502 -> "Sign-in already in progress."
            else -> err.message?.takeIf { it.isNotBlank() } ?: "Google authorization failed."
        }
    }
}
