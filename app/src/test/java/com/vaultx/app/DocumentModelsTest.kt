package com.vaultx.app

import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.data.DocumentValidation
import com.vaultx.app.data.VaultRepository
import com.vaultx.app.data.readableSize
import com.vaultx.app.security.PinManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentModelsTest {

    @Test
    fun categoriesMatchRequiredElevenItems() {
        val expected = listOf(
            "Aadhaar",
            "PAN",
            "Driving Licence",
            "Passport",
            "Voter ID",
            "Vehicle RC",
            "Insurance",
            "Bank Cards",
            "Education Certificates",
            "Personal Documents",
            "Other"
        )
        assertEquals(expected, DocumentCategories.ALL)
        assertTrue(DocumentValidation.isValidCategory("Aadhaar"))
        assertTrue(DocumentValidation.isValidCategory("Vehicle RC"))
        assertFalse(DocumentValidation.isValidCategory("Unknown Category"))
    }

    @Test
    fun titleValidationRejectsBlankAndOversizedTitles() {
        assertNotNull(DocumentValidation.titleError(""))
        assertNotNull(DocumentValidation.titleError("   "))
        assertNotNull(DocumentValidation.titleError("a".repeat(101)))
        assertNull(DocumentValidation.titleError("Aadhaar Card"))
        assertNull(DocumentValidation.titleError("a".repeat(100)))
    }

    @Test
    fun detectMimeChecksMagicBytesStrictly() {
        val pdf = "%PDF-1.7____".toByteArray(Charsets.US_ASCII)
        assertEquals("application/pdf", VaultRepository.detectMime(pdf, pdf.size))
        assertEquals("", VaultRepository.detectMime("%PDF".toByteArray(Charsets.US_ASCII), 4))

        val png = byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10)
        assertEquals("image/png", VaultRepository.detectMime(png, png.size))
        assertEquals("", VaultRepository.detectMime(png, 7))

        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte())
        assertEquals("image/jpeg", VaultRepository.detectMime(jpeg, jpeg.size))
        assertEquals("", VaultRepository.detectMime(jpeg, 2))

        val webp = "RIFF1234WEBP".toByteArray(Charsets.US_ASCII)
        assertEquals("image/webp", VaultRepository.detectMime(webp, webp.size))
        assertEquals("", VaultRepository.detectMime("RIFF1234WAVE".toByteArray(Charsets.US_ASCII), 12))
    }

    @Test
    fun documentTitleSanitizesAndFallsBack() {
        assertEquals("aadhaar_front", VaultRepository.documentTitle("aadhaar_front.jpg"))
        assertEquals("policy.2026.final", VaultRepository.documentTitle("policy.2026.final.pdf"))
        assertEquals("Document", VaultRepository.documentTitle(".png"))
        assertEquals("Document", VaultRepository.documentTitle("   "))
        assertEquals(100, VaultRepository.documentTitle("${"x".repeat(140)}.pdf").length)
    }

    @Test
    fun readableSizeFormatsBoundaries() {
        assertEquals("0 B", readableSize(0))
        assertEquals("512 B", readableSize(512))
        assertEquals("1.0 KB", readableSize(1024))
        assertEquals("1.0 MB", readableSize(1048576))
    }

    @Test
    fun pinLockoutEscalatesAndClampsClockSkew() {
        assertEquals(0L, PinManager.computeLockoutDurationMs(1))
        assertEquals(0L, PinManager.computeLockoutDurationMs(4))
        assertEquals(30_000L, PinManager.computeLockoutDurationMs(5))
        assertEquals(60_000L, PinManager.computeLockoutDurationMs(6))
        assertEquals(120_000L, PinManager.computeLockoutDurationMs(7))
        assertEquals(300_000L, PinManager.computeLockoutDurationMs(8))
        assertEquals(PinManager.MAX_LOCKOUT_MS, PinManager.computeLockoutDurationMs(12))

        assertEquals(0L, PinManager.computeRemainingLockoutMs(nowMs = 10_000L, lockoutUntilMs = 10_000L))
        assertEquals(5_000L, PinManager.computeRemainingLockoutMs(nowMs = 10_000L, lockoutUntilMs = 15_000L))
        assertEquals(
            PinManager.MAX_LOCKOUT_MS,
            PinManager.computeRemainingLockoutMs(nowMs = 0L, lockoutUntilMs = 99_999_999L)
        )
    }
}
