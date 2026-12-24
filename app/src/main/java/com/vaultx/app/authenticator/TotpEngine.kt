package com.vaultx.app.authenticator

import java.net.URI
import java.net.URLDecoder
import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.pow

enum class TotpAlgorithm(val jcaName: String, val label: String) {
    SHA1("HmacSHA1", "SHA1"),
    SHA256("HmacSHA256", "SHA256"),
    SHA512("HmacSHA512", "SHA512");

    companion object {
        fun fromLabel(raw: String?): TotpAlgorithm =
            entries.firstOrNull { it.label.equals(raw, ignoreCase = true) } ?: SHA1
    }
}

data class TotpConfig(
    val secretBase32: String,
    val issuer: String = "",
    val account: String = "",
    val digits: Int = 6,
    val periodSeconds: Int = 30,
    val algorithm: TotpAlgorithm = TotpAlgorithm.SHA1
)

/**
 * Pure Kotlin RFC 6238 TOTP & RFC 4226 HOTP implementation using JDK javax.crypto.Mac.
 * Supports SHA1/SHA256/SHA512, 6–8 digits, configurable period, Base32 decoding, and otpauth:// URIs.
 */
object TotpEngine {

    fun generateCode(config: TotpConfig, epochSeconds: Long = System.currentTimeMillis() / 1000L): String {
        val secretBytes = decodeBase32(config.secretBase32)
        val period = config.periodSeconds.coerceIn(15, 120)
        val digits = config.digits.coerceIn(6, 8)
        val counter = Math.floorDiv(epochSeconds, period.toLong())
        return generateHotp(secretBytes, counter, digits, config.algorithm)
    }

    fun generateHotp(
        secret: ByteArray,
        counter: Long,
        digits: Int = 6,
        algorithm: TotpAlgorithm = TotpAlgorithm.SHA1
    ): String {
        require(secret.isNotEmpty()) { "TOTP secret cannot be empty." }
        require(digits in 6..8) { "TOTP digits must be between 6 and 8." }
        val counterBytes = ByteBuffer.allocate(8).putLong(counter).array()
        val mac = Mac.getInstance(algorithm.jcaName)
        mac.init(SecretKeySpec(secret, algorithm.jcaName))
        val hmac = mac.doFinal(counterBytes)
        val offset = hmac.last().toInt() and 0x0F
        val binary = ((hmac[offset].toInt() and 0x7F) shl 24) or
            ((hmac[offset + 1].toInt() and 0xFF) shl 16) or
            ((hmac[offset + 2].toInt() and 0xFF) shl 8) or
            (hmac[offset + 3].toInt() and 0xFF)
        val modulo = 10.0.pow(digits.toDouble()).toInt()
        return (binary % modulo).toString().padStart(digits, '0')
    }

    fun remainingSeconds(periodSeconds: Int = 30, epochSeconds: Long = System.currentTimeMillis() / 1000L): Int {
        val p = periodSeconds.coerceIn(15, 120)
        val elapsed = Math.floorMod(epochSeconds, p.toLong()).toInt()
        return p - elapsed
    }

    fun decodeBase32(raw: String): ByteArray {
        val cleaned = raw.uppercase().filter { it != ' ' && it != '-' && it != '=' }
        require(cleaned.isNotEmpty()) { "Base32 secret is empty." }
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        var buffer = 0
        var bitsLeft = 0
        val out = ArrayList<Byte>((cleaned.length * 5) / 8)
        for (ch in cleaned) {
            val value = alphabet.indexOf(ch)
            require(value >= 0) { "Invalid Base32 character: $ch" }
            buffer = (buffer shl 5) or value
            bitsLeft += 5
            if (bitsLeft >= 8) {
                bitsLeft -= 8
                out.add(((buffer shr bitsLeft) and 0xFF).toByte())
            }
        }
        return out.toByteArray()
    }

    fun parseOtpAuthUri(rawUri: String): TotpConfig? = runCatching {
        val uri = URI(rawUri.trim())
        if (!uri.scheme.equals("otpauth", ignoreCase = true)) return@runCatching null
        if (!uri.host.equals("totp", ignoreCase = true)) return@runCatching null
        val params = (uri.rawQuery ?: "").split('&').mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null
            else URLDecoder.decode(pair.substring(0, idx), "UTF-8").lowercase() to
                URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
        }.toMap()
        val secret = params["secret"]?.trim().orEmpty()
        if (secret.isEmpty()) return@runCatching null
        val label = URLDecoder.decode((uri.rawPath ?: "").removePrefix("/"), "UTF-8")
        val (labelIssuer, labelAccount) = if (label.contains(':')) {
            label.substringBefore(':').trim() to label.substringAfter(':').trim()
        } else {
            "" to label.trim()
        }
        val issuer = params["issuer"]?.trim().takeUnless { it.isNullOrEmpty() } ?: labelIssuer
        val digits = params["digits"]?.toIntOrNull()?.coerceIn(6, 8) ?: 6
        val period = params["period"]?.toIntOrNull()?.coerceIn(15, 120) ?: 30
        val algo = TotpAlgorithm.fromLabel(params["algorithm"])
        // Validate Base32 immediately
        decodeBase32(secret)
        TotpConfig(
            secretBase32 = secret.uppercase().replace(" ", ""),
            issuer = issuer,
            account = labelAccount,
            digits = digits,
            periodSeconds = period,
            algorithm = algo
        )
    }.getOrNull()
}
