package com.vaultx.app.wallet

import java.util.UUID

/**
 * Reference-only bank card stored inside the encrypted password/wallet envelope.
 * Intentionally EXCLUDES CVV, ATM PIN, UPI PIN, OTP, and internet banking passwords.
 */
data class WalletBankCard(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val bank: String,
    val holder: String,
    val number: String = "",
    val expiry: String = "",
    val network: String = "RuPay",
    val notes: String = "",
    val colorIndex: Int = 0,
    val isFavorite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    val lastFour: String
        get() = if (number.length >= 4) number.takeLast(4) else ""

    fun maskedNumber(fallback: String = "Reference card"): String = when {
        number.isBlank() -> fallback
        number.length >= 4 -> "••••  ••••  ••••  $lastFour"
        else -> "•".repeat(number.length)
    }

    companion object {
        val NETWORKS = listOf("RuPay", "Visa", "Mastercard", "Amex", "Other")
    }
}

object WalletCardValidation {
    private val expiryRegex = Regex("(0[1-9]|1[0-2])/[0-9]{2}")

    fun validate(title: String, bank: String, holder: String, number: String, expiry: String): String? = when {
        title.trim().isEmpty() -> "Enter a card nickname."
        bank.trim().isEmpty() -> "Enter the bank name."
        holder.trim().isEmpty() -> "Enter the cardholder name."
        number.isNotBlank() && (!number.all(Char::isDigit) || number.length !in 12..19) ->
            "Card number must be 12–19 digits or left blank."
        expiry.isNotBlank() && !expiryRegex.matches(expiry) ->
            "Use MM/YY format for expiry."
        else -> null
    }
}
