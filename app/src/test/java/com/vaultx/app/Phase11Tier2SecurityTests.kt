package com.vaultx.app

import android.os.Build
import android.security.keystore.KeyProperties
import com.vaultx.app.backup.BackupArchiveCodec
import com.vaultx.app.backup.BackupBundle
import com.vaultx.app.backup.BackupDocumentFileBlob
import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.data.FileRole
import com.vaultx.app.data.VaultDocument
import com.vaultx.app.data.VaultDocumentFile
import com.vaultx.app.data.VaultRepository
import com.vaultx.app.passwords.PublicSuffixRules
import com.vaultx.app.passwords.passkeys.PasskeyWebAuthn
import com.vaultx.app.security.AuthMethod
import com.vaultx.app.security.AuthSessionManager
import com.vaultx.app.security.KeySecurityLevel
import com.vaultx.app.security.KeystoreSecurityInspector
import com.vaultx.app.security.MetadataCipher
import com.vaultx.app.security.PortableCrypto
import com.vaultx.app.storage.AtomicFileWriter
import com.vaultx.app.storage.BoundedStreamReader
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class Phase11Tier2SecurityTests {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun loadOfficialPsl() {
        val asset = File("src/main/assets/public_suffix_list.dat").takeIf { it.isFile }
            ?: File("app/src/main/assets/public_suffix_list.dat")
        asset.inputStream().use { PublicSuffixRules.loadFromStream(it) }
    }

    // --- VX-05: AuthSessionManager suppressLock grace timeout & lifecycle ---
    @Test
    fun authSessionBoundsSuppressedBackgroundDurationAndLocksOnExpiry() {
        var now = 1_000L
        val session = AuthSessionManager(monoClockMs = { now })
        session.markAuthenticated(AuthMethod.PIN)

        // Suppressed background (e.g. file picker / share sheet) records monotonic timestamp
        session.onAppBackgrounded(suppressed = true)
        assertTrue(session.state.value.backgroundedAtMonoMs == 1_000L)
        assertTrue(session.state.value.suppressedAtMonoMs == 1_000L)

        // Returning within grace window (e.g. 45s < 120s) stays unlocked even with timeout=0
        now += 45_000L
        assertTrue(session.isSessionValid(timeoutSeconds = 0))
        assertFalse(session.onAppResumed(timeoutSeconds = 0))
        assertTrue(session.isAuthenticated)
        assertEquals(0L, session.state.value.backgroundedAtMonoMs)
        assertEquals(0L, session.state.value.suppressedAtMonoMs)

        // Abandoning external activity past grace window (>= 120s) locks & invalidates session
        session.onAppBackgrounded(suppressed = true)
        now += AuthSessionManager.DEFAULT_SUPPRESS_GRACE_MS
        assertFalse(session.isSessionValid(timeoutSeconds = 0))
        assertTrue(session.onAppResumed(timeoutSeconds = 0))
        assertFalse(session.isAuthenticated)

        // Longer configured user timeout (e.g. 900s) is not shortened by 120s grace cap
        session.markAuthenticated(AuthMethod.BIOMETRIC)
        session.onAppBackgrounded(suppressed = true)
        now += 300_000L
        assertFalse(session.onAppResumed(timeoutSeconds = 900))
        assertTrue(session.isAuthenticated)

        // Normal (non-suppressed) background with timeout=0 locks immediately
        session.onAppBackgrounded(suppressed = false)
        now += 100L
        assertTrue(session.onAppResumed(timeoutSeconds = 0))
        assertFalse(session.isAuthenticated)
    }

    // --- VX-08: BoundedStreamReader memory bounds ---
    @Test
    fun boundedStreamReaderEnforcesExactByteLimitWithoutReadingExcess() {
        val exact = ByteArray(1024) { (it % 127).toByte() }
        val readExact = BoundedStreamReader.readBytesBounded(ByteArrayInputStream(exact), 1024)
        assertArrayEquals(exact, readExact)

        var bytesRead = 0
        val oversized = object : InputStream() {
            override fun read(): Int {
                bytesRead++
                return 0x41
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val n = len.coerceAtMost(1024)
                for (i in 0 until n) b[off + i] = 0x41
                bytesRead += n
                return n
            }
        }
        try {
            BoundedStreamReader.readBytesBounded(oversized, 1500, "too big")
            fail("Expected IllegalArgumentException for oversized stream")
        } catch (e: IllegalArgumentException) {
            assertEquals("too big", e.message)
            assertTrue("Should stop promptly once cap exceeded, read=$bytesRead", bytesRead <= 4096)
        }

        // UTF-8 text bounding
        val utf8Sample = "VAULTX-CSV-header,user,pass\n"
        assertEquals(utf8Sample, BoundedStreamReader.readTextBounded(ByteArrayInputStream(utf8Sample.toByteArray()), 128))
        try {
            BoundedStreamReader.readTextBounded(ByteArrayInputStream("x".repeat(65).toByteArray()), 64)
            fail("Expected IllegalArgumentException for oversized text stream")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    // --- VX-09: BackupArchiveCodec strict integrity & schema validation ---
    @Test
    fun backupCodecRejectsInvalidDocIdCategoryRoleMimeHashAndSize() {
        val pass = "BackupStrict#Pass2026"
        val validPdf = "%PDF-1.7 valid synthetic".toByteArray(Charsets.US_ASCII)
        val validSha = VaultRepository.sha256Hex(validPdf)
        val pngBytes = byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 0)

        fun assertRejected(bundle: BackupBundle, label: String) {
            val archive = BackupArchiveCodec.encryptBackup(bundle, pass.toCharArray(), iterations = 100_000)
            try {
                BackupArchiveCodec.decryptBackup(archive, pass.toCharArray())
                fail("Expected rejection for case: $label")
            } catch (_: IllegalArgumentException) {
                // expected
            } catch (_: IllegalStateException) {
                // expected
            }
        }

        // Bad doc ID
        assertRejected(
            BackupBundle(documents = listOf(VaultDocument(id = "../bad", title = "T", category = DocumentCategories.PERSONAL))),
            "bad doc.id"
        )
        // Unsupported category
        assertRejected(
            BackupBundle(documents = listOf(VaultDocument(id = "doc_1", title = "T", category = "UnknownCat"))),
            "unsupported category"
        )
        // Orphan documentId reference
        assertRejected(
            BackupBundle(
                documents = listOf(VaultDocument(id = "doc_1", title = "T", category = DocumentCategories.PERSONAL)),
                documentFiles = listOf(
                    BackupDocumentFileBlob(
                        VaultDocumentFile("f1", "doc_missing", FileRole.SINGLE, 0, "application/pdf", "f1.dat", validSha, validPdf.size.toLong()),
                        validPdf
                    )
                )
            ),
            "orphan documentId"
        )
        // Unsupported file role
        assertRejected(
            BackupBundle(
                documents = listOf(VaultDocument(id = "doc_1", title = "T", category = DocumentCategories.PERSONAL)),
                documentFiles = listOf(
                    BackupDocumentFileBlob(
                        VaultDocumentFile("f1", "doc_1", "EXECUTABLE", 0, "application/pdf", "f1.dat", validSha, validPdf.size.toLong()),
                        validPdf
                    )
                )
            ),
            "unsupported role"
        )
        // MIME magic-byte spoof (PNG bytes declared as PDF)
        assertRejected(
            BackupBundle(
                documents = listOf(VaultDocument(id = "doc_1", title = "T", category = DocumentCategories.PERSONAL)),
                documentFiles = listOf(
                    BackupDocumentFileBlob(
                        VaultDocumentFile("f1", "doc_1", FileRole.SINGLE, 0, "application/pdf", "f1.dat", VaultRepository.sha256Hex(pngBytes), pngBytes.size.toLong()),
                        pngBytes
                    )
                )
            ),
            "mime spoof"
        )
        // Mismatched SHA-256
        assertRejected(
            BackupBundle(
                documents = listOf(VaultDocument(id = "doc_1", title = "T", category = DocumentCategories.PERSONAL)),
                documentFiles = listOf(
                    BackupDocumentFileBlob(
                        VaultDocumentFile("f1", "doc_1", FileRole.SINGLE, 0, "application/pdf", "f1.dat", "0".repeat(64), validPdf.size.toLong()),
                        validPdf
                    )
                )
            ),
            "sha256 mismatch"
        )
        // Malformed SHA-256
        assertRejected(
            BackupBundle(
                documents = listOf(VaultDocument(id = "doc_1", title = "T", category = DocumentCategories.PERSONAL)),
                documentFiles = listOf(
                    BackupDocumentFileBlob(
                        VaultDocumentFile("f1", "doc_1", FileRole.SINGLE, 0, "application/pdf", "f1.dat", "not-a-hash", validPdf.size.toLong()),
                        validPdf
                    )
                )
            ),
            "malformed sha256"
        )
        // Mismatched sizeBytes
        assertRejected(
            BackupBundle(
                documents = listOf(VaultDocument(id = "doc_1", title = "T", category = DocumentCategories.PERSONAL)),
                documentFiles = listOf(
                    BackupDocumentFileBlob(
                        VaultDocumentFile("f1", "doc_1", FileRole.SINGLE, 0, "application/pdf", "f1.dat", validSha, validPdf.size.toLong() + 10L),
                        validPdf
                    )
                )
            ),
            "size mismatch"
        )

        // Valid blank sha256 computes and populates digest cleanly
        val okBlankSha = BackupBundle(
            documents = listOf(VaultDocument(id = "doc_1", title = "T", category = DocumentCategories.PERSONAL)),
            documentFiles = listOf(
                BackupDocumentFileBlob(
                    VaultDocumentFile("f1", "doc_1", FileRole.SINGLE, 0, "application/pdf", "f1.dat", "", validPdf.size.toLong()),
                    validPdf
                )
            )
        )
        val restored = BackupArchiveCodec.decryptBackup(
            BackupArchiveCodec.encryptBackup(okBlankSha, pass.toCharArray(), iterations = 100_000),
            pass.toCharArray()
        )
        assertEquals(validSha, restored.documentFiles.single().meta.sha256)
    }

    // --- VX-11: MetadataCipher enc:v2 contextual AAD & legacy migration ---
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

    @Test
    fun metadataCipherV2BlocksCrossRowAndColumnSubstitutionAndMigratesLegacy() {
        val cipher = testAadMetadataCipher()
        val encTitle = cipher.encryptIfPlain("Passport", "documents|docA|title")
        assertTrue(MetadataCipher.isEncryptedV2(encTitle))
        assertTrue(MetadataCipher.isEncrypted(encTitle))

        // Valid context decrypts cleanly
        assertEquals("Passport", cipher.decryptIfEncrypted(encTitle, "documents|docA|title"))

        // Cross-row and cross-column substitutions MUST fail closed
        assertEquals(MetadataCipher.UNREADABLE_FALLBACK, cipher.decryptIfEncrypted(encTitle, "documents|docB|title"))
        assertEquals(MetadataCipher.UNREADABLE_FALLBACK, cipher.decryptIfEncrypted(encTitle, "documents|docA|note"))
        assertEquals(MetadataCipher.UNREADABLE_FALLBACK, cipher.decryptIfEncrypted(encTitle, null))

        // Legacy enc:v1: decrypts and upgrades cleanly to enc:v2:
        val legacyV1 = cipher.encryptIfPlain("Legacy Note", contextAad = null)
        assertTrue(legacyV1.startsWith(MetadataCipher.PREFIX))
        assertEquals("Legacy Note", cipher.decryptIfEncrypted(legacyV1, "documents|docA|note"))
        val upgradedV1 = cipher.upgradeToV2IfNeeded(legacyV1, "documents|docA|note")
        assertTrue(MetadataCipher.isEncryptedV2(upgradedV1))
        assertEquals("Legacy Note", cipher.decryptIfEncrypted(upgradedV1, "documents|docA|note"))
        assertEquals(MetadataCipher.UNREADABLE_FALLBACK, cipher.decryptIfEncrypted(upgradedV1, "documents|docB|note"))

        // Legacy plaintext upgrades cleanly to enc:v2:
        val upgradedPlain = cipher.upgradeToV2IfNeeded("Plain Title", "documents|docA|title")
        assertTrue(MetadataCipher.isEncryptedV2(upgradedPlain))
        assertEquals("Plain Title", cipher.decryptIfEncrypted(upgradedPlain, "documents|docA|title"))

        // Corrupted v1 stays untouched on upgrade attempt (never destroys data)
        val corruptedV1 = "${MetadataCipher.PREFIX}AAAA:BBBB"
        assertEquals(corruptedV1, cipher.upgradeToV2IfNeeded(corruptedV1, "documents|docA|title"))
    }

    // --- VX-12: KeystoreSecurityInspector classification ---
    @Test
    fun keystoreSecurityInspectorClassifiesApi31AndLegacyLevelsAccurately() {
        assertEquals(
            KeySecurityLevel.STRONGBOX,
            KeystoreSecurityInspector.classifySecurityLevel(Build.VERSION_CODES.S, KeyProperties.SECURITY_LEVEL_STRONGBOX, false)
        )
        assertEquals(
            KeySecurityLevel.TEE,
            KeystoreSecurityInspector.classifySecurityLevel(Build.VERSION_CODES.S, KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT, false)
        )
        assertEquals(
            KeySecurityLevel.TEE,
            KeystoreSecurityInspector.classifySecurityLevel(Build.VERSION_CODES.S, KeyProperties.SECURITY_LEVEL_UNKNOWN_SECURE, false)
        )
        assertEquals(
            KeySecurityLevel.SOFTWARE,
            KeystoreSecurityInspector.classifySecurityLevel(Build.VERSION_CODES.S, KeyProperties.SECURITY_LEVEL_SOFTWARE, true)
        )
        assertEquals(
            KeySecurityLevel.UNKNOWN,
            KeystoreSecurityInspector.classifySecurityLevel(Build.VERSION_CODES.S, -999, null)
        )
        assertEquals(
            KeySecurityLevel.TEE,
            KeystoreSecurityInspector.classifySecurityLevel(Build.VERSION_CODES.P, null, true)
        )
        assertEquals(
            KeySecurityLevel.SOFTWARE,
            KeystoreSecurityInspector.classifySecurityLevel(Build.VERSION_CODES.P, null, false)
        )
        assertFalse(KeySecurityLevel.SOFTWARE.isHardwareBacked)
        assertFalse(KeySecurityLevel.UNKNOWN.isHardwareBacked)
        assertTrue(KeySecurityLevel.TEE.isHardwareBacked)
        assertTrue(KeySecurityLevel.STRONGBOX.isHardwareBacked)
    }

    // --- VX-14: PasskeyWebAuthn IDN & canonical URI validation ---
    @Test
    fun webAuthnValidatesCanonicalOriginsIdnAndCanonicalAndroidKeyHash() {
        // Unicode IDN RP ID and origin normalize consistently to Punycode
        assertEquals("xn--mnchen-3ya.de", PasskeyWebAuthn.normalizeRpId("MÜNCHEN.DE."))
        assertTrue(PasskeyWebAuthn.validateRpIdAndOrigin("münchen.de", "https://münchen.de"))
        assertTrue(PasskeyWebAuthn.validateRpIdAndOrigin("xn--mnchen-3ya.de", "https://münchen.de"))
        assertTrue(PasskeyWebAuthn.validateRpIdAndOrigin("münchen.de", "https://sub.xn--mnchen-3ya.de"))

        // Non-canonical origin forms rejected
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", "https://example.com/path"))
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", "https://example.com/"))
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", "https://example.com?q=1"))
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", "https://example.com#frag"))
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", "https://example.com."))
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", "https://example.com:0"))
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", "https://example.com:70000"))
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", "https://example.com:abc"))
        assertTrue(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", "https://app.example.com:8443"))

        // Non-canonical trailing unused bits in 43-char Base64URL Android key hash rejected
        val validDigest = ByteArray(32) { 0x11 }
        val canonicalB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(validDigest)
        assertTrue(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", "android:apk-key-hash:$canonicalB64"))
        // Replace final base64url char with one decoding to same bytes but setting unused low bits
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val lastIdx = alphabet.indexOf(canonicalB64.last())
        val nonCanonicalLast = alphabet[(lastIdx and 0x3C) or 0x03]
        assertNotEquals(canonicalB64.last(), nonCanonicalLast)
        val nonCanonical = canonicalB64.dropLast(1) + nonCanonicalLast
        assertFalse(PasskeyWebAuthn.validateRpIdAndOrigin("example.com", "android:apk-key-hash:$nonCanonical"))
    }

    // --- VX-16: AtomicFileWriter crash-safe backup & corrupted-primary recovery ---
    @Test
    fun atomicFileWriterPreservesBackupAndRecoversFromCorruptedPrimary() {
        val dir = tempFolder.newFolder("atomic_test")
        val target = File(dir, "passwords.vaultx")
        val backup = File(dir, "passwords.vaultx.bak")

        val v1 = "{\"v\":1,\"ok\":true}".toByteArray(Charsets.UTF_8)
        val v2 = "{\"v\":2,\"ok\":true}".toByteArray(Charsets.UTF_8)
        AtomicFileWriter.writeBytes(target, v1, keepBackup = true)
        assertArrayEquals(v1, target.readBytes())
        assertFalse(backup.exists())

        AtomicFileWriter.writeBytes(target, v2, keepBackup = true)
        assertArrayEquals(v2, target.readBytes())
        assertArrayEquals(v1, backup.readBytes())
        assertFalse(File(dir, "passwords.vaultx.tmp").exists())
        assertFalse(File(dir, "passwords.vaultx.bak.tmp").exists())

        // Corrupt primary with non-empty truncated garbage; validator MUST recover valid .bak
        target.writeBytes("{corrupt".toByteArray(Charsets.UTF_8))
        val isValidJson: (ByteArray) -> Boolean = { bytes ->
            val s = String(bytes, Charsets.UTF_8)
            s.startsWith("{") && s.endsWith("}")
        }
        val recovered = AtomicFileWriter.readBytesWithFallback(target, isValidJson)
        assertNotNull(recovered)
        assertArrayEquals(v1, recovered)

        // Writing over an empty primary must NOT destroy the existing good .bak
        target.writeBytes(ByteArray(0))
        AtomicFileWriter.writeBytes(target, v2, keepBackup = true)
        assertArrayEquals(v2, target.readBytes())
        assertArrayEquals(v1, backup.readBytes())

        // Both corrupted -> returns null
        target.writeBytes("bad1".toByteArray())
        backup.writeBytes("bad2".toByteArray())
        assertNull(AtomicFileWriter.readBytesWithFallback(target, isValidJson))
    }

    // --- VX-06: Guard against fail-open flagSecureEnabled = false defaults ---
    @Test
    fun noDialogOrScreenDefaultsFlagSecureEnabledToFalse() {
        val srcRoot = File("src/main/java").takeIf { it.isDirectory }
            ?: File("app/src/main/java")
        val offenders = mutableListOf<String>()
        srcRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                file.readLines().forEachIndexed { idx, line ->
                    if (line.contains("flagSecureEnabled: Boolean = false")) {
                        offenders += "${file.path}:${idx + 1}: $line"
                    }
                }
            }
        assertTrue("Found fail-open flagSecureEnabled defaults:\n${offenders.joinToString("\n")}", offenders.isEmpty())
    }
}
