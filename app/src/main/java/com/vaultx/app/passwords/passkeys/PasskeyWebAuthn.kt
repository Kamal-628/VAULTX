package com.vaultx.app.passwords.passkeys

import com.vaultx.app.passwords.PublicSuffixRules
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.util.Base64
import java.util.Locale

/**
 * Pure-Kotlin WebAuthn Level 3 / FIDO2 / CTAP2 helper (zero Android framework dependency).
 *
 * Implements:
 * - RFC 8949 canonical CBOR encoding
 * - COSE_Key encoding for ES256 (ECDSA P-256 / secp256r1, alg = -7)
 * - `authenticatorData` with honest device-bound flags (`UP=1, UV=1, BE=0, BS=0`)
 * - `attestationObject` (`fmt: "none"`, `attStmt: {}`)
 * - `clientDataJSON` & Android APK key-hash origin formatting
 * - Strict RP ID & origin validation
 * - `RegistrationResponseJSON` / `AuthenticationResponseJSON` serialization
 */
object PasskeyWebAuthn {
    // Deterministic 16-byte AAGUID identifying VAULTX Android Device-Bound Passkeys
    val VAULTX_AAGUID: ByteArray = byteArrayOf(
        0x76, 0x61, 0x75, 0x6c, 0x74, 0x78, 0x2d, 0x70,
        0x61, 0x73, 0x73, 0x6b, 0x65, 0x79, 0x00, 0x01
    )

    const val FLAG_USER_PRESENT = 0x01
    const val FLAG_USER_VERIFIED = 0x04
    const val FLAG_ATTESTED_CREDENTIAL_DATA = 0x40
    // Intentionally 0: Android Keystore keys are device-bound and non-exportable.
    const val FLAG_BACKUP_ELIGIBLE = 0x08
    const val FLAG_BACKUP_STATE = 0x10

    private val random = SecureRandom()

    fun generateCredentialId(byteLength: Int = 32): ByteArray {
        require(byteLength in 16..64) { "Credential ID length must be 16..64 bytes." }
        return ByteArray(byteLength).also { random.nextBytes(it) }
    }

    fun b64UrlEncode(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun b64UrlDecode(value: String): ByteArray =
        Base64.getUrlDecoder().decode(value.trim())

    fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    /** Formats a native Android app's WebAuthn origin per FIDO / Credential Manager spec. */
    fun computeAndroidOrigin(signingCertDer: ByteArray): String =
        "android:apk-key-hash:${b64UrlEncode(sha256(signingCertDer))}"

    /**
     * Validates RP ID format and (when provided) checks that the origin belongs to that RP ID.
     * - RP ID must be a valid multi-label domain (not a bare TLD or known public suffix).
     * - Native Android origins (`android:apk-key-hash:...`) must contain a canonical unpadded
     *   Base64URL-encoded SHA-256 digest (exact 43 chars / 32 decoded bytes); caller-to-record origin
     *   binding is enforced separately in [filterUsableForRp] and [isExcluded].
     * - Web origins must parse cleanly as canonical `https://host[:port]` URIs with no userinfo,
     *   no path, no query, no fragment, no trailing dot on host, valid ASCII/IDN DNS labels,
     *   and match `rpId` (normalized to lowercase Punycode) exactly or as a dot-bounded subdomain.
     */
    fun validateRpIdAndOrigin(rpId: String, origin: String?): Boolean {
        val cleanRp = normalizeRpId(rpId)
        if (!PublicSuffixRules.isRegistrableOrSubdomain(cleanRp)) return false
        if (origin.isNullOrBlank()) return false

        if (origin.startsWith("android:apk-key-hash:")) {
            val hashPart = origin.removePrefix("android:apk-key-hash:")
            if (hashPart.length != 43 || hashPart.contains('=') || hashPart.any(Char::isWhitespace)) return false
            val decoded = runCatching { b64UrlDecode(hashPart) }.getOrNull() ?: return false
            if (decoded.size != 32) return false
            // Reject non-canonical unused trailing bits in the final Base64URL character
            return b64UrlEncode(decoded) == hashPart
        }

        if (!origin.startsWith("https://", ignoreCase = true)) return false
        if (origin.contains('\\') || origin.any(Char::isWhitespace)) return false

        val afterScheme = origin.substring(8)
        if (afterScheme.isEmpty() || afterScheme.contains('@')) return false
        if (afterScheme.contains('/') || afterScheme.contains('?') || afterScheme.contains('#')) return false

        // Split host[:port] cleanly so raw Unicode IDN origins normalize before URI parsing
        val (rawHost, portPart) = if (afterScheme.contains(':')) {
            val idx = afterScheme.indexOf(':')
            val p = afterScheme.substring(idx + 1)
            if (p.isEmpty() || !p.all(Char::isDigit)) return false
            val portNum = p.toIntOrNull() ?: return false
            if (portNum !in 1..65535) return false
            afterScheme.substring(0, idx) to ":$portNum"
        } else {
            afterScheme to ""
        }
        if (rawHost.isEmpty() || rawHost.endsWith('.')) return false
        val asciiHost = PublicSuffixRules.normalizeToAsciiHost(rawHost) ?: return false

        val canonicalOrigin = "https://$asciiHost$portPart"
        val uri = runCatching { URI(canonicalOrigin) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (uri.rawUserInfo != null) return false
        if (!uri.rawPath.isNullOrEmpty() || uri.rawQuery != null || uri.rawFragment != null) return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        if (!PublicSuffixRules.isValidDomainHost(host)) return false
        return host == cleanRp || host.endsWith(".$cleanRp")
    }

    fun normalizeRpId(raw: String): String {
        val trimmed = raw.trim().trimEnd('.')
        return PublicSuffixRules.normalizeToAsciiHost(trimmed)
            ?: trimmed.lowercase(Locale.ROOT)
    }

    fun isValidChallenge(challengeB64Url: String): Boolean =
        challengeB64Url.isNotBlank() && runCatching { b64UrlDecode(challengeB64Url).size >= 16 }.getOrDefault(false)

    fun parseCreateOptions(requestJson: String): CreatePasskeyOptions {
        val obj = JSONObject(requestJson)
        val rpObj = obj.getJSONObject("rp")
        val userObj = obj.getJSONObject("user")
        val challenge = obj.getString("challenge").trim()
        require(isValidChallenge(challenge)) { "WebAuthn challenge must be at least 16 random bytes (Base64URL)." }
        val rpId = normalizeRpId(rpObj.optString("id").ifBlank { error("Missing rp.id") })
        val rpName = rpObj.optString("name").ifBlank { rpId }

        val algs = mutableListOf<Int>()
        val paramsArr = obj.optJSONArray("pubKeyCredParams") ?: JSONArray()
        for (i in 0 until paramsArr.length()) {
            val p = paramsArr.optJSONObject(i) ?: continue
            if (p.optString("type", "public-key") == "public-key" && p.has("alg")) {
                algs += p.getInt("alg")
            }
        }

        val excludes = mutableSetOf<String>()
        val exclArr = obj.optJSONArray("excludeCredentials") ?: JSONArray()
        for (i in 0 until exclArr.length()) {
            val c = exclArr.optJSONObject(i) ?: continue
            c.optString("id").takeIf { it.isNotBlank() }?.let { excludes += it }
        }

        val authSel = obj.optJSONObject("authenticatorSelection")
        val requireResident = authSel?.optBoolean("requireResidentKey", false) == true ||
            authSel?.optString("residentKey") in setOf("required", "preferred")

        return CreatePasskeyOptions(
            rpId = rpId,
            rpName = rpName,
            userIdB64Url = userObj.getString("id"),
            userName = userObj.optString("name"),
            userDisplayName = userObj.optString("displayName").ifBlank { userObj.optString("name") },
            challengeB64Url = challenge,
            pubKeyCredAlgorithms = algs,
            excludeCredentialIds = excludes,
            requireResidentKey = requireResident
        )
    }

    fun parseGetOptions(requestJson: String): GetPasskeyOptions {
        val obj = JSONObject(requestJson)
        val rpId = normalizeRpId(obj.optString("rpId").ifBlank { error("Missing rpId") })
        val challenge = obj.getString("challenge").trim()
        require(isValidChallenge(challenge)) { "WebAuthn challenge must be at least 16 random bytes (Base64URL)." }

        val allows = mutableSetOf<String>()
        val allowArr = obj.optJSONArray("allowCredentials") ?: JSONArray()
        for (i in 0 until allowArr.length()) {
            val c = allowArr.optJSONObject(i) ?: continue
            c.optString("id").takeIf { it.isNotBlank() }?.let { allows += it }
        }
        return GetPasskeyOptions(
            rpId = rpId,
            challengeB64Url = challenge,
            allowCredentialIds = allows,
            userVerification = obj.optString("userVerification", "preferred")
        )
    }

    /** Per WebAuthn Level 3, empty `pubKeyCredParams` permits ES256; otherwise `-7` must appear. */
    fun supportsEs256(pubKeyCredAlgorithms: List<Int>): Boolean =
        pubKeyCredAlgorithms.isEmpty() || PasskeyRecord.COSE_ALG_ES256 in pubKeyCredAlgorithms

    /**
     * Checks `excludeCredentials` scoped strictly to matching `(rpId, callerOrigin)` so an
     * unrelated app cannot probe whether a passkey exists for another app's origin.
     */
    fun isExcluded(
        existingRecords: List<PasskeyRecord>,
        rpId: String,
        excludeIds: Set<String>,
        callerOrigin: String?
    ): Boolean {
        if (excludeIds.isEmpty() || callerOrigin.isNullOrBlank()) return false
        val normRp = normalizeRpId(rpId)
        return existingRecords.any { rec ->
            !rec.isDeleted &&
                rec.origin.isNotBlank() &&
                rec.origin == callerOrigin &&
                normalizeRpId(rec.rpId) == normRp &&
                rec.credentialIdB64Url in excludeIds
        }
    }

    /**
     * Returns only usable device-bound passkeys strictly bound to BOTH [rpId] AND [callerOrigin].
     * Records with missing/blank origin or mismatched caller origin fail closed.
     */
    fun filterUsableForRp(
        records: List<PasskeyRecord>,
        rpId: String,
        allowIds: Set<String>,
        callerOrigin: String?
    ): List<PasskeyRecord> {
        if (callerOrigin.isNullOrBlank()) return emptyList()
        val normRp = normalizeRpId(rpId)
        return records.filter { rec ->
            rec.isUsableOnDevice &&
                rec.origin.isNotBlank() &&
                rec.origin == callerOrigin &&
                normalizeRpId(rec.rpId) == normRp &&
                (allowIds.isEmpty() || rec.credentialIdB64Url in allowIds)
        }.sortedByDescending { it.lastUsedAt.coerceAtLeast(it.createdAt) }
    }

    /** Converts a BigInteger EC coordinate into an exact unsigned 32-byte big-endian array. */
    fun normalizeCoordinate32(value: BigInteger): ByteArray {
        val raw = value.toByteArray()
        return when {
            raw.size == 32 -> raw
            raw.size == 33 && raw[0] == 0.toByte() -> raw.copyOfRange(1, 33)
            raw.size < 32 -> ByteArray(32).also { out ->
                System.arraycopy(raw, 0, out, 32 - raw.size, raw.size)
            }
            else -> throw IllegalArgumentException("EC P-256 coordinate exceeds 32 bytes.")
        }
    }

    /**
     * Canonical COSE_Key map for EC2 / P-256 / ES256:
     * `{ 1: 2, 3: -7, -1: 1, -2: x(32), -3: y(32) }`
     */
    fun encodeCoseEs256Key(publicKey: ECPublicKey): ByteArray {
        val x = normalizeCoordinate32(publicKey.w.affineX)
        val y = normalizeCoordinate32(publicKey.w.affineY)
        return CborEncoder.encodeMapOrdered(
            listOf(
                CborEncoder.encodeInt(1) to CborEncoder.encodeInt(2),   // kty: EC2
                CborEncoder.encodeInt(3) to CborEncoder.encodeInt(-7),  // alg: ES256
                CborEncoder.encodeInt(-1) to CborEncoder.encodeInt(1),  // crv: P-256
                CborEncoder.encodeInt(-2) to CborEncoder.encodeBytes(x),
                CborEncoder.encodeInt(-3) to CborEncoder.encodeBytes(y)
            )
        )
    }

    /**
     * Builds WebAuthn `authenticatorData`.
     * Sets `BE=0, BS=0` honestly because Android Keystore EC keys are device-bound.
     */
    fun buildAuthenticatorData(
        rpId: String,
        userPresent: Boolean = true,
        userVerified: Boolean = true,
        signCount: Long = 0L,
        credentialId: ByteArray? = null,
        cosePublicKey: ByteArray? = null
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(sha256(normalizeRpId(rpId).toByteArray(Charsets.UTF_8)))
        var flags = 0
        if (userPresent) flags = flags or FLAG_USER_PRESENT
        if (userVerified) flags = flags or FLAG_USER_VERIFIED
        val hasAttestedData = credentialId != null && cosePublicKey != null
        if (hasAttestedData) flags = flags or FLAG_ATTESTED_CREDENTIAL_DATA
        out.write(flags)

        val count = signCount.coerceIn(0L, 0xFFFFFFFFL)
        out.write(((count ushr 24) and 0xFF).toInt())
        out.write(((count ushr 16) and 0xFF).toInt())
        out.write(((count ushr 8) and 0xFF).toInt())
        out.write((count and 0xFF).toInt())

        if (hasAttestedData) {
            out.write(VAULTX_AAGUID)
            val idLen = credentialId!!.size
            require(idLen in 1..0xFFFF) { "Invalid credential ID length." }
            out.write((idLen ushr 8) and 0xFF)
            out.write(idLen and 0xFF)
            out.write(credentialId)
            out.write(cosePublicKey!!)
        }
        return out.toByteArray()
    }

    /** Canonical CBOR attestation object `{ "fmt": "none", "attStmt": {}, "authData": authData }`. */
    fun buildAttestationObjectNone(authData: ByteArray): ByteArray =
        CborEncoder.encodeMapOrdered(
            listOf(
                CborEncoder.encodeText("fmt") to CborEncoder.encodeText("none"),
                CborEncoder.encodeText("attStmt") to CborEncoder.encodeEmptyMap(),
                CborEncoder.encodeText("authData") to CborEncoder.encodeBytes(authData)
            )
        )

    fun buildClientDataJson(
        type: String,
        challengeB64Url: String,
        origin: String,
        androidPackageName: String? = null
    ): ByteArray {
        val obj = JSONObject()
            .put("type", type)
            .put("challenge", challengeB64Url)
            .put("origin", origin)
            .put("crossOrigin", false)
        if (!androidPackageName.isNullOrBlank()) {
            obj.put("androidPackageName", androidPackageName)
        }
        return obj.toString().toByteArray(Charsets.UTF_8)
    }

    fun buildRegistrationResponseJson(
        credentialId: ByteArray,
        clientDataJson: ByteArray,
        attestationObject: ByteArray,
        authenticatorData: ByteArray,
        publicKeySpkiDer: ByteArray
    ): String {
        val id = b64UrlEncode(credentialId)
        val response = JSONObject()
            .put("clientDataJSON", b64UrlEncode(clientDataJson))
            .put("attestationObject", b64UrlEncode(attestationObject))
            .put("authenticatorData", b64UrlEncode(authenticatorData))
            .put("publicKeyAlgorithm", PasskeyRecord.COSE_ALG_ES256)
            .put("publicKey", b64UrlEncode(publicKeySpkiDer))
            .put("transports", JSONArray().put("internal"))

        return JSONObject()
            .put("id", id)
            .put("rawId", id)
            .put("type", "public-key")
            .put("authenticatorAttachment", "platform")
            .put("response", response)
            .put("clientExtensionResults", JSONObject())
            .toString()
    }

    fun buildAuthenticationResponseJson(
        credentialId: ByteArray,
        clientDataJson: ByteArray,
        authenticatorData: ByteArray,
        signatureDer: ByteArray,
        userIdB64Url: String?
    ): String {
        val id = b64UrlEncode(credentialId)
        val response = JSONObject()
            .put("clientDataJSON", b64UrlEncode(clientDataJson))
            .put("authenticatorData", b64UrlEncode(authenticatorData))
            .put("signature", b64UrlEncode(signatureDer))
        if (!userIdB64Url.isNullOrBlank()) {
            response.put("userHandle", userIdB64Url)
        }
        return JSONObject()
            .put("id", id)
            .put("rawId", id)
            .put("type", "public-key")
            .put("authenticatorAttachment", "platform")
            .put("response", response)
            .put("clientExtensionResults", JSONObject())
            .toString()
    }
}

/** Minimal RFC 8949 canonical CBOR encoder used for WebAuthn COSE_Key and attestationObject. */
object CborEncoder {
    fun encodeInt(value: Long): ByteArray =
        if (value >= 0) encodeTypeAndLength(0, value)
        else encodeTypeAndLength(1, -1L - value)

    fun encodeBytes(bytes: ByteArray): ByteArray =
        encodeTypeAndLength(2, bytes.size.toLong()) + bytes

    fun encodeText(text: String): ByteArray {
        val utf8 = text.toByteArray(Charsets.UTF_8)
        return encodeTypeAndLength(3, utf8.size.toLong()) + utf8
    }

    fun encodeEmptyMap(): ByteArray = encodeTypeAndLength(5, 0)

    /** Encodes a CBOR map using canonical RFC 8949/CTAP2 key ordering (length first, then unsigned bytes). */
    fun encodeMapOrdered(entries: List<Pair<ByteArray, ByteArray>>): ByteArray {
        val sorted = entries.sortedWith { a, b -> compareCborKeys(a.first, b.first) }
        val out = ByteArrayOutputStream()
        out.write(encodeTypeAndLength(5, sorted.size.toLong()))
        sorted.forEach { (k, v) ->
            out.write(k)
            out.write(v)
        }
        return out.toByteArray()
    }

    private fun compareCborKeys(a: ByteArray, b: ByteArray): Int {
        if (a.size != b.size) return a.size - b.size
        for (i in a.indices) {
            val ai = a[i].toInt() and 0xFF
            val bi = b[i].toInt() and 0xFF
            if (ai != bi) return ai - bi
        }
        return 0
    }

    private fun encodeTypeAndLength(majorType: Int, value: Long): ByteArray {
        val prefix = majorType shl 5
        return when {
            value < 24 -> byteArrayOf((prefix or value.toInt()).toByte())
            value <= 0xFF -> byteArrayOf((prefix or 24).toByte(), value.toByte())
            value <= 0xFFFF -> byteArrayOf(
                (prefix or 25).toByte(),
                ((value ushr 8) and 0xFF).toByte(),
                (value and 0xFF).toByte()
            )
            value <= 0xFFFFFFFFL -> byteArrayOf(
                (prefix or 26).toByte(),
                ((value ushr 24) and 0xFF).toByte(),
                ((value ushr 16) and 0xFF).toByte(),
                ((value ushr 8) and 0xFF).toByte(),
                (value and 0xFF).toByte()
            )
            else -> byteArrayOf(
                (prefix or 27).toByte(),
                ((value ushr 56) and 0xFF).toByte(),
                ((value ushr 48) and 0xFF).toByte(),
                ((value ushr 40) and 0xFF).toByte(),
                ((value ushr 32) and 0xFF).toByte(),
                ((value ushr 24) and 0xFF).toByte(),
                ((value ushr 16) and 0xFF).toByte(),
                ((value ushr 8) and 0xFF).toByte(),
                (value and 0xFF).toByte()
            )
        }
    }
}
