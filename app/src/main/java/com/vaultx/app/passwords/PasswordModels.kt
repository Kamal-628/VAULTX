package com.vaultx.app.passwords

import com.vaultx.app.passwords.passkeys.PasskeyRecord
import com.vaultx.app.wallet.WalletBankCard
import java.util.UUID

enum class VaultEntryType(val label: String) {
    LOGIN("Login"),
    SECURE_NOTE("Secure Note"),
    WIFI("Wi-Fi"),
    TOTP("Authenticator")
}

object LoginCategories {
    const val SOCIAL = "Social"
    const val FINANCE = "Finance"
    const val SHOPPING = "Shopping"
    const val WORK = "Work"
    const val EMAIL = "Email"
    const val OTHER = "Other"

    val ALL = listOf(SOCIAL, FINANCE, SHOPPING, WORK, EMAIL, OTHER)
}

data class PasswordHistoryItem(
    val password: String,
    val changedAt: Long
)

data class VaultEntry(
    val id: String = UUID.randomUUID().toString(),
    val type: VaultEntryType = VaultEntryType.LOGIN,
    val title: String,
    val category: String = LoginCategories.OTHER,
    val url: String = "",
    val username: String = "",
    val email: String = "",
    val password: String = "",
    val totpSecret: String = "",
    val totpDigits: Int = 6,
    val totpPeriod: Int = 30,
    val totpAlgorithm: String = "SHA1",
    val wifiSsid: String = "",
    val wifiSecurity: String = "WPA2/WPA3",
    val notes: String = "",
    val isFavorite: Boolean = false,
    val passwordHistory: List<PasswordHistoryItem> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val deletedAt: Long = 0L
) {
    val isDeleted: Boolean get() = deletedAt > 0L

    fun withUpdatedPassword(newPassword: String, nowMs: Long = System.currentTimeMillis()): VaultEntry {
        if (password.isEmpty() || password == newPassword) {
            return copy(password = newPassword, updatedAt = nowMs)
        }
        val nextHistory = (listOf(PasswordHistoryItem(password, nowMs)) + passwordHistory).take(10)
        return copy(password = newPassword, passwordHistory = nextHistory, updatedAt = nowMs)
    }
}

data class PasswordVaultPayload(
    val entries: List<VaultEntry> = emptyList(),
    val walletCards: List<WalletBankCard> = emptyList(),
    val passkeys: List<PasskeyRecord> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis()
)
