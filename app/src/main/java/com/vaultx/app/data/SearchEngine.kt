package com.vaultx.app.data

import java.util.Calendar
import java.util.concurrent.TimeUnit

enum class DateFilter(val label: String) {
    ALL("All time"),
    LAST_7_DAYS("7 days"),
    LAST_30_DAYS("30 days"),
    THIS_YEAR("This year");

    fun minTimestampMs(nowMs: Long = System.currentTimeMillis()): Long = when (this) {
        ALL -> 0L
        LAST_7_DAYS -> nowMs - TimeUnit.DAYS.toMillis(7)
        LAST_30_DAYS -> nowMs - TimeUnit.DAYS.toMillis(30)
        THIS_YEAR -> {
            val cal = Calendar.getInstance().apply {
                timeInMillis = nowMs
                set(Calendar.MONTH, Calendar.JANUARY)
                set(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            cal.timeInMillis
        }
    }
}

/**
 * Pure Kotlin search alias resolver and helpers for Indian document terms.
 * Safe to unit-test with no Android dependencies.
 */
object SearchEngine {
    const val MAX_RECENT_SEARCHES = 8

    private val aliasMap: Map<String, Set<String>> = mapOf(
        DocumentCategories.AADHAAR to setOf(
            "aadhaar", "aadhar", "adhar", "adhaar", "aadhaar card", "aadhar card",
            "uid", "uidai", "e-aadhaar", "eaadhaar", "vid"
        ),
        DocumentCategories.PAN to setOf(
            "pan", "pan card", "permanent account number", "income tax", "pancard", "itr"
        ),
        DocumentCategories.DRIVING_LICENCE to setOf(
            "dl", "driving licence", "driving license", "licence", "license",
            "driver license", "driver licence", "motor vehicle", "parivahan"
        ),
        DocumentCategories.PASSPORT to setOf(
            "passport", "travel id", "visa", "indian passport"
        ),
        DocumentCategories.VOTER_ID to setOf(
            "voter", "voter id", "voter card", "epic", "election", "election card", "elector"
        ),
        DocumentCategories.VEHICLE_RC to setOf(
            "rc", "vehicle rc", "rc book", "rc card", "registration certificate",
            "car rc", "bike rc", "chassis", "regn", "vehicle registration"
        ),
        DocumentCategories.INSURANCE to setOf(
            "insurance", "policy", "health insurance", "car insurance", "bike insurance",
            "term plan", "mediclaim", "lic", "vehicle insurance"
        ),
        DocumentCategories.BANK_CARDS to setOf(
            "bank", "card", "bank card", "bank cards", "debit", "debit card",
            "credit", "credit card", "atm", "rupay", "visa", "mastercard", "amex"
        ),
        DocumentCategories.EDUCATION to setOf(
            "education", "certificate", "certificates", "degree", "marksheet",
            "marks card", "diploma", "10th", "12th", "sslc", "hsc", "transcript", "university"
        ),
        DocumentCategories.PERSONAL to setOf(
            "personal", "personal document", "personal documents", "id", "birth certificate",
            "domicile", "caste", "income certificate", "address proof"
        ),
        DocumentCategories.OTHER to setOf(
            "other", "misc", "miscellaneous"
        )
    )

    val suggestedQueries: List<String> = listOf(
        "Aadhaar",
        "PAN Card",
        "DL",
        "RC",
        "Passport",
        "Insurance"
    )

    /**
     * Returns categories whose official name or Indian aliases match the user's query.
     * Supports partial prefixes (e.g. "aadh", "driv", "insur") and short codes ("dl", "rc", "pan").
     */
    fun resolveAliasCategories(rawQuery: String): List<String> {
        val q = rawQuery.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val tokens = q.split(Regex("\\s+")).filter { it.isNotEmpty() }

        return aliasMap.entries.mapNotNull { (category, aliases) ->
            val catLower = category.lowercase()
            val directMatch = catLower.contains(q)
            val aliasMatch = aliases.any { alias ->
                alias == q ||
                    (q.length >= 2 && alias.startsWith(q)) ||
                    (q.length >= 3 && alias.contains(q)) ||
                    (tokens.size > 1 && tokens.all { tok -> alias.contains(tok) || catLower.contains(tok) })
            }
            if (directMatch || aliasMatch) category else null
        }
    }

    /** Adds a normalized recent search query at the front, deduplicating case-insensitively. */
    fun updateRecentSearches(current: List<String>, rawQuery: String): List<String> {
        val cleaned = rawQuery.trim().take(60)
        if (cleaned.length < 2) return current
        val filtered = current.filterNot { it.equals(cleaned, ignoreCase = true) }
        return (listOf(cleaned) + filtered).take(MAX_RECENT_SEARCHES)
    }

    /** Human-readable relative timestamp for Recently Opened items. */
    fun relativeTimeLabel(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (timestampMs <= 0L) return ""
        val diffMs = (nowMs - timestampMs).coerceAtLeast(0L)
        val minutes = TimeUnit.MILLISECONDS.toMinutes(diffMs)
        val hours = TimeUnit.MILLISECONDS.toHours(diffMs)
        val days = TimeUnit.MILLISECONDS.toDays(diffMs)
        return when {
            minutes < 1 -> "Just now"
            minutes < 60 -> "${minutes}m ago"
            hours < 24 -> "${hours}h ago"
            days == 1L -> "Yesterday"
            days < 30 -> "${days}d ago"
            else -> {
                val months = (days / 30).coerceAtLeast(1)
                if (months < 12) "${months}mo ago" else "${months / 12}y ago"
            }
        }
    }
}
