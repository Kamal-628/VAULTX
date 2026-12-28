package com.vaultx.app

import com.vaultx.app.backup.BackupArchiveCodec
import com.vaultx.app.backup.BackupArchiveV2Reader
import com.vaultx.app.backup.BackupBundle
import com.vaultx.app.backup.BackupDocumentFileBlob
import com.vaultx.app.backup.DriveBackupManager
import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.data.FileRole
import com.vaultx.app.data.VaultDocument
import com.vaultx.app.data.VaultDocumentFile
import com.vaultx.app.data.VaultRepository
import com.vaultx.app.security.PortableCrypto
import org.json.JSONArray
import org.json.JSONObject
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
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class Batch6PrePrFixesTests {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun repoFile(relativePath: String): File {
        val direct = File(relativePath)
        if (direct.exists()) return direct
        return File("..", relativePath).also { assertTrue("Missing file: $relativePath", it.exists()) }
    }

    private fun relativeLuminance(rgbHex: Long): Double {
        fun channel(shift: Int): Double {
            val srgb = ((rgbHex shr shift) and 0xFFL) / 255.0
            return if (srgb <= 0.03928) srgb / 12.92 else ((srgb + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    private fun contrastRatio(fgHex: Long, bgHex: Long): Double {
        val l1 = relativeLuminance(fgHex)
        val l2 = relativeLuminance(bgHex)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    private fun extractColorHex(block: String, key: String): Long {
        val match = Regex("""\b$key\s*=\s*Color\(0xFF([0-9A-Fa-f]{6})\)""").find(block)
            ?: error("Missing color token $key")
        return match.groupValues[1].toLong(16)
    }

    private fun fakePdf(): ByteArray = "%PDF-1.4\n%fake\n%%EOF\n".toByteArray(Charsets.US_ASCII)

    private fun buildTestV2(manifestJson: ByteArray, blobs: List<Pair<String, ByteArray>> = emptyList()): ByteArray {
        val pass = "synthetic-batch6-passphrase".toCharArray()
        val salt = PortableCrypto.randomBytes(PortableCrypto.SALT_BYTES)
        val archiveKey = PortableCrypto.randomBytes(PortableCrypto.KEY_BYTES)
        val kek = PortableCrypto.deriveKey(pass, salt, PortableCrypto.MIN_ALLOWED_ITERATIONS)
        val (keyIv, wrappedKey) = PortableCrypto.aesGcmEncrypt(archiveKey, kek, BackupArchiveV2Reader.KEY_AAD_V2)
        kek.fill(0)

        val headerJson = JSONObject()
            .put("format", BackupArchiveV2Reader.MAGIC_TEXT)
            .put("version", BackupArchiveV2Reader.VERSION_V2)
            .put("kdf", PortableCrypto.KDF_NAME)
            .put("iterations", PortableCrypto.MIN_ALLOWED_ITERATIONS)
            .put("saltB64", PortableCrypto.b64Encode(salt))
            .put("keyIvB64", PortableCrypto.b64Encode(keyIv))
            .put("wrappedKeyB64", PortableCrypto.b64Encode(wrappedKey))
            .put("chunkSize", BackupArchiveV2Reader.DEFAULT_CHUNK_BYTES)
            .put("createdAt", 1_735_000_000_000L)
            .put("appVersion", "1.1.0")
            .toString()
            .toByteArray(Charsets.UTF_8)

        val digest = MessageDigest.getInstance("SHA-256")
        val tlvOut = ByteArrayOutputStream()
        fun emit(bytes: ByteArray) {
            digest.update(bytes)
            tlvOut.write(bytes)
        }
        emit(byteArrayOf(BackupArchiveV2Reader.RECORD_TYPE_MANIFEST.toByte()))
        emit(ByteBuffer.allocate(4).putInt(manifestJson.size).array())
        emit(manifestJson)
        var records = 1L
        blobs.forEach { (id, data) ->
            val idBytes = id.toByteArray(Charsets.UTF_8)
            emit(byteArrayOf(BackupArchiveV2Reader.RECORD_TYPE_FILE_BLOB.toByte()))
            emit(ByteBuffer.allocate(2).putShort(idBytes.size.toShort()).array())
            emit(idBytes)
            emit(ByteBuffer.allocate(8).putLong(data.size.toLong()).array())
            emit(data)
            records++
        }
        val sha = digest.digest()
        tlvOut.write(BackupArchiveV2Reader.RECORD_TYPE_END)
        tlvOut.write(ByteBuffer.allocate(8).putLong(records).array())
        tlvOut.write(sha)
        val plaintext = tlvOut.toByteArray()

        val prefix = ByteBuffer.allocate(6)
            .put(BackupArchiveV2Reader.MAGIC_BYTES)
            .putShort(BackupArchiveV2Reader.VERSION_V2.toShort())
            .array()
        val lenBytes = ByteBuffer.allocate(4).putInt(headerJson.size).array()
        val headerSha = MessageDigest.getInstance("SHA-256").apply {
            update(prefix); update(lenBytes); update(headerJson)
        }.digest()
        val aad = BackupArchiveV2Reader.buildFrameAad(headerSha, 0L, isLastFrame = true)
        val (iv, ct) = PortableCrypto.aesGcmEncrypt(plaintext, archiveKey, aad)
        archiveKey.fill(0)

        return ByteArrayOutputStream().apply {
            write(prefix)
            write(lenBytes)
            write(headerJson)
            write(1)
            write(iv)
            write(ByteBuffer.allocate(4).putInt(ct.size).array())
            write(ct)
        }.toByteArray()
    }

    @Test
    fun planDocumentRestoreSkipsDuplicateInBundleStorageName() {
        val pdf = fakePdf()
        val sha = VaultRepository.sha256Hex(pdf)
        val doc1 = VaultDocument(id = "doc-1", title = "Doc 1", category = DocumentCategories.PERSONAL)
        val doc2 = VaultDocument(id = "doc-2", title = "Doc 2", category = DocumentCategories.OTHER)
        val sharedStorage = "shared-name.dat"

        val bundle = BackupBundle(
            documents = listOf(doc1, doc2),
            documentFiles = listOf(
                BackupDocumentFileBlob(
                    meta = VaultDocumentFile(
                        id = "file-1",
                        documentId = "doc-1",
                        role = FileRole.SINGLE,
                        sortOrder = 0,
                        mime = "application/pdf",
                        storageName = sharedStorage,
                        sha256 = sha,
                        sizeBytes = pdf.size.toLong(),
                        isEncrypted = false,
                        originalName = "one.pdf"
                    ),
                    contentBytes = pdf
                ),
                BackupDocumentFileBlob(
                    meta = VaultDocumentFile(
                        id = "file-2",
                        documentId = "doc-2",
                        role = FileRole.SINGLE,
                        sortOrder = 0,
                        mime = "application/pdf",
                        storageName = sharedStorage,
                        sha256 = sha,
                        sizeBytes = pdf.size.toLong(),
                        isEncrypted = false,
                        originalName = "two.pdf"
                    ),
                    contentBytes = pdf
                )
            )
        )

        val plan = DriveBackupManager.planDocumentRestore(
            bundle = bundle,
            existingDocIds = emptySet(),
            existingFileIds = emptySet(),
            existingStorageNames = emptySet()
        )
        assertEquals(listOf("doc-1"), plan.docsToInsert.map { it.id })
        assertEquals(listOf("file-1"), plan.filesToWrite.map { it.meta.id })
        assertEquals(1, plan.skippedCollidingStorageNamesCount)
        assertEquals(1, plan.skippedEmptyAfterCollisionDocsCount)
    }

    @Test
    fun v2ReaderPreChecksDeclaredSizeSumAndTruncatesOverlongMetadata() {
        val pdf = fakePdf()
        val sha = VaultRepository.sha256Hex(pdf)
        val oversizedManifest = JSONObject()
            .put("documents", JSONArray().put(
                JSONObject()
                    .put("id", "d1")
                    .put("title", "T")
                    .put("category", DocumentCategories.PERSONAL)
            ))
            .put("documentFiles", JSONArray().put(
                JSONObject()
                    .put("id", "f1")
                    .put("documentId", "d1")
                    .put("role", FileRole.SINGLE)
                    .put("mime", "application/pdf")
                    .put("sizeBytes", 50_000L)
                    .put("sha256", sha)
            ))
            .toString()
            .toByteArray(Charsets.UTF_8)

        val staging = tempFolder.newFolder("staging-b6")
        val preCheckArchive = buildTestV2(oversizedManifest)
        try {
            BackupArchiveV2Reader.readToStaging(
                input = ByteArrayInputStream(preCheckArchive),
                passphrase = "synthetic-batch6-passphrase".toCharArray(),
                stagingDir = staging,
                maxTotalPlaintextBytes = 10_000L
            )
            fail("Expected declared sizeBytes sum pre-check rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("maximum total plaintext size"))
        }
        assertTrue(staging.listFiles().isNullOrEmpty())

        val longTitle = "T".repeat(BackupArchiveCodec.MAX_TITLE_LENGTH + 10)
        val longNote = "N".repeat(BackupArchiveCodec.MAX_NOTE_LENGTH + 15)
        val longName = "F".repeat(BackupArchiveCodec.MAX_ORIGINAL_NAME_LENGTH + 12)
        val truncManifest = JSONObject()
            .put("documents", JSONArray().put(
                JSONObject()
                    .put("id", "d2")
                    .put("title", longTitle)
                    .put("category", DocumentCategories.PERSONAL)
                    .put("note", longNote)
            ))
            .put("documentFiles", JSONArray().put(
                JSONObject()
                    .put("id", "f2")
                    .put("documentId", "d2")
                    .put("role", FileRole.SINGLE)
                    .put("mime", "application/pdf")
                    .put("sizeBytes", pdf.size.toLong())
                    .put("sha256", sha)
                    .put("originalName", longName)
            ))
            .toString()
            .toByteArray(Charsets.UTF_8)

        val truncArchive = buildTestV2(truncManifest, blobs = listOf("f2" to pdf))
        BackupArchiveV2Reader.readToStaging(
            input = ByteArrayInputStream(truncArchive),
            passphrase = "synthetic-batch6-passphrase".toCharArray(),
            stagingDir = staging
        ).use { staged ->
            assertEquals(BackupArchiveCodec.MAX_TITLE_LENGTH, staged.documents.single().title.length)
            assertEquals(BackupArchiveCodec.MAX_NOTE_LENGTH, staged.documents.single().note.length)
            assertEquals(BackupArchiveCodec.MAX_ORIGINAL_NAME_LENGTH, staged.stagedFiles.single().meta.originalName.length)
            assertEquals(3, staged.truncatedMetadataFields)
        }
        assertTrue(staging.listFiles().isNullOrEmpty())
    }

    @Test
    fun accentVioletSolidMeetsWcagAaAndReplacesLightVioletUnderWhiteForegrounds() {
        val theme = repoFile("app/src/main/java/com/vaultx/app/ui/Theme.kt").readText()
        val darkBlock = theme.substringAfter("private val DarkPalette").substringBefore("private val LightPalette")
        val lightBlock = theme.substringAfter("private val LightPalette").substringBefore("val LocalVaultXPalette")
        assertTrue(contrastRatio(0xFFFFFFL, extractColorHex(darkBlock, "accentVioletSolid")) >= 4.5)
        assertTrue(contrastRatio(0xFFFFFFL, extractColorHex(lightBlock, "accentVioletSolid")) >= 4.5)

        val glass = repoFile("app/src/main/java/com/vaultx/app/ui/GlassComponents.kt").readText()
        assertTrue(glass.contains("Brush.horizontalGradient(listOf(colors.accentVioletSolid, colors.accentBlue))"))
        assertFalse(glass.contains("Brush.horizontalGradient(listOf(colors.accentViolet, colors.accentBlue))"))

        val home = repoFile("app/src/main/java/com/vaultx/app/ui/HomeScreen.kt").readText()
        val backup = repoFile("app/src/main/java/com/vaultx/app/backup/BackupScreen.kt").readText()
        val settings = repoFile("app/src/main/java/com/vaultx/app/ui/SettingsScreen.kt").readText()
        assertFalse(home.contains("badgeColor = colors.accentViolet,"))
        assertFalse(backup.contains("badgeColor = colors.accentViolet,"))
        assertFalse(settings.contains("badgeColor = colors.accentViolet,"))
    }

    @Test
    fun unlockWithPinClearsBusyInFinallyAndV2ReaderRemainsUnwired() {
        val vm = repoFile("app/src/main/java/com/vaultx/app/VaultViewModel.kt").readText()
        val unlockFn = vm.substringAfter("fun unlockWithPin(").substringBefore("\n    fun ")
        assertTrue(unlockFn.contains("finally {"))
        assertTrue(unlockFn.contains("authBusy = false"))

        val v2 = repoFile("app/src/main/java/com/vaultx/app/backup/BackupArchiveV2Reader.kt").readText()
        val readToStaging = v2.substringAfter("fun readToStaging(").substringBefore("private fun readManifestRecord")
        assertTrue(readToStaging.indexOf("try {") < readToStaging.indexOf("require(archiveKey.size =="))
        assertTrue(readToStaging.contains("archiveKey.fill(0)"))

        listOf(
            "app/src/main/java/com/vaultx/app/backup/DriveBackupManager.kt",
            "app/src/main/java/com/vaultx/app/backup/BackupArchiveCodec.kt",
            "app/src/main/java/com/vaultx/app/backup/BackupScreen.kt"
        ).forEach { path ->
            assertFalse("$path must not wire BackupArchiveV2Reader yet", repoFile(path).readText().contains("BackupArchiveV2Reader"))
        }
    }
}
