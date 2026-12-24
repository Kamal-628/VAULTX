package com.vaultx.app

import com.vaultx.app.backup.DriveHttpResponse
import com.vaultx.app.backup.DriveHttpTransport
import com.vaultx.app.backup.GoogleDriveClient
import com.vaultx.app.data.MigrationResult
import com.vaultx.app.passwords.CsvImporter
import com.vaultx.app.passwords.PasswordVaultRepository
import com.vaultx.app.security.MetadataCipher
import com.vaultx.app.security.PinManager
import com.vaultx.app.security.PortableCrypto
import com.vaultx.app.security.SecureClipboard
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class Phase12FinalHardeningTests {

    private fun testAadMetadataCipher(key: ByteArray = PortableCrypto.randomBytes(32)): MetadataCipher {
        val secretKey = SecretKeySpec(key, "AES")
        return MetadataCipher(
            encryptWithAad = { plain, aad ->
                val iv = PortableCrypto.randomBytes(12)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
                cipher.updateAAD(aad)
                iv to cipher.doFinal(plain)
            },
            decryptWithAad = { iv, ct, aad ->
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
                cipher.updateAAD(aad)
                cipher.doFinal(ct)
            }
        )
    }

    // --- VX-15: PortableCrypto envelope version validation ---
    @Test
    fun portableCryptoUnwrapKeyEnforcesExpectedVersion() {
        val pw = "StrongTest!Pass2026".toCharArray()
        val keyAad = "test:key:v1".toByteArray()
        val dataAad = "test:data:v1".toByteArray()
        val (envelope, vk) = PortableCrypto.sealWithNewKey(
            plaintext = "secret".toByteArray(),
            password = pw,
            format = "TEST_FMT",
            version = 1,
            keyAad = keyAad,
            dataAad = dataAad,
            iterations = 100_000
        )
        val unwrapped = PortableCrypto.unwrapKey(envelope.header, pw, "TEST_FMT", keyAad, expectedVersion = 1)
        assertArrayEquals(vk, unwrapped)

        for (badVer in listOf(0, 2, 99)) {
            try {
                PortableCrypto.unwrapKey(envelope.header, pw, "TEST_FMT", keyAad, expectedVersion = badVer)
                fail("Expected version mismatch rejection for expectedVersion=$badVer")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message.orEmpty().contains("version", ignoreCase = true))
            }
        }
    }

    // --- VX-17: MigrationResult completeness accounting ---
    @Test
    fun migrationResultReportsMissingAndDeleteFailedCountsAccurately() {
        assertTrue(MigrationResult(migratedCount = 5, missingCount = 0, deleteFailedCount = 0).isComplete)
        assertFalse(MigrationResult(migratedCount = 4, missingCount = 1, deleteFailedCount = 0).isComplete)
        assertFalse(MigrationResult(migratedCount = 5, missingCount = 0, deleteFailedCount = 1).isComplete)
    }

    // --- VX-18: SecureClipboard invoked on manual & timeout lock ---
    @Test
    fun secureClipboardClearsOnlyMatchingTokenAndIsWiredToLockPaths() {
        assertTrue(SecureClipboard.shouldClearClipboard("abc", "abc"))
        assertFalse(SecureClipboard.shouldClearClipboard("abc", "xyz"))
        assertFalse(SecureClipboard.shouldClearClipboard("", ""))

        val appFile = File("src/main/java/com/vaultx/app/ui/VaultXApp.kt").takeIf { it.isFile }
            ?: File("app/src/main/java/com/vaultx/app/ui/VaultXApp.kt")
        val src = appFile.readText()
        val occurrences = Regex("SecureClipboard\\.clearNowIfOurs\\(").findAll(src).count()
        assertTrue("Expected clearNowIfOurs in both manual and timeout lock paths, found $occurrences", occurrences >= 2)
    }

    // --- VX-19: Explicit network_security_config.xml wired in AndroidManifest.xml ---
    @Test
    fun networkSecurityConfigDisablesCleartextAndPinsSystemTrustOnly() {
        val nscFile = File("src/main/res/xml/network_security_config.xml").takeIf { it.isFile }
            ?: File("app/src/main/res/xml/network_security_config.xml")
        val manifestFile = File("src/main/AndroidManifest.xml").takeIf { it.isFile }
            ?: File("app/src/main/AndroidManifest.xml")

        val nsc = nscFile.readText()
        assertTrue(nsc.contains("""cleartextTrafficPermitted="false""""))
        assertTrue(nsc.contains("""<certificates src="system" />"""))
        assertFalse("Release base config must not trust user CA certs", nsc.contains("""src="user""""))

        val manifest = manifestFile.readText()
        assertTrue(manifest.contains("""android:networkSecurityConfig="@xml/network_security_config""""))
    }

    // --- VX-20: GoogleDriveClient validation, pagination, idempotent retries & backoff ---
    @Test
    fun googleDriveClientValidatesFolderIdPaginatesAndSkipsPostRetries() {
        val sleepDelays = mutableListOf<Long>()
        var postCalls = 0
        var getCalls = 0
        var listCalls = 0

        val transport = object : DriveHttpTransport {
            override fun request(
                method: String,
                url: String,
                headers: Map<String, String>,
                body: ByteArray?
            ): DriveHttpResponse = when {
                method == "POST" && url.contains("uploadType=multipart") -> {
                    postCalls++
                    DriveHttpResponse(503, "busy".toByteArray())
                }
                method == "GET" && url.contains("pageToken=p2") -> {
                    listCalls++
                    DriveHttpResponse(200, """{"files":[{"id":"bk-2","name":"two.vaultx","size":"20"}]}""".toByteArray())
                }
                method == "GET" && url.contains("in+parents") -> {
                    listCalls++
                    DriveHttpResponse(200, """{"nextPageToken":"p2","files":[{"id":"bk-1","name":"one.vaultx","size":"10"}]}""".toByteArray())
                }
                method == "GET" && url.contains("alt=media") -> {
                    getCalls++
                    if (getCalls < 3) DriveHttpResponse(429, "rate".toByteArray())
                    else DriveHttpResponse(200, "ok-bytes".toByteArray())
                }
                method == "GET" && url.contains("VAULTX") -> {
                    DriveHttpResponse(200, """{"files":[{"id":"bad/id!"}]}""".toByteArray())
                }
                else -> DriveHttpResponse(404, ByteArray(0))
            }
        }

        val client = GoogleDriveClient(
            transport = transport,
            maxRetries = 3,
            initialBackoffMs = 100L,
            backoffSleeper = { sleepDelays += it }
        )

        // Reject invalid folder ID in uploadEncryptedBackup
        try {
            client.uploadEncryptedBackup("tok", "../bad", "ok.vaultx", "x".toByteArray())
            fail("Must reject invalid folderId")
        } catch (_: IllegalArgumentException) {
            // expected
        }

        // Reject path traversal / newline filenames
        for (badName in listOf("../evil.vaultx", "dir/a.vaultx", "a\nb.vaultx", "plain.txt")) {
            try {
                client.uploadEncryptedBackup("tok", "folder_ok", badName, "x".toByteArray())
                fail("Must reject bad filename: $badName")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }

        // Non-idempotent POST upload MUST NOT retry on 503 (prevents duplicate backups)
        try {
            client.uploadEncryptedBackup("tok", "folder_ok", "ok.vaultx", "x".toByteArray())
            fail("Expected failure on 503")
        } catch (_: IllegalStateException) {
            assertEquals("POST upload must attempt exactly once", 1, postCalls)
        }

        // Idempotent GET retries with capped exponential backoff
        sleepDelays.clear()
        val downloaded = client.downloadBackup("tok", "bk_1")
        assertEquals("ok-bytes", String(downloaded))
        assertEquals(3, getCalls)
        assertEquals(listOf(100L, 200L), sleepDelays)

        // listBackups follows nextPageToken
        val listed = client.listBackups("tok", "folder_ok")
        assertEquals(2, listCalls)
        assertEquals(listOf("bk-1", "bk-2"), listed.map { it.id })

        // Rejects malformed folder ID returned by Drive API
        try {
            client.ensureBackupFolder("tok")
            fail("Must reject malformed folder ID from Drive API")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    // --- VX-22: Release signing config enables v2 & v3 ---
    @Test
    fun releaseSigningEnablesV2AndV3Schemes() {
        val gradleFile = File("build.gradle.kts").takeIf { it.isFile }
            ?: File("app/build.gradle.kts")
        val content = gradleFile.readText()
        assertTrue(content.contains("enableV2Signing = true"))
        assertTrue(content.contains("enableV3Signing = true"))
    }

    // --- VX-23: PasswordVaultRepository monotonic unlock lockout calculation ---
    @Test
    fun passwordVaultUnlockLockoutClampsAndExpiresProperly() {
        assertEquals(0L, PasswordVaultRepository.computeUnlockLockoutRemainingMs(1_000L, 0L))
        assertEquals(0L, PasswordVaultRepository.computeUnlockLockoutRemainingMs(5_000L, 5_000L))
        assertEquals(25_000L, PasswordVaultRepository.computeUnlockLockoutRemainingMs(5_000L, 30_000L))
        assertEquals(
            PinManager.MAX_LOCKOUT_MS,
            PasswordVaultRepository.computeUnlockLockoutRemainingMs(1_000L, 999_999_999L)
        )
    }

    // --- VX-24: MetadataCipher.preserveIfUnreadable prevents data loss ---
    @Test
    fun metadataCipherPreserveIfUnreadableProtectsCiphertextFromFallbackOverwrite() {
        val cipherA = testAadMetadataCipher()
        val cipherB = testAadMetadataCipher() // simulates different/missing Keystore key

        val encrypted = cipherA.encryptIfPlain("Aadhaar Card", "documents|d1|title")
        // User opens edit screen while key unavailable, sees UNREADABLE_FALLBACK, hits Save untouched
        val preserved = cipherB.preserveIfUnreadable(encrypted, MetadataCipher.UNREADABLE_FALLBACK, "documents|d1|title")
        assertEquals("Must keep original ciphertext intact", encrypted, preserved)
        assertEquals("Aadhaar Card", cipherA.decryptIfEncrypted(preserved, "documents|d1|title"))

        // User explicitly replaces the unreadable field with a new title -> encrypts new value
        val replaced = cipherB.preserveIfUnreadable(encrypted, "Replacement", "documents|d1|title")
        assertTrue(MetadataCipher.isEncryptedV2(replaced))
        assertEquals("Replacement", cipherB.decryptIfEncrypted(replaced, "documents|d1|title"))
    }

    // --- VX-26: CsvImporter password length cap & raw Base32 TOTP import ---
    @Test
    fun csvImporterCapsPasswordLengthAndParsesValidRawBase32Totp() {
        val hugePassword = "p".repeat(2500)
        val csv = buildString {
            appendLine("name,url,username,password,totp")
            appendLine("Svc1,https://svc1.example,alice,$hugePassword,JBSWY3DPEHPK3PXP")
            appendLine("Svc2,https://svc2.example,bob,shortpw,NOTVALID!")
        }
        val result = CsvImporter.importEntries(csv)
        assertEquals(2, result.entries.size)
        assertEquals(CsvImporter.MAX_PASSWORD_LENGTH, result.entries[0].password.length)
        assertEquals("JBSWY3DPEHPK3PXP", result.entries[0].totpSecret)
        assertEquals("", result.entries[1].totpSecret)
    }
}
