package com.vaultx.app

import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.data.DocumentWithFiles
import com.vaultx.app.data.FileRole
import com.vaultx.app.data.PlainStorageCodec
import com.vaultx.app.data.ThemeMode
import com.vaultx.app.data.VaultDocument
import com.vaultx.app.data.VaultDocumentFile
import com.vaultx.app.data.VaultRepository
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class FinalMasterTests {

    @Test
    fun themeModeParsingFallsBackToDark() {
        assertEquals(ThemeMode.DARK, ThemeMode.fromName("DARK"))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromName("light"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromName("System"))
        assertEquals(ThemeMode.DARK, ThemeMode.fromName(null))
        assertEquals(ThemeMode.DARK, ThemeMode.fromName("UNKNOWN"))
    }

    @Test
    fun displayLabelsPreserveCompatibilityWithDbKeys() {
        assertEquals("Aadhaar", DocumentCategories.displayLabel(DocumentCategories.AADHAAR))
        assertEquals("PAN Card", DocumentCategories.displayLabel(DocumentCategories.PAN))
        assertEquals("Other Documents", DocumentCategories.displayLabel(DocumentCategories.OTHER))
        assertEquals("Vehicle RC", DocumentCategories.displayLabel(DocumentCategories.VEHICLE_RC))
        assertEquals(11, DocumentCategories.ALL.size)
    }

    @Test
    fun sha256HashDetectsExactDuplicatesReliably() {
        val sampleA = "synthetic-document-bytes-123".toByteArray(Charsets.UTF_8)
        val sampleACopy = "synthetic-document-bytes-123".toByteArray(Charsets.UTF_8)
        val sampleB = "synthetic-document-bytes-456".toByteArray(Charsets.UTF_8)

        assertEquals(VaultRepository.sha256Hex(sampleA), VaultRepository.sha256Hex(sampleACopy))
        assertNotEquals(VaultRepository.sha256Hex(sampleA), VaultRepository.sha256Hex(sampleB))
        assertEquals(64, VaultRepository.sha256Hex(sampleA).length)
    }

    @Test
    fun plainStorageCodecRoundTripsBytesWithoutMutation() {
        val codec = PlainStorageCodec()
        assertFalse(codec.isEncrypted)
        val payload = "VAULTX synthetic file content".toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        codec.wrapOutput(out, "id-1".toByteArray()).use { it.write(payload) }
        val read = codec.wrapInput(ByteArrayInputStream(out.toByteArray()), "id-1".toByteArray()).use {
            it.readBytes()
        }
        assertArrayEquals(payload, read)
    }

    @Test
    fun documentWithFilesOrdersFrontBeforeBackAndComputesTotals() {
        val doc = VaultDocument(
            id = "d1",
            title = "Aadhaar",
            category = DocumentCategories.AADHAAR,
            isFavorite = true
        )
        val back = VaultDocumentFile(
            id = "f2",
            documentId = "d1",
            role = FileRole.BACK,
            sortOrder = 1,
            mime = "image/jpeg",
            storageName = "f2.dat",
            sha256 = "b",
            sizeBytes = 2000L
        )
        val front = VaultDocumentFile(
            id = "f1",
            documentId = "d1",
            role = FileRole.FRONT,
            sortOrder = 0,
            mime = "image/jpeg",
            storageName = "f1.dat",
            sha256 = "a",
            sizeBytes = 1500L
        )

        val bundled = DocumentWithFiles(document = doc, files = listOf(back, front))
        assertTrue(bundled.isTwoSided)
        assertFalse(bundled.isPdf)
        assertEquals("f1", bundled.coverFile?.id)
        assertEquals("f1", bundled.frontFile?.id)
        assertEquals("f2", bundled.backFile?.id)
        assertEquals(3500L, bundled.totalBytes)
        assertEquals(listOf("f1", "f2"), bundled.orderedFiles.map { it.id })
    }
}
