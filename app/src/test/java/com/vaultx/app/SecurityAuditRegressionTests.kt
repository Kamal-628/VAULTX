package com.vaultx.app

import com.vaultx.app.backup.BackupArchiveCodec
import com.vaultx.app.backup.GoogleDriveClient
import com.vaultx.app.backup.HttpsDriveTransport
import com.vaultx.app.passwords.CsvImporter
import com.vaultx.app.passwords.PasswordVaultPayload
import com.vaultx.app.passwords.PasswordVaultRepository
import com.vaultx.app.passwords.passkeys.PasskeyRecord
import com.vaultx.app.passwords.passkeys.PasskeyWebAuthn
import com.vaultx.app.security.PinManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Regression tests for every vulnerability fixed during the Complete Security Audit.
 */
class SecurityAuditRegressionTests {

    @Test
    fun driveIdValidationAndQueryEscapingBlockInjection() {
        assertEquals("1AbC_dEf-99", GoogleDriveClient.validateDriveId("1AbC_dEf-99"))
        assertEquals("VAULTX\\'s \\\\ Backups", GoogleDriveClient.escapeDriveQueryLiteral("VAULTX's \\ Backups"))

        val maliciousIds = listOf(
            "../other",
            "id?fields=*",
            "id#frag",
            "abc' or '1'='1",
            "",
            "id with space",
            "a".repeat(201)
        )
        maliciousIds.forEach { bad ->
            try {
                GoogleDriveClient.validateDriveId(bad)
                fail("Expected IllegalArgumentException for malicious Drive ID: $bad")
            } catch (_: IllegalArgumentException) {
                // Expected
            }
        }
    }

    @Test
    fun httpsTransportRefusesPlainHttpUrls() {
        val transport = HttpsDriveTransport()
        try {
            transport.request("GET", "http://evil.example.com/files", mapOf("Authorization" to "Bearer tok"))
            fail("Expected refusal of non-HTTPS URL")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }

    @Test
    fun autofillMatcherBlocksPhishingSubstringsAndAllowsExactOrSubdomain() {
        // Legitimate matches
        assertTrue(PasswordVaultRepository.matchesAutofillTarget("github.com", "https://github.com/login", "GitHub"))
        assertTrue(PasswordVaultRepository.matchesAutofillTarget("login.github.com", "https://github.com", "GitHub"))
        assertTrue(PasswordVaultRepository.matchesAutofillTarget("com.github.android", "https://github.com", "GitHub"))
        assertTrue(PasswordVaultRepository.matchesAutofillTarget("bank.example.com", "https://bank.example.com", "Bank"))

        // Phishing / attacker apps MUST NOT match
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("evil-github.com", "https://github.com", "GitHub"))
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("com.phish.github.com.stealer", "https://github.com", "GitHub"))
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("com.fake.bank.stealer", "https://bank.com", "Bank"))
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("com.stealer.google", "https://google.com", "Google"))
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("ab", "https://ab.com", "AB"))
    }

    @Test
    fun pinLockoutResistsForwardWallClockTamperingWhileBooted() {
        val nowWall = 1_700_000_000_000L
        val wallUntil = nowWall + 300_000L // 5 min lockout
        val nowMono = 50_000L
        val monoUntil = nowMono + 300_000L

        // Attacker jumps wall clock forward 1 hour — monotonic lockout STILL blocks!
        val remAfterWallJump = PinManager.computeEffectiveRemainingLockoutMs(
            nowWallMs = nowWall + 3_600_000L,
            lockoutUntilWallMs = wallUntil,
            nowMonoMs = nowMono + 10_000L,
            lockoutUntilMonoMs = monoUntil
        )
        assertEquals(290_000L, remAfterWallJump)

        // Attacker jumps wall clock backward 1 year — clamped cleanly to MAX_LOCKOUT_MS!
        val remAfterBackJump = PinManager.computeEffectiveRemainingLockoutMs(
            nowWallMs = nowWall - 31_536_000_000L,
            lockoutUntilWallMs = wallUntil,
            nowMonoMs = nowMono + 310_000L,
            lockoutUntilMonoMs = monoUntil
        )
        assertEquals(PinManager.MAX_LOCKOUT_MS, remAfterBackJump)

        // Both clocks elapsed past lockout -> unlocked
        val expired = PinManager.computeEffectiveRemainingLockoutMs(
            nowWallMs = wallUntil + 1_000L,
            lockoutUntilWallMs = wallUntil,
            nowMonoMs = monoUntil + 1_000L,
            lockoutUntilMonoMs = monoUntil
        )
        assertEquals(0L, expired)
    }

    @Test
    fun passkeyForeignKeystoreAliasIsStrippedOnDeserializeAndShortChallengeRejected() {
        val badAliasJson = """
            {
              "entries": [],
              "walletCards": [],
              "passkeys": [
                {
                  "id": "pk_bad",
                  "credentialId": "cred_bad",
                  "rpId": "example.com",
                  "keystoreAlias": "vaultx_pin_meta_aes_v1"
                }
              ]
            }
        """.trimIndent()
        val parsed = PasswordVaultRepository.deserializePayload(badAliasJson)
        assertEquals("", parsed.passkeys[0].keystoreAlias)
        assertFalse(parsed.passkeys[0].isUsableOnDevice)

        // Short challenge rejected
        assertFalse(PasskeyWebAuthn.isValidChallenge(""))
        assertFalse(PasskeyWebAuthn.isValidChallenge("Y2hhbGxlbmdl")) // 9 bytes < 16
        assertTrue(PasskeyWebAuthn.isValidChallenge("c3ludGhldGljLWNoYWxsZW5nZS0xMjM0NTY")) // 26 bytes >= 16

        try {
            PasskeyWebAuthn.parseGetOptions("""{"rpId":"example.com","challenge":"Y2hhbGxlbmdl"}""")
            fail("Expected rejection of short WebAuthn challenge")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }

    @Test
    fun backupDecryptRejectsOversizedArchiveAndCsvImporterEnforcesSizeCap() {
        val oversized = ByteArray(BackupArchiveCodec.MAX_ARCHIVE_BYTES + 1)
        try {
            BackupArchiveCodec.decryptBackup(oversized, "ValidPass!123".toCharArray())
            fail("Expected rejection of oversized backup archive")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        val bigCsv = "a".repeat(CsvImporter.MAX_CSV_BYTES + 10)
        try {
            CsvImporter.parseRows(bigCsv)
            fail("Expected rejection of oversized CSV")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }
}
