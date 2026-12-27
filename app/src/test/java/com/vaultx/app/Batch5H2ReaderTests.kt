package com.vaultx.app

import com.vaultx.app.backup.BackupArchiveCodec
import com.vaultx.app.backup.BackupArchiveV2Reader
import com.vaultx.app.backup.BackupBundle
import com.vaultx.app.backup.BackupDocumentFileBlob
import com.vaultx.app.backup.BackupPreferences
import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.data.FileRole
import com.vaultx.app.data.VaultDocument
import com.vaultx.app.data.VaultDocumentFile
import com.vaultx.app.data.VaultRepository
import com.vaultx.app.passwords.PasswordVaultPayload
import com.vaultx.app.passwords.PasswordVaultRepository
import com.vaultx.app.passwords.VaultEntry
import com.vaultx.app.passwords.VaultEntryType
import com.vaultx.app.security.PortableCrypto
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.crypto.AEADBadTagException

/**
 * Unit tests for the reader-only `VXBK v2` streaming backup reader (Batch 5 / H2 Phase A).
 *
 * Includes a TEST-ONLY synthetic v2 fixture builder solely to exercise the reader.
 * Production writing remains exclusively `VXBK v1` (`BackupArchiveCodec`).
 */
class Batch5H2ReaderTests {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testPassphrase = "synthetic-test-passphrase-not-real".toCharArray()

    private data class BuiltV2Fixture(
        val archiveBytes: ByteArray,
        val headerPrefixEnd: Int,
        val headerJsonRange: IntRange,
        val frameRanges: List<IntRange>,
        val archiveKey: ByteArray,
        val headerSha256: ByteArray
    )

    private fun fakePdfBytes(bodyRepeat: Int = 80): ByteArray {
        val header = "%PDF-1.4\n"
        val body = "%fake-synthetic-pdf-line-0123456789abcdef\n".repeat(bodyRepeat)
        val footer = "%%EOF\n"
        return (header + body + footer).toByteArray(Charsets.US_ASCII)
    }

    private fun fakePngBytes(padSize: Int = 1500): ByteArray {
        val magic = byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10)
        val pad = ByteArray(padSize) { ((it * 31) and 0xFF).toByte() }
        return magic + pad
    }

    private fun sampleBundle(
        pdfBytes: ByteArray = fakePdfBytes(),
        pngBytes: ByteArray = fakePngBytes()
    ): BackupBundle = BackupBundle(
        createdAt = 1_735_000_000_000L,
        appVersion = "1.1.0",
        passwordPayload = PasswordVaultPayload(
            entries = listOf(
                VaultEntry(
                    id = "fake-entry-1",
                    type = VaultEntryType.LOGIN,
                    title = "Example Site",
                    url = "https://example.com",
                    username = "fake.user@example.com",
                    password = "fake-password-value-1"
                )
            )
        ),
        documents = listOf(
            VaultDocument(
                id = "doc-v2-1",
                title = "Synthetic PDF",
                category = DocumentCategories.PERSONAL,
                note = "Test note 1"
            ),
            VaultDocument(
                id = "doc-v2-2",
                title = "Synthetic PNG",
                category = DocumentCategories.OTHER,
                note = "Test note 2"
            )
        ),
        documentFiles = listOf(
            BackupDocumentFileBlob(
                meta = VaultDocumentFile(
                    id = "file-v2-1",
                    documentId = "doc-v2-1",
                    role = FileRole.SINGLE,
                    sortOrder = 0,
                    mime = "application/pdf",
                    storageName = "file-v2-1.dat",
                    sha256 = VaultRepository.sha256Hex(pdfBytes),
                    sizeBytes = pdfBytes.size.toLong(),
                    isEncrypted = false,
                    originalName = "synthetic.pdf",
                    addedAt = 1_735_000_000_100L
                ),
                contentBytes = pdfBytes
            ),
            BackupDocumentFileBlob(
                meta = VaultDocumentFile(
                    id = "file-v2-2",
                    documentId = "doc-v2-2",
                    role = FileRole.SINGLE,
                    sortOrder = 0,
                    mime = "image/png",
                    storageName = "file-v2-2.dat",
                    sha256 = VaultRepository.sha256Hex(pngBytes),
                    sizeBytes = pngBytes.size.toLong(),
                    isEncrypted = false,
                    originalName = "synthetic.png",
                    addedAt = 1_735_000_000_200L
                ),
                contentBytes = pngBytes
            )
        ),
        preferences = BackupPreferences(
            themeMode = "DARK",
            preferGridView = true,
            ocrEnabled = false,
            lockTimeoutSeconds = 60
        )
    )

    private fun buildManifestJson(bundle: BackupBundle): ByteArray {
        val docsArr = JSONArray()
        bundle.documents.forEach { d ->
            docsArr.put(
                JSONObject()
                    .put("id", d.id)
                    .put("title", d.title)
                    .put("category", d.category)
                    .put("suggestedCategory", d.suggestedCategory ?: JSONObject.NULL)
                    .put("ocrStatus", d.ocrStatus)
                    .put("isFavorite", d.isFavorite)
                    .put("lastAccessedAt", d.lastAccessedAt)
                    .put("createdAt", d.createdAt)
                    .put("updatedAt", d.updatedAt)
                    .put("note", d.note)
            )
        }
        val filesArr = JSONArray()
        bundle.documentFiles.forEach { blob ->
            val m = blob.meta
            filesArr.put(
                JSONObject()
                    .put("id", m.id)
                    .put("documentId", m.documentId)
                    .put("role", m.role)
                    .put("sortOrder", m.sortOrder)
                    .put("mime", m.mime)
                    .put("sha256", m.sha256)
                    .put("sizeBytes", m.sizeBytes)
                    .put("originalName", m.originalName)
                    .put("addedAt", m.addedAt)
            )
        }
        val root = JSONObject()
            .put("createdAt", bundle.createdAt)
            .put("appVersion", bundle.appVersion)
            .put("passwordVault", JSONObject(PasswordVaultRepository.serializePayload(bundle.passwordPayload)))
            .put("documents", docsArr)
            .put("documentFiles", filesArr)
        bundle.preferences?.let { p ->
            root.put(
                "preferences",
                JSONObject()
                    .put("themeMode", p.themeMode)
                    .put("preferGridView", p.preferGridView)
                    .put("ocrEnabled", p.ocrEnabled)
                    .put("lockTimeoutSeconds", p.lockTimeoutSeconds)
            )
        }
        return root.toString().toByteArray(Charsets.UTF_8)
    }

    /** Test-only VXBK v2 writer producing raw framed archives strictly for reader tests. */
    private fun buildSyntheticV2Archive(
        plaintext: ByteArray,
        passphrase: CharArray = testPassphrase,
        chunkSize: Int = BackupArchiveV2Reader.MIN_CHUNK_BYTES,
        iterations: Int = PortableCrypto.MIN_ALLOWED_ITERATIONS,
        createdAt: Long = 1_735_000_000_000L,
        appVersion: String = "1.1.0"
    ): BuiltV2Fixture {
        val salt = PortableCrypto.randomBytes(PortableCrypto.SALT_BYTES)
        val archiveKey = PortableCrypto.randomBytes(PortableCrypto.KEY_BYTES)
        val kek = PortableCrypto.deriveKey(passphrase, salt, iterations)
        val (keyIv, wrappedKey) = PortableCrypto.aesGcmEncrypt(archiveKey, kek, BackupArchiveV2Reader.KEY_AAD_V2)
        kek.fill(0)

        val headerJson = JSONObject()
            .put("format", BackupArchiveV2Reader.MAGIC_TEXT)
            .put("version", BackupArchiveV2Reader.VERSION_V2)
            .put("kdf", PortableCrypto.KDF_NAME)
            .put("iterations", iterations)
            .put("saltB64", PortableCrypto.b64Encode(salt))
            .put("keyIvB64", PortableCrypto.b64Encode(keyIv))
            .put("wrappedKeyB64", PortableCrypto.b64Encode(wrappedKey))
            .put("chunkSize", chunkSize)
            .put("createdAt", createdAt)
            .put("appVersion", appVersion)
            .toString()
            .toByteArray(Charsets.UTF_8)

        val out = ByteArrayOutputStream()
        val prefix = ByteBuffer.allocate(6)
            .put(BackupArchiveV2Reader.MAGIC_BYTES)
            .putShort(BackupArchiveV2Reader.VERSION_V2.toShort())
            .array()
        val lenBytes = ByteBuffer.allocate(4).putInt(headerJson.size).array()
        out.write(prefix)
        out.write(lenBytes)
        val headerJsonStart = out.size()
        out.write(headerJson)
        val headerPrefixEnd = out.size()
        val headerSha = MessageDigest.getInstance("SHA-256").apply {
            update(prefix)
            update(lenBytes)
            update(headerJson)
        }.digest()

        val frameRanges = mutableListOf<IntRange>()
        var offset = 0
        var frameIdx = 0L
        if (plaintext.isEmpty()) {
            val start = out.size()
            val aad = BackupArchiveV2Reader.buildFrameAad(headerSha, 0L, isLastFrame = true)
            val (iv, ct) = PortableCrypto.aesGcmEncrypt(ByteArray(0), archiveKey, aad)
            out.write(1)
            out.write(iv)
            out.write(ByteBuffer.allocate(4).putInt(ct.size).array())
            out.write(ct)
            frameRanges += start until out.size()
        } else {
            while (offset < plaintext.size) {
                val end = minOf(offset + chunkSize, plaintext.size)
                val isLast = end == plaintext.size
                val slice = plaintext.copyOfRange(offset, end)
                val start = out.size()
                val aad = BackupArchiveV2Reader.buildFrameAad(headerSha, frameIdx, isLast)
                val (iv, ct) = PortableCrypto.aesGcmEncrypt(slice, archiveKey, aad)
                out.write(if (isLast) 1 else 0)
                out.write(iv)
                out.write(ByteBuffer.allocate(4).putInt(ct.size).array())
                out.write(ct)
                frameRanges += start until out.size()
                offset = end
                frameIdx++
            }
        }

        return BuiltV2Fixture(
            archiveBytes = out.toByteArray(),
            headerPrefixEnd = headerPrefixEnd,
            headerJsonRange = headerJsonStart until headerPrefixEnd,
            frameRanges = frameRanges,
            archiveKey = archiveKey,
            headerSha256 = headerSha
        )
    }

    private fun buildTlvPayload(
        bundle: BackupBundle,
        extraTrailingByteAfterEnd: Byte? = null,
        omitBlobIds: Set<String> = emptySet(),
        overrideManifestJson: ByteArray? = null
    ): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val out = ByteArrayOutputStream()
        fun emitHashed(bytes: ByteArray) {
            digest.update(bytes)
            out.write(bytes)
        }
        val manifest = overrideManifestJson ?: buildManifestJson(bundle)
        emitHashed(byteArrayOf(BackupArchiveV2Reader.RECORD_TYPE_MANIFEST.toByte()))
        emitHashed(ByteBuffer.allocate(4).putInt(manifest.size).array())
        emitHashed(manifest)
        var records = 1L

        bundle.documentFiles.forEach { blob ->
            if (blob.meta.id in omitBlobIds) return@forEach
            val idBytes = blob.meta.id.toByteArray(Charsets.UTF_8)
            emitHashed(byteArrayOf(BackupArchiveV2Reader.RECORD_TYPE_FILE_BLOB.toByte()))
            emitHashed(ByteBuffer.allocate(2).putShort(idBytes.size.toShort()).array())
            emitHashed(idBytes)
            emitHashed(ByteBuffer.allocate(8).putLong(blob.contentBytes.size.toLong()).array())
            emitHashed(blob.contentBytes)
            records++
        }

        val payloadSha = digest.digest()
        out.write(BackupArchiveV2Reader.RECORD_TYPE_END)
        out.write(ByteBuffer.allocate(8).putLong(records).array())
        out.write(payloadSha)
        if (extraTrailingByteAfterEnd != null) {
            out.write(extraTrailingByteAfterEnd.toInt() and 0xFF)
        }
        return out.toByteArray()
    }

    private fun assertStagingEmpty(dir: File) {
        val leftovers = dir.listFiles()?.toList().orEmpty()
        assertTrue("Expected empty staging dir, found: $leftovers", leftovers.isEmpty())
    }

    @Test
    fun detectFormatDistinguishesV1V2AndUnknown() {
        val v1 = BackupArchiveCodec.encryptBackup(sampleBundle(), testPassphrase, PortableCrypto.MIN_ALLOWED_ITERATIONS)
        assertEquals(BackupArchiveV2Reader.DetectedFormat.V1_JSON, BackupArchiveV2Reader.detectFormat(v1.copyOf(6)))

        val v2 = buildSyntheticV2Archive(buildTlvPayload(BackupBundle()))
        assertEquals(
            BackupArchiveV2Reader.DetectedFormat.V2_STREAMING,
            BackupArchiveV2Reader.detectFormat(v2.archiveBytes.copyOf(6))
        )

        val badVersion = byteArrayOf('V'.code.toByte(), 'X'.code.toByte(), 'B'.code.toByte(), 'K'.code.toByte(), 0, 9)
        assertEquals(BackupArchiveV2Reader.DetectedFormat.UNKNOWN, BackupArchiveV2Reader.detectFormat(badVersion))
        assertEquals(BackupArchiveV2Reader.DetectedFormat.UNKNOWN, BackupArchiveV2Reader.detectFormat(ByteArray(0)))
        assertEquals(BackupArchiveV2Reader.DetectedFormat.UNKNOWN, BackupArchiveV2Reader.detectFormat(byteArrayOf(1, 2, 3, 4)))
    }

    @Test
    fun multiFrameV2RoundTripStagesFilesAndCleansUpOnClose() {
        val pdf = fakePdfBytes()
        val png = fakePngBytes()
        val bundle = sampleBundle(pdf, png)
        val tlv = buildTlvPayload(bundle)
        val built = buildSyntheticV2Archive(tlv, chunkSize = BackupArchiveV2Reader.MIN_CHUNK_BYTES)
        assertTrue("Expected multiple AEAD frames", built.frameRanges.size >= 4)

        val staging = tempFolder.newFolder("staging-ok")
        val tempFiles: List<File>
        BackupArchiveV2Reader.readToStaging(
            input = ByteArrayInputStream(built.archiveBytes),
            passphrase = testPassphrase,
            stagingDir = staging
        ).use { restored ->
            assertEquals("1.1.0", restored.appVersion)
            assertEquals(1_735_000_000_000L, restored.createdAt)
            assertEquals(2, restored.documents.size)
            assertEquals(2, restored.stagedFiles.size)
            assertEquals(1, restored.passwordPayload.entries.size)
            assertEquals("Example Site", restored.passwordPayload.entries.first().title)
            assertEquals(60, restored.preferences?.lockTimeoutSeconds)
            assertEquals(true, restored.preferences?.preferGridView)

            tempFiles = restored.stagedFiles.map { it.tempFile }
            assertArrayEquals(pdf, restored.stagedFiles[0].tempFile.readBytes())
            assertArrayEquals(png, restored.stagedFiles[1].tempFile.readBytes())
            assertTrue(tempFiles.all { it.parentFile == staging && it.exists() })
        }
        assertTrue("close() must remove staged temp files", tempFiles.none { it.exists() })
        assertStagingEmpty(staging)
    }

    @Test
    fun emptyV2BundleAndZeroLengthRawFrameStreamSucceed() {
        val emptyBundle = BackupBundle(createdAt = 1_735_000_000_000L, appVersion = "1.1.0")
        val builtBundle = buildSyntheticV2Archive(buildTlvPayload(emptyBundle))
        assertEquals(1, builtBundle.frameRanges.size)
        val staging = tempFolder.newFolder("staging-empty")
        BackupArchiveV2Reader.readToStaging(
            input = ByteArrayInputStream(builtBundle.archiveBytes),
            passphrase = testPassphrase,
            stagingDir = staging
        ).use { restored ->
            assertTrue(restored.documents.isEmpty())
            assertTrue(restored.stagedFiles.isEmpty())
            assertTrue(restored.passwordPayload.entries.isEmpty())
        }
        assertStagingEmpty(staging)

        val emptyFrameArchive = buildSyntheticV2Archive(ByteArray(0))
        val input = ByteArrayInputStream(emptyFrameArchive.archiveBytes)
        val header = BackupArchiveV2Reader.readHeader(input)
        BackupArchiveV2Reader.openAuthenticatedFrameStream(input, header, emptyFrameArchive.archiveKey).use { stream ->
            assertEquals(-1, stream.read())
        }
    }

    @Test
    fun wrongPassphraseRejectedWithoutStagingFiles() {
        val built = buildSyntheticV2Archive(buildTlvPayload(sampleBundle()))
        val staging = tempFolder.newFolder("staging-wrong-pw")
        try {
            BackupArchiveV2Reader.readToStaging(
                input = ByteArrayInputStream(built.archiveBytes),
                passphrase = "definitely-wrong-passphrase".toCharArray(),
                stagingDir = staging
            )
            fail("Expected AEADBadTagException for wrong passphrase")
        } catch (_: AEADBadTagException) {
            // expected
        }
        assertStagingEmpty(staging)
    }

    @Test
    fun tamperedHeaderJsonRejectedByFrameAad() {
        val built = buildSyntheticV2Archive(buildTlvPayload(sampleBundle()))
        val bytes = built.archiveBytes.copyOf()
        val headerText = String(bytes, built.headerJsonRange.first, built.headerJsonRange.last - built.headerJsonRange.first + 1, Charsets.UTF_8)
        val targetIdx = headerText.indexOf("1.1.0")
        assertTrue(targetIdx >= 0)
        // Flip '0' -> '1' inside valid JSON appVersion field (key wrap stays valid, frame AAD must reject).
        bytes[built.headerJsonRange.first + targetIdx + 4] = '1'.code.toByte()

        val staging = tempFolder.newFolder("staging-tampered-header")
        try {
            BackupArchiveV2Reader.readToStaging(ByteArrayInputStream(bytes), testPassphrase, staging)
            fail("Expected tampered header rejection")
        } catch (_: AEADBadTagException) {
            // expected
        }
        assertStagingEmpty(staging)
    }

    @Test
    fun tamperedMiddleFrameRejectedAndCleansStagedFiles() {
        val built = buildSyntheticV2Archive(buildTlvPayload(sampleBundle()), chunkSize = BackupArchiveV2Reader.MIN_CHUNK_BYTES)
        assertTrue(built.frameRanges.size >= 3)
        val bytes = built.archiveBytes.copyOf()
        val midRange = built.frameRanges[1]
        bytes[midRange.last] = (bytes[midRange.last].toInt() xor 0xFF).toByte()

        val staging = tempFolder.newFolder("staging-tampered-frame")
        try {
            BackupArchiveV2Reader.readToStaging(ByteArrayInputStream(bytes), testPassphrase, staging)
            fail("Expected tampered frame rejection")
        } catch (_: AEADBadTagException) {
            // expected
        }
        assertStagingEmpty(staging)
    }

    @Test
    fun truncatedArchiveAndDroppedFinalFrameRejected() {
        val built = buildSyntheticV2Archive(buildTlvPayload(sampleBundle()), chunkSize = BackupArchiveV2Reader.MIN_CHUNK_BYTES)
        assertTrue(built.frameRanges.size >= 3)
        val staging = tempFolder.newFolder("staging-truncated")

        val cutMidFrame = built.archiveBytes.copyOf(built.frameRanges.last().last - 5)
        try {
            BackupArchiveV2Reader.readToStaging(ByteArrayInputStream(cutMidFrame), testPassphrase, staging)
            fail("Expected mid-frame truncation rejection")
        } catch (_: IOException) {
            // expected (EOFException)
        }
        assertStagingEmpty(staging)

        val droppedFinalFrame = built.archiveBytes.copyOf(built.frameRanges.last().first)
        try {
            BackupArchiveV2Reader.readToStaging(ByteArrayInputStream(droppedFinalFrame), testPassphrase, staging)
            fail("Expected dropped final frame rejection")
        } catch (_: IOException) {
            // expected (EOFException)
        }
        assertStagingEmpty(staging)
    }

    @Test
    fun reorderedAndDuplicatedFramesRejected() {
        val built = buildSyntheticV2Archive(buildTlvPayload(sampleBundle()), chunkSize = BackupArchiveV2Reader.MIN_CHUNK_BYTES)
        assertTrue(built.frameRanges.size >= 3)
        val prefix = built.archiveBytes.copyOfRange(0, built.headerPrefixEnd)
        val frames = built.frameRanges.map { r -> built.archiveBytes.copyOfRange(r.first, r.last + 1) }

        val reordered = ByteArrayOutputStream().apply {
            write(prefix)
            write(frames[1])
            write(frames[0])
            for (i in 2 until frames.size) write(frames[i])
        }.toByteArray()

        val staging = tempFolder.newFolder("staging-reorder")
        try {
            BackupArchiveV2Reader.readToStaging(ByteArrayInputStream(reordered), testPassphrase, staging)
            fail("Expected reordered frame rejection")
        } catch (_: AEADBadTagException) {
            // expected
        }
        assertStagingEmpty(staging)

        val duplicated = ByteArrayOutputStream().apply {
            write(prefix)
            write(frames[0])
            write(frames[0])
            for (i in 1 until frames.size) write(frames[i])
        }.toByteArray()
        try {
            BackupArchiveV2Reader.readToStaging(ByteArrayInputStream(duplicated), testPassphrase, staging)
            fail("Expected duplicated frame rejection")
        } catch (_: AEADBadTagException) {
            // expected
        }
        assertStagingEmpty(staging)
    }

    @Test
    fun trailingBytesAfterFinalFrameAndAfterTypeEndRejected() {
        val built = buildSyntheticV2Archive(buildTlvPayload(sampleBundle()), chunkSize = BackupArchiveV2Reader.MIN_CHUNK_BYTES)
        val withOuterTrailing = built.archiveBytes + byteArrayOf(0x42)
        val staging = tempFolder.newFolder("staging-trailing")
        try {
            BackupArchiveV2Reader.readToStaging(ByteArrayInputStream(withOuterTrailing), testPassphrase, staging)
            fail("Expected trailing outer bytes rejection")
        } catch (_: IOException) {
            // expected
        }
        assertStagingEmpty(staging)

        val withInnerTrailing = buildSyntheticV2Archive(
            buildTlvPayload(sampleBundle(), extraTrailingByteAfterEnd = 0x7F),
            chunkSize = BackupArchiveV2Reader.MIN_CHUNK_BYTES
        )
        try {
            BackupArchiveV2Reader.readToStaging(ByteArrayInputStream(withInnerTrailing.archiveBytes), testPassphrase, staging)
            fail("Expected trailing bytes after TYPE_END rejection")
        } catch (_: IllegalArgumentException) {
            // expected
        }
        assertStagingEmpty(staging)
    }

    @Test
    fun headerAndStreamCapsAndManifestValidationEnforced() {
        val staging = tempFolder.newFolder("staging-caps")

        // Oversized header length rejected before allocation
        val hugeHeader = ByteBuffer.allocate(10)
            .put(BackupArchiveV2Reader.MAGIC_BYTES)
            .putShort(BackupArchiveV2Reader.VERSION_V2.toShort())
            .putInt(BackupArchiveV2Reader.MAX_HEADER_BYTES + 1)
            .array()
        try {
            BackupArchiveV2Reader.readHeader(ByteArrayInputStream(hugeHeader))
            fail("Expected oversized header rejection")
        } catch (_: IllegalArgumentException) {
            // expected
        }

        // Frame count cap enforced
        val built = buildSyntheticV2Archive(buildTlvPayload(sampleBundle()), chunkSize = BackupArchiveV2Reader.MIN_CHUNK_BYTES)
        assertTrue(built.frameRanges.size >= 3)
        try {
            BackupArchiveV2Reader.readToStaging(
                input = ByteArrayInputStream(built.archiveBytes),
                passphrase = testPassphrase,
                stagingDir = staging,
                maxFrames = 2L
            )
            fail("Expected maxFrames cap rejection")
        } catch (_: IllegalArgumentException) {
            // expected
        }
        assertStagingEmpty(staging)

        // Total plaintext cap enforced
        try {
            BackupArchiveV2Reader.readToStaging(
                input = ByteArrayInputStream(built.archiveBytes),
                passphrase = testPassphrase,
                stagingDir = staging,
                maxTotalPlaintextBytes = 512L
            )
            fail("Expected maxTotalPlaintextBytes cap rejection")
        } catch (_: IllegalArgumentException) {
            // expected
        }
        assertStagingEmpty(staging)

        // Missing declared file blob rejected
        val missingBlob = buildSyntheticV2Archive(
            buildTlvPayload(sampleBundle(), omitBlobIds = setOf("file-v2-2"))
        )
        try {
            BackupArchiveV2Reader.readToStaging(ByteArrayInputStream(missingBlob.archiveBytes), testPassphrase, staging)
            fail("Expected missing file blob rejection")
        } catch (_: IllegalArgumentException) {
            // expected
        }
        assertStagingEmpty(staging)

        // Duplicate doc.id inside TYPE_MANIFEST rejected
        val dupDocBundle = BackupBundle(
            documents = listOf(
                VaultDocument(id = "dup-1", title = "A", category = DocumentCategories.PERSONAL),
                VaultDocument(id = "dup-1", title = "B", category = DocumentCategories.OTHER)
            )
        )
        val dupDocArchive = buildSyntheticV2Archive(
            buildTlvPayload(dupDocBundle, overrideManifestJson = buildManifestJson(dupDocBundle))
        )
        try {
            BackupArchiveV2Reader.readToStaging(ByteArrayInputStream(dupDocArchive.archiveBytes), testPassphrase, staging)
            fail("Expected duplicate doc.id rejection")
        } catch (_: IllegalArgumentException) {
            // expected
        }
        assertStagingEmpty(staging)
    }

    @Test
    fun v1BackupWriterAndRestorePathRemainUnchanged() {
        val original = sampleBundle()
        val encryptedV1 = BackupArchiveCodec.encryptBackup(
            bundle = original,
            passphrase = testPassphrase,
            iterations = PortableCrypto.MIN_ALLOWED_ITERATIONS
        )
        assertEquals(BackupArchiveV2Reader.DetectedFormat.V1_JSON, BackupArchiveV2Reader.detectFormat(encryptedV1.copyOf(6)))
        assertFalse(encryptedV1.copyOf(4).contentEquals(BackupArchiveV2Reader.MAGIC_BYTES))

        val restoredV1 = BackupArchiveCodec.decryptBackup(encryptedV1, testPassphrase)
        assertEquals(original.appVersion, restoredV1.appVersion)
        assertEquals(original.documents.map { it.id }, restoredV1.documents.map { it.id })
        assertEquals(original.documentFiles.map { it.meta.id }, restoredV1.documentFiles.map { it.meta.id })
        assertArrayEquals(original.documentFiles[0].contentBytes, restoredV1.documentFiles[0].contentBytes)
        assertArrayEquals(original.documentFiles[1].contentBytes, restoredV1.documentFiles[1].contentBytes)
        assertEquals(original.preferences, restoredV1.preferences)
        assertEquals("Example Site", restoredV1.passwordPayload.entries.single().title)
    }
}
