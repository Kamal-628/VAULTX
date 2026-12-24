package com.vaultx.app.passwords

import kotlin.math.log2

enum class StrengthLevel(val label: String, val score: Int) {
    VERY_WEAK("Very weak", 1),
    WEAK("Weak", 2),
    FAIR("Fair", 3),
    STRONG("Strong", 4),
    VERY_STRONG("Very strong", 5)
}

data class PasswordStrength(
    val level: StrengthLevel,
    val entropyBits: Double,
    val feedback: String
)

data class VaultSecurityReport(
    val totalLogins: Int,
    val healthScore: Int,
    val weakEntries: List<VaultEntry>,
    val reusedGroups: Map<String, List<VaultEntry>>,
    val missingTotpCount: Int
)

/**
 * On-device password strength estimator and reuse/weakness auditor.
 * Never logs or transmits passwords.
 */
object PasswordSecurityAudit {
    private val commonWeak = setOf(
        "password", "123456", "12345678", "123456789", "qwerty", "abc123",
        "letmein", "welcome", "admin", "iloveyou", "pass123", "india123", "000000"
    )

    fun estimateStrength(password: String): PasswordStrength {
        if (password.isEmpty()) {
            return PasswordStrength(StrengthLevel.VERY_WEAK, 0.0, "Enter a password")
        }
        val lower = password.lowercase()
        if (lower in commonWeak || password.toSet().size <= 2) {
            return PasswordStrength(StrengthLevel.VERY_WEAK, 8.0, "Too common or repetitive")
        }

        var charset = 0
        if (password.any { it.isLowerCase() }) charset += 26
        if (password.any { it.isUpperCase() }) charset += 26
        if (password.any { it.isDigit() }) charset += 10
        if (password.any { !it.isLetterOrDigit() }) charset += 32

        val rawEntropy = password.length * log2(charset.coerceAtLeast(2).toDouble())
        val uniqueRatio = password.toSet().size.toDouble() / password.length.toDouble()
        val adjusted = rawEntropy * uniqueRatio.coerceIn(0.45, 1.0)

        val level = when {
            adjusted < 28 || password.length < 7 -> StrengthLevel.VERY_WEAK
            adjusted < 42 || password.length < 9 -> StrengthLevel.WEAK
            adjusted < 58 -> StrengthLevel.FAIR
            adjusted < 78 -> StrengthLevel.STRONG
            else -> StrengthLevel.VERY_STRONG
        }
        val tip = when (level) {
            StrengthLevel.VERY_WEAK -> "Use at least 12 characters with mixed types"
            StrengthLevel.WEAK -> "Add length, numbers, or symbols"
            StrengthLevel.FAIR -> "Consider making it longer or using a passphrase"
            StrengthLevel.STRONG -> "Good protection"
            StrengthLevel.VERY_STRONG -> "Excellent strength"
        }
        return PasswordStrength(level, adjusted, tip)
    }

    fun audit(entries: List<VaultEntry>): VaultSecurityReport {
        val logins = entries.filter { !it.isDeleted && it.type == VaultEntryType.LOGIN && it.password.isNotEmpty() }
        val weak = logins.filter { estimateStrength(it.password).level.score <= StrengthLevel.WEAK.score }
        val reused = logins.groupBy { it.password }.filterValues { it.size > 1 }
        val missingTotp = logins.count { it.totpSecret.isBlank() }

        val health = if (logins.isEmpty()) {
            100
        } else {
            val weakPenalty = (weak.size * 50.0 / logins.size)
            val reusedCount = reused.values.sumOf { it.size }
            val reusedPenalty = (reusedCount * 40.0 / logins.size)
            (100.0 - weakPenalty - reusedPenalty).toInt().coerceIn(0, 100)
        }
        return VaultSecurityReport(
            totalLogins = logins.size,
            healthScore = health,
            weakEntries = weak,
            reusedGroups = reused,
            missingTotpCount = missingTotp
        )
    }
}
