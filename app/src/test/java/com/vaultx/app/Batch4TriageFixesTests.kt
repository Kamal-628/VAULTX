package com.vaultx.app

import com.vaultx.app.backup.BackupArchiveCodec
import com.vaultx.app.backup.BackupBundle
import com.vaultx.app.backup.BackupDocumentFileBlob
import com.vaultx.app.backup.DriveBackupManager
import com.vaultx.app.backup.DriveHttpResponse
import com.vaultx.app.backup.DriveHttpTransport
import com.vaultx.app.backup.DriveNotFoundException
import com.vaultx.app.backup.GoogleDriveClient
import com.vaultx.app.backup.HttpsDriveTransport
import com.vaultx.app.backup.DriveAuthExpiredException
import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.data.FileRole
import com.vaultx.app.data.VaultDocument
import com.vaultx.app.data.VaultDocumentFile
import com.vaultx.app.data.VaultRepository
import com.vaultx.app.passwords.AutofillBrowserVerifier
import com.vaultx.app.passwords.CsvImporter
import com.vaultx.app.passwords.PublicSuffixRules
import com.vaultx.app.security.PortableCrypto
import com.vaultx.app.storage.BoundedStreamReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class Batch4TriageFixesTests {

    private fun validPdfBytes(): ByteArray = "%PDF-1.4\n%fake\n%%EOF\n".toByteArray(Charsets.US_ASCII)

    private fun fakeBundle(
        title: String = "Demo ID",
        note: String = "Safe synthetic note",
        originalName: String = "demo.pdf"
    ): BackupBundle {
        val data = validPdfBytes()
        return BackupBundle(
            documents = listOf(
                VaultDocument(
                    id = "doc-b4-1",
                    title = title,
                    category = DocumentCategories.PERSONAL,
                    note = note
                )
            ),
            documentFiles = listOf(
                BackupDocumentFileBlob(
                    meta = VaultDocumentFile(
                        id = "file-b4-1",
                        documentId = "doc-b4-1",
                        role = FileRole.SINGLE,
                        sortOrder = 0,
                        mime = "application/pdf",
                        storageName = "file-b4-1.dat",
                        sha256 = VaultRepository.sha256Hex(data),
                        sizeBytes = data.size.toLong(),
                        isEncrypted = false,
                        originalName = originalName,
                        addedAt = 1_700_000_000_000L
                    ),
                    contentBytes = data
                )
            )
        )
    }

    // --- M9: Stale cached Drive folder_id recovery ---

    @Test
    fun staleFolderRetryClearsCacheAndRetriesOnceOn404() {
        var cachedFolder: String? = "old-folder-id"
        var ensureCalls = 0
        var clearCalls = 0
        val seenFolders = mutableListOf<String>()

        val result = DriveBackupManager.withStaleFolderRetry(
            getOrCreateFolderId = {
                cachedFolder ?: run {
                    ensureCalls++
                    "new-folder-id".also { cachedFolder = it }
                }
            },
            clearCachedFolderId = {
                clearCalls++
                cachedFolder = null
            },
            operation = { folderId ->
                seenFolders += folderId
                if (folderId == "old-folder-id") throw DriveNotFoundException("Missing folder")
                "ok:$folderId"
            }
        )

        assertEquals("ok:new-folder-id", result)
        assertEquals(listOf("old-folder-id", "new-folder-id"), seenFolders)
        assertEquals(1, clearCalls)
        assertEquals(1, ensureCalls)
    }

    @Test
    fun staleFolderRetryDoesNotLoopOnRepeated404() {
        var clearCalls = 0
        var opCalls = 0
        try {
            DriveBackupManager.withStaleFolderRetry(
                getOrCreateFolderId = { if (clearCalls == 0) "folder-1" else "folder-2" },
                clearCachedFolderId = { clearCalls++ },
                operation = {
                    opCalls++
                    throw DriveNotFoundException("Still missing")
                }
            )
            fail("Expected DriveNotFoundException on second 404")
        } catch (_: DriveNotFoundException) {
            assertEquals(1, clearCalls)
            assertEquals(2, opCalls)
        }
    }

    // --- M10: Bounded streaming copy ---

    @Test
    fun copyStreamBoundedCopiesExactLimitAndRejectsOverflow() {
        val exact = ByteArray(40 * 1024) { (it % 251).toByte() }
        val exactOut = ByteArrayOutputStream()
        val copied = BoundedStreamReader.copyStreamBounded(
            input = ByteArrayInputStream(exact),
            output = exactOut,
            maxBytes = exact.size.toLong()
        )
        assertEquals(exact.size.toLong(), copied)
        assertTrue(exact.contentEquals(exactOut.toByteArray()))

        val overOut = ByteArrayOutputStream()
        try {
            BoundedStreamReader.copyStreamBounded(
                input = ByteArrayInputStream(exact),
                output = overOut,
                maxBytes = (exact.size - 1).toLong(),
                limitMessage = "PDF preview exceeds maximum allowed size."
            )
            fail("Expected overflow rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("maximum allowed size"))
            assertTrue(overOut.size() < exact.size)
        }
    }

    // --- M11: CSV truncation flag & exact-match header precedence ---

    @Test
    fun csvImporterReportsTruncationOnlyAboveLimit() {
        val header = "name,url,username,password\n"
        val exactLimitCsv = buildString {
            append(header)
            for (i in 1..CsvImporter.MAX_IMPORT_ROWS) {
                append("Site$i,https://example.com/$i,user$i,pass$i\n")
            }
        }
        val exactRes = CsvImporter.importEntries(exactLimitCsv)
        assertEquals(CsvImporter.MAX_IMPORT_ROWS, exactRes.entries.size)
        assertFalse(exactRes.truncated)

        val overLimitCsv = exactLimitCsv + "SiteExtra,https://example.com/extra,userExtra,passExtra\n"
        val overRes = CsvImporter.importEntries(overLimitCsv)
        assertEquals(CsvImporter.MAX_IMPORT_ROWS, overRes.entries.size)
        assertTrue(overRes.truncated)
    }

    @Test
    fun csvImporterPrefersExactHeaderMatchOverEarlierSubstring() {
        val csv = """
            extra_notes,login_user_id,title,url,username,password,notes
            wrong-note,wrong-user,Example,https://example.com,real-user,fake-pass-123,real-note
        """.trimIndent()
        val res = CsvImporter.importEntries(csv)
        assertEquals(1, res.entries.size)
        assertEquals("real-user", res.entries[0].username)
        assertEquals("real-note", res.entries[0].notes)
        assertFalse(res.truncated)
    }

    // --- L1: GoogleDriveClient 401 on delete, 404 typed exception, list ID validation, host allowlist ---

    @Test
    fun googleDriveClientChecks401OnDeleteThrows404AndValidatesListIds() {
        val transport = object : DriveHttpTransport {
            var nextStatus = 200
            var nextBody = "{}"
            override fun request(method: String, url: String, headers: Map<String, String>, body: ByteArray?): DriveHttpResponse =
                DriveHttpResponse(nextStatus, nextBody.toByteArray(Charsets.UTF_8))
        }
        val client = GoogleDriveClient(transport = transport, maxRetries = 1, initialBackoffMs = 0L)

        // deleteBackup must throw DriveAuthExpiredException on HTTP 401
        transport.nextStatus = 401
        try {
            client.deleteBackup("tok", "bk-1")
            fail("Expected DriveAuthExpiredException on 401 delete")
        } catch (_: DriveAuthExpiredException) {
            // expected
        }

        // listBackups must throw DriveNotFoundException on HTTP 404
        transport.nextStatus = 404
        try {
            client.listBackups("tok", "folder-missing")
            fail("Expected DriveNotFoundException on 404 list")
        } catch (_: DriveNotFoundException) {
            // expected
        }

        // uploadEncryptedBackup must throw DriveNotFoundException on HTTP 404
        try {
            client.uploadEncryptedBackup("tok", "folder-missing", "demo.vaultx", byteArrayOf(1, 2, 3))
            fail("Expected DriveNotFoundException on 404 upload")
        } catch (_: DriveNotFoundException) {
            // expected
        }

        // listBackups must reject malformed Drive file IDs
        transport.nextStatus = 200
        transport.nextBody = """{"files":[{"id":"../bad","name":"demo.vaultx","modifiedTime":"2026-01-01T00:00:00Z","size":"10"}]}"""
        try {
            client.listBackups("tok", "folder-ok")
            fail("Expected invalid file ID rejection in listBackups")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun driveTransportAllowsOnlyHttpsGoogleApisHost() {
        val valid = HttpsDriveTransport.validateDriveUrl("https://www.googleapis.com/drive/v3/files")
        assertEquals("www.googleapis.com", valid.host)

        val rejected = listOf(
            "http://www.googleapis.com/drive/v3/files",
            "https://evil.example.com/drive/v3/files",
            "https://www.googleapis.com.evil.example.com/drive/v3/files",
            "https://user@www.googleapis.com/drive/v3/files",
            "not a url"
        )
        rejected.forEach { bad ->
            try {
                HttpsDriveTransport.validateDriveUrl(bad)
                fail("Expected rejection for URL: $bad")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
    }

    // --- L10a: AutofillBrowserVerifier digest normalization & port validation ---

    @Test
    fun autofillBrowserVerifierNormalizesExpectedDigestsAndValidatesPorts() {
        val rawHex = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"
        val colonUpper = rawHex.uppercase().chunked(2).joinToString(":")
        val allowlist = mapOf("com.example.browser" to setOf(colonUpper))
        assertTrue(AutofillBrowserVerifier.isVerifiedBrowser("com.example.browser", listOf(rawHex), allowlist))
        assertFalse(AutofillBrowserVerifier.isVerifiedBrowser("com.example.browser", listOf("0".repeat(64)), allowlist))

        val pslFile = listOf(
            File("src/main/assets/public_suffix_list.dat"),
            File("app/src/main/assets/public_suffix_list.dat")
        ).first { it.isFile }
        pslFile.inputStream().use { PublicSuffixRules.loadFromStream(it) }

        assertEquals("example.com", AutofillBrowserVerifier.normalizeWebDomain("example.com:443"))
        assertEquals("example.com", AutofillBrowserVerifier.normalizeWebDomain("example.com:8443"))
        assertNull(AutofillBrowserVerifier.normalizeWebDomain("example.com:"))
        assertNull(AutofillBrowserVerifier.normalizeWebDomain("example.com:0"))
        assertNull(AutofillBrowserVerifier.normalizeWebDomain("example.com:99999"))
        assertNull(AutofillBrowserVerifier.normalizeWebDomain("example.com:abc"))
        assertNull(AutofillBrowserVerifier.normalizeWebDomain("example.com:443:80"))
    }

    // --- L10d: BackupArchiveCodec document/file field length caps ---

    @Test
    fun backupArchiveCodecEnforcesDocumentMetadataLengthCaps() {
        val pass = "correct-horse-battery-staple".toCharArray()
        val okBytes = BackupArchiveCodec.encryptBackup(fakeBundle(), pass, iterations = PortableCrypto.MIN_ALLOWED_ITERATIONS)
        val okDecoded = BackupArchiveCodec.decryptBackup(okBytes, pass)
        assertNotNull(okDecoded)
        assertEquals(0, okDecoded.truncatedMetadataFields)

        val oversized = fakeBundle(
            title = "T".repeat(BackupArchiveCodec.MAX_TITLE_LENGTH + 25),
            note = "N".repeat(BackupArchiveCodec.MAX_NOTE_LENGTH + 50),
            originalName = "F".repeat(BackupArchiveCodec.MAX_ORIGINAL_NAME_LENGTH + 20)
        )
        val enc = BackupArchiveCodec.encryptBackup(oversized, pass, iterations = PortableCrypto.MIN_ALLOWED_ITERATIONS)
        val decoded = BackupArchiveCodec.decryptBackup(enc, pass)
        assertEquals(BackupArchiveCodec.MAX_TITLE_LENGTH, decoded.documents.single().title.length)
        assertEquals(BackupArchiveCodec.MAX_NOTE_LENGTH, decoded.documents.single().note.length)
        assertEquals(BackupArchiveCodec.MAX_ORIGINAL_NAME_LENGTH, decoded.documentFiles.single().meta.originalName.length)
        assertEquals(3, decoded.truncatedMetadataFields)
    }

    // --- L6 & M10 source wiring check (Android classes not instantiated on JVM) ---

    @Test
    fun vaultRepositoryBoundsPdfTempCopyAndGuardsZeroDimensions() {
        val path = "app/src/main/java/com/vaultx/app/data/VaultRepository.kt"
        val file = File(path).takeIf { it.exists() } ?: File("..", path)
        val src = file.readText()
        assertTrue(src.contains("BoundedStreamReader.copyStreamBounded("))
        assertTrue(src.contains("require(pdf.width > 0 && pdf.height > 0)"))
        assertFalse(src.contains("input.copyTo(out)"))
    }
}
