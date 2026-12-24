package com.vaultx.app.security

import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed field-level AES-256-GCM cipher for sensitive Room document metadata
 * (`title`, `note`, `originalName`) and SharedPreferences `recent_searches`.
 *
 * Format: `enc:v1:<base64url-iv>:<base64url-ciphertext-with-tag>`
 *
 * Migration & compatibility guarantees:
 * - Legacy plaintext values (without `enc:v1:` prefix) are returned as-is on decrypt
 *   so existing databases and preferences upgrade smoothly with ZERO data loss.
 * - Already-encrypted strings are never double-encrypted.
 * - Empty strings remain empty.
 */
class MetadataCipher(
    private val encryptBlock: (ByteArray) -> Pair<ByteArray, ByteArray>,
    private val decryptBlock: (iv: ByteArray, ciphertext: ByteArray) -> ByteArray
) {
    fun encryptIfPlain(value: String): String {
        if (value.isEmpty() || isEncrypted(value)) return value
        val plain = value.toByteArray(Charsets.UTF_8)
        return try {
            val (iv, ct) = encryptBlock(plain)
            "$PREFIX${b64UrlEnc(iv)}:${b64UrlEnc(ct)}"
        } finally {
            plain.fill(0)
        }
    }

    /** Returns decrypted plaintext, or legacy value unchanged if not prefixed with `enc:v1:`. */
    fun decryptIfEncrypted(stored: String): String {
        if (stored.isEmpty() || !isEncrypted(stored)) return stored
        val body = stored.removePrefix(PREFIX)
        val sep = body.indexOf(':')
        if (sep <= 0 || sep >= body.lastIndex) return UNREADABLE_FALLBACK
        return runCatching {
            val iv = b64UrlDec(body.substring(0, sep))
            val ct = b64UrlDec(body.substring(sep + 1))
            val plain = decryptBlock(iv, ct)
            val text = String(plain, Charsets.UTF_8)
            plain.fill(0)
            text
        }.getOrDefault(UNREADABLE_FALLBACK)
    }

    companion object {
        const val PREFIX = "enc:v1:"
        const val UNREADABLE_FALLBACK = "[Encrypted — key unavailable]"
        val AAD: ByteArray = "vaultx:docmeta:v1".toByteArray(Charsets.UTF_8)
        private const val ALIAS = "vaultx_doc_meta_aes_v1"

        fun isEncrypted(value: String): Boolean = value.startsWith(PREFIX)

        private fun b64UrlEnc(bytes: ByteArray): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        private fun b64UrlDec(text: String): ByteArray =
            Base64.getUrlDecoder().decode(text)

        /** Default Android Keystore-backed instance (non-exportable 256-bit AES-GCM key). */
        fun createDefault(): MetadataCipher {
            val crypto = VaultCrypto(alias = ALIAS, requireUserAuth = false)
            return MetadataCipher(
                encryptBlock = { plain ->
                    val cipher: Cipher = crypto.createEncryptCipher()
                    cipher.updateAAD(AAD)
                    cipher.iv to cipher.doFinal(plain)
                },
                decryptBlock = { iv, ct ->
                    val cipher: Cipher = crypto.createDecryptCipher(iv)
                    cipher.updateAAD(AAD)
                    cipher.doFinal(ct)
                }
            )
        }
    }
}
