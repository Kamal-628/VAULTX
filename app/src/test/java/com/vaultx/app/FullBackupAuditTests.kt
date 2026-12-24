package com.vaultx.app

import com.vaultx.app.backup.BackupArchiveCodec
import com.vaultx.app.backup.BackupBundle
import com.vaultx.app.backup.BackupDocumentFileBlob
import com.vaultx.app.backup.BackupPreferences
import com.vaultx.app.backup.DriveBackupManager
import com.vaultx.app.backup.VaultLockedForBackupException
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
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import javax.crypto.AEADBadTagException

/**
 * End-to-end synthetic tests covering ALL supported backup/restore categories,
 * duplicate prevention, locked-vault refusal, preferences, empty/partial vaults,
 * corruption/wrong passphrase, and account namespace isolation.
 */
class FullBackupAuditTests {

    private fun buildSyntheticFullBundle(): BackupBundle {
        val docs = listOf(
            VaultDocument(
                id = "doc_aadhaar",
                title = "Synthetic Aadhaar",
                category = DocumentCategories.AADHAAR,
                isFavorite = true,
                note = "Demo two-sided ID"
            ),
            VaultDocument(
                id = "doc_pan",
                title = "Synthetic PAN",
                category = DocumentCategories.PAN,
                isFavorite = false
            ),
            VaultDocument(
                id = "doc_dl",
                title = "Synthetic Driving Licence",
                category = DocumentCategories.DRIVING_LICENCE
            ),
            VaultDocument(
                id = "doc_pdf",
                title = "Synthetic Insurance Policy",
                category = DocumentCategories.INSURANCE
            )
        )
        val jpg1 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1, 2, 3)
        val jpg2 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 4, 5, 6)
        val pdf1 = "%PDF-".toByteArray(Charsets.US_ASCII)
        val files = listOf(
            BackupDocumentFileBlob(
                VaultDocumentFile("f_aadhaar_front", "doc_aadhaar", FileRole.FRONT, 0, "image/jpeg", "f_aadhaar_front.dat", com.vaultx.app.data.VaultRepository.sha256Hex(jpg1), jpg1.size.toLong(), false, "front.jpg", 100L),
                jpg1
            ),
            BackupDocumentFileBlob(
                VaultDocumentFile("f_aadhaar_back", "doc_aadhaar", FileRole.BACK, 1, "image/jpeg", "f_aadhaar_back.dat", com.vaultx.app.data.VaultRepository.sha256Hex(jpg2), jpg2.size.toLong(), false, "back.jpg", 200L),
                jpg2
            ),
            BackupDocumentFileBlob(
                VaultDocumentFile("f_pdf_1", "doc_pdf", FileRole.SINGLE, 0, "application/pdf", "f_pdf_1.dat", com.vaultx.app.data.VaultRepository.sha256Hex(pdf1), pdf1.size.toLong(), false, "policy.pdf", 300L),
                pdf1
            )
        )
        val payload = PasswordVaultPayload(
            entries = listOf(
                VaultEntry(
                    id = "pw_github",
                    type = VaultEntryType.LOGIN,
                    title = "Example Git",
                    category = "Work",
                    url = "https://git.example.org",
                    username = "synthetic_dev",
                    email = "dev@example.org",
                    password = "CurrentDemo!Password99",
                    totpSecret = "JBSWY3DPEHPK3PXP",
                    totpDigits = 6,
                    totpPeriod = 30,
                    totpAlgorithm = "SHA1",
                    notes = "Demo work login",
                    isFavorite = true,
                    passwordHistory = listOf(
                        PasswordHistoryItem("OldDemo!Password11", 1_700_000_100_000L),
                        PasswordHistoryItem("OlderDemo!Password22", 1_700_000_050_000L)
                    )
                ),
                VaultEntry(
                    id = "totp_standalone",
                    type = VaultEntryType.TOTP,
                    title = "Example Cloud 2FA",
                    username = "ops@example.org",
                    totpSecret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ",
                    totpDigits = 8,
                    totpPeriod = 60,
                    totpAlgorithm = "SHA256"
                ),
                VaultEntry(
                    id = "wifi_home",
                    type = VaultEntryType.WIFI,
                    title = "Demo Home Wi-Fi",
                    wifiSsid = "DemoNet_5G",
                    wifiSecurity = "WPA3",
                    password = "SyntheticWifiPass!88"
                ),
                VaultEntry(
                    id = "note_tax",
                    type = VaultEntryType.SECURE_NOTE,
                    title = "Synthetic Filing Checklist",
                    notes = "Item 1, Item 2"
                ),
                VaultEntry(
                    id = "trash_old",
                    type = VaultEntryType.LOGIN,
                    title = "Old Unused Site",
                    password = "OldSynthetic!Pass77",
                    deletedAt = 1_700_000_999_000L
                )
            ),
            walletCards = listOf(
                WalletBankCard(
                    id = "card_rupay",
                    title = "Daily Debit",
                    bank = "Demo National Bank",
                    holder = "SYNTHETIC USER A",
                    number = "6521000000004321",
                    expiry = "11/29",
                    network = "RuPay",
                    notes = "Primary UPI linked",
                    colorIndex = 1,
                    isFavorite = true
                ),
                WalletBankCard(
                    id = "card_visa",
                    title = "Travel Credit",
                    bank = "Example Global Bank",
                    holder = "SYNTHETIC USER A",
                    number = "4111000000001111",
                    expiry = "05/30",
                    network = "Visa",
                    colorIndex = 2
                )
            )
        )
        return BackupBundle(
            createdAt = 1_700_001_000_000L,
            appVersion = "0.2.0",
            passwordPayload = payload,
            documents = docs,
            documentFiles = files,
            preferences = BackupPreferences(
                themeMode = "DARK",
                preferGridView = true,
                ocrEnabled = true,
                lockTimeoutSeconds = 60
            )
        )
    }

    @Test
    fun fullBackupRoundTripsEverySupportedCategoryAndMetadata() {
        val original = buildSyntheticFullBundle()
        val summary = original.summary()
        assertEquals(4, summary.documents)
        assertEquals(3, summary.documentFiles)
        assertEquals(1, summary.favoriteDocuments)
        assertEquals(2, summary.walletCards)
        assertEquals(1, summary.passwords)
        assertEquals(2, summary.totpAccounts) // login w/ 2FA + standalone TOTP
        assertEquals(1, summary.wifiRecords)
        assertEquals(1, summary.secureNotes)
        assertEquals(1, summary.deletedEntries)

        val pass = "FullAudit!Passphrase2026"
        val encrypted = BackupArchiveCodec.encryptBackup(original, pass.toCharArray(), iterations = 100_000)

        // Verify zero plaintext leakage inside encrypted archive bytes
        val encText = String(encrypted, Charsets.UTF_8)
        assertFalse(encText.contains("6521000000004321"))
        assertFalse(encText.contains("CurrentDemo!Password99"))
        assertFalse(encText.contains("JBSWY3DPEHPK3PXP"))
        assertFalse(encText.contains("Synthetic Aadhaar"))

        val restored = BackupArchiveCodec.decryptBackup(encrypted, pass.toCharArray())
        assertEquals(4, restored.documents.size)
        assertEquals(3, restored.documentFiles.size)
        assertEquals(FileRole.FRONT, restored.documentFiles[0].meta.role)
        assertEquals(FileRole.BACK, restored.documentFiles[1].meta.role)
        assertEquals("doc_aadhaar", restored.documentFiles[0].meta.documentId)
        assertEquals("doc_aadhaar", restored.documentFiles[1].meta.documentId)
        assertArrayEquals(original.documentFiles[2].contentBytes, restored.documentFiles[2].contentBytes)

        // Verify wallet cards metadata
        assertEquals(2, restored.passwordPayload.walletCards.size)
        val rupay = restored.passwordPayload.walletCards.first { it.id == "card_rupay" }
        assertEquals("Demo National Bank", rupay.bank)
        assertEquals("6521000000004321", rupay.number)
        assertEquals("11/29", rupay.expiry)
        assertEquals("RuPay", rupay.network)
        assertEquals(1, rupay.colorIndex)
        assertTrue(rupay.isFavorite)

        // Verify password history & TOTP secret preservation
        val login = restored.passwordPayload.entries.first { it.id == "pw_github" }
        assertEquals(2, login.passwordHistory.size)
        assertEquals("OldDemo!Password11", login.passwordHistory[0].password)
        assertEquals("JBSWY3DPEHPK3PXP", login.totpSecret)
        val totp = restored.passwordPayload.entries.first { it.id == "totp_standalone" }
        assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", totp.totpSecret)
        assertEquals(8, totp.totpDigits)
        assertEquals(60, totp.totpPeriod)
        assertEquals("SHA256", totp.totpAlgorithm)

        // Verify non-secret preferences round-trip
        assertNotNull(restored.preferences)
        assertEquals(true, restored.preferences!!.preferGridView)
        assertEquals(60, restored.preferences!!.lockTimeoutSeconds)
    }

    @Test
    fun mergePayloadsPreventsDuplicatesAndPreservesExistingVault() {
        val full = buildSyntheticFullBundle().passwordPayload
        val existing = PasswordVaultPayload(
            entries = listOf(full.entries.first { it.id == "pw_github" }.copy(password = "LocalNewer!Pass")),
            walletCards = listOf(full.walletCards.first { it.id == "card_rupay" })
        )
        // Also pass an internal duplicate ID inside restored to verify idempotency
        val restoredWithDup = full.copy(
            walletCards = full.walletCards + full.walletCards.first { it.id == "card_visa" }
        )

        val (merged, stats) = PasswordVaultRepository.mergePayloads(existing, restoredWithDup)

        // Existing login must NOT be overwritten
        assertEquals("LocalNewer!Pass", merged.entries.first { it.id == "pw_github" }.password)
        assertEquals(1, stats.skippedLogins)
        assertEquals(1, stats.skippedTotp) // from duplicate pw_github
        assertEquals(1, stats.addedTotp)   // standalone TOTP added
        assertEquals(1, stats.addedWifi)
        assertEquals(1, stats.addedNotes)
        assertEquals(1, stats.addedDeleted)
        assertEquals(1, stats.addedCards)  // card_visa added once despite dup
        assertEquals(2, stats.skippedCards) // card_rupay (existing) + duplicate card_visa
        assertEquals(2, merged.walletCards.size)
        assertEquals(5, merged.entries.size)
    }

    @Test
    fun emptyAndPartialVaultsRoundTripCleanly() {
        val empty = BackupBundle()
        assertFalse(empty.summary().hasPasswordVaultData)
        val pass = "EmptyVault!Pass2026"
        val encEmpty = BackupArchiveCodec.encryptBackup(empty, pass.toCharArray(), iterations = 100_000)
        val decEmpty = BackupArchiveCodec.decryptBackup(encEmpty, pass.toCharArray())
        assertEquals(0, decEmpty.documents.size)
        assertEquals(0, decEmpty.passwordPayload.walletCards.size)
        assertEquals(0, decEmpty.passwordPayload.entries.size)

        val cardsOnly = BackupBundle(
            passwordPayload = PasswordVaultPayload(
                walletCards = listOf(
                    WalletBankCard("c_only", "Solo Card", "Demo Bank", "HOLDER", "4111222233334444")
                )
            )
        )
        assertTrue(cardsOnly.summary().hasPasswordVaultData)
        val decCards = BackupArchiveCodec.decryptBackup(
            BackupArchiveCodec.encryptBackup(cardsOnly, pass.toCharArray(), iterations = 100_000),
            pass.toCharArray()
        )
        assertEquals(1, decCards.passwordPayload.walletCards.size)
        assertEquals("Solo Card", decCards.passwordPayload.walletCards[0].title)
    }

    @Test
    fun corruptedArchiveAndWrongPassphraseAreRejected() {
        val bundle = buildSyntheticFullBundle()
        val pass = "CorrectBackup!Pass9"
        val archive = BackupArchiveCodec.encryptBackup(bundle, pass.toCharArray(), iterations = 100_000)

        try {
            BackupArchiveCodec.decryptBackup(archive, "WrongBackup!Pass0".toCharArray())
            fail("Expected AEADBadTagException for wrong passphrase")
        } catch (_: AEADBadTagException) {
            // Expected
        }

        // Flip a byte in the ciphertext region
        val tampered = archive.copyOf()
        val idx = tampered.size - 10
        tampered[idx] = if (tampered[idx] == 'A'.code.toByte()) 'B'.code.toByte() else 'A'.code.toByte()
        try {
            BackupArchiveCodec.decryptBackup(tampered, pass.toCharArray())
            fail("Expected exception for tampered archive")
        } catch (_: Exception) {
            // Expected
        }
    }

    @Test
    fun lockedVaultExceptionAndAccountIsolationHold() {
        val err = VaultLockedForBackupException()
        assertTrue(err.message.orEmpty().contains("Unlock"))

        val aNs = DriveBackupManager.accountNamespace("user.one@example.com")
        val bNs = DriveBackupManager.accountNamespace("user.two@example.com")
        assertNotEquals(aNs, bNs)
    }

    @Test
    fun restoreGateDistinguishesLockedVaultFreshDeviceAndEmptyArchive() {
        val fullSummary = buildSyntheticFullBundle().summary()
        val docsOnlySummary = BackupBundle(
            documents = buildSyntheticFullBundle().documents
        ).summary()
        val emptySummary = BackupBundle().summary()

        // Existing locked vault + archive has Wallet Cards/Passwords -> MUST prompt unlock first!
        assertEquals(
            com.vaultx.app.backup.RestoreGate.NEEDS_VAULT_UNLOCK,
            DriveBackupManager.evaluateRestoreGate(fullSummary, pwVaultExists = true, pwUnlocked = false)
        )
        // Existing unlocked vault + archive has Wallet Cards/Passwords -> READY to merge all!
        assertEquals(
            com.vaultx.app.backup.RestoreGate.READY,
            DriveBackupManager.evaluateRestoreGate(fullSummary, pwVaultExists = true, pwUnlocked = true)
        )
        // Fresh device (no vault yet) + archive has Wallet Cards/Passwords -> READY (auto-creates vault!)
        assertEquals(
            com.vaultx.app.backup.RestoreGate.READY,
            DriveBackupManager.evaluateRestoreGate(fullSummary, pwVaultExists = false, pwUnlocked = false)
        )
        // Older/partial archive containing documents but 0 cards & 0 passwords -> MUST warn user!
        assertEquals(
            com.vaultx.app.backup.RestoreGate.ARCHIVE_EMPTY_OF_CARDS_AND_PASSWORDS,
            DriveBackupManager.evaluateRestoreGate(docsOnlySummary, pwVaultExists = true, pwUnlocked = true)
        )
        // Completely empty archive -> READY (no warning needed for 0 docs)
        assertEquals(
            com.vaultx.app.backup.RestoreGate.READY,
            DriveBackupManager.evaluateRestoreGate(emptySummary, pwVaultExists = false, pwUnlocked = false)
        )
    }

    @Test
    fun walletCardMetadataPreservedWithoutForbiddenSecrets() {
        val cardWithNumber = WalletBankCard(
            id = "c_meta_1",
            title = "Salary Debit",
            bank = "Synthetic State Bank",
            holder = "DEMO HOLDER",
            number = "4532010000009999",
            expiry = "08/31",
            network = "Visa",
            notes = "Lounge access eligible",
            colorIndex = 3,
            isFavorite = true,
            createdAt = 1_700_555_000_000L
        )
        val cardWithoutNumber = WalletBankCard(
            id = "c_meta_2",
            title = "Fuel Card",
            bank = "Demo Axis Bank",
            holder = "DEMO HOLDER",
            number = "",
            expiry = "12/28",
            network = "Mastercard",
            notes = "Reference only",
            colorIndex = 0,
            isFavorite = false,
            createdAt = 1_700_555_111_000L
        )
        val rawJson = PasswordVaultRepository.serializePayload(
            PasswordVaultPayload(walletCards = listOf(cardWithNumber, cardWithoutNumber))
        ).lowercase()
        assertFalse(rawJson.contains("cvv"))
        assertFalse(rawJson.contains("atmpin"))
        assertFalse(rawJson.contains("upipin"))
        assertFalse(rawJson.contains("\"otp\""))

        val bundle = BackupBundle(
            passwordPayload = PasswordVaultPayload(walletCards = listOf(cardWithNumber, cardWithoutNumber))
        )
        val pass = "CardMeta!TestPass99"
        val roundTripped = BackupArchiveCodec.decryptBackup(
            BackupArchiveCodec.encryptBackup(bundle, pass.toCharArray(), iterations = 100_000),
            pass.toCharArray()
        )
        assertEquals(2, roundTripped.passwordPayload.walletCards.size)
        assertEquals(cardWithNumber, roundTripped.passwordPayload.walletCards[0])
        assertEquals(cardWithoutNumber, roundTripped.passwordPayload.walletCards[1])
    }

    @Test
    fun doubleRestoreIsIdempotentWithZeroDuplicates() {
        val full = buildSyntheticFullBundle().passwordPayload
        val (firstMerge, firstStats) = PasswordVaultRepository.mergePayloads(PasswordVaultPayload(), full)
        assertEquals(2, firstStats.addedCards)
        assertEquals(0, firstStats.skippedCards)
        assertEquals(1, firstStats.addedLogins)
        assertEquals(2, firstStats.addedTotp)
        assertEquals(1, firstStats.addedWifi)
        assertEquals(1, firstStats.addedNotes)
        assertEquals(1, firstStats.addedDeleted)

        val (secondMerge, secondStats) = PasswordVaultRepository.mergePayloads(firstMerge, full)
        assertEquals(0, secondStats.addedCards)
        assertEquals(2, secondStats.skippedCards)
        assertEquals(0, secondStats.addedLogins)
        assertEquals(1, secondStats.skippedLogins)
        assertEquals(0, secondStats.addedTotp)
        assertEquals(2, secondStats.skippedTotp)
        assertEquals(2, secondMerge.walletCards.size)
        assertEquals(5, secondMerge.entries.size)
    }

    @Test
    fun restoreSummaryNeverReportsCompleteWhenVaultWasLocked() {
        val lockedSummary = com.vaultx.app.backup.RestoreSummary(
            restoredDocs = 3,
            restoredDocFiles = 3,
            passwordVaultWasLocked = true,
            archiveSummary = buildSyntheticFullBundle().summary(),
            skippedReasons = listOf("Password & Card Vault was locked")
        )
        assertFalse(lockedSummary.isComplete)

        val completeSummary = lockedSummary.copy(
            passwordVaultWasLocked = false,
            vaultMerge = com.vaultx.app.passwords.VaultMergeResult(addedCards = 2, addedLogins = 1, addedTotp = 2),
            skippedReasons = emptyList()
        )
        assertTrue(completeSummary.isComplete)
        assertEquals(2, completeSummary.restoredCards)
    }
}
