package com.vaultx.app

import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.ocr.ConfidenceLevel
import com.vaultx.app.ocr.DocumentClassifier
import com.vaultx.app.ocr.LayoutFeatures
import com.vaultx.app.ocr.SideHint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentClassifierTest {

    private val cardLayout = LayoutFeatures(width = 1600, height = 1000, blockCount = 5, lineCount = 8, charCount = 120)
    private val pageLayout = LayoutFeatures(width = 1000, height = 1400, blockCount = 8, lineCount = 18, charCount = 300)

    @Test
    fun detectsAadhaarFrontAndBackAndPairsThem() {
        val frontText = """
            Government of India
            Unique Identification Authority of India
            DOB: 01/01/1990
            MALE
            1234 5678 9012
            Mera Aadhaar Meri Pehchan
        """.trimIndent()
        val backText = """
            Unique Identification Authority of India
            Address: S/O Demo Parent, MG Road, Bengaluru PIN 560001
            help@uidai.gov.in www.uidai.gov.in 1947
            1234 5678 9012
        """.trimIndent()

        val front = DocumentClassifier.classify(frontText, cardLayout)
        val back = DocumentClassifier.classify(backText, cardLayout)

        assertEquals(DocumentCategories.AADHAAR, front.suggestedCategory)
        assertEquals(ConfidenceLevel.HIGH, front.confidence)
        assertEquals(SideHint.FRONT, front.sideHint)

        assertEquals(DocumentCategories.AADHAAR, back.suggestedCategory)
        assertEquals(ConfidenceLevel.HIGH, back.confidence)
        assertEquals(SideHint.BACK, back.sideHint)

        val pairs = DocumentClassifier.detectFrontBackPairs(listOf(back, front))
        assertEquals(1, pairs.size)
        assertEquals(1, pairs[0].frontIndex)
        assertEquals(0, pairs[0].backIndex)
        assertEquals(DocumentCategories.AADHAAR, pairs[0].category)
        assertEquals(ConfidenceLevel.HIGH, pairs[0].confidence)

        // Privacy guarantee: never leak synthetic ID number in signals or toString()
        assertFalse(front.toString().contains("1234 5678 9012"))
        assertFalse(back.toString().contains("1234 5678 9012"))
    }

    @Test
    fun detectsPanCardWithoutLeakingNumber() {
        val text = """
            INCOME TAX DEPARTMENT
            GOVT. OF INDIA
            Permanent Account Number Card
            ABCDE1234F
            Name: DEMO HOLDER
            Father's Name: DEMO PARENT
            Date of Birth: 01/01/1990
        """.trimIndent()

        val result = DocumentClassifier.classify(text, cardLayout)
        assertEquals(DocumentCategories.PAN, result.suggestedCategory)
        assertEquals(ConfidenceLevel.HIGH, result.confidence)
        assertFalse(result.toString().contains("ABCDE1234F"))
    }

    @Test
    fun detectsDrivingLicence() {
        val text = """
            Indian Union Driving Licence
            Issued by Transport Department
            DL No: KA01 20201234567
            Valid Till: 01/01/2040
            COV: LMV, MCWG
            Blood Group: O+
        """.trimIndent()

        val result = DocumentClassifier.classify(text, cardLayout)
        assertEquals(DocumentCategories.DRIVING_LICENCE, result.suggestedCategory)
        assertEquals(ConfidenceLevel.HIGH, result.confidence)
    }

    @Test
    fun detectsPassportWithMrzLayout() {
        val text = """
            REPUBLIC OF INDIA
            PASSPORT
            Type P Country Code IND
            Place of Birth: MUMBAI
            Date of Expiry: 01/01/2035
            P<INDDEMO<<HOLDER<<<<<<<<<<<<<<<<<<<<<<<<<<<
        """.trimIndent()

        val result = DocumentClassifier.classify(text, pageLayout)
        assertEquals(DocumentCategories.PASSPORT, result.suggestedCategory)
        assertEquals(ConfidenceLevel.HIGH, result.confidence)
    }

    @Test
    fun detectsVoterId() {
        val text = """
            ELECTION COMMISSION OF INDIA
            ELECTOR'S PHOTO IDENTITY CARD
            ABC1234567
            Assembly Constituency: Demo Nagar
        """.trimIndent()

        val result = DocumentClassifier.classify(text, cardLayout)
        assertEquals(DocumentCategories.VOTER_ID, result.suggestedCategory)
        assertEquals(ConfidenceLevel.HIGH, result.confidence)
    }

    @Test
    fun detectsVehicleRc() {
        val text = """
            CERTIFICATE OF REGISTRATION
            FORM 23A
            Regn. No: MH12AB1234
            Chassis No: DEMO00012345
            Engine No: ENG0098765
            Fuel: PETROL
            Owner Name: DEMO OWNER
        """.trimIndent()

        val result = DocumentClassifier.classify(text, cardLayout)
        assertEquals(DocumentCategories.VEHICLE_RC, result.suggestedCategory)
        assertEquals(ConfidenceLevel.HIGH, result.confidence)
    }

    @Test
    fun detectsInsurancePolicy() {
        val text = """
            Motor Insurance Certificate of Insurance
            Policy No: POL/2026/00123
            Policy Period: 01 Jan 2026 to 31 Dec 2026
            Sum Insured: 500000
            Premium Paid: 12000
            Nominee: Demo Family
        """.trimIndent()

        val result = DocumentClassifier.classify(text, pageLayout)
        assertEquals(DocumentCategories.INSURANCE, result.suggestedCategory)
        assertEquals(ConfidenceLevel.HIGH, result.confidence)
    }

    @Test
    fun detectsEducationCertificate() {
        val text = """
            DEMO STATE UNIVERSITY
            STATEMENT OF MARKS
            Roll No: 202500123
            Bachelor of Technology
            Semester VIII
            CGPA: 8.6
        """.trimIndent()

        val result = DocumentClassifier.classify(text, pageLayout)
        assertEquals(DocumentCategories.EDUCATION, result.suggestedCategory)
        assertEquals(ConfidenceLevel.HIGH, result.confidence)
    }

    @Test
    fun handlesBlurryEmptyAndUnreadableTextGracefully() {
        val blank = DocumentClassifier.classify("", LayoutFeatures())
        assertNull(blank.suggestedCategory)
        assertTrue(blank.isLowQuality)
        assertEquals(ConfidenceLevel.LOW, blank.confidence)

        val blurry = DocumentClassifier.classify(".. a 2 x", LayoutFeatures(width = 800, height = 600, lineCount = 1, charCount = 5))
        assertNull(blurry.suggestedCategory)
        assertTrue(blurry.isLowQuality)
    }

    @Test
    fun batchPairingMatchesMultipleDocumentsIndependently() {
        val aadhaarFront = DocumentClassifier.classify(
            "Unique Identification Authority of India Aadhaar DOB 01/01/1990 MALE 1111 2222 3333",
            cardLayout
        )
        val pan = DocumentClassifier.classify(
            "INCOME TAX DEPARTMENT Permanent Account Number ABCDE1234F Father's Name DEMO",
            cardLayout
        )
        val aadhaarBack = DocumentClassifier.classify(
            "UIDAI Aadhaar Address: S/O Demo, help@uidai.gov.in PIN 560001 1111 2222 3333",
            cardLayout
        )

        val pairs = DocumentClassifier.detectFrontBackPairs(listOf(aadhaarFront, pan, aadhaarBack))
        assertEquals(1, pairs.size)
        assertEquals(DocumentCategories.AADHAAR, pairs[0].category)
        assertEquals(0, pairs[0].frontIndex)
        assertEquals(2, pairs[0].backIndex)
    }
}
