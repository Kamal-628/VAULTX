package com.vaultx.app.passwords.passkeys

import java.util.UUID

/**
 * Metadata-only representation of a device-bound WebAuthn / FIDO2 passkey.
 *
 * Security invariant:
 * - Private keys NEVER leave Android Keystore and are NEVER serialized into this model,
 *   `passwords.vaultx`, Room, logs, or `.vaultx` backup archives.
 * - [isBackupRestoredMetadataOnly] is `true` when metadata was restored from a backup on a
 *   device where the non-exportable Android Keystore key does not exist.
 */
data class PasskeyRecord(
    val id: String = UUID.randomUUID().toString(),
    val credentialIdB64Url: String,
    val rpId: String,
    val rpName: String = "",
    val userIdB64Url: String = "",
    val userName: String = "",
    val userDisplayName: String = "",
    val publicKeySpkiB64Url: String = "",
    val algorithm: Int = COSE_ALG_ES256,
    val keystoreAlias: String,
    val origin: String = "",
    val signCount: Long = 0L,
    val isDeviceBound: Boolean = true,
    val isBackupRestoredMetadataOnly: Boolean = false,
    val isFavorite: Boolean = false,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val lastUsedAt: Long = 0L,
    val deletedAt: Long = 0L
) {
    val isDeleted: Boolean get() = deletedAt > 0L

    /** True only if this record is active and backed by a local Keystore key reference. */
    val isUsableOnDevice: Boolean
        get() = !isDeleted && !isBackupRestoredMetadataOnly && keystoreAlias.isNotBlank()

    fun displayTitle(): String = rpName.ifBlank { rpId }

    fun displaySubtitle(): String = userName.ifBlank { userDisplayName.ifBlank { rpId } }

    fun shortCredentialId(): String =
        if (credentialIdB64Url.length <= 16) credentialIdB64Url
        else "${credentialIdB64Url.take(8)}…${credentialIdB64Url.takeLast(6)}"

    companion object {
        const val COSE_ALG_ES256 = -7
    }
}

data class CreatePasskeyOptions(
    val rpId: String,
    val rpName: String,
    val userIdB64Url: String,
    val userName: String,
    val userDisplayName: String,
    val challengeB64Url: String,
    val pubKeyCredAlgorithms: List<Int>,
    val excludeCredentialIds: Set<String>,
    val requireResidentKey: Boolean
)

data class GetPasskeyOptions(
    val rpId: String,
    val challengeB64Url: String,
    val allowCredentialIds: Set<String>,
    val userVerification: String
)
