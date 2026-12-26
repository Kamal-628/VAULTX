package com.vaultx.app.backup

/**
 * Typed authorization boundary for Google Identity Services `AuthorizationClient`.
 *
 * Strictly scopes authorization to [GoogleDriveClient.DRIVE_FILE_SCOPE] — never broad Drive access.
 * No client secrets are ever embedded in the APK.
 */
sealed interface GoogleDriveAuthResult {
    data class Authorized(val accessToken: String, val accountEmail: String? = null) : GoogleDriveAuthResult
    data object Cancelled : GoogleDriveAuthResult
    data class NotConfigured(
        val requiredDependency: String,
        val requiredOAuthPackage: String,
        val message: String
    ) : GoogleDriveAuthResult
    data class Error(val message: String) : GoogleDriveAuthResult
}

interface GoogleDriveAuthProvider {
    val isConfigured: Boolean
    val requiredDependency: String
    fun requestAuthorization(): GoogleDriveAuthResult
    fun revokeAuthorization()
}

/**
 * Honest offline-safe provider used until `com.google.android.gms:play-services-auth` is cached
 * and a Google Cloud Console OAuth 2.0 Android Client ID (`com.vaultx.app` + SHA-1) is registered.
 * Never returns fake tokens or fake Connected states.
 */
class UnconfiguredGoogleDriveAuthProvider : GoogleDriveAuthProvider {
    override val isConfigured: Boolean = false
    override val requiredDependency: String = "com.google.android.gms:play-services-auth:21.3.0"

    override fun requestAuthorization(): GoogleDriveAuthResult =
        GoogleDriveAuthResult.NotConfigured(
            requiredDependency = requiredDependency,
            requiredOAuthPackage = "com.vaultx.app",
            message = "Google Drive OAuth requires adding $requiredDependency and registering an Android OAuth 2.0 Client ID (scope: drive.file) for com.vaultx.app + signing SHA-1."
        )

    override fun revokeAuthorization() = Unit
}

/** Typed exception raised on HTTP 401 so the UI cleanly prompts token reauthorization. */
class DriveAuthExpiredException(message: String = "Google Drive session expired. Please reconnect your account.") :
    IllegalStateException(message)

/** Typed exception raised on HTTP 404 so stale cached Drive folder IDs can be refreshed once. */
class DriveNotFoundException(message: String = "Google Drive folder or file was not found (HTTP 404).") :
    IllegalStateException(message)
