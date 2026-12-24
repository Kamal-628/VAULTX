package com.vaultx.app

import com.vaultx.app.backup.BackupArchiveCodec
import com.vaultx.app.backup.BackupBundle
import com.vaultx.app.passwords.PasswordVaultPayload
import com.vaultx.app.passwords.PasswordVaultRepository
import com.vaultx.app.passwords.PublicSuffixRules
import com.vaultx.app.passwords.passkeys.CborEncoder
import com.vaultx.app.passwords.passkeys.PasskeyKeystore
import com.vaultx.app.passwords.passkeys.PasskeyProviderSupport
import com.vaultx.app.passwords.passkeys.PasskeyRecord
import com.vaultx.app.passwords.passkeys.PasskeyWebAuthn
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

class PasskeySupportTests {

    @Before
    fun loadOfficialPsl() {
        val pslFile = listOf(
            File("src/main/assets/public_suffix_list.dat"),
            File("app/src/main/assets/public_suffix_list.dat")
        ).first { it.isFile }
        pslFile.inputStream().use { PublicSuffixRules.loadFromStream(it) }
    }

    private fun generateTestP256Pair() = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()

    @Test
    fun webAuthnRegistrationAndAssertionSignAndVerifyWithEs256() {
        val kp = generateTestP256Pair()
        val pub = kp.public as ECPublicKey
        val credId = PasskeyWebAuthn.generateCredentialId(32)
        val rpId = "auth.example.org"
        val challenge = PasskeyWebAuthn.b64UrlEncode("synthetic-challenge-123".toByteArray())
        val origin = PasskeyWebAuthn.computeAndroidOrigin("demo-cert-bytes".toByteArray())

        // 1. Verify COSE key encoding produces canonical EC2 / P-256 / ES256 bytes
        val cose = PasskeyWebAuthn.encodeCoseEs256Key(pub)
        assertTrue(cose.isNotEmpty())
        assertEquals(0xA5.toByte(), cose[0]) // CBOR map of 5 entries

        // 2. Build registration authenticatorData & verify honest device-bound flags (UP=1, UV=1, AT=1, BE=0, BS=0)
        val regAuthData = PasskeyWebAuthn.buildAuthenticatorData(
            rpId = rpId,
            userPresent = true,
            userVerified = true,
            signCount = 0L,
            credentialId = credId,
            cosePublicKey = cose
        )
        assertArrayEquals(PasskeyWebAuthn.sha256(rpId.toByteArray()), regAuthData.copyOfRange(0, 32))
        val regFlags = regAuthData[32].toInt() and 0xFF
        assertTrue((regFlags and PasskeyWebAuthn.FLAG_USER_PRESENT) != 0)
        assertTrue((regFlags and PasskeyWebAuthn.FLAG_USER_VERIFIED) != 0)
        assertTrue((regFlags and PasskeyWebAuthn.FLAG_ATTESTED_CREDENTIAL_DATA) != 0)
        assertEquals(0, regFlags and PasskeyWebAuthn.FLAG_BACKUP_ELIGIBLE)
        assertEquals(0, regFlags and PasskeyWebAuthn.FLAG_BACKUP_STATE)
        assertArrayEquals(PasskeyWebAuthn.VAULTX_AAGUID, regAuthData.copyOfRange(37, 53))
        assertEquals(32, ((regAuthData[53].toInt() and 0xFF) shl 8) or (regAuthData[54].toInt() and 0xFF))
        assertArrayEquals(credId, regAuthData.copyOfRange(55, 87))

        // 3. Build attestationObject (`fmt: none`) and RegistrationResponseJSON
        val attObj = PasskeyWebAuthn.buildAttestationObjectNone(regAuthData)
        assertEquals(0xA3.toByte(), attObj[0]) // CBOR map of 3 entries
        val clientDataReg = PasskeyWebAuthn.buildClientDataJson("webauthn.create", challenge, origin, "com.example.app")
        val regJson = JSONObject(
            PasskeyWebAuthn.buildRegistrationResponseJson(
                credentialId = credId,
                clientDataJson = clientDataReg,
                attestationObject = attObj,
                authenticatorData = regAuthData,
                publicKeySpkiDer = pub.encoded
            )
        )
        assertEquals("public-key", regJson.getString("type"))
        assertEquals("platform", regJson.getString("authenticatorAttachment"))
        assertEquals(-7, regJson.getJSONObject("response").getInt("publicKeyAlgorithm"))

        // 4. Sign and cryptographically verify assertion over authData || SHA-256(clientDataJSON)
        val assertAuthData = PasskeyWebAuthn.buildAuthenticatorData(
            rpId = rpId,
            userPresent = true,
            userVerified = true,
            signCount = 7L
        )
        assertEquals(37, assertAuthData.size)
        val assertFlags = assertAuthData[32].toInt() and 0xFF
        assertEquals(0, assertFlags and PasskeyWebAuthn.FLAG_ATTESTED_CREDENTIAL_DATA)
        assertEquals(7, assertAuthData[36].toInt() and 0xFF) // big-endian signCount

        val clientDataGet = PasskeyWebAuthn.buildClientDataJson("webauthn.get", challenge, origin, "com.example.app")
        val clientHash = PasskeyWebAuthn.sha256(clientDataGet)
        val sig = Signature.getInstance("SHA256withECDSA").apply {
            initSign(kp.private)
            update(assertAuthData)
            update(clientHash)
        }.sign()

        val authJson = JSONObject(
            PasskeyWebAuthn.buildAuthenticationResponseJson(
                credentialId = credId,
                clientDataJson = clientDataGet,
                authenticatorData = assertAuthData,
                signatureDer = sig,
                userIdB64Url = PasskeyWebAuthn.b64UrlEncode("user-1".toByteArray())
            )
        )
        val returnedSig = PasskeyWebAuthn.b64UrlDecode(authJson.getJSONObject("response").getString("signature"))
        val verified = Signature.getInstance("SHA256withECDSA").apply {
            initVerify(kp.public)
            update(assertAuthData)
            update(clientHash)
        }.verify(returnedSig)
        assertTrue(verified)
    }

    @Test
    fun rpIdAndOriginValidationBlocksMismatchesPublicSuffixesAndMalformedOrigins() {
        val androidOrigin = PasskeyWebAuthn.computeAndroidOrigin("abc-cert".toByteArray())
        assertTrue(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", androidOrigin))
        assertTrue(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", "https://example.com"))
        assertTrue(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", "https://login.example.com"))
        assertTrue(PasskeyWebAuthn.validateRpIdAndOrigin("bank.co.uk", "https://bank.co.uk"))

        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", "http://example.com"))
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", "https://evil-example.com"))
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", "https://attacker.org"))
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", "https://user@example.com"))
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", "https://evil\\x.example.com"))
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("com", "https://example.com"))
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("co.uk", "https://bank.co.uk"))
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", "android:apk-key-hash:too-short"))
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", "android:apk-key-hash:${"A".repeat(42)}="))
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", ""))
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", null))
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("https://example.com", androidOrigin))
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("", androidOrigin))
    }

    @Test
    fun createAndGetOptionsAlgorithmExcludeAndAllowFiltering() {
        val appAOrigin = PasskeyWebAuthn.computeAndroidOrigin("app-a-cert".toByteArray())
        val appBOrigin = PasskeyWebAuthn.computeAndroidOrigin("app-b-cert".toByteArray())
        val createJson = """
            {
              "rp": { "id": "Example.COM", "name": "Example" },
              "user": { "id": "dXNlcjE", "name": "demo@example.com", "displayName": "Demo User" },
              "challenge": "c3ludGhldGljLWNoYWxsZW5nZS0xMjM0NTY",
              "pubKeyCredParams": [ { "type": "public-key", "alg": -7 } ],
              "excludeCredentials": [ { "type": "public-key", "id": "cred_existing" } ],
              "authenticatorSelection": { "residentKey": "required" }
            }
        """.trimIndent()
        val createOpts = PasskeyWebAuthn.parseCreateOptions(createJson)
        assertEquals("example.com", createOpts.rpId)
        assertTrue(PasskeyWebAuthn.supportsEs256(createOpts.pubKeyCredAlgorithms))
        assertTrue(createOpts.requireResidentKey)

        assertTrue(PasskeyWebAuthn.supportsEs256(emptyList()))
        assertFalse(PasskeyWebAuthn.supportsEs256(listOf(-8, -257)))

        val active = PasskeyRecord(
            id = "pk1", credentialIdB64Url = "cred_existing", rpId = "example.com",
            keystoreAlias = "vaultx_pk_1111", origin = appAOrigin
        )
        val noOrigin = PasskeyRecord(
            id = "pk_no_origin", credentialIdB64Url = "cred_noorigin", rpId = "example.com",
            keystoreAlias = "vaultx_pk_4444", origin = ""
        )
        val metadataOnly = PasskeyRecord(
            id = "pk2", credentialIdB64Url = "cred_meta", rpId = "example.com",
            keystoreAlias = "vaultx_pk_2222", origin = appAOrigin, isBackupRestoredMetadataOnly = true
        )
        val deleted = PasskeyRecord(
            id = "pk3", credentialIdB64Url = "cred_del", rpId = "example.com",
            keystoreAlias = "vaultx_pk_3333", origin = appAOrigin, deletedAt = 1000L
        )
        // Same caller origin matches excludeCredentials; different app MUST NOT probe existence!
        assertTrue(PasskeyWebAuthn.isExcluded(listOf(active), "example.com", createOpts.excludeCredentialIds, appAOrigin))
        assertFalse(PasskeyWebAuthn.isExcluded(listOf(active), "example.com", createOpts.excludeCredentialIds, appBOrigin))
        assertFalse(PasskeyWebAuthn.isExcluded(listOf(active), "example.com", createOpts.excludeCredentialIds, null))
        assertFalse(PasskeyWebAuthn.isExcluded(listOf(deleted), "example.com", createOpts.excludeCredentialIds, appAOrigin))

        // Strict origin binding in filterUsableForRp
        val usableForA = PasskeyWebAuthn.filterUsableForRp(
            records = listOf(active, noOrigin, metadataOnly, deleted),
            rpId = "example.com",
            allowIds = emptySet(),
            callerOrigin = appAOrigin
        )
        assertEquals(listOf("pk1"), usableForA.map { it.id })

        val usableForB = PasskeyWebAuthn.filterUsableForRp(
            records = listOf(active, noOrigin, metadataOnly, deleted),
            rpId = "example.com",
            allowIds = emptySet(),
            callerOrigin = appBOrigin
        )
        assertTrue(usableForB.isEmpty())

        assertTrue(PasskeyWebAuthn.filterUsableForRp(listOf(active), "example.com", emptySet(), null).isEmpty())

        val filtered = PasskeyWebAuthn.filterUsableForRp(
            records = listOf(active, metadataOnly),
            rpId = "example.com",
            allowIds = setOf("other_id"),
            callerOrigin = appAOrigin
        )
        assertTrue(filtered.isEmpty())
    }

    @Test
    fun backupPreservesPasskeyMetadataOnlyAndMarksMissingKeysUnusable() {
        val kp = generateTestP256Pair()
        val testOrigin = PasskeyWebAuthn.computeAndroidOrigin("cert".toByteArray())
        val pk = PasskeyRecord(
            id = "pk_backup_1",
            credentialIdB64Url = "cred_backup_12345",
            rpId = "github.com",
            rpName = "GitHub",
            userIdB64Url = "dXNlcjEyMw",
            userName = "demo_user",
            publicKeySpkiB64Url = PasskeyWebAuthn.b64UrlEncode(kp.public.encoded),
            keystoreAlias = "vaultx_pk_deadbeef0001020304050607",
            origin = testOrigin,
            signCount = 3L,
            isFavorite = true
        )
        val bundle = BackupBundle(passwordPayload = PasswordVaultPayload(passkeys = listOf(pk)))
        assertEquals(1, bundle.summary().passkeys)
        assertTrue(bundle.summary().hasPasswordVaultData)

        // Ensure serialized JSON contains zero private key material
        val serialized = PasswordVaultRepository.serializePayload(bundle.passwordPayload)
        assertFalse(serialized.contains("PRIVATE KEY"))
        assertFalse(serialized.contains("privateKey"))

        val pass = "PasskeyBackup!Pass26"
        val enc = BackupArchiveCodec.encryptBackup(bundle, pass.toCharArray(), iterations = 100_000)
        val dec = BackupArchiveCodec.decryptBackup(enc, pass.toCharArray())
        assertEquals(1, dec.passwordPayload.passkeys.size)

        // Restore onto a DIFFERENT device (Keystore alias absent) -> flagged metadata-only & unusable
        val (newDevMerged, newDevStats) = PasswordVaultRepository.mergePayloads(
            current = PasswordVaultPayload(),
            restored = dec.passwordPayload,
            passkeyKeyExists = { false }
        )
        assertEquals(1, newDevStats.addedPasskeys)
        assertEquals(1, newDevStats.metadataOnlyPasskeys)
        assertTrue(newDevMerged.passkeys[0].isBackupRestoredMetadataOnly)
        assertTrue(PasskeyWebAuthn.filterUsableForRp(newDevMerged.passkeys, "github.com", emptySet(), testOrigin).isEmpty())

        // Restore onto ORIGINAL device (Keystore alias present) -> usable ONLY for matching origin!
        val (sameDevMerged, sameDevStats) = PasswordVaultRepository.mergePayloads(
            current = PasswordVaultPayload(),
            restored = dec.passwordPayload,
            passkeyKeyExists = { alias -> alias == "vaultx_pk_deadbeef0001020304050607" }
        )
        assertEquals(1, sameDevStats.addedPasskeys)
        assertEquals(0, sameDevStats.metadataOnlyPasskeys)
        assertFalse(sameDevMerged.passkeys[0].isBackupRestoredMetadataOnly)
        assertEquals(1, PasskeyWebAuthn.filterUsableForRp(sameDevMerged.passkeys, "github.com", emptySet(), testOrigin).size)
        assertTrue(
            PasskeyWebAuthn.filterUsableForRp(
                sameDevMerged.passkeys,
                "github.com",
                emptySet(),
                PasskeyWebAuthn.computeAndroidOrigin("other-cert".toByteArray())
            ).isEmpty()
        )

        // Duplicate restore skips cleanly
        val (_, dupStats) = PasswordVaultRepository.mergePayloads(sameDevMerged, dec.passwordPayload)
        assertEquals(0, dupStats.addedPasskeys)
        assertEquals(1, dupStats.skippedPasskeys)
    }

    @Test
    fun signCountReservationIsStrictlyMonotonicAndSafeUnderConcurrency() = runBlocking {
        assertEquals(1L, PasswordVaultRepository.nextPasskeySignCount(0L))
        assertEquals(10L, PasswordVaultRepository.nextPasskeySignCount(9L))
        try {
            PasswordVaultRepository.nextPasskeySignCount(PasswordVaultRepository.MAX_SIGN_COUNT)
            fail("Expected rejection at uint32 MAX_SIGN_COUNT")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
        try {
            PasswordVaultRepository.nextPasskeySignCount(-1L)
            fail("Expected rejection of negative signCount")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        // Simulate concurrent assertions serialized by repository Mutex (matching PasswordVaultRepository.mutate)
        val mutex = Mutex()
        var persistedCount = 0L
        val reserved = (1..20).map {
            async {
                mutex.withLock {
                    val next = PasswordVaultRepository.nextPasskeySignCount(persistedCount)
                    persistedCount = next
                    next
                }
            }
        }.awaitAll()
        assertEquals((1L..20L).toList(), reserved.sorted())
        assertEquals(20, reserved.toSet().size)
        assertEquals(20L, persistedCount)
    }

    @Test
    fun signingCertificateSelectionPreservesRotationLineageAnchor() {
        val oldest = byteArrayOf(1, 2, 3)
        val current = byteArrayOf(4, 5, 6)
        val multi = byteArrayOf(7, 8, 9)

        // Single non-rotated app: identical
        assertArrayEquals(current, PasskeyKeystore.selectPrimarySignerCert(false, null, listOf(current)))
        // Rotated app: retains lineage anchor (oldest at index 0) to preserve existing passkeys
        assertArrayEquals(oldest, PasskeyKeystore.selectPrimarySignerCert(false, listOf(current), listOf(oldest, current)))
        // Multiple simultaneous signers: uses apkContentsSigners
        assertArrayEquals(multi, PasskeyKeystore.selectPrimarySignerCert(true, listOf(multi), listOf(oldest)))
        // Empty / null returns null
        assertEquals(null, PasskeyKeystore.selectPrimarySignerCert(false, null, emptyList()))
    }

    @Test
    fun androidVersionSupportAndCoordinateNormalizationAreExact() {
        assertFalse(PasskeyProviderSupport.isSupported(26))
        assertFalse(PasskeyProviderSupport.isSupported(33))
        assertTrue(PasskeyProviderSupport.isSupported(34))
        assertTrue(PasskeyProviderSupport.isSupported(35))
        assertTrue(PasskeyProviderSupport.isSupported(36))

        // 33-byte positive BigInteger with leading 0x00 sign byte normalizes to 32 bytes
        val withSignByte = BigInteger(1, ByteArray(32) { 0x80.toByte() })
        assertEquals(33, withSignByte.toByteArray().size)
        val norm = PasskeyWebAuthn.normalizeCoordinate32(withSignByte)
        assertEquals(32, norm.size)
        assertEquals(0x80.toByte(), norm[0])

        // Short BigInteger left-pads with zeros to 32 bytes
        val small = BigInteger.valueOf(0x2A)
        val padded = PasskeyWebAuthn.normalizeCoordinate32(small)
        assertEquals(32, padded.size)
        assertEquals(0x2A.toByte(), padded[31])
        assertEquals(0.toByte(), padded[0])

        // CBOR negative int encoding check: -7 == 0x26 (major 1, additional 6)
        assertArrayEquals(byteArrayOf(0x26), CborEncoder.encodeInt(-7))
    }
}
