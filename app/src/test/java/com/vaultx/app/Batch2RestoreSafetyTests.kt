package com.vaultx.app

import com.vaultx.app.backup.BackupArchiveCodec
import com.vaultx.app.backup.BackupBundle
import com.vaultx.app.backup.BackupDocumentFileBlob
import com.vaultx.app.backup.DriveBackupManager
import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.data.FileRole
import com.vaultx.app.data.SecurityTimeout
import com.vaultx.app.data.VaultDocument
import com.vaultx.app.data.VaultDocumentFile
import com.vaultx.app.data.VaultRepository
import com.vaultx.app.security.PortableCrypto
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

class Batch2RestoreSafetyTests {

    private fun samplePngBytes(): ByteArray =
        byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13)

    private fun sampleDoc(id: String): VaultDocument = VaultDocument(
        id = id,
        title = "Synthetic Doc $id",
        category = DocumentCategories.PERSONAL,
        note = "Fake review fixture"
    )

    private fun sampleBlob(id: String, docId: String, storageName: String = "$id.dat"): BackupDocumentFileBlob {
        val bytes = samplePngBytes()
        return BackupDocumentFileBlob(
            meta = VaultDocumentFile(
                id = id,
                documentId = docId,
                role = FileRole.SINGLE,
                sortOrder = 0,
                mime = "image/png",
                storageName = storageName,
                sha256 = VaultRepository.sha256Hex(bytes),
                sizeBytes = bytes.size.toLong(),
                isEncrypted = false,
                originalName = "$id.png"
            ),
            contentBytes = bytes
        )
    }

    @Test
    fun backupCodecRejectsDuplicateDocumentIds() {
        val dupBundle = BackupBundle(
            documents = listOf(sampleDoc("doc-dup"), sampleDoc("doc-dup")),
            documentFiles = listOf(sampleBlob("file-1", "doc-dup"))
        )
        val archive = BackupArchiveCodec.encryptBackup(
            bundle = dupBundle,
            passphrase = "Test!Passphrase2026".toCharArray(),
            iterations = PortableCrypto.MIN_ALLOWED_ITERATIONS
        )
        try {
            BackupArchiveCodec.decryptBackup(archive, "Test!Passphrase2026".toCharArray())
            fail("Expected duplicate document ID rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("Duplicate document", ignoreCase = true))
        }
    }

    @Test
    fun backupCodecRejectsDuplicateFileIds() {
        val dupBundle = BackupBundle(
            documents = listOf(sampleDoc("doc-1")),
            documentFiles = listOf(sampleBlob("file-dup", "doc-1"), sampleBlob("file-dup", "doc-1"))
        )
        val archive = BackupArchiveCodec.encryptBackup(
            bundle = dupBundle,
            passphrase = "Test!Passphrase2026".toCharArray(),
            iterations = PortableCrypto.MIN_ALLOWED_ITERATIONS
        )
        try {
            BackupArchiveCodec.decryptBackup(archive, "Test!Passphrase2026".toCharArray())
            fail("Expected duplicate file ID rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("Duplicate file", ignoreCase = true))
        }
    }

    @Test
    fun restorePlanNeverOverwritesCollidingFileIdOrStorageName() {
        val bundle = BackupBundle(
            documents = listOf(
                sampleDoc("doc-existing"),
                sampleDoc("doc-all-collide"),
                sampleDoc("doc-partial-collide"),
                sampleDoc("doc-clean")
            ),
            documentFiles = listOf(
                sampleBlob("file-on-existing", "doc-existing"),
                sampleBlob("file-id-collision", "doc-all-collide"),
                sampleBlob("file-name-collision", "doc-partial-collide", storageName = "existing-disk.dat"),
                sampleBlob("file-ok-partial", "doc-partial-collide"),
                sampleBlob("file-clean", "doc-clean")
            )
        )

        val plan = DriveBackupManager.planDocumentRestore(
            bundle = bundle,
            existingDocIds = setOf("doc-existing"),
            existingFileIds = setOf("file-id-collision"),
            existingStorageNames = setOf("existing-disk.dat")
        )

        assertEquals(listOf("doc-partial-collide", "doc-clean"), plan.docsToInsert.map { it.id })
        assertEquals(listOf("file-ok-partial", "file-clean"), plan.filesToWrite.map { it.meta.id })
        assertEquals(1, plan.skippedAlreadyExistingDocsCount)
        assertEquals(1, plan.skippedEmptyAfterCollisionDocsCount)
        assertEquals(2, plan.skippedDocsCount)
        assertEquals(1, plan.skippedCollidingFilesCount)
        assertEquals(1, plan.skippedCollidingStorageNamesCount)
    }

    @Test
    fun restorePlanRejectsDuplicateIdsEvenWithoutCodec() {
        val dupDocBundle = BackupBundle(documents = listOf(sampleDoc("d1"), sampleDoc("d1")))
        try {
            DriveBackupManager.planDocumentRestore(dupDocBundle, emptySet(), emptySet())
            fail("Expected duplicate document ID failure")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("Duplicate document", ignoreCase = true))
        }

        val dupFileBundle = BackupBundle(
            documents = listOf(sampleDoc("d1")),
            documentFiles = listOf(sampleBlob("f1", "d1"), sampleBlob("f1", "d1"))
        )
        try {
            DriveBackupManager.planDocumentRestore(dupFileBundle, emptySet(), emptySet())
            fail("Expected duplicate file ID failure")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("Duplicate file", ignoreCase = true))
        }
    }

    @Test
    fun lockTimeoutMergeNeverWeakensCurrentPolicy() {
        // Backup longer (weaker) than current -> keep stricter current value
        assertEquals(0, SecurityTimeout.mergeRestoredTimeoutSeconds(currentSeconds = 0, restoredSeconds = 900))
        assertEquals(30, SecurityTimeout.mergeRestoredTimeoutSeconds(currentSeconds = 30, restoredSeconds = 300))
        // Backup shorter (stricter) than current -> tighten to backup value
        assertEquals(30, SecurityTimeout.mergeRestoredTimeoutSeconds(currentSeconds = 300, restoredSeconds = 30))
        assertEquals(0, SecurityTimeout.mergeRestoredTimeoutSeconds(currentSeconds = 60, restoredSeconds = 0))
        // Equal values unchanged; negative values clamped safely to 0 (immediate lock)
        assertEquals(60, SecurityTimeout.mergeRestoredTimeoutSeconds(currentSeconds = 60, restoredSeconds = 60))
        assertEquals(0, SecurityTimeout.mergeRestoredTimeoutSeconds(currentSeconds = 300, restoredSeconds = -5))
        assertEquals(0, SecurityTimeout.mergeRestoredTimeoutSeconds(currentSeconds = -1, restoredSeconds = 900))
    }

    @Test
    fun commitWithFileRollbackDeletesFilesAndRollsBackStateOnFailure() = runBlocking {
        val tempDir = Files.createTempDirectory("vaultx-batch2-tx").toFile()
        try {
            // Failure path: transaction rolls back staged DB rows AND deletes newly written file
            val writtenFail = File(tempDir, "fail.dat").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val committedRows = mutableListOf<String>()
            try {
                VaultRepository.commitWithFileRollback(
                    writtenFiles = listOf(writtenFail),
                    runTransaction = { block ->
                        val staged = mutableListOf<String>()
                        try {
                            staged += "doc-row"
                            block()
                            committedRows += staged
                        } catch (e: Exception) {
                            staged.clear()
                            throw e
                        }
                    },
                    dbWrite = { throw IllegalStateException("simulated insertFiles failure") },
                    result = "doc-1"
                )
                fail("Expected simulated DB failure to propagate")
            } catch (_: IllegalStateException) {
                // Expected
            }
            assertTrue("Transaction must not commit partial rows", committedRows.isEmpty())
            assertFalse("Written file must be deleted on transaction rollback", writtenFail.exists())

            // Success path: transaction commits rows AND preserves written file
            val writtenOk = File(tempDir, "ok.dat").apply { writeBytes(byteArrayOf(4, 5, 6)) }
            val returned = VaultRepository.commitWithFileRollback(
                writtenFiles = listOf(writtenOk),
                runTransaction = { block -> block() },
                dbWrite = { committedRows += "doc-ok" },
                result = "ok-id"
            )
            assertEquals("ok-id", returned)
            assertEquals(listOf("doc-ok"), committedRows)
            assertTrue("Written file must remain when transaction commits", writtenOk.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun batch2LockingTransactionsAndTimeoutWiringArePresent() {
        val vaultRepo = readProjectFile("app/src/main/java/com/vaultx/app/data/VaultRepository.kt")
        assertTrue(vaultRepo.contains("suspend fun <R> withImportLock("))
        val tidyBlock = vaultRepo.substringAfter("suspend fun tidy()").substringBefore("suspend fun resolveDisplayName")
        assertTrue("tidy() must hold importLock", tidyBlock.contains("importLock.withLock"))
        assertTrue("importDocument/addFileToDocument must use commitWithFileRollback", vaultRepo.contains("commitWithFileRollback("))
        assertTrue("VaultRepository must commit inside database.withTransaction", vaultRepo.contains("database.withTransaction(tx)"))

        val driveMgr = readProjectFile("app/src/main/java/com/vaultx/app/backup/DriveBackupManager.kt")
        assertTrue(driveMgr.contains("docRepo.withImportLock"))
        assertTrue(driveMgr.contains("planDocumentRestore("))
        assertTrue(driveMgr.contains("check(!target.exists())"))
        assertTrue(driveMgr.contains("SecurityTimeout.mergeRestoredTimeoutSeconds("))

        val vaultXApp = readProjectFile("app/src/main/java/com/vaultx/app/ui/VaultXApp.kt")
        assertTrue(vaultXApp.contains("SecurityTimeout.mergeRestoredTimeoutSeconds("))

        val backupScreen = readProjectFile("app/src/main/java/com/vaultx/app/backup/BackupScreen.kt")
        assertTrue(backupScreen.contains("currentLockTimeoutSeconds = currentPreferences?.lockTimeoutSeconds"))
    }

    private fun readProjectFile(relativePath: String): String {
        val direct = File(relativePath)
        if (direct.isFile) return direct.readText()
        val fromModule = File("..", relativePath)
        if (fromModule.isFile) return fromModule.readText()
        error("Could not locate project file: $relativePath")
    }
}
