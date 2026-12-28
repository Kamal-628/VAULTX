package com.vaultx.app.passwords

import com.vaultx.app.authenticator.TotpEngine

data class CsvImportResult(
    val entries: List<VaultEntry>,
    val skippedRows: Int,
    val truncated: Boolean = false
)

/**
 * Original RFC 4180 CSV parser & importer supporting common browser/password-manager exports
 * (Chrome, Edge, Brave, Firefox, Bitwarden, 1Password, LastPass, Apple Passwords, generic CSV).
 */
object CsvImporter {
    const val MAX_CSV_BYTES = 5 * 1024 * 1024
    const val MAX_IMPORT_ROWS = 5_000

    fun parseRows(csvText: String): List<List<String>> {
        require(csvText.length <= MAX_CSV_BYTES) { "CSV file is too large (max 5 MB)." }
        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        val text = csvText.removePrefix("\uFEFF")

        while (i < text.length) {
            val ch = text[i]
            when {
                inQuotes -> {
                    if (ch == '"') {
                        if (i + 1 < text.length && text[i + 1] == '"') {
                            field.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        field.append(ch)
                    }
                }
                ch == '"' -> inQuotes = true
                ch == ',' -> {
                    currentRow.add(field.toString())
                    field.setLength(0)
                }
                ch == '\r' -> Unit
                ch == '\n' -> {
                    currentRow.add(field.toString())
                    field.setLength(0)
                    if (currentRow.any { it.isNotBlank() }) {
                        rows.add(currentRow.toList())
                        currentRow.clear()
                        if (rows.size > MAX_IMPORT_ROWS + 1) break
                    } else {
                        currentRow.clear()
                    }
                }
                else -> field.append(ch)
            }
            i++
        }
        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            if (currentRow.any { it.isNotBlank() }) rows.add(currentRow.toList())
        }
        return rows
    }

    fun importEntries(csvText: String): CsvImportResult {
        val rows = parseRows(csvText)
        if (rows.size < 2) return CsvImportResult(emptyList(), 0, truncated = false)
        val headers = rows.first().map { it.trim().lowercase() }

        fun findCol(vararg candidates: String): Int {
            for (c in candidates) {
                val exact = headers.indexOfFirst { it == c }
                if (exact >= 0) return exact
            }
            return headers.indexOfFirst { h -> candidates.any { c -> h.contains(c) } }
        }

        val titleIdx = findCol("name", "title", "login_name")
        val urlIdx = findCol("login_uri", "url", "website", "uri", "hostname")
        val userIdx = findCol("login_username", "username", "user", "account")
        val emailIdx = findCol("email")
        val passIdx = findCol("login_password", "password")
        val notesIdx = findCol("notes", "note", "extra", "comment")
        val totpIdx = findCol("login_totp", "totp", "otpauth", "otp")

        val truncated = rows.size > MAX_IMPORT_ROWS + 1
        val dataRows = rows.drop(1).take(MAX_IMPORT_ROWS)

        if (passIdx < 0 && urlIdx < 0 && titleIdx < 0) {
            return CsvImportResult(emptyList(), dataRows.size, truncated = truncated)
        }

        val entries = mutableListOf<VaultEntry>()
        var skipped = 0
        for (row in dataRows) {
            fun col(idx: Int): String = if (idx in row.indices) row[idx].trim() else ""
            val url = col(urlIdx)
            val username = col(userIdx)
            val email = col(emailIdx)
            val password = col(passIdx)
            val rawTitle = col(titleIdx).ifBlank {
                url.removePrefix("https://").removePrefix("http://").substringBefore('/').ifBlank { "Imported Login" }
            }
            if (password.isBlank() && username.isBlank() && url.isBlank()) {
                skipped++
                continue
            }
            val rawTotp = col(totpIdx)
            val parsedTotp = when {
                rawTotp.startsWith("otpauth://", ignoreCase = true) -> TotpEngine.parseOtpAuthUri(rawTotp)
                rawTotp.isNotBlank() && rawTotp.length <= 256 -> runCatching {
                    val clean = rawTotp.uppercase().replace(" ", "")
                    val decoded = TotpEngine.decodeBase32(clean)
                    if (decoded.size >= 10) com.vaultx.app.authenticator.TotpConfig(secretBase32 = clean) else null
                }.getOrNull()
                else -> null
            }

            entries += VaultEntry(
                type = VaultEntryType.LOGIN,
                title = rawTitle.take(100),
                category = inferCategory(rawTitle, url),
                url = url.take(300),
                username = username.take(150),
                email = email.take(150),
                password = password.take(MAX_PASSWORD_LENGTH),
                totpSecret = parsedTotp?.secretBase32 ?: "",
                totpDigits = parsedTotp?.digits ?: 6,
                totpPeriod = parsedTotp?.periodSeconds ?: 30,
                totpAlgorithm = parsedTotp?.algorithm?.label ?: "SHA1",
                notes = col(notesIdx).take(1000)
            )
        }
        return CsvImportResult(entries, skipped, truncated = truncated)
    }

    const val MAX_PASSWORD_LENGTH = 1024

    private fun inferCategory(title: String, url: String): String {
        val hay = "$title $url".lowercase()
        return when {
            listOf("mail", "gmail", "outlook", "yahoo", "proton").any { it in hay } -> LoginCategories.EMAIL
            listOf("amazon", "flipkart", "myntra", "shop", "store", "ebay").any { it in hay } -> LoginCategories.SHOPPING
            listOf("instagram", "facebook", "twitter", "x.com", "linkedin", "reddit", "discord", "snapchat").any { it in hay } -> LoginCategories.SOCIAL
            listOf("pay", "bank", "stripe", "paypal", "zerodha", "groww", "broker", "finance").any { it in hay } -> LoginCategories.FINANCE
            listOf("slack", "jira", "github", "gitlab", "notion", "microsoft", "office", "zoom").any { it in hay } -> LoginCategories.WORK
            else -> LoginCategories.OTHER
        }
    }
}
