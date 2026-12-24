package com.vaultx.app.security

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure Kotlin two-tier envelope encryption using standard JDK JCA primitives:
 * - KDF: PBKDF2-HMAC-SHA256 (310,000 default iterations, 32-byte random salt, range-checked on load)
 * - AEAD: AES-256-GCM (12-byte random nonce, 128-bit authentication tag, explicit AAD binding)
 *
 * Original implementation — zero external crypto dependencies, works identically across all Android devices.
 */
object PortableCrypto {
    const val KDF_NAME = "PBKDF2WithHmacSHA256"
    const val DEFAULT_ITERATIONS = 310_000
    const val MIN_ALLOWED_ITERATIONS = 100_000
    const val MAX_ALLOWED_ITERATIONS = 1_000_000
    const val SALT_BYTES = 32
    const val KEY_BYTES = 32
    const val IV_BYTES = 12
    const val TAG_BITS = 128

    private val secureRandom = SecureRandom()

    data class EnvelopeHeader(
        val format: String,
        val version: Int,
        val kdf: String,
        val iterations: Int,
        val saltB64: String,
        val keyIvB64: String,
        val wrappedKeyB64: String,
        val dataIvB64: String
    )

    data class Envelope(
        val header: EnvelopeHeader,
        val ciphertextB64: String
    )

    fun randomBytes(size: Int): ByteArray = ByteArray(size).also(secureRandom::nextBytes)

    fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        require(iterations in MIN_ALLOWED_ITERATIONS..MAX_ALLOWED_ITERATIONS) {
            "KDF iteration count out of allowed safety range."
        }
        require(salt.size >= 16) { "Salt must be at least 16 bytes." }
        val spec = PBEKeySpec(password, salt, iterations, KEY_BYTES * 8)
        return try {
            SecretKeyFactory.getInstance(KDF_NAME).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun aesGcmEncrypt(
        plaintext: ByteArray,
        key: ByteArray,
        aad: ByteArray,
        iv: ByteArray = randomBytes(IV_BYTES)
    ): Pair<ByteArray, ByteArray> {
        require(key.size == KEY_BYTES) { "AES-256 key must be 32 bytes." }
        require(iv.size == IV_BYTES) { "GCM nonce must be 12 bytes." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return iv to cipher.doFinal(plaintext)
    }

    fun aesGcmDecrypt(
        ciphertext: ByteArray,
        key: ByteArray,
        iv: ByteArray,
        aad: ByteArray
    ): ByteArray {
        require(key.size == KEY_BYTES) { "AES-256 key must be 32 bytes." }
        require(iv.size == IV_BYTES) { "GCM nonce must be 12 bytes." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }

    /** Creates a new encrypted envelope using a freshly generated 256-bit vault key. */
    fun sealWithNewKey(
        plaintext: ByteArray,
        password: CharArray,
        format: String,
        version: Int,
        keyAad: ByteArray,
        dataAad: ByteArray,
        iterations: Int = DEFAULT_ITERATIONS
    ): Pair<Envelope, ByteArray> {
        val vaultKey = randomBytes(KEY_BYTES)
        val envelope = sealWithExistingKey(
            plaintext = plaintext,
            vaultKey = vaultKey,
            password = password,
            format = format,
            version = version,
            keyAad = keyAad,
            dataAad = dataAad,
            iterations = iterations
        )
        return envelope to vaultKey
    }

    /** Encrypts plaintext with an existing 256-bit vault key and wraps that key under password-derived KEK. */
    fun sealWithExistingKey(
        plaintext: ByteArray,
        vaultKey: ByteArray,
        password: CharArray,
        format: String,
        version: Int,
        keyAad: ByteArray,
        dataAad: ByteArray,
        iterations: Int = DEFAULT_ITERATIONS
    ): Envelope {
        val salt = randomBytes(SALT_BYTES)
        val kek = deriveKey(password, salt, iterations)
        return try {
            val (keyIv, wrappedKey) = aesGcmEncrypt(vaultKey, kek, keyAad)
            val (dataIv, ciphertext) = aesGcmEncrypt(plaintext, vaultKey, dataAad)
            Envelope(
                header = EnvelopeHeader(
                    format = format,
                    version = version,
                    kdf = KDF_NAME,
                    iterations = iterations,
                    saltB64 = b64Encode(salt),
                    keyIvB64 = b64Encode(keyIv),
                    wrappedKeyB64 = b64Encode(wrappedKey),
                    dataIvB64 = b64Encode(dataIv)
                ),
                ciphertextB64 = b64Encode(ciphertext)
            )
        } finally {
            kek.fill(0)
        }
    }

    /** Unwraps only the 256-bit vault key using the password. Throws AEADBadTagException on wrong password. */
    fun unwrapKey(
        header: EnvelopeHeader,
        password: CharArray,
        expectedFormat: String,
        keyAad: ByteArray,
        expectedVersion: Int? = null
    ): ByteArray {
        require(header.format == expectedFormat) { "Unexpected envelope format." }
        if (expectedVersion != null) {
            require(header.version == expectedVersion) { "Unsupported envelope version." }
        }
        require(header.kdf == KDF_NAME) { "Unsupported KDF algorithm." }
        require(header.iterations in MIN_ALLOWED_ITERATIONS..MAX_ALLOWED_ITERATIONS) {
            "Unsafe KDF iteration count."
        }
        val salt = b64Decode(header.saltB64)
        val keyIv = b64Decode(header.keyIvB64)
        val wrappedKey = b64Decode(header.wrappedKeyB64)
        val kek = deriveKey(password, salt, header.iterations)
        return try {
            aesGcmDecrypt(wrappedKey, kek, keyIv, keyAad)
        } finally {
            kek.fill(0)
        }
    }

    fun decryptPayload(envelope: Envelope, vaultKey: ByteArray, dataAad: ByteArray): ByteArray {
        val dataIv = b64Decode(envelope.header.dataIvB64)
        val ciphertext = b64Decode(envelope.ciphertextB64)
        return aesGcmDecrypt(ciphertext, vaultKey, dataIv, dataAad)
    }

    /** Re-encrypts an existing plaintext payload with a fresh nonce using the unlocked vault key. */
    fun updatePayloadOnly(
        existingHeader: EnvelopeHeader,
        newPlaintext: ByteArray,
        vaultKey: ByteArray,
        dataAad: ByteArray
    ): Envelope {
        val (dataIv, ciphertext) = aesGcmEncrypt(newPlaintext, vaultKey, dataAad)
        return Envelope(
            header = existingHeader.copy(dataIvB64 = b64Encode(dataIv)),
            ciphertextB64 = b64Encode(ciphertext)
        )
    }

    fun b64Encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
    fun b64Decode(text: String): ByteArray = Base64.getDecoder().decode(text)
}
