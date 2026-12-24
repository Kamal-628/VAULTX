package com.vaultx.app.security

import android.content.Context
import androidx.core.content.edit
import android.util.Base64
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

sealed interface PinVerifyResult {
    data object Success : PinVerifyResult
    data class Invalid(val remainingBeforeLock: Int, val lockoutMs: Long = 0L) : PinVerifyResult
    data class LockedOut(val remainingMs: Long) : PinVerifyResult
}

/**
 * PIN is an app-access gate with PBKDF2-HMAC-SHA256 (210,000 iterations) and escalating lockout.
 * The salt/hash payload is integrity- and confidentiality-protected via Android Keystore AES-256-GCM.
 */
class PinManager(
    context: Context,
    private val crypto: VaultCrypto = VaultCrypto(alias = "vaultx_pin_meta_aes_v1"),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val monoClockMs: () -> Long = { android.os.SystemClock.elapsedRealtime() }
) {
    private val prefs = context.applicationContext.getSharedPreferences("vaultx_auth", Context.MODE_PRIVATE)
    private val random = SecureRandom()

    fun hasPin(): Boolean =
        (prefs.contains(KEY_BLOB) && prefs.contains(KEY_BLOB_IV)) ||
            (prefs.contains(LEGACY_HASH) && prefs.contains(LEGACY_SALT))

    fun failedAttempts(): Int = prefs.getInt(KEY_FAILED_ATTEMPTS, 0)

    fun remainingLockoutMs(): Long = computeEffectiveRemainingLockoutMs(
        nowWallMs = clockMs(),
        lockoutUntilWallMs = prefs.getLong(KEY_LOCKOUT_UNTIL_MS, 0L),
        nowMonoMs = monoClockMs(),
        lockoutUntilMonoMs = prefs.getLong(KEY_LOCKOUT_UNTIL_MONO_MS, 0L)
    )

    fun setPin(pin: CharArray) {
        try {
            require(pin.size in 6..12 && pin.all(Char::isDigit)) { "PIN must be 6–12 digits." }
            val salt = ByteArray(16).also(random::nextBytes)
            val hash = derive(pin, salt)
            saveEncryptedBlob(salt, hash)
            prefs.edit {
                remove(LEGACY_HASH)
                remove(LEGACY_SALT)
                putInt(KEY_FAILED_ATTEMPTS, 0)
                putLong(KEY_LOCKOUT_UNTIL_MS, 0L)
                putLong(KEY_LOCKOUT_UNTIL_MONO_MS, 0L)
            }
        } finally {
            pin.fill('\u0000')
        }
    }

    fun verify(pin: CharArray): PinVerifyResult {
        try {
            val now = clockMs()
            val nowMono = monoClockMs()
            val lockedRemaining = computeEffectiveRemainingLockoutMs(
                nowWallMs = now,
                lockoutUntilWallMs = prefs.getLong(KEY_LOCKOUT_UNTIL_MS, 0L),
                nowMonoMs = nowMono,
                lockoutUntilMonoMs = prefs.getLong(KEY_LOCKOUT_UNTIL_MONO_MS, 0L)
            )
            if (lockedRemaining > 0L) {
                return PinVerifyResult.LockedOut(lockedRemaining)
            }

            val stored = readStoredSaltAndHash() ?: return PinVerifyResult.Invalid(
                remainingBeforeLock = 0,
                lockoutMs = 0L
            )
            val (salt, expected) = stored
            val actual = derive(pin, salt)
            val matches = MessageDigest.isEqual(expected, actual)
            actual.fill(0)
            expected.fill(0)

            return if (matches) {
                // Migrate legacy plaintext SharedPreferences entry to Keystore-wrapped blob on first unlock
                if (!prefs.contains(KEY_BLOB) && prefs.contains(LEGACY_HASH)) {
                    val migratedHash = prefs.getString(LEGACY_HASH, null)?.hexToBytes()
                    if (migratedHash != null) {
                        saveEncryptedBlob(salt, migratedHash)
                        prefs.edit { remove(LEGACY_HASH).remove(LEGACY_SALT) }
                    }
                }
                prefs.edit {
                    putInt(KEY_FAILED_ATTEMPTS, 0)
                    putLong(KEY_LOCKOUT_UNTIL_MS, 0L)
                    putLong(KEY_LOCKOUT_UNTIL_MONO_MS, 0L)
                }
                PinVerifyResult.Success
            } else {
                val attempts = prefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
                val lockoutDuration = computeLockoutDurationMs(attempts)
                val lockoutUntil = if (lockoutDuration > 0L) now + lockoutDuration else 0L
                val lockoutUntilMono = if (lockoutDuration > 0L) nowMono + lockoutDuration else 0L
                prefs.edit {
                    putInt(KEY_FAILED_ATTEMPTS, attempts)
                    putLong(KEY_LOCKOUT_UNTIL_MS, lockoutUntil)
                    putLong(KEY_LOCKOUT_UNTIL_MONO_MS, lockoutUntilMono)
                }
                PinVerifyResult.Invalid(
                    remainingBeforeLock = (FREE_ATTEMPTS - attempts).coerceAtLeast(0),
                    lockoutMs = lockoutDuration
                )
            }
        } finally {
            pin.fill('\u0000')
        }
    }

    fun changePin(currentPin: CharArray, newPin: CharArray): PinVerifyResult {
        val result = verify(currentPin)
        if (result !is PinVerifyResult.Success) {
            newPin.fill('\u0000')
            return result
        }
        setPin(newPin)
        return PinVerifyResult.Success
    }

    private fun saveEncryptedBlob(salt: ByteArray, hash: ByteArray) {
        val payload = JSONObject()
            .put("salt", salt.toHex())
            .put("hash", hash.toHex())
            .toString()
            .toByteArray(Charsets.UTF_8)
        val encrypted = crypto.encrypt(payload)
        payload.fill(0)
        prefs.edit {
            putString(KEY_BLOB_IV, Base64.encodeToString(encrypted.iv, Base64.NO_WRAP))
            putString(KEY_BLOB, Base64.encodeToString(encrypted.ciphertext, Base64.NO_WRAP))
        }
    }

    private fun readStoredSaltAndHash(): Pair<ByteArray, ByteArray>? {
        val ivB64 = prefs.getString(KEY_BLOB_IV, null)
        val blobB64 = prefs.getString(KEY_BLOB, null)
        if (ivB64 != null && blobB64 != null) {
            return runCatching {
                val iv = Base64.decode(ivB64, Base64.NO_WRAP)
                val ciphertext = Base64.decode(blobB64, Base64.NO_WRAP)
                val plain = crypto.decrypt(iv, ciphertext)
                val json = JSONObject(plain.toString(Charsets.UTF_8))
                plain.fill(0)
                json.getString("salt").hexToBytes() to json.getString("hash").hexToBytes()
            }.getOrNull()
        }
        val legacySalt = prefs.getString(LEGACY_SALT, null)?.hexToBytes() ?: return null
        val legacyHash = prefs.getString(LEGACY_HASH, null)?.hexToBytes() ?: return null
        return legacySalt to legacyHash
    }

    private fun derive(pin: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin, salt, ITERATIONS, KEY_LENGTH_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
    private fun String.hexToBytes() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    companion object {
        private const val ITERATIONS = 210_000
        private const val KEY_LENGTH_BITS = 256
        private const val KEY_BLOB = "pin_blob"
        private const val KEY_BLOB_IV = "pin_blob_iv"
        private const val KEY_FAILED_ATTEMPTS = "pin_failed_attempts"
        private const val KEY_LOCKOUT_UNTIL_MS = "pin_lockout_until_ms"
        private const val KEY_LOCKOUT_UNTIL_MONO_MS = "pin_lockout_until_mono_ms"
        private const val LEGACY_SALT = "pin_salt"
        private const val LEGACY_HASH = "pin_hash"

        const val FREE_ATTEMPTS = 5
        const val MAX_LOCKOUT_MS = 10L * 60L * 1000L // 10 minutes cap

        /**
         * Escalating backoff after [FREE_ATTEMPTS] consecutive failed attempts:
         * 1..4 -> 0ms, 5 -> 30s, 6 -> 60s, 7 -> 120s, 8 -> 300s, 9+ -> 600s.
         */
        fun computeLockoutDurationMs(failedAttempts: Int): Long = when {
            failedAttempts < FREE_ATTEMPTS -> 0L
            failedAttempts == 5 -> 30_000L
            failedAttempts == 6 -> 60_000L
            failedAttempts == 7 -> 120_000L
            failedAttempts == 8 -> 300_000L
            else -> MAX_LOCKOUT_MS
        }

        /**
         * Returns remaining lockout time clamped to [0, MAX_LOCKOUT_MS] to handle clock skew safely.
         */
        fun computeRemainingLockoutMs(nowMs: Long, lockoutUntilMs: Long): Long {
            if (lockoutUntilMs <= 0L || nowMs >= lockoutUntilMs) return 0L
            return (lockoutUntilMs - nowMs).coerceIn(0L, MAX_LOCKOUT_MS)
        }

        /**
         * Combines monotonic uptime (resists forward wall-clock tampering while booted)
         * with wall-clock fallback (persists across reboots), clamped to [0, MAX_LOCKOUT_MS].
         */
        fun computeEffectiveRemainingLockoutMs(
            nowWallMs: Long,
            lockoutUntilWallMs: Long,
            nowMonoMs: Long,
            lockoutUntilMonoMs: Long
        ): Long {
            val wallRem = computeRemainingLockoutMs(nowWallMs, lockoutUntilWallMs)
            val monoRem = if (lockoutUntilMonoMs > 0L && nowMonoMs <= lockoutUntilMonoMs && lockoutUntilMonoMs - nowMonoMs <= MAX_LOCKOUT_MS) {
                lockoutUntilMonoMs - nowMonoMs
            } else 0L
            return maxOf(wallRem, monoRem).coerceIn(0L, MAX_LOCKOUT_MS)
        }
    }
}
