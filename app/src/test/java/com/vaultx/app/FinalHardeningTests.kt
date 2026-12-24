package com.vaultx.app

import com.vaultx.app.backup.DriveBackupManager
import com.vaultx.app.data.OrganizerSettings
import com.vaultx.app.data.SearchEngine
import com.vaultx.app.security.MetadataCipher
import com.vaultx.app.security.PortableCrypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the Final Pre-Release Security Hardening pass:
 * - Field-level AES-256-GCM MetadataCipher (round-trip, unique nonces, no double-encrypt,
 *   legacy plaintext migration compatibility, tampered ciphertext graceful fallback)
 * - FLAG_SECURE enabled by default
 * - Multi-account Drive namespace isolation
 */
class FinalHardeningTests {

    private fun testAesGcmCipher(key: ByteArray = PortableCrypto.randomBytes(32)): MetadataCipher =
        MetadataCipher(
            encryptBlock = { plain ->
                PortableCrypto.aesGcmEncrypt(plain, key, MetadataCipher.AAD)
            },
            decryptBlock = { iv, ct ->
                PortableCrypto.aesGcmDecrypt(ct, key, iv, MetadataCipher.AAD)
            }
        )

    @Test
    fun metadataCipherEncryptsWithUniqueNoncesAndDecryptsCleanly() {
        val cipher = testAesGcmCipher()
        val original = "Aadhaar Front — Demo User"

        val enc1 = cipher.encryptIfPlain(original)
        val enc2 = cipher.encryptIfPlain(original)

        assertTrue(MetadataCipher.isEncrypted(enc1))
        assertTrue(MetadataCipher.isEncrypted(enc2))
        assertFalse(enc1.contains("Aadhaar"))
        assertFalse(enc1.contains("Demo User"))
        // Randomized GCM nonces must produce distinct ciphertexts every time
        assertNotEquals(enc1, enc2)

        assertEquals(original, cipher.decryptIfEncrypted(enc1))
        assertEquals(original, cipher.decryptIfEncrypted(enc2))

        // Must never double-encrypt already encrypted strings
        assertEquals(enc1, cipher.encryptIfPlain(enc1))
        // Empty strings remain empty
        assertEquals("", cipher.encryptIfPlain(""))
        assertEquals("", cipher.decryptIfEncrypted(""))
    }

    @Test
    fun metadataCipherSupportsLegacyPlaintextAndRejectsTamperingGracefully() {
        val cipher = testAesGcmCipher()
        val otherKeyCipher = testAesGcmCipher()

        // Legacy plaintext rows from older versions read cleanly with zero data loss
        assertEquals("Legacy PAN Title", cipher.decryptIfEncrypted("Legacy PAN Title"))

        // Wrong key / corrupted ciphertext never crashes or returns bogus plaintext
        val encrypted = cipher.encryptIfPlain("Sensitive Note 123")
        assertEquals(MetadataCipher.UNREADABLE_FALLBACK, otherKeyCipher.decryptIfEncrypted(encrypted))
        assertEquals(MetadataCipher.UNREADABLE_FALLBACK, cipher.decryptIfEncrypted("enc:v1:malformed"))
        val tampered = encrypted.dropLast(2) + if (encrypted.endsWith("AA")) "BB" else "AA"
        assertEquals(MetadataCipher.UNREADABLE_FALLBACK, cipher.decryptIfEncrypted(tampered))
    }

    @Test
    fun flagSecureDefaultsToEnabledForNewInstalls() {
        assertTrue(OrganizerSettings().flagSecureEnabled)
        assertTrue(OrganizerSettings().encryptionEnabled)
    }

    @Test
    fun migrationStreamVerifierRejectsCorruptedOrEmptyStreams() {
        val data = "Synthetic PDF Document Payload".toByteArray(Charsets.UTF_8)
        val expectedSha = com.vaultx.app.data.VaultRepository.sha256Hex(data)

        assertTrue(
            com.vaultx.app.data.VaultRepository.verifyStreamMatchesSha256(
                data.inputStream(),
                expectedSha,
                data.size.toLong()
            )
        )
        // Corrupted byte must fail verification so original file is never deleted
        val corrupted = data.copyOf().apply { this[0] = (this[0].toInt() xor 0xFF).toByte() }
        assertFalse(
            com.vaultx.app.data.VaultRepository.verifyStreamMatchesSha256(
                corrupted.inputStream(),
                expectedSha,
                data.size.toLong()
            )
        )
        // Truncated or empty stream must fail
        assertFalse(
            com.vaultx.app.data.VaultRepository.verifyStreamMatchesSha256(
                ByteArray(0).inputStream(),
                expectedSha,
                0L
            )
        )
        assertFalse(
            com.vaultx.app.data.VaultRepository.verifyStreamMatchesSha256(
                data.copyOf(5).inputStream(),
                expectedSha,
                data.size.toLong()
            )
        )
    }

    @Test
    fun driveAccountIsolationAndAliasSearchWorkCleanly() {
        val nsA = DriveBackupManager.accountNamespace("alice@example.org")
        val nsB = DriveBackupManager.accountNamespace("bob@example.org")
        assertNotEquals(nsA, nsB)
        assertNotEquals(
            DriveBackupManager.acctKey("alice@example.org", "history"),
            DriveBackupManager.acctKey("bob@example.org", "history")
        )
        assertTrue("PAN" in SearchEngine.resolveAliasCategories("pan card"))
        assertTrue("Driving Licence" in SearchEngine.resolveAliasCategories("dl"))
        assertTrue("Aadhaar" in SearchEngine.resolveAliasCategories("aadhar"))
    }
}
