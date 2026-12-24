package com.vaultx.passkeytester

import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.Locale

data class StoredTestCredential(
    val credentialIdB64Url: String,
    val rpId: String,
    val userName: String,
    val publicKeySpkiB64Url: String,
    val origin: String = "",
    val lastSignCount: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)

data class VerificationCheck(
    val label: String,
    val passed: Boolean,
    val detail: String
)

data class VerificationResult(
    val passed: Boolean,
    val summary: String,
    val checks: List<VerificationCheck>,
    val credential: StoredTestCredential? = null,
    val updatedSignCount: Long? = null,
    val rawJson: String = ""
)

/**
 * Pure-Kotlin WebAuthn Level 3 local test Relying Party request builder and cryptographic verifier.
 *
 * Notice: No remote server or Digital Asset Links (`assetlinks.json`) verification happens here.
 * This verifies the cryptographic response returned by the selected Credential Provider locally.
 */
object WebAuthnVerifier {
    const val DEFAULT_TEST_RP_ID = "passkey-test.vaultx.local"
    const val DEFAULT_TEST_RP_NAME = "VAULTX Local Test RP"
    private val random = SecureRandom()

    fun generateChallengeB64Url(length: Int = 32): String {
        val bytes = ByteArray(length).also { random.nextBytes(it) }
        return b64UrlEncode(bytes)
    }

    fun b64UrlEncode(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun b64UrlDecode(value: String): ByteArray =
        Base64.getUrlDecoder().decode(value.trim())

    fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    fun computeAndroidOrigin(certDer: ByteArray): String =
        "android:apk-key-hash:${b64UrlEncode(sha256(certDer))}"

    fun normalizeRpId(raw: String): String =
        raw.trim().lowercase(Locale.ROOT).trimEnd('.')

    fun buildRegistrationRequestJson(
        rpId: String,
        rpName: String,
        userName: String,
        displayName: String,
        challengeB64Url: String,
        userIdB64Url: String = b64UrlEncode(sha256(userName.toByteArray(Charsets.UTF_8)).copyOf(16))
    ): String {
        val cleanRp = normalizeRpId(rpId)
        val rp = JSONObject().put("id", cleanRp).put("name", rpName.ifBlank { cleanRp })
        val user = JSONObject()
            .put("id", userIdB64Url)
            .put("name", userName.ifBlank { "tester@vaultx.local" })
            .put("displayName", displayName.ifBlank { userName.ifBlank { "Test User" } })
        val params = JSONArray().put(JSONObject().put("type", "public-key").put("alg", -7))
        val selection = JSONObject()
            .put("authenticatorAttachment", "platform")
            .put("residentKey", "required")
            .put("userVerification", "required")
        return JSONObject()
            .put("rp", rp)
            .put("user", user)
            .put("challenge", challengeB64Url)
            .put("pubKeyCredParams", params)
            .put("authenticatorSelection", selection)
            .put("timeout", 60000)
            .put("attestation", "none")
            .toString()
    }

    fun buildAuthenticationRequestJson(
        rpId: String,
        challengeB64Url: String,
        allowCredentialIdB64Url: String? = null
    ): String {
        val obj = JSONObject()
            .put("rpId", normalizeRpId(rpId))
            .put("challenge", challengeB64Url)
            .put("userVerification", "required")
            .put("timeout", 60000)
        if (!allowCredentialIdB64Url.isNullOrBlank()) {
            obj.put(
                "allowCredentials",
                JSONArray().put(
                    JSONObject()
                        .put("type", "public-key")
                        .put("id", allowCredentialIdB64Url)
                        .put("transports", JSONArray().put("internal"))
                )
            )
        }
        return obj.toString()
    }

    fun verifyRegistrationResponse(
        responseJson: String,
        expectedRpId: String,
        expectedChallengeB64Url: String,
        userName: String
    ): VerificationResult {
        val checks = mutableListOf<VerificationCheck>()
        return try {
            val cleanRp = normalizeRpId(expectedRpId)
            val root = JSONObject(responseJson)
            val id = root.getString("id")
            val rawId = root.optString("rawId")
            val type = root.getString("type")
            val attachment = root.optString("authenticatorAttachment", "unspecified")
            val resp = root.getJSONObject("response")

            checks += VerificationCheck("Credential type", type == "public-key", "type=$type")
            checks += VerificationCheck("id == rawId", id.isNotBlank() && id == rawId, if (id.length > 18) "${id.take(10)}…${id.takeLast(6)}" else id)

            val clientDataRaw = String(b64UrlDecode(resp.getString("clientDataJSON")), Charsets.UTF_8)
            val clientData = JSONObject(clientDataRaw)
            val clientType = clientData.optString("type")
            val clientChallenge = clientData.optString("challenge")
            val clientOrigin = clientData.optString("origin")

            checks += VerificationCheck("clientData type", clientType == "webauthn.create", clientType)
            checks += VerificationCheck("Challenge match", clientChallenge == expectedChallengeB64Url, if (clientChallenge == expectedChallengeB64Url) "Exact match" else "Mismatch!")
            checks += VerificationCheck("Origin present", clientOrigin.isNotBlank(), clientOrigin)

            val authData = b64UrlDecode(resp.getString("authenticatorData"))
            checks += VerificationCheck("authData length >= 55", authData.size >= 55, "${authData.size} bytes")

            val rpHashOk = authData.size >= 32 && authData.copyOfRange(0, 32).contentEquals(sha256(cleanRp.toByteArray(Charsets.UTF_8)))
            checks += VerificationCheck("rpIdHash == SHA-256($cleanRp)", rpHashOk, if (rpHashOk) "Valid" else "Mismatch!")

            val flags = if (authData.size >= 33) authData[32].toInt() and 0xFF else 0
            val up = (flags and 0x01) != 0
            val uv = (flags and 0x04) != 0
            val be = (flags and 0x08) != 0
            val bs = (flags and 0x10) != 0
            val at = (flags and 0x40) != 0
            checks += VerificationCheck("Flags (UP, UV, AT)", up && uv && at, "UP=$up UV=$uv AT=$at BE=$be BS=$bs")

            val signCount = if (authData.size >= 37) readUInt32Be(authData, 33) else -1L
            val aaguidHex = if (authData.size >= 53) authData.copyOfRange(37, 53).joinToString("") { "%02x".format(it) } else "missing"
            checks += VerificationCheck("Attachment & AAGUID", aaguidHex != "missing", "$attachment · aaguid=$aaguidHex")

            val pubKeyB64 = resp.optString("publicKey")
            val alg = resp.optInt("publicKeyAlgorithm", 0)
            val spkiValid = pubKeyB64.isNotBlank() && alg == -7 && runCatching {
                KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(b64UrlDecode(pubKeyB64)))
            }.isSuccess
            checks += VerificationCheck("Public key (ES256 / P-256)", spkiValid, "alg=$alg · SPKI=${if (spkiValid) "valid" else "invalid/missing"}")

            val hasAttObj = resp.optString("attestationObject").isNotBlank()
            checks += VerificationCheck("attestationObject present", hasAttObj, if (hasAttObj) "${b64UrlDecode(resp.getString("attestationObject")).size} bytes" else "missing")

            val allOk = checks.all { it.passed }
            val stored = if (allOk) {
                StoredTestCredential(
                    credentialIdB64Url = id,
                    rpId = cleanRp,
                    userName = userName,
                    publicKeySpkiB64Url = pubKeyB64,
                    origin = clientOrigin,
                    lastSignCount = signCount.coerceAtLeast(0L)
                )
            } else null

            VerificationResult(
                passed = allOk,
                summary = if (allOk) "Registration verified locally (ES256 public key saved)." else "Registration returned but failed one or more checks.",
                checks = checks,
                credential = stored,
                updatedSignCount = signCount.coerceAtLeast(0L),
                rawJson = responseJson
            )
        } catch (e: Exception) {
            checks += VerificationCheck("Parse registration JSON", false, e.message ?: "Parse error")
            VerificationResult(
                passed = false,
                summary = "Failed to verify registration: ${e.message}",
                checks = checks,
                rawJson = responseJson
            )
        }
    }

    fun verifyAuthenticationResponse(
        responseJson: String,
        expectedRpId: String,
        expectedChallengeB64Url: String,
        storedCredential: StoredTestCredential?
    ): VerificationResult {
        val checks = mutableListOf<VerificationCheck>()
        return try {
            val cleanRp = normalizeRpId(expectedRpId)
            val root = JSONObject(responseJson)
            val id = root.getString("id")
            val rawId = root.optString("rawId")
            val type = root.getString("type")
            val resp = root.getJSONObject("response")

            checks += VerificationCheck("Credential type", type == "public-key", "type=$type")
            checks += VerificationCheck("id == rawId", id.isNotBlank() && id == rawId, if (id.length > 18) "${id.take(10)}…${id.takeLast(6)}" else id)

            val clientDataBytes = b64UrlDecode(resp.getString("clientDataJSON"))
            val clientData = JSONObject(String(clientDataBytes, Charsets.UTF_8))
            val clientType = clientData.optString("type")
            val clientChallenge = clientData.optString("challenge")
            val clientOrigin = clientData.optString("origin")

            checks += VerificationCheck("clientData type", clientType == "webauthn.get", clientType)
            checks += VerificationCheck("Challenge match", clientChallenge == expectedChallengeB64Url, if (clientChallenge == expectedChallengeB64Url) "Exact match" else "Mismatch!")
            checks += VerificationCheck("Origin present", clientOrigin.isNotBlank(), clientOrigin)

            val authData = b64UrlDecode(resp.getString("authenticatorData"))
            checks += VerificationCheck("authData length >= 37", authData.size >= 37, "${authData.size} bytes")

            val rpHashOk = authData.size >= 32 && authData.copyOfRange(0, 32).contentEquals(sha256(cleanRp.toByteArray(Charsets.UTF_8)))
            checks += VerificationCheck("rpIdHash == SHA-256($cleanRp)", rpHashOk, if (rpHashOk) "Valid" else "Mismatch!")

            val flags = if (authData.size >= 33) authData[32].toInt() and 0xFF else 0
            val up = (flags and 0x01) != 0
            val uv = (flags and 0x04) != 0
            val be = (flags and 0x08) != 0
            val bs = (flags and 0x10) != 0
            checks += VerificationCheck("Flags (UP, UV)", up && uv, "UP=$up UV=$uv BE=$be BS=$bs")

            val signCount = if (authData.size >= 37) readUInt32Be(authData, 33) else 0L
            val sigBytes = b64UrlDecode(resp.getString("signature"))
            checks += VerificationCheck("Signature bytes present", sigBytes.isNotEmpty(), "${sigBytes.size} bytes (DER)")

            if (storedCredential != null && storedCredential.credentialIdB64Url == id) {
                val countOk = signCount == 0L || signCount > storedCredential.lastSignCount
                checks += VerificationCheck(
                    "Sign count monotonic",
                    countOk,
                    "previous=${storedCredential.lastSignCount} -> new=$signCount"
                )
                val sigVerified = runCatching {
                    val pubKey = KeyFactory.getInstance("EC")
                        .generatePublic(X509EncodedKeySpec(b64UrlDecode(storedCredential.publicKeySpkiB64Url)))
                    Signature.getInstance("SHA256withECDSA").apply {
                        initVerify(pubKey)
                        update(authData)
                        update(sha256(clientDataBytes))
                    }.verify(sigBytes)
                }.getOrDefault(false)
                checks += VerificationCheck(
                    "ECDSA SHA256withECDSA verify",
                    sigVerified,
                    if (sigVerified) "Cryptographically VALID!" else "Signature INVALID!"
                )
            } else {
                checks += VerificationCheck(
                    "Signature verification",
                    false,
                    "No matching stored test public key for this credential ID — create a passkey in this app first."
                )
            }

            val allOk = checks.all { it.passed }
            VerificationResult(
                passed = allOk,
                summary = if (allOk) "Assertion signature cryptographically verified!" else "Assertion received, but verification failed.",
                checks = checks,
                updatedSignCount = signCount,
                rawJson = responseJson
            )
        } catch (e: Exception) {
            checks += VerificationCheck("Parse assertion JSON", false, e.message ?: "Parse error")
            VerificationResult(
                passed = false,
                summary = "Failed to verify assertion: ${e.message}",
                checks = checks,
                rawJson = responseJson
            )
        }
    }

    private fun readUInt32Be(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)
}
