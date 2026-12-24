package com.vaultx.app.security

import java.util.Base64
import javax.crypto.Cipher

/**
 * Field-level AES-256-GCM cipher backed by a non-exportable Android Keystore key for sensitive
 * Room document metadata (`title`, `note`, `originalName`) and SharedPreferences `recent_searches`.
 *
 * Formats:
 * - `enc:v2:<base64url-iv>:<base64url-ciphertext-with-tag>` — binds contextual AAD
 *   (`vaultx:docmeta:v2|<contextAad>`) to block cross-row/cross-column ciphertext substitution.
 * - `enc:v1:<base64url-iv>:<base64url-ciphertext-with-tag>` — legacy read-only compatibility
 *   using static AAD `vaultx:docmeta:v1`.
 * - Legacy plaintext values (no `enc:v1:` / `enc:v2:` prefix) are returned as-is on decrypt
 *   so existing databases and preferences upgrade smoothly with ZERO data loss.
 */
class MetadataCipher(
    private val encryptWithAad: (plain: ByteArray, aad: ByteArray) -> Pair<ByteArray, ByteArray>,
    private val decryptWithAad: (iv: ByteArray, ciphertext: ByteArray, aad: ByteArray) -> ByteArray
) {
    /** Secondary constructor preserving backwards compatibility with legacy v1 callers/tests. */
    constructor(
        encryptBlock: (ByteArray) -> Pair<ByteArray, ByteArray>,
        decryptBlock: (iv: ByteArray, ciphertext: ByteArray) -> ByteArray
    ) : this(
        encryptWithAad = { plain, _ -> encryptBlock(plain) },
        decryptWithAad = { iv, ct, _ -> decryptBlock(iv, ct) }
    )

    fun encryptIfPlain(value: String): String = encryptIfPlain(value, contextAad = null)

    /**
     * Encrypts [value] under `enc:v2:` bound to [contextAad] when provided, or legacy `enc:v1:`
     * when [contextAad] is null. Already-encrypted strings are never double-encrypted.
     */
    fun encryptIfPlain(value: String, contextAad: String?): String {
        if (value.isEmpty() || isEncrypted(value)) return value
        val plain = value.toByteArray(Charsets.UTF_8)
        return try {
            if (contextAad != null) {
                val (iv, ct) = encryptWithAad(plain, buildV2Aad(contextAad))
                "$PREFIX_V2${b64UrlEnc(iv)}:${b64UrlEnc(ct)}"
            } else {
                val (iv, ct) = encryptWithAad(plain, AAD)
                "$PREFIX${b64UrlEnc(iv)}:${b64UrlEnc(ct)}"
            }
        } finally {
            plain.fill(0)
        }
    }

    /**
     * Returns decrypted plaintext for `enc:v2:` (bound strictly to [contextAad]) or legacy `enc:v1:`,
     * or the legacy value unchanged if unprefixed plaintext.
     */
    fun decryptIfEncrypted(stored: String, contextAad: String? = null): String {
        if (stored.isEmpty() || !isEncrypted(stored)) return stored
        val isV2 = stored.startsWith(PREFIX_V2)
        val body = stored.removePrefix(if (isV2) PREFIX_V2 else PREFIX)
        val sep = body.indexOf(':')
        if (sep <= 0 || sep >= body.lastIndex) return UNREADABLE_FALLBACK
        val aad = if (isV2) {
            if (contextAad == null) return UNREADABLE_FALLBACK
            buildV2Aad(contextAad)
        } else {
            AAD
        }
        return runCatching {
            val iv = b64UrlDec(body.substring(0, sep))
            val ct = b64UrlDec(body.substring(sep + 1))
            val plain = decryptWithAad(iv, ct, aad)
            try {
                String(plain, Charsets.UTF_8)
            } finally {
                plain.fill(0)
            }
        }.getOrDefault(UNREADABLE_FALLBACK)
    }

    /**
     * Prevents accidentally overwriting an unreadable encrypted field with [UNREADABLE_FALLBACK]
     * when a user saves edits to another field during a transient Keystore failure.
     * Returns `rawStored` intact if the user kept the fallback placeholder and decryption failed;
     * otherwise returns [encryptIfPlain] of [newUserValue] under [contextAad].
     */
    fun preserveIfUnreadable(rawStored: String, newUserValue: String, contextAad: String): String {
        if (newUserValue == UNREADABLE_FALLBACK &&
            isEncrypted(rawStored) &&
            decryptIfEncrypted(rawStored, contextAad) == UNREADABLE_FALLBACK
        ) {
            return rawStored
        }
        return encryptIfPlain(newUserValue, contextAad)
    }

    /**
     * Upgrades legacy plaintext or `enc:v1:` ciphertext to `enc:v2:` bound to [contextAad].
     * Returns the original [stored] string unchanged if decryption fails (never corrupts stored data).
     */
    fun upgradeToV2IfNeeded(stored: String, contextAad: String): String {
        if (stored.isEmpty() || stored.startsWith(PREFIX_V2)) return stored
        if (!stored.startsWith(PREFIX)) {
            return encryptIfPlain(stored, contextAad)
        }
        val plain = decryptIfEncrypted(stored, contextAad)
        if (plain == UNREADABLE_FALLBACK) return stored
        return encryptIfPlain(plain, contextAad)
    }

    companion object {
        const val PREFIX = "enc:v1:"
        const val PREFIX_V2 = "enc:v2:"
        const val UNREADABLE_FALLBACK = "[Encrypted — key unavailable]"
        val AAD: ByteArray = "vaultx:docmeta:v1".toByteArray(Charsets.UTF_8)
        private const val V2_AAD_PREFIX = "vaultx:docmeta:v2|"
        private const val ALIAS = "vaultx_doc_meta_aes_v1"

        fun isEncrypted(value: String): Boolean = value.startsWith(PREFIX) || value.startsWith(PREFIX_V2)

        fun isEncryptedV2(value: String): Boolean = value.startsWith(PREFIX_V2)

        fun buildV2Aad(contextAad: String): ByteArray =
            (V2_AAD_PREFIX + contextAad).toByteArray(Charsets.UTF_8)

        private fun b64UrlEnc(bytes: ByteArray): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        private fun b64UrlDec(text: String): ByteArray =
            Base64.getUrlDecoder().decode(text)

        /** Default Android Keystore-backed instance (non-exportable 256-bit AES-GCM key). */
        fun createDefault(): MetadataCipher {
            val crypto = VaultCrypto(alias = ALIAS, requireUserAuth = false)
            return MetadataCipher(
                encryptWithAad = { plain, aad ->
                    val cipher: Cipher = crypto.createEncryptCipher(aad)
                    cipher.iv to cipher.doFinal(plain)
                },
                decryptWithAad = { iv, ct, aad ->
                    val cipher: Cipher = crypto.createDecryptCipher(iv, aad)
                    cipher.doFinal(ct)
                }
            )
        }
    }
}
