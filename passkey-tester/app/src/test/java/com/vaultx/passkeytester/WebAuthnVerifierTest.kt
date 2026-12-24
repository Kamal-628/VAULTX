package com.vaultx.passkeytester

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec

class WebAuthnVerifierTest {

    private fun generateP256() = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()

    private fun buildAuthData(rpId: String, flags: Int, signCount: Long, credId: ByteArray? = null): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(WebAuthnVerifier.sha256(rpId.toByteArray(Charsets.UTF_8)))
        out.write(flags)
        out.write(((signCount ushr 24) and 0xFF).toInt())
        out.write(((signCount ushr 16) and 0xFF).toInt())
        out.write(((signCount ushr 8) and 0xFF).toInt())
        out.write((signCount and 0xFF).toInt())
        if (credId != null) {
            out.write(ByteArray(16) { 0x42 })
            out.write((credId.size ushr 8) and 0xFF)
            out.write(credId.size and 0xFF)
            out.write(credId)
        }
        return out.toByteArray()
    }

    @Test
    fun registrationAndAssertionVerifyCryptographicallyEndToEnd() {
        val kp = generateP256()
        val rpId = WebAuthnVerifier.DEFAULT_TEST_RP_ID
        val credId = ByteArray(32) { it.toByte() }
        val credIdB64 = WebAuthnVerifier.b64UrlEncode(credId)
        val regChallenge = WebAuthnVerifier.generateChallengeB64Url()
        val origin = WebAuthnVerifier.computeAndroidOrigin("demo-signing-cert".toByteArray())

        // Verify request builders emit valid WebAuthn JSON
        val regReq = JSONObject(
            WebAuthnVerifier.buildRegistrationRequestJson(rpId, "Test RP", "u@vaultx.local", "Test User", regChallenge)
        )
        assertEquals(rpId, regReq.getJSONObject("rp").getString("id"))
        assertEquals(-7, regReq.getJSONArray("pubKeyCredParams").getJSONObject(0).getInt("alg"))

        // Simulated provider registration response
        val regClientData = JSONObject()
            .put("type", "webauthn.create")
            .put("challenge", regChallenge)
            .put("origin", origin)
            .toString().toByteArray(Charsets.UTF_8)
        val regAuthData = buildAuthData(rpId, flags = 0x45, signCount = 0L, credId = credId)
        val regRespJson = JSONObject()
            .put("id", credIdB64)
            .put("rawId", credIdB64)
            .put("type", "public-key")
            .put("authenticatorAttachment", "platform")
            .put(
                "response",
                JSONObject()
                    .put("clientDataJSON", WebAuthnVerifier.b64UrlEncode(regClientData))
                    .put("authenticatorData", WebAuthnVerifier.b64UrlEncode(regAuthData))
                    .put("attestationObject", WebAuthnVerifier.b64UrlEncode(byteArrayOf(0xA3.toByte(), 0x01)))
                    .put("publicKeyAlgorithm", -7)
                    .put("publicKey", WebAuthnVerifier.b64UrlEncode(kp.public.encoded))
            ).toString()

        val regVerified = WebAuthnVerifier.verifyRegistrationResponse(regRespJson, rpId, regChallenge, "u@vaultx.local")
        assertTrue(regVerified.summary, regVerified.passed)
        assertNotNull(regVerified.credential)

        // Simulated provider authentication response signed with private key
        val getChallenge = WebAuthnVerifier.generateChallengeB64Url()
        val getReq = JSONObject(WebAuthnVerifier.buildAuthenticationRequestJson(rpId, getChallenge, credIdB64))
        assertEquals(credIdB64, getReq.getJSONArray("allowCredentials").getJSONObject(0).getString("id"))

        val getClientData = JSONObject()
            .put("type", "webauthn.get")
            .put("challenge", getChallenge)
            .put("origin", origin)
            .toString().toByteArray(Charsets.UTF_8)
        val getAuthData = buildAuthData(rpId, flags = 0x05, signCount = 1L)
        val sig = Signature.getInstance("SHA256withECDSA").apply {
            initSign(kp.private)
            update(getAuthData)
            update(WebAuthnVerifier.sha256(getClientData))
        }.sign()

        val authRespJson = JSONObject()
            .put("id", credIdB64)
            .put("rawId", credIdB64)
            .put("type", "public-key")
            .put(
                "response",
                JSONObject()
                    .put("clientDataJSON", WebAuthnVerifier.b64UrlEncode(getClientData))
                    .put("authenticatorData", WebAuthnVerifier.b64UrlEncode(getAuthData))
                    .put("signature", WebAuthnVerifier.b64UrlEncode(sig))
            ).toString()

        val authVerified = WebAuthnVerifier.verifyAuthenticationResponse(authRespJson, rpId, getChallenge, regVerified.credential)
        assertTrue(authVerified.summary, authVerified.passed)
        assertEquals(1L, authVerified.updatedSignCount)
    }

    @Test
    fun rejectsTamperedChallengeSignatureAndWrongRpId() {
        val kp = generateP256()
        val stored = StoredTestCredential(
            credentialIdB64Url = "cred_1",
            rpId = "good.example.local",
            userName = "demo",
            publicKeySpkiB64Url = WebAuthnVerifier.b64UrlEncode(kp.public.encoded),
            lastSignCount = 5L
        )
        val clientData = JSONObject()
            .put("type", "webauthn.get")
            .put("challenge", "wrong_challenge")
            .put("origin", "android:apk-key-hash:abc")
            .toString().toByteArray(Charsets.UTF_8)
        val authData = buildAuthData("wrong.example.local", flags = 0x05, signCount = 2L)
        val fakeSig = byteArrayOf(0x30, 0x06, 0x02, 0x01, 0x01, 0x02, 0x01, 0x01)

        val respJson = JSONObject()
            .put("id", "cred_1")
            .put("rawId", "cred_1")
            .put("type", "public-key")
            .put(
                "response",
                JSONObject()
                    .put("clientDataJSON", WebAuthnVerifier.b64UrlEncode(clientData))
                    .put("authenticatorData", WebAuthnVerifier.b64UrlEncode(authData))
                    .put("signature", WebAuthnVerifier.b64UrlEncode(fakeSig))
            ).toString()

        val result = WebAuthnVerifier.verifyAuthenticationResponse(respJson, "good.example.local", "expected_challenge", stored)
        assertFalse(result.passed)
        assertTrue(result.checks.any { it.label == "Challenge match" && !it.passed })
        assertTrue(result.checks.any { it.label.startsWith("rpIdHash") && !it.passed })
        assertTrue(result.checks.any { it.label == "Sign count monotonic" && !it.passed })
        assertTrue(result.checks.any { it.label.startsWith("ECDSA") && !it.passed })
    }
}
