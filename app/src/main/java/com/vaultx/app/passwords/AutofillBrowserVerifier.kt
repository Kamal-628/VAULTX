package com.vaultx.app.passwords

import android.content.Context
import java.io.InputStream
import java.net.IDN
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

enum class PublicSuffixSection {
    ICANN,
    PRIVATE,
    DEFAULT
}

data class PublicSuffixMatch(
    val publicSuffix: String,
    val registrableDomain: String?,
    val section: PublicSuffixSection,
    val matchedRule: String,
    val isException: Boolean
)

/**
 * Genuine Mozilla Public Suffix List (PSL) matcher backed by the official offline asset
 * `app/src/main/assets/public_suffix_list.dat`.
 *
 * Official asset metadata:
 * - Source: https://publicsuffix.org/list/public_suffix_list.dat (MPL-2.0)
 * - Version: 2026-12-23_14-22-00_UTC
 * - Commit: fb7b2f6c14cfb03225337305b59adbc9a0fadc1e
 * - SHA-256: 1e517643606d13f3eff2f0b10e76e2617a257784f0737cd1e75e11134b6b52c7
 *
 * Implements the formal PSL algorithm:
 * - Tracks ICANN and PRIVATE sections separately.
 * - Normalizes domains and rules to lowercase ASCII Punycode via [IDN.toASCII].
 * - Supports exact rules, wildcard rules (`*.`), exception rules (`!`), and default `*` rule.
 * - Fails closed when not loaded (never allows unverified suffixes).
 */
object PublicSuffixRules {
    const val ASSET_NAME = "public_suffix_list.dat"
    const val SOURCE_URL = "https://publicsuffix.org/list/public_suffix_list.dat"
    const val BUNDLED_VERSION = "2026-12-23_14-22-00_UTC"
    const val BUNDLED_COMMIT = "fb7b2f6c14cfb03225337305b59adbc9a0fadc1e"
    const val BUNDLED_SHA256 = "1e517643606d13f3eff2f0b10e76e2617a257784f0737cd1e75e11134b6b52c7"

    private const val BEGIN_ICANN = "// ===BEGIN ICANN DOMAINS==="
    private const val END_ICANN = "// ===END ICANN DOMAINS==="
    private const val BEGIN_PRIVATE = "// ===BEGIN PRIVATE DOMAINS==="
    private const val END_PRIVATE = "// ===END PRIVATE DOMAINS==="

    private val LABEL_REGEX = Regex("^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$")

    class CompiledList internal constructor(
        private val exactRules: Map<String, PublicSuffixSection>,
        private val wildcardRules: Map<String, PublicSuffixSection>,
        private val exceptionRules: Map<String, PublicSuffixSection>,
        val version: String?,
        val commit: String?
    ) {
        val icannRuleCount: Int =
            exactRules.values.count { it == PublicSuffixSection.ICANN } +
                wildcardRules.values.count { it == PublicSuffixSection.ICANN } +
                exceptionRules.values.count { it == PublicSuffixSection.ICANN }

        val privateRuleCount: Int =
            exactRules.values.count { it == PublicSuffixSection.PRIVATE } +
                wildcardRules.values.count { it == PublicSuffixSection.PRIVATE } +
                exceptionRules.values.count { it == PublicSuffixSection.PRIVATE }

        val totalRuleCount: Int = exactRules.size + wildcardRules.size + exceptionRules.size

        fun match(hostRaw: String): PublicSuffixMatch? {
            val host = normalizeToAsciiHost(hostRaw) ?: return null
            val labels = host.split('.')
            if (labels.isEmpty()) return null

            // 1. Exception rules take highest priority; longest matching exception wins.
            for (i in labels.indices) {
                val candidate = labels.subList(i, labels.size).joinToString(".")
                val section = exceptionRules[candidate]
                if (section != null) {
                    val suffixCount = (labels.size - i - 1).coerceAtLeast(1)
                    val suffix = labels.takeLast(suffixCount).joinToString(".")
                    val registrable = if (labels.size > suffixCount) {
                        labels.takeLast(suffixCount + 1).joinToString(".")
                    } else null
                    return PublicSuffixMatch(
                        publicSuffix = suffix,
                        registrableDomain = registrable,
                        section = section,
                        matchedRule = "!$candidate",
                        isException = true
                    )
                }
            }

            // 2. Longest matching exact or wildcard rule (scanning left-to-right checks longest first).
            for (i in labels.indices) {
                val exactCandidate = labels.subList(i, labels.size).joinToString(".")
                val exactSection = exactRules[exactCandidate]
                if (exactSection != null) {
                    val suffixCount = labels.size - i
                    val registrable = if (labels.size > suffixCount) {
                        labels.takeLast(suffixCount + 1).joinToString(".")
                    } else null
                    return PublicSuffixMatch(
                        publicSuffix = exactCandidate,
                        registrableDomain = registrable,
                        section = exactSection,
                        matchedRule = exactCandidate,
                        isException = false
                    )
                }
                if (i < labels.lastIndex) {
                    val wildTail = labels.subList(i + 1, labels.size).joinToString(".")
                    val wildSection = wildcardRules[wildTail]
                    if (wildSection != null) {
                        val suffixCount = labels.size - i
                        val registrable = if (labels.size > suffixCount) {
                            labels.takeLast(suffixCount + 1).joinToString(".")
                        } else null
                        return PublicSuffixMatch(
                            publicSuffix = exactCandidate,
                            registrableDomain = registrable,
                            section = wildSection,
                            matchedRule = "*.$wildTail",
                            isException = false
                        )
                    }
                }
            }

            // 3. Default prevailing rule per formal PSL spec is "*" (single rightmost label).
            val suffix = labels.last()
            val registrable = if (labels.size > 1) labels.takeLast(2).joinToString(".") else null
            return PublicSuffixMatch(
                publicSuffix = suffix,
                registrableDomain = registrable,
                section = PublicSuffixSection.DEFAULT,
                matchedRule = "*",
                isException = false
            )
        }
    }

    @Volatile
    private var compiled: CompiledList? = null

    fun isLoaded(): Boolean = compiled != null

    /** Loads the bundled official PSL asset once per process. Idempotent and thread-safe. */
    @Synchronized
    fun ensureLoaded(context: Context) {
        if (compiled != null) return
        context.applicationContext.assets.open(ASSET_NAME).use { stream ->
            compiled = parse(stream)
        }
    }

    /** Loads a PSL stream explicitly (used by unit tests and verification harnesses). */
    @Synchronized
    fun loadFromStream(input: InputStream): CompiledList =
        parse(input).also { compiled = it }

    /** Clears the loaded list (used strictly by tests verifying fail-closed behavior). */
    @Synchronized
    internal fun resetForTesting() {
        compiled = null
    }

    /** Parses an official UTF-8 `public_suffix_list.dat` stream. */
    fun parse(input: InputStream): CompiledList {
        val exact = HashMap<String, PublicSuffixSection>(12_000)
        val wildcards = HashMap<String, PublicSuffixSection>(512)
        val exceptions = HashMap<String, PublicSuffixSection>(32)
        var section: PublicSuffixSection? = null
        var version: String? = null
        var commit: String? = null

        input.bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.forEach { rawLine ->
                val trimmed = rawLine.trim()
                if (trimmed.isEmpty()) return@forEach
                if (trimmed.startsWith("// VERSION:")) {
                    version = trimmed.removePrefix("// VERSION:").trim()
                    return@forEach
                }
                if (trimmed.startsWith("// COMMIT:")) {
                    commit = trimmed.removePrefix("// COMMIT:").trim()
                    return@forEach
                }
                when (trimmed) {
                    BEGIN_ICANN -> {
                        section = PublicSuffixSection.ICANN
                        return@forEach
                    }
                    END_ICANN -> {
                        section = null
                        return@forEach
                    }
                    BEGIN_PRIVATE -> {
                        section = PublicSuffixSection.PRIVATE
                        return@forEach
                    }
                    END_PRIVATE -> {
                        section = null
                        return@forEach
                    }
                }
                val activeSection = section ?: return@forEach
                if (trimmed.startsWith("//")) return@forEach
                val token = trimmed.substringBefore(' ').substringBefore('\t').trim()
                if (token.isEmpty()) return@forEach

                when {
                    token.startsWith("!") -> {
                        val rule = normalizeRuleToAscii(token.substring(1)) ?: return@forEach
                        exceptions[rule] = activeSection
                    }
                    token.startsWith("*.") -> {
                        val rule = normalizeRuleToAscii(token.substring(2)) ?: return@forEach
                        wildcards[rule] = activeSection
                    }
                    else -> {
                        val rule = normalizeRuleToAscii(token) ?: return@forEach
                        exact[rule] = activeSection
                    }
                }
            }
        }

        check(exact.isNotEmpty()) { "Public Suffix List asset contained no rules." }
        return CompiledList(
            exactRules = exact,
            wildcardRules = wildcards,
            exceptionRules = exceptions,
            version = version,
            commit = commit
        )
    }

    /** Converts a Unicode or ASCII domain/rule into lowercase Punycode ASCII DNS labels. */
    fun normalizeToAsciiHost(hostRaw: String): String? {
        val cleaned = hostRaw.trim().trimEnd('.')
        if (cleaned.isEmpty() || cleaned.any(Char::isWhitespace)) return null
        if (cleaned.contains("://") || cleaned.contains('/') || cleaned.contains('?') ||
            cleaned.contains('#') || cleaned.contains('@') || cleaned.contains('\\')
        ) {
            return null
        }
        val ascii = runCatching {
            IDN.toASCII(cleaned, IDN.USE_STD3_ASCII_RULES)
        }.getOrNull()?.lowercase(Locale.ROOT)?.trimEnd('.') ?: return null
        if (!isValidAsciiDomainHost(ascii)) return null
        return ascii
    }

    private fun normalizeRuleToAscii(ruleRaw: String): String? {
        val cleaned = ruleRaw.trim().trimEnd('.')
        if (cleaned.isEmpty()) return null
        val ascii = runCatching {
            IDN.toASCII(cleaned, IDN.USE_STD3_ASCII_RULES)
        }.getOrNull()?.lowercase(Locale.ROOT)?.trimEnd('.') ?: return null
        if (ascii.isEmpty() || ascii.startsWith('.') || ascii.contains("..")) return null
        return ascii
    }

    /** Returns true if [hostRaw] is syntactically valid DNS hostname labels (ASCII/Punycode, non-IPv4). */
    fun isValidDomainHost(hostRaw: String): Boolean = normalizeToAsciiHost(hostRaw) != null

    private fun isValidAsciiDomainHost(host: String): Boolean {
        if (host.isEmpty() || host.length > 253) return false
        if (host.startsWith('.') || host.endsWith('.') || host.contains("..")) return false
        val labels = host.split('.')
        if (labels.any { it.isEmpty() || !LABEL_REGEX.matches(it) }) return false
        // Reject IPv4 literals (last label all digits) for domain suffix logic
        if (labels.last().all { it.isDigit() }) return false
        return true
    }

    /** Returns the PSL match details for [hostRaw], or `null` if invalid or PSL is not loaded. */
    fun match(hostRaw: String): PublicSuffixMatch? = compiled?.match(hostRaw)

    /**
     * Returns true if [hostRaw] IS a public suffix (or invalid, or PSL is unloaded — fail-closed).
     */
    fun isPublicSuffix(hostRaw: String): Boolean {
        val result = match(hostRaw) ?: return true
        return result.registrableDomain == null
    }

    /**
     * Returns true ONLY if the official PSL is loaded and [hostRaw] is a valid domain
     * containing at least one label above its prevailing public suffix (ICANN, PRIVATE, or default `*`).
     */
    fun isRegistrableOrSubdomain(hostRaw: String): Boolean {
        val result = match(hostRaw) ?: return false
        return result.registrableDomain != null
    }
}

/**
 * Verifies whether an Autofill caller is an independently verified official browser
 * authorized to supply `ViewNode.webDomain`.
 *
 * SECURITY INVARIANT (fail-closed):
 * - Never trust `packageName` alone without verifying its APK signing certificate SHA-256.
 * - Never guess or embed unverified certificate fingerprints.
 * - [VERIFIED_BROWSERS] is intentionally EMPTY until official vendor signing certificates
 *   are independently verified (e.g., via `apksigner verify --print-certs <official.apk>`)
 *   and explicitly approved for pinning.
 * - While empty, all callers fail closed to exact Android package-name matching (`isWebDomain = false`),
 *   blocking embedded WebView / malicious-app `webDomain` spoofing completely.
 */
object AutofillBrowserVerifier {

    /**
     * Map of `packageName -> Set<lowercase 64-char SHA-256 hex of verified APK signing cert>`.
     * Intentionally empty until fingerprints are independently verified and approved.
     */
    val VERIFIED_BROWSERS: Map<String, Set<String>> = emptyMap()

    fun sha256Hex(certDer: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(certDer).joinToString("") { "%02x".format(it) }

    fun isVerifiedBrowser(
        packageName: String?,
        signingCertSha256Hexes: Collection<String>,
        allowlist: Map<String, Set<String>> = VERIFIED_BROWSERS
    ): Boolean {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isEmpty() || signingCertSha256Hexes.isEmpty()) return false
        val expected = allowlist[pkg] ?: return false
        if (expected.isEmpty()) return false
        val normalizedExpected = expected
            .map { it.trim().lowercase(Locale.ROOT).replace(":", "") }
            .filter { it.length == 64 }
            .toSet()
        if (normalizedExpected.isEmpty()) return false
        val normalizedActual = signingCertSha256Hexes
            .map { it.trim().lowercase(Locale.ROOT).replace(":", "") }
            .filter { it.length == 64 }
            .toSet()
        return normalizedActual.any { it in normalizedExpected }
    }

    /**
     * Strictly normalizes a `ViewNode.webDomain` value to lowercase ASCII Punycode for website matching.
     * Rejects schemes, paths, userinfo (`@`), backslashes, whitespace, invalid ports, and public suffixes.
     * Preserves `www.` when stripping it would collapse an exception domain (e.g. `www.ck`) into a public suffix.
     */
    fun normalizeWebDomain(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        if (value.contains("://") || value.contains('@') || value.contains('\\') || value.any(Char::isWhitespace)) {
            return null
        }
        if (value.contains('/') || value.contains('?') || value.contains('#')) return null
        val colonIdx = value.indexOf(':')
        val withoutPort = if (colonIdx >= 0) {
            if (value.indexOf(':', colonIdx + 1) >= 0) return null
            val portStr = value.substring(colonIdx + 1)
            val port = portStr.toIntOrNull()
            if (portStr.isEmpty() || !portStr.all(Char::isDigit) || port == null || port !in 1..65535) {
                return null
            }
            value.substring(0, colonIdx)
        } else {
            value
        }.trimEnd('.')
        val asciiHost = PublicSuffixRules.normalizeToAsciiHost(withoutPort) ?: return null
        val stripped = if (asciiHost.startsWith("www.")) {
            val candidate = asciiHost.removePrefix("www.")
            if (PublicSuffixRules.isRegistrableOrSubdomain(candidate)) candidate else asciiHost
        } else {
            asciiHost
        }
        val parsed = runCatching { URI("https://$stripped") }.getOrNull() ?: return null
        if (parsed.rawUserInfo != null) return null
        val parsedHost = parsed.host?.lowercase(Locale.ROOT) ?: return null
        if (!PublicSuffixRules.isRegistrableOrSubdomain(parsedHost)) return null
        return parsedHost
    }

    /**
     * Resolves whether the autofill lookup should use a verified `webDomain` or fall back
     * strictly to exact `callingPackage` matching.
     */
    fun resolveTarget(
        callingPackage: String?,
        signingCertSha256Hexes: Collection<String>,
        scopedWebDomain: String?,
        allowlist: Map<String, Set<String>> = VERIFIED_BROWSERS
    ): Pair<String, Boolean>? {
        val pkg = callingPackage?.trim().orEmpty()
        val normalizedDomain = normalizeWebDomain(scopedWebDomain)
        return if (normalizedDomain != null && isVerifiedBrowser(pkg, signingCertSha256Hexes, allowlist)) {
            normalizedDomain to true
        } else if (pkg.isNotEmpty()) {
            pkg to false
        } else {
            null
        }
    }
}
