package com.vaultx.app

import com.vaultx.app.backup.BackupArchiveCodec
import com.vaultx.app.backup.GoogleDriveClient
import com.vaultx.app.backup.HttpsDriveTransport
import com.vaultx.app.passwords.AutofillBrowserVerifier
import com.vaultx.app.passwords.CsvImporter
import com.vaultx.app.passwords.PasswordVaultPayload
import com.vaultx.app.passwords.PasswordVaultRepository
import com.vaultx.app.passwords.PublicSuffixRules
import com.vaultx.app.passwords.PublicSuffixSection
import com.vaultx.app.passwords.VaultEntry
import com.vaultx.app.passwords.VaultEntryType
import com.vaultx.app.passwords.passkeys.PasskeyRecord
import com.vaultx.app.passwords.passkeys.PasskeyWebAuthn
import com.vaultx.app.security.PinManager
import com.vaultx.app.security.PortableCrypto
import com.vaultx.app.wallet.WalletBankCard
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import javax.crypto.AEADBadTagException

/**
 * Regression tests for every vulnerability fixed during the Complete Security Audit.
 */
class SecurityAuditRegressionTests {

    @Before
    fun loadOfficialPsl() {
        val pslFile = listOf(
            File("src/main/assets/public_suffix_list.dat"),
            File("app/src/main/assets/public_suffix_list.dat")
        ).first { it.isFile }
        pslFile.inputStream().use { PublicSuffixRules.loadFromStream(it) }
    }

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
    fun autofillMatcherEnforcesStrictDomainPublicSuffixAndExactPackageMatching() {
        // Verified web-domain matches (isWebDomain = true)
        assertTrue(PasswordVaultRepository.matchesAutofillTarget("github.com", "https://github.com/login", "GitHub", isWebDomain = true))
        assertTrue(PasswordVaultRepository.matchesAutofillTarget("login.github.com", "https://github.com", "GitHub", isWebDomain = true))
        assertTrue(PasswordVaultRepository.matchesAutofillTarget("bank.example.com", "https://bank.example.com", "Bank", isWebDomain = true))
        assertTrue(PasswordVaultRepository.matchesAutofillTarget("sub.bank.co.uk", "https://bank.co.uk", "UK Bank", isWebDomain = true))

        // Reverse-subdomain & phishing web domains MUST NOT match
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("github.com", "https://admin.github.com", "GitHub", isWebDomain = true))
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("evil-github.com", "https://github.com", "GitHub", isWebDomain = true))
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("https://evil.com@github.com", "https://github.com", "GitHub", isWebDomain = true))
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("co.uk", "https://bank.co.uk", "UK Bank", isWebDomain = true))
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("gov.in", "https://portal.gov.in", "Portal", isWebDomain = true))
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("foo.co.uk", "https://co.uk", "PublicSuffix", isWebDomain = true))
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("evil.github.io", "https://github.io", "Pages", isWebDomain = true))
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("ab", "https://ab.com", "AB", isWebDomain = true))

        // Native Android package matching (isWebDomain = false): EXACT package match only!
        assertTrue(PasswordVaultRepository.matchesAutofillTarget("com.github.android", "com.github.android", "GitHub", isWebDomain = false))
        assertTrue(PasswordVaultRepository.matchesAutofillTarget("com.github.android", "androidapp://com.github.android", "GitHub", isWebDomain = false))

        // Unverified com.<brand>.* prefix spoofing MUST NOT match web URLs
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("com.github.android", "https://github.com", "GitHub", isWebDomain = false))
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("com.github.evil.stealer", "https://github.com", "GitHub", isWebDomain = false))
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("com.phish.github.com.stealer", "https://github.com", "GitHub", isWebDomain = false))
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("com.fake.bank.stealer", "https://bank.com", "Bank", isWebDomain = false))
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("com.stealer.google", "https://google.com", "Google", isWebDomain = false))

        // Title fallback MUST NOT match unrelated package or empty URL
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("com.evil.app", "", "Com Evil App", isWebDomain = false))
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("com.evil.app", "https://other.example.com", "Com Evil App", isWebDomain = false))
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("github.com", "", "GitHubCom", isWebDomain = true))

        // Official bundled PSL checks (metadata, SHA-256, ICANN/PRIVATE, wildcard, exception, IDN, unknown, fail-closed)
        val pslFile = listOf(
            File("src/main/assets/public_suffix_list.dat"),
            File("app/src/main/assets/public_suffix_list.dat")
        ).first { it.isFile }
        val actualSha = MessageDigest.getInstance("SHA-256")
            .digest(pslFile.readBytes())
            .joinToString("") { "%02x".format(it) }
        assertEquals(PublicSuffixRules.BUNDLED_SHA256, actualSha)

        val parsed = pslFile.inputStream().use { PublicSuffixRules.parse(it) }
        assertEquals(PublicSuffixRules.BUNDLED_VERSION, parsed.version)
        assertEquals(PublicSuffixRules.BUNDLED_COMMIT, parsed.commit)
        assertTrue(parsed.icannRuleCount > 6000)
        assertTrue(parsed.privateRuleCount > 3000)

        // Standard ICANN multi-label suffixes
        assertEquals(PublicSuffixSection.ICANN, PublicSuffixRules.match("co.uk")?.section)
        assertTrue(PublicSuffixRules.isPublicSuffix("com"))
        assertTrue(PublicSuffixRules.isPublicSuffix("co.uk"))
        assertTrue(PublicSuffixRules.isPublicSuffix("gov.in"))
        assertTrue(PublicSuffixRules.isPublicSuffix("pvt.k12.ma.us"))
        assertFalse(PublicSuffixRules.isRegistrableOrSubdomain("co.uk"))
        assertFalse(PublicSuffixRules.isRegistrableOrSubdomain("gov.in"))
        assertFalse(PublicSuffixRules.isRegistrableOrSubdomain("pvt.k12.ma.us"))
        assertTrue(PublicSuffixRules.isRegistrableOrSubdomain("bank.co.uk"))
        assertEquals("bank.co.uk", PublicSuffixRules.match("login.bank.co.uk")?.registrableDomain)

        // PRIVATE section suffixes (e.g., github.io, netlify.app, blogspot.com)
        assertEquals(PublicSuffixSection.PRIVATE, PublicSuffixRules.match("github.io")?.section)
        assertTrue(PublicSuffixRules.isPublicSuffix("github.io"))
        assertTrue(PublicSuffixRules.isPublicSuffix("netlify.app"))
        assertFalse(PublicSuffixRules.isRegistrableOrSubdomain("github.io"))
        assertTrue(PublicSuffixRules.isRegistrableOrSubdomain("alice.github.io"))
        assertEquals("alice.github.io", PublicSuffixRules.match("docs.alice.github.io")?.registrableDomain)

        // Wildcard rules (*.ck, *.kawasaki.jp)
        assertTrue(PublicSuffixRules.isPublicSuffix("foo.ck"))
        assertEquals("*.ck", PublicSuffixRules.match("foo.ck")?.matchedRule)
        assertFalse(PublicSuffixRules.isRegistrableOrSubdomain("foo.ck"))
        assertTrue(PublicSuffixRules.isRegistrableOrSubdomain("bar.foo.ck"))
        assertEquals("bar.foo.ck", PublicSuffixRules.match("sub.bar.foo.ck")?.registrableDomain)
        assertTrue(PublicSuffixRules.isPublicSuffix("sub.kawasaki.jp"))

        // Exception rules (!www.ck, !city.kawasaki.jp) override wildcards
        val ckExc = PublicSuffixRules.match("www.ck")!!
        assertTrue(ckExc.isException)
        assertEquals("!www.ck", ckExc.matchedRule)
        assertEquals("ck", ckExc.publicSuffix)
        assertEquals("www.ck", ckExc.registrableDomain)
        assertTrue(PublicSuffixRules.isRegistrableOrSubdomain("www.ck"))
        assertEquals("www.ck", AutofillBrowserVerifier.normalizeWebDomain("www.ck"))
        assertEquals("city.kawasaki.jp", PublicSuffixRules.match("sub.city.kawasaki.jp")?.registrableDomain)

        // IDN normalization (Unicode <-> Punycode ASCII)
        assertTrue(PublicSuffixRules.isPublicSuffix("公司.cn"))
        assertFalse(PublicSuffixRules.isRegistrableOrSubdomain("公司.cn"))
        assertTrue(PublicSuffixRules.isRegistrableOrSubdomain("example.公司.cn"))
        assertEquals("example.xn--55qx5d.cn", PublicSuffixRules.match("example.公司.cn")?.registrableDomain)
        assertEquals("example.xn--55qx5d.cn", AutofillBrowserVerifier.normalizeWebDomain("Example.公司.cn"))
        assertTrue(PublicSuffixRules.isPublicSuffix("aéroport.ci"))

        // Unknown TLD falls back to official PSL default "*" rule (1 rightmost label)
        val unknown = PublicSuffixRules.match("app.invalidtldxyz")!!
        assertEquals(PublicSuffixSection.DEFAULT, unknown.section)
        assertEquals("*", unknown.matchedRule)
        assertEquals("invalidtldxyz", unknown.publicSuffix)
        assertEquals("app.invalidtldxyz", unknown.registrableDomain)
        assertTrue(PublicSuffixRules.isPublicSuffix("invalidtldxyz"))
        assertFalse(PublicSuffixRules.isRegistrableOrSubdomain("invalidtldxyz"))
        assertTrue(PublicSuffixRules.isRegistrableOrSubdomain("app.invalidtldxyz"))
        assertFalse(PasswordVaultRepository.matchesAutofillTarget("invalidtldxyz", "https://app.invalidtldxyz", "X", isWebDomain = true))

        // Unloaded state MUST fail closed
        PublicSuffixRules.resetForTesting()
        try {
            assertFalse(PublicSuffixRules.isLoaded())
            assertTrue(PublicSuffixRules.isPublicSuffix("github.com"))
            assertFalse(PublicSuffixRules.isRegistrableOrSubdomain("github.com"))
        } finally {
            pslFile.inputStream().use { PublicSuffixRules.loadFromStream(it) }
        }
        assertTrue(PublicSuffixRules.isLoaded())
    }

    @Test
    fun browserVerifierFailsClosedAndBlocksUnverifiedCertsAndMalformedWebDomains() {
        // Production allowlist MUST remain empty until official browser certs are independently verified.
        assertTrue(AutofillBrowserVerifier.VERIFIED_BROWSERS.isEmpty())

        val fakeCertA = "a".repeat(64)
        val fakeCertB = "b".repeat(64)
        val syntheticAllowlist = mapOf("com.example.browser" to setOf(fakeCertA))

        // Default production allowlist fails closed to exact package matching
        val defaultResolved = AutofillBrowserVerifier.resolveTarget(
            callingPackage = "com.example.browser",
            signingCertSha256Hexes = listOf(fakeCertA),
            scopedWebDomain = "github.com"
        )
        assertEquals("com.example.browser" to false, defaultResolved)

        // Verified browser + matching cert allows normalized webDomain
        val verifiedResolved = AutofillBrowserVerifier.resolveTarget(
            callingPackage = "com.example.browser",
            signingCertSha256Hexes = listOf(fakeCertA),
            scopedWebDomain = "https://unused",
            allowlist = syntheticAllowlist
        )
        // Scheme in webDomain is rejected -> falls back to package-only
        assertEquals("com.example.browser" to false, verifiedResolved)

        val validBrowserDomain = AutofillBrowserVerifier.resolveTarget(
            callingPackage = "com.example.browser",
            signingCertSha256Hexes = listOf(fakeCertA),
            scopedWebDomain = "login.github.com",
            allowlist = syntheticAllowlist
        )
        assertEquals("login.github.com" to true, validBrowserDomain)

        // Same package name with WRONG signing certificate MUST fail closed!
        val spoofedCertResolved = AutofillBrowserVerifier.resolveTarget(
            callingPackage = "com.example.browser",
            signingCertSha256Hexes = listOf(fakeCertB),
            scopedWebDomain = "github.com",
            allowlist = syntheticAllowlist
        )
        assertEquals("com.example.browser" to false, spoofedCertResolved)

        // Unknown app claiming webDomain MUST fail closed to package-only
        val maliciousAppResolved = AutofillBrowserVerifier.resolveTarget(
            callingPackage = "com.evil.webviewapp",
            signingCertSha256Hexes = listOf(fakeCertB),
            scopedWebDomain = "github.com",
            allowlist = syntheticAllowlist
        )
        assertEquals("com.evil.webviewapp" to false, maliciousAppResolved)

        // Malformed / public-suffix webDomains rejected
        assertNull(AutofillBrowserVerifier.normalizeWebDomain("https://evil.com@github.com"))
        assertNull(AutofillBrowserVerifier.normalizeWebDomain("evil.com\\github.com"))
        assertNull(AutofillBrowserVerifier.normalizeWebDomain("github.com/login"))
        assertNull(AutofillBrowserVerifier.normalizeWebDomain("co.uk"))
        assertNull(AutofillBrowserVerifier.normalizeWebDomain("com"))
        assertNull(AutofillBrowserVerifier.normalizeWebDomain("   "))
        assertEquals("github.com", AutofillBrowserVerifier.normalizeWebDomain("www.GitHub.com."))
    }

    @Test
    fun reencryptEnvelopePreservesAllDataAndVaultKeyWithoutInMemoryPayload() {
        val originalPayload = PasswordVaultPayload(
            entries = listOf(
                VaultEntry(
                    id = "e_login",
                    type = VaultEntryType.LOGIN,
                    title = "Synthetic Mail",
                    url = "https://mail.example.org",
                    username = "alice",
                    password = "Entry!Password99",
                    totpSecret = "JBSWY3DPEHPK3PXP"
                )
            ),
            walletCards = listOf(
                WalletBankCard(
                    id = "c_1",
                    title = "Demo Card",
                    bank = "Example Bank",
                    holder = "ALICE",
                    number = "4111000000001234"
                )
            ),
            passkeys = listOf(
                PasskeyRecord(
                    id = "pk_1",
                    credentialIdB64Url = "cred_1",
                    rpId = "example.org",
                    keystoreAlias = "vaultx_pk_0123456789abcdef01234567",
                    origin = PasskeyWebAuthn.computeAndroidOrigin("cert".toByteArray()),
                    signCount = 4L
                )
            )
        )
        val oldPw = "OldMaster!Pass2026"
        val newPw = "NewMaster!Pass2027"
        val plainBytes = PasswordVaultRepository.serializePayload(originalPayload).toByteArray(Charsets.UTF_8)
        val (origEnv, origVk) = PortableCrypto.sealWithNewKey(
            plaintext = plainBytes,
            password = oldPw.toCharArray(),
            format = PasswordVaultRepository.FORMAT,
            version = PasswordVaultRepository.VERSION,
            keyAad = PasswordVaultRepository.KEY_AAD,
            dataAad = PasswordVaultRepository.DATA_AAD,
            iterations = 100_000
        )
        val origRaw = PasswordVaultRepository.encodeEnvelope(origEnv)

        // Wrong current password returns null without throwing
        assertNull(
            PasswordVaultRepository.reencryptEnvelope(
                rawEnvelope = origRaw,
                currentPassword = "WrongCurrent!Pass".toCharArray(),
                newPassword = newPw.toCharArray(),
                iterations = 100_000
            )
        )

        // Short new password rejected
        try {
            PasswordVaultRepository.reencryptEnvelope(
                rawEnvelope = origRaw,
                currentPassword = oldPw.toCharArray(),
                newPassword = "short".toCharArray(),
                iterations = 100_000
            )
            fail("Expected rejection of <8 char new master password")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        // Valid re-encryption (simulating locked state — zero in-memory payload passed!)
        val updatedRaw = PasswordVaultRepository.reencryptEnvelope(
            rawEnvelope = origRaw,
            currentPassword = oldPw.toCharArray(),
            newPassword = newPw.toCharArray(),
            iterations = 100_000
        )!!
        val updatedEnv = PasswordVaultRepository.decodeEnvelope(updatedRaw)

        // Fresh random salt and IVs generated
        assertNotEquals(origEnv.header.saltB64, updatedEnv.header.saltB64)
        assertNotEquals(origEnv.header.keyIvB64, updatedEnv.header.keyIvB64)
        assertNotEquals(origEnv.header.dataIvB64, updatedEnv.header.dataIvB64)

        // Old password MUST fail
        try {
            PortableCrypto.unwrapKey(
                updatedEnv.header,
                oldPw.toCharArray(),
                PasswordVaultRepository.FORMAT,
                PasswordVaultRepository.KEY_AAD
            )
            fail("Expected old password rejection after master password change")
        } catch (_: AEADBadTagException) {
            // Expected
        }

        // New password unlocks and preserves SAME vaultKey (biometric wrapper compatibility)
        val newVk = PortableCrypto.unwrapKey(
            updatedEnv.header,
            newPw.toCharArray(),
            PasswordVaultRepository.FORMAT,
            PasswordVaultRepository.KEY_AAD
        )
        assertArrayEquals(origVk, newVk)

        // ALL stored records preserved verbatim (never overwritten with empty payload!)
        val decrypted = PasswordVaultRepository.deserializePayload(
            String(PortableCrypto.decryptPayload(updatedEnv, newVk, PasswordVaultRepository.DATA_AAD), Charsets.UTF_8)
        )
        assertEquals(1, decrypted.entries.size)
        assertEquals("Entry!Password99", decrypted.entries[0].password)
        assertEquals(1, decrypted.walletCards.size)
        assertEquals("4111000000001234", decrypted.walletCards[0].number)
        assertEquals(1, decrypted.passkeys.size)
        assertEquals(4L, decrypted.passkeys[0].signCount)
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
