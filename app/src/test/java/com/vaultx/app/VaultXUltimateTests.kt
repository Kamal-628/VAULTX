package com.vaultx.app

import com.vaultx.app.authenticator.TotpAlgorithm
import com.vaultx.app.authenticator.TotpEngine
import com.vaultx.app.backup.BackupArchiveCodec
import com.vaultx.app.backup.BackupBundle
import com.vaultx.app.backup.BackupDocumentFileBlob
import com.vaultx.app.backup.DriveHttpResponse
import com.vaultx.app.backup.DriveHttpTransport
import com.vaultx.app.backup.GoogleDriveClient
import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.data.FileRole
import com.vaultx.app.data.VaultDocument
import com.vaultx.app.data.VaultDocumentFile
import com.vaultx.app.passwords.CsvImporter
import com.vaultx.app.passwords.PasswordGenerator
import com.vaultx.app.passwords.PasswordSecurityAudit
import com.vaultx.app.passwords.PasswordVaultPayload
import com.vaultx.app.passwords.PasswordVaultRepository
import com.vaultx.app.passwords.StrengthLevel
import com.vaultx.app.passwords.VaultEntry
import com.vaultx.app.passwords.VaultEntryType
import com.vaultx.app.security.PortableCrypto
import com.vaultx.app.security.SecureClipboard
import com.vaultx.app.wallet.WalletBankCard
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import javax.crypto.AEADBadTagException

class VaultXUltimateTests {

    @Test
    fun portableCryptoEnvelopeRoundTripAndWrongPasswordRejection() {
        val secretPayload = "synthetic-password-vault-json".toByteArray(Charsets.UTF_8)
        val (envelope, vk) = PortableCrypto.sealWithNewKey(
            plaintext = secretPayload,
            password = "CorrectHorse!Demo2026".toCharArray(),
            format = PasswordVaultRepository.FORMAT,
            version = PasswordVaultRepository.VERSION,
            keyAad = PasswordVaultRepository.KEY_AAD,
            dataAad = PasswordVaultRepository.DATA_AAD,
            iterations = 100_000
        )

        val unwrapped = PortableCrypto.unwrapKey(
            header = envelope.header,
            password = "CorrectHorse!Demo2026".toCharArray(),
            expectedFormat = PasswordVaultRepository.FORMAT,
            keyAad = PasswordVaultRepository.KEY_AAD
        )
        assertArrayEquals(vk, unwrapped)
        val decrypted = PortableCrypto.decryptPayload(envelope, unwrapped, PasswordVaultRepository.DATA_AAD)
        assertArrayEquals(secretPayload, decrypted)

        // Wrong password must fail GCM authentication
        try {
            PortableCrypto.unwrapKey(
                header = envelope.header,
                password = "WrongPassword!999".toCharArray(),
                expectedFormat = PasswordVaultRepository.FORMAT,
                keyAad = PasswordVaultRepository.KEY_AAD
            )
            fail("Expected AEADBadTagException for wrong password")
        } catch (_: AEADBadTagException) {
            // Expected
        }

        // Tampered iteration count outside safety range must be rejected
        try {
            PortableCrypto.unwrapKey(
                header = envelope.header.copy(iterations = 100),
                password = "CorrectHorse!Demo2026".toCharArray(),
                expectedFormat = PasswordVaultRepository.FORMAT,
                keyAad = PasswordVaultRepository.KEY_AAD
            )
            fail("Expected IllegalArgumentException for unsafe iterations")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }

    @Test
    fun totpMatchesRfc6238ReferenceVectors() {
        // RFC 6238 Appendix B test secrets (ASCII)
        val sha1Secret = "12345678901234567890".toByteArray(Charsets.US_ASCII)
        val sha256Secret = "12345678901234567890123456789012".toByteArray(Charsets.US_ASCII)
        val sha512Secret = "1234567890123456789012345678901234567890123456789012345678901234".toByteArray(Charsets.US_ASCII)

        assertEquals("94287082", TotpEngine.generateHotp(sha1Secret, 59L / 30L, digits = 8, TotpAlgorithm.SHA1))
        assertEquals("46119246", TotpEngine.generateHotp(sha256Secret, 59L / 30L, digits = 8, TotpAlgorithm.SHA256))
        assertEquals("90693936", TotpEngine.generateHotp(sha512Secret, 59L / 30L, digits = 8, TotpAlgorithm.SHA512))

        assertEquals("07081804", TotpEngine.generateHotp(sha1Secret, 1111111109L / 30L, digits = 8, TotpAlgorithm.SHA1))
        assertEquals("89005924", TotpEngine.generateHotp(sha1Secret, 1234567890L / 30L, digits = 8, TotpAlgorithm.SHA1))

        val parsed = TotpEngine.parseOtpAuthUri(
            "otpauth://totp/DemoService:user@example.com?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=DemoService&digits=6&period=30&algorithm=SHA1"
        )
        assertNotNull(parsed)
        assertEquals("DemoService", parsed!!.issuer)
        assertEquals("user@example.com", parsed.account)
        assertEquals(6, parsed.digits)
    }

    @Test
    fun passwordGeneratorProducesCompliantOutputs() {
        val random = PasswordGenerator.generateRandom(
            length = 24,
            includeLower = true,
            includeUpper = true,
            includeDigits = true,
            includeSymbols = true,
            avoidAmbiguous = true
        )
        assertEquals(24, random.value.length)
        assertTrue(random.value.any { it.isLowerCase() })
        assertTrue(random.value.any { it.isUpperCase() })
        assertTrue(random.value.any { it.isDigit() })
        assertTrue(random.value.none { it in "0O1lI|" })
        assertTrue(random.entropyBits > 100.0)

        val phrase = PasswordGenerator.generatePassphrase(wordCount = 5, separator = "-")
        assertEquals(5, phrase.value.split("-").size)
        assertTrue(phrase.entropyBits > 40.0)

        val pin = PasswordGenerator.generatePin(length = 8)
        assertEquals(8, pin.value.length)
        assertTrue(pin.value.all { it.isDigit() })
    }

    @Test
    fun passwordAuditFlagsWeakAndReusedEntries() {
        assertEquals(StrengthLevel.VERY_WEAK, PasswordSecurityAudit.estimateStrength("123456").level)
        assertTrue(PasswordSecurityAudit.estimateStrength("T!mber#Sapphire92_Skyline").level.score >= StrengthLevel.STRONG.score)

        val entries = listOf(
            VaultEntry(title = "Demo A", password = "password"),
            VaultEntry(title = "Demo B", password = "SharedStrong!Pass#2026"),
            VaultEntry(title = "Demo C", password = "SharedStrong!Pass#2026"),
            VaultEntry(title = "Demo D", password = "Unique!Strong#Password987")
        )
        val report = PasswordSecurityAudit.audit(entries)
        assertEquals(4, report.totalLogins)
        assertEquals(1, report.weakEntries.size)
        assertEquals(1, report.reusedGroups.size)
        assertTrue(report.healthScore < 100)
    }

    @Test
    fun passwordHistoryKeepsPreviousTen() {
        var entry = VaultEntry(title = "Email", password = "p0")
        for (i in 1..12) {
            entry = entry.withUpdatedPassword("p$i", nowMs = i.toLong())
        }
        assertEquals("p12", entry.password)
        assertEquals(10, entry.passwordHistory.size)
        assertEquals("p11", entry.passwordHistory.first().password)
    }

    @Test
    fun csvImporterParsesQuotedFieldsAndInfersCategories() {
        val csv = """
            name,url,username,password,note,totp
            "Demo Mail",https://mail.example.com,alice@example.com,"pa,ss""word",work acct,
            Demo Shop,https://amazon.example.com,bob,Strong!Pass99,,
            ,,,
        """.trimIndent()
        val result = CsvImporter.importEntries(csv)
        assertEquals(2, result.entries.size)
        assertEquals("pa,ss\"word", result.entries[0].password)
        assertEquals("Email", result.entries[0].category)
        assertEquals("Shopping", result.entries[1].category)
    }

    @Test
    fun secureClipboardClearsOnlyMatchingToken() {
        assertTrue(SecureClipboard.shouldClearClipboard("secret123", "secret123"))
        assertFalse(SecureClipboard.shouldClearClipboard("secret123", "other-text"))
        assertFalse(SecureClipboard.shouldClearClipboard(null, "secret123"))
    }

    @Test
    fun backupArchiveCrossDeviceRoundTripAndCorruptionRejection() {
        val sampleFileBytes = "%PDF-1.4 synthetic demo".toByteArray(Charsets.US_ASCII)
        val bundle = BackupBundle(
            appVersion = "1.0.0",
            passwordPayload = PasswordVaultPayload(
                entries = listOf(
                    VaultEntry(
                        type = VaultEntryType.LOGIN,
                        title = "Demo Account",
                        username = "demo@example.com",
                        password = "Synthetic!Password#1"
                    )
                ),
                walletCards = listOf(
                    WalletBankCard(title = "Everyday", bank = "Demo Bank", holder = "Demo User", number = "4111111111111111")
                )
            ),
            documents = listOf(
                VaultDocument(id = "doc-1", title = "Demo ID", category = DocumentCategories.AADHAAR)
            ),
            documentFiles = listOf(
                BackupDocumentFileBlob(
                    meta = VaultDocumentFile(
                        id = "file-1",
                        documentId = "doc-1",
                        role = FileRole.SINGLE,
                        sortOrder = 0,
                        mime = "application/pdf",
                        storageName = "file-1.dat",
                        sha256 = com.vaultx.app.data.VaultRepository.sha256Hex(sampleFileBytes),
                        sizeBytes = sampleFileBytes.size.toLong()
                    ),
                    contentBytes = sampleFileBytes
                )
            )
        )

        val passphrase = "BackupPhrase#Demo2026".toCharArray()
        val encrypted = BackupArchiveCodec.encryptBackup(bundle, passphrase, iterations = 100_000)

        // Must never contain plaintext secrets
        val rawStr = String(encrypted, Charsets.UTF_8)
        assertFalse(rawStr.contains("Synthetic!Password#1"))
        assertFalse(rawStr.contains("demo@example.com"))
        assertFalse(rawStr.contains("4111111111111111"))

        val restored = BackupArchiveCodec.decryptBackup(encrypted, passphrase)
        assertEquals(1, restored.passwordPayload.entries.size)
        assertEquals("Synthetic!Password#1", restored.passwordPayload.entries[0].password)
        assertEquals(1, restored.passwordPayload.walletCards.size)
        assertEquals(1, restored.documents.size)
        assertArrayEquals(sampleFileBytes, restored.documentFiles[0].contentBytes)

        // Wrong passphrase rejected
        try {
            BackupArchiveCodec.decryptBackup(encrypted, "WrongPassphrase#1".toCharArray())
            fail("Expected failure on wrong backup passphrase")
        } catch (_: AEADBadTagException) {
            // Expected
        }

        // Corrupted ciphertext rejected
        val corrupted = rawStr.replace("\"ciphertext\":\"", "\"ciphertext\":\"AAAA").toByteArray(Charsets.UTF_8)
        assertNotEquals(rawStr, String(corrupted, Charsets.UTF_8))
        try {
            BackupArchiveCodec.decryptBackup(corrupted, passphrase)
            fail("Expected failure on corrupted backup")
        } catch (_: Exception) {
            // Expected
        }
    }

    @Test
    fun googleDriveClientHandlesFolderUploadListDownloadAndRetry() {
        var calls = 0
        val fakeTransport = object : DriveHttpTransport {
            override fun request(
                method: String,
                url: String,
                headers: Map<String, String>,
                body: ByteArray?
            ): DriveHttpResponse {
                assertTrue(headers["Authorization"] == "Bearer test-token")
                calls++
                return when {
                    method == "GET" && url.contains("VAULTX") && calls == 1 ->
                        DriveHttpResponse(503, "transient".toByteArray())
                    method == "GET" && url.contains("VAULTX") ->
                        DriveHttpResponse(200, """{"files":[]}""".toByteArray())
                    method == "POST" && url.contains("/drive/v3/files") && !url.contains("upload") ->
                        DriveHttpResponse(200, """{"id":"folder-123","name":"VAULTX Backups"}""".toByteArray())
                    method == "POST" && url.contains("uploadType=multipart") ->
                        DriveHttpResponse(200, """{"id":"bk-1","name":"test.vaultx","modifiedTime":"2026-12-23T00:00:00Z","size":"42"}""".toByteArray())
                    method == "GET" && url.contains("in+parents") ->
                        DriveHttpResponse(200, """{"files":[{"id":"bk-1","name":"test.vaultx","modifiedTime":"2026-12-23T00:00:00Z","size":"42"}]}""".toByteArray())
                    method == "GET" && url.contains("alt=media") ->
                        DriveHttpResponse(200, "encrypted-bytes".toByteArray())
                    method == "DELETE" ->
                        DriveHttpResponse(204, ByteArray(0))
                    else -> DriveHttpResponse(404, ByteArray(0))
                }
            }
        }

        val client = GoogleDriveClient(fakeTransport, maxRetries = 3)
        val folderId = client.ensureBackupFolder("test-token")
        assertEquals("folder-123", folderId)

        val uploaded = client.uploadEncryptedBackup("test-token", folderId, "test.vaultx", "encrypted-bytes".toByteArray())
        assertEquals("bk-1", uploaded.id)

        val list = client.listBackups("test-token", folderId)
        assertEquals(1, list.size)

        val downloaded = client.downloadBackup("test-token", "bk-1")
        assertEquals("encrypted-bytes", String(downloaded))

        assertTrue(client.deleteBackup("test-token", "bk-1"))

        // Reject plaintext/non-.vaultx filenames
        try {
            client.uploadEncryptedBackup("test-token", folderId, "secrets.json", "plain".toByteArray())
            fail("Must reject non-.vaultx upload")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }
}
