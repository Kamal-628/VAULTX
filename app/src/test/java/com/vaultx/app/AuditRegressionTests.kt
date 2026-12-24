package com.vaultx.app

import com.vaultx.app.backup.BackupArchiveCodec
import com.vaultx.app.backup.BackupBundle
import com.vaultx.app.backup.BackupDocumentFileBlob
import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.data.FileRole
import com.vaultx.app.data.VaultDocument
import com.vaultx.app.data.VaultDocumentFile
import com.vaultx.app.passwords.PasswordHistoryItem
import com.vaultx.app.passwords.PasswordVaultPayload
import com.vaultx.app.passwords.PasswordVaultRepository
import com.vaultx.app.passwords.VaultEntry
import com.vaultx.app.passwords.VaultEntryType
import com.vaultx.app.wallet.WalletBankCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AuditRegressionTests {

    @Test
    fun backupCodecRejectsPathTraversalFileId() {
        val maliciousIds = listOf("../evil", "dir/file", "dir\\file", "..")
        for (badId in maliciousIds) {
            val bundle = BackupBundle(
                documents = listOf(
                    VaultDocument(
                        id = "doc_1",
                        title = "Demo",
                        category = DocumentCategories.PERSONAL
                    )
                ),
                documentFiles = listOf(
                    BackupDocumentFileBlob(
                        meta = VaultDocumentFile(
                            id = badId,
                            documentId = "doc_1",
                            role = FileRole.SINGLE,
                            sortOrder = 0,
                            mime = "image/png",
                            storageName = "$badId.dat",
                            sha256 = "abc",
                            sizeBytes = 4L,
                            isEncrypted = false,
                            originalName = "demo.png",
                            addedAt = 1_700_000_000_000L
                        ),
                        contentBytes = byteArrayOf(1, 2, 3, 4)
                    )
                )
            )
            val pass = "BackupAudit!Pass2026"
            val archive = BackupArchiveCodec.encryptBackup(bundle, pass.toCharArray(), iterations = 100_000)
            try {
                BackupArchiveCodec.decryptBackup(archive, pass.toCharArray())
                fail("Expected IllegalArgumentException for path traversal file id: $badId")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message.orEmpty().contains("Invalid file identifier"))
            }
        }
    }

    @Test
    fun backupCodecRejectsUnsupportedMimeType() {
        val bundle = BackupBundle(
            documents = listOf(
                VaultDocument(
                    id = "doc_mime",
                    title = "BadMime",
                    category = DocumentCategories.OTHER
                )
            ),
            documentFiles = listOf(
                BackupDocumentFileBlob(
                    meta = VaultDocumentFile(
                        id = "file_ok_id",
                        documentId = "doc_mime",
                        role = FileRole.SINGLE,
                        sortOrder = 0,
                        mime = "application/x-executable",
                        storageName = "file_ok_id.dat",
                        sha256 = "abc",
                        sizeBytes = 4L,
                        isEncrypted = false,
                        originalName = "bad.bin",
                        addedAt = 1_700_000_000_000L
                    ),
                    contentBytes = byteArrayOf(1, 2, 3, 4)
                )
            )
        )
        val pass = "BackupAudit!Pass2026"
        val archive = BackupArchiveCodec.encryptBackup(bundle, pass.toCharArray(), iterations = 100_000)
        try {
            BackupArchiveCodec.decryptBackup(archive, pass.toCharArray())
            fail("Expected IllegalArgumentException for unsupported MIME type")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("Unsupported MIME"))
        }
    }

    @Test
    fun passwordVaultSerializationPreservesAllFields() {
        val payload = PasswordVaultPayload(
            entries = listOf(
                VaultEntry(
                    id = "entry_login",
                    type = VaultEntryType.LOGIN,
                    title = "Example Portal",
                    category = "Work",
                    url = "https://portal.example.org/login",
                    username = "demo.user",
                    email = "demo@example.org",
                    password = "CurrentStrong!Password9",
                    totpSecret = "JBSWY3DPEHPK3PXP",
                    totpDigits = 8,
                    totpPeriod = 60,
                    totpAlgorithm = "SHA256",
                    notes = "Synthetic note",
                    isFavorite = true,
                    passwordHistory = listOf(
                        PasswordHistoryItem("OldPass!1234", 1_700_000_100_000L)
                    ),
                    createdAt = 1_700_000_000_000L,
                    updatedAt = 1_700_000_200_000L,
                    deletedAt = 1_700_000_300_000L
                ),
                VaultEntry(
                    id = "entry_wifi",
                    type = VaultEntryType.WIFI,
                    title = "Studio Wi-Fi",
                    wifiSsid = "Studio_5G",
                    wifiSecurity = "WPA3",
                    password = "WifiDemoPassword123!"
                )
            ),
            walletCards = listOf(
                WalletBankCard(
                    id = "card_1",
                    title = "Travel Debit",
                    bank = "Demo Bank",
                    holder = "A. USER",
                    number = "6521 0000 0000 1234",
                    expiry = "08/29",
                    network = "RuPay",
                    colorIndex = 2,
                    isFavorite = true
                )
            ),
            updatedAt = 1_700_000_400_000L
        )

        val roundTripped = PasswordVaultRepository.deserializePayload(
            PasswordVaultRepository.serializePayload(payload)
        )

        assertEquals(2, roundTripped.entries.size)
        val login = roundTripped.entries.first { it.id == "entry_login" }
        assertEquals("JBSWY3DPEHPK3PXP", login.totpSecret)
        assertEquals(8, login.totpDigits)
        assertEquals(60, login.totpPeriod)
        assertEquals("SHA256", login.totpAlgorithm)
        assertEquals(true, login.isFavorite)
        assertEquals(1_700_000_300_000L, login.deletedAt)
        assertEquals(1, login.passwordHistory.size)
        assertEquals("OldPass!1234", login.passwordHistory[0].password)

        val wifi = roundTripped.entries.first { it.id == "entry_wifi" }
        assertEquals(VaultEntryType.WIFI, wifi.type)
        assertEquals("Studio_5G", wifi.wifiSsid)
        assertEquals("WPA3", wifi.wifiSecurity)

        assertEquals(1, roundTripped.walletCards.size)
        assertEquals("RuPay", roundTripped.walletCards[0].network)
        assertEquals(true, roundTripped.walletCards[0].isFavorite)
    }

    @Test
    fun backupArchiveRoundTripsValidMimeAndVaultPayload() {
        val bundle = BackupBundle(
            createdAt = 1_700_000_500_000L,
            appVersion = "1.0.0",
            passwordPayload = PasswordVaultPayload(
                entries = listOf(
                    VaultEntry(
                        id = "e1",
                        title = "Demo Site",
                        username = "tester",
                        password = "Synthetic!Password42"
                    )
                )
            ),
            documents = listOf(
                VaultDocument(
                    id = "doc_valid",
                    title = "Sample PDF",
                    category = DocumentCategories.PERSONAL
                )
            ),
            documentFiles = listOf(
                BackupDocumentFileBlob(
                    meta = VaultDocumentFile(
                        id = "file_pdf_1",
                        documentId = "doc_valid",
                        role = FileRole.SINGLE,
                        sortOrder = 0,
                        mime = "application/pdf",
                        storageName = "file_pdf_1.dat",
                        sha256 = com.vaultx.app.data.VaultRepository.sha256Hex("%PDF-".toByteArray(Charsets.US_ASCII)),
                        sizeBytes = 5L,
                        isEncrypted = false,
                        originalName = "sample.pdf",
                        addedAt = 1_700_000_500_000L
                    ),
                    contentBytes = "%PDF-".toByteArray(Charsets.US_ASCII)
                )
            )
        )
        val pass = "ValidArchive!Pass99"
        val archive = BackupArchiveCodec.encryptBackup(bundle, pass.toCharArray(), iterations = 100_000)
        val restored = BackupArchiveCodec.decryptBackup(archive, pass.toCharArray())

        assertEquals(1, restored.documents.size)
        assertEquals("Sample PDF", restored.documents[0].title)
        assertEquals(1, restored.documentFiles.size)
        assertEquals("application/pdf", restored.documentFiles[0].meta.mime)
        assertEquals("file_pdf_1.dat", restored.documentFiles[0].meta.storageName)
        assertEquals(1, restored.passwordPayload.entries.size)
        assertEquals("Synthetic!Password42", restored.passwordPayload.entries[0].password)
    }
}
