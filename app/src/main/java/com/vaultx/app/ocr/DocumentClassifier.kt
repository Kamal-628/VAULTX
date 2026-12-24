package com.vaultx.app.ocr

import com.vaultx.app.data.DocumentCategories

enum class ConfidenceLevel(val label: String) {
    HIGH("High"),
    MEDIUM("Medium"),
    LOW("Low")
}

enum class SideHint {
    FRONT,
    BACK,
    UNKNOWN
}

data class LayoutFeatures(
    val width: Int = 0,
    val height: Int = 0,
    val blockCount: Int = 0,
    val lineCount: Int = 0,
    val charCount: Int = 0
) {
    val aspectRatio: Float
        get() = if (height > 0) width.toFloat() / height.toFloat() else 0f

    val isCardLandscape: Boolean
        get() = aspectRatio in 1.32f..1.88f

    val isDocumentPortrait: Boolean
        get() = aspectRatio in 0.52f..0.88f
}

/**
 * Classification result for a single imported image or PDF page 1.
 * PRIVACY: Never holds raw OCR text or extracted personal numbers (Aadhaar/PAN/DL/etc.).
 * `matchedSignals` contains ONLY generic rule labels (e.g. "Keyword: UIDAI", "Layout: Card").
 */
data class ClassificationResult(
    val suggestedCategory: String?,
    val confidence: ConfidenceLevel,
    val sideHint: SideHint,
    val isLowQuality: Boolean,
    val score: Int,
    val matchedSignals: List<String> = emptyList()
)

data class PairCandidate(
    val frontIndex: Int,
    val backIndex: Int,
    val category: String,
    val confidence: ConfidenceLevel,
    val reason: String
)

/**
 * Pure Kotlin, offline, zero-logging heuristic classifier for Indian identity & personal documents.
 * Uses keyword scoring, structural regex checks (without storing matches), and image layout cues.
 */
object DocumentClassifier {

    // Structural patterns — matched in memory only; matched values are NEVER returned or logged.
    private val aadhaarNumberPattern = Regex("\\b\\d{4}\\s\\d{4}\\s\\d{4}\\b")
    private val aadhaarVidPattern = Regex("\\b\\d{4}\\s\\d{4}\\s\\d{4}\\s\\d{4}\\b")
    private val panNumberPattern = Regex("\\b[A-Z]{5}\\d{4}[A-Z]\\b")
    private val dlNumberPattern = Regex("\\b[A-Z]{2}[-\\s]?\\d{2}[-\\s]?(?:19|20)\\d{2}\\d{7}\\b")
    private val voterEpicPattern = Regex("\\b[A-Z]{3}\\d{7}\\b")
    private val mrzPattern = Regex("P<[A-Z]{3}|<{5,}")
    private val indianRegnPattern = Regex("\\b[A-Z]{2}[-\\s]?\\d{1,2}[-\\s]?[A-Z]{1,3}[-\\s]?\\d{4}\\b")

    private val cardCategories = setOf(
        DocumentCategories.AADHAAR,
        DocumentCategories.PAN,
        DocumentCategories.DRIVING_LICENCE,
        DocumentCategories.VOTER_ID,
        DocumentCategories.VEHICLE_RC,
        DocumentCategories.BANK_CARDS
    )

    private val pairableIdCategories = setOf(
        DocumentCategories.AADHAAR,
        DocumentCategories.PAN,
        DocumentCategories.DRIVING_LICENCE,
        DocumentCategories.PASSPORT,
        DocumentCategories.VOTER_ID,
        DocumentCategories.VEHICLE_RC
    )

    fun classify(rawText: String, layout: LayoutFeatures = LayoutFeatures()): ClassificationResult {
        val trimmed = rawText.trim()
        val effectiveChars = trimmed.count { !it.isWhitespace() }
        if (effectiveChars < 18 || (layout.lineCount == 0 && !trimmed.contains('\n') && effectiveChars < 24)) {
            return ClassificationResult(
                suggestedCategory = null,
                confidence = ConfidenceLevel.LOW,
                sideHint = SideHint.UNKNOWN,
                isLowQuality = true,
                score = 0,
                matchedSignals = emptyList()
            )
        }

        val lower = trimmed.lowercase().replace(Regex("\\s+"), " ")
        val upper = trimmed.uppercase().replace(Regex("\\s+"), " ")

        val scores = mutableMapOf<String, Int>()
        val signals = mutableMapOf<String, MutableList<String>>()

        fun hit(category: String, weight: Int, label: String) {
            scores[category] = (scores[category] ?: 0) + weight
            signals.getOrPut(category) { mutableListOf() }.add(label)
        }

        // --- Aadhaar ---
        if (lower.contains("unique identification") || lower.contains("uidai")) {
            hit(DocumentCategories.AADHAAR, 6, "Header: UIDAI")
        }
        if (lower.contains("aadhaar") || lower.contains("aadhar") || lower.contains("mera aadhaar")) {
            hit(DocumentCategories.AADHAAR, 5, "Keyword: Aadhaar")
        }
        if (lower.contains("enrolment no") || lower.contains("enrollment no")) {
            hit(DocumentCategories.AADHAAR, 4, "Field: Enrolment")
        }
        if (lower.contains("1947") && (lower.contains("uidai") || lower.contains("help@"))) {
            hit(DocumentCategories.AADHAAR, 3, "Footer: UIDAI help")
        }
        if (aadhaarVidPattern.containsMatchIn(upper) && lower.contains("vid")) {
            hit(DocumentCategories.AADHAAR, 4, "Pattern: VID")
        } else if (aadhaarNumberPattern.containsMatchIn(upper)) {
            hit(DocumentCategories.AADHAAR, 4, "Pattern: 12-digit ID")
        }
        if (lower.contains("year of birth") || (lower.contains("dob") && (lower.contains("male") || lower.contains("female")))) {
            hit(DocumentCategories.AADHAAR, 1, "Field: DOB/Gender")
        }

        // --- PAN ---
        if (lower.contains("income tax department")) {
            hit(DocumentCategories.PAN, 6, "Header: Income Tax Dept")
        }
        if (lower.contains("permanent account number")) {
            hit(DocumentCategories.PAN, 6, "Header: PAN")
        }
        if (panNumberPattern.containsMatchIn(upper)) {
            hit(DocumentCategories.PAN, 5, "Pattern: PAN format")
        }
        if (lower.contains("father's name") || lower.contains("fathers name")) {
            hit(DocumentCategories.PAN, 2, "Field: Father's name")
        }
        if (lower.contains("govt. of india") && lower.contains("tax")) {
            hit(DocumentCategories.PAN, 3, "Header: Govt tax")
        }

        // --- Driving Licence ---
        if (lower.contains("indian union driving") || lower.contains("union driving")) {
            hit(DocumentCategories.DRIVING_LICENCE, 7, "Header: Driving Licence")
        }
        if (lower.contains("driving licence") || lower.contains("driving license")) {
            hit(DocumentCategories.DRIVING_LICENCE, 6, "Keyword: Driving Licence")
        }
        if (lower.contains("transport department") || lower.contains("motor vehicles")) {
            hit(DocumentCategories.DRIVING_LICENCE, 3, "Header: Transport Dept")
        }
        if (lower.contains("dl no") || lower.contains("dl.no") || lower.contains("d.l. no")) {
            hit(DocumentCategories.DRIVING_LICENCE, 4, "Field: DL number")
        }
        if (lower.contains("class of vehicle") || (lower.contains("lmv") && (lower.contains("mcwg") || lower.contains("cov")))) {
            hit(DocumentCategories.DRIVING_LICENCE, 4, "Field: Vehicle class")
        }
        if (lower.contains("non-transport") || lower.contains("valid till") || lower.contains("organ donor")) {
            hit(DocumentCategories.DRIVING_LICENCE, 2, "Field: DL validity")
        }
        if (dlNumberPattern.containsMatchIn(upper)) {
            hit(DocumentCategories.DRIVING_LICENCE, 5, "Pattern: DL format")
        }

        // --- Passport ---
        if (mrzPattern.containsMatchIn(upper)) {
            hit(DocumentCategories.PASSPORT, 8, "Layout: MRZ zone")
        }
        if (lower.contains("republic of india") && lower.contains("passport")) {
            hit(DocumentCategories.PASSPORT, 7, "Header: Indian Passport")
        } else if (lower.contains("passport")) {
            hit(DocumentCategories.PASSPORT, 4, "Keyword: Passport")
        }
        if (lower.contains("place of birth") || lower.contains("place of issue") || lower.contains("country code")) {
            hit(DocumentCategories.PASSPORT, 3, "Field: Passport metadata")
        }
        if (lower.contains("date of expiry") || lower.contains("file no") || lower.contains("old passport")) {
            hit(DocumentCategories.PASSPORT, 2, "Field: Passport expiry/file")
        }

        // --- Voter ID ---
        if (lower.contains("election commission of india") || lower.contains("election commission")) {
            hit(DocumentCategories.VOTER_ID, 7, "Header: Election Commission")
        }
        if (lower.contains("elector's photo") || lower.contains("electors photo") || lower.contains("elector photo")) {
            hit(DocumentCategories.VOTER_ID, 6, "Header: EPIC card")
        }
        if (lower.contains("electoral registration officer") || lower.contains("assembly constituency")) {
            hit(DocumentCategories.VOTER_ID, 5, "Field: Constituency")
        }
        if (lower.contains("epic no") || lower.contains("voter")) {
            hit(DocumentCategories.VOTER_ID, 3, "Keyword: Voter/EPIC")
        }
        if (voterEpicPattern.containsMatchIn(upper) && (lower.contains("elect") || lower.contains("identity") || lower.contains("constituency"))) {
            hit(DocumentCategories.VOTER_ID, 4, "Pattern: EPIC format")
        }

        // --- Vehicle RC ---
        if (lower.contains("certificate of registration") || lower.contains("registration certificate")) {
            hit(DocumentCategories.VEHICLE_RC, 6, "Header: Registration Cert")
        }
        if (lower.contains("form 23a") || lower.contains("form 23")) {
            hit(DocumentCategories.VEHICLE_RC, 4, "Header: Form 23")
        }
        if (lower.contains("chassis no") || lower.contains("chassis")) {
            hit(DocumentCategories.VEHICLE_RC, 4, "Field: Chassis no")
        }
        if (lower.contains("engine no") || lower.contains("engine/motor")) {
            hit(DocumentCategories.VEHICLE_RC, 4, "Field: Engine no")
        }
        if (lower.contains("cubic capacity") || lower.contains("wheel base") || lower.contains("seating cap")) {
            hit(DocumentCategories.VEHICLE_RC, 3, "Field: Vehicle specs")
        }
        if (lower.contains("hypothecation") || lower.contains("maker's name") || lower.contains("regn no") || lower.contains("reg. no")) {
            hit(DocumentCategories.VEHICLE_RC, 3, "Field: RC metadata")
        }
        if (indianRegnPattern.containsMatchIn(upper) && (lower.contains("vehicle") || lower.contains("fuel") || lower.contains("owner"))) {
            hit(DocumentCategories.VEHICLE_RC, 3, "Pattern: Regn no")
        }

        // --- Insurance ---
        if (lower.contains("policy no") || lower.contains("policy number") || lower.contains("certificate of insurance")) {
            hit(DocumentCategories.INSURANCE, 6, "Header: Policy number")
        }
        if (lower.contains("sum insured") || lower.contains("policy period") || lower.contains("mediclaim")) {
            hit(DocumentCategories.INSURANCE, 4, "Field: Insured details")
        }
        if (lower.contains("insurance") || lower.contains("insurer")) {
            hit(DocumentCategories.INSURANCE, 3, "Keyword: Insurance")
        }
        if (lower.contains("premium") || lower.contains("nominee") || lower.contains("third party") || lower.contains("idv")) {
            hit(DocumentCategories.INSURANCE, 2, "Field: Coverage")
        }

        // --- Education Certificates ---
        if (lower.contains("statement of marks") || lower.contains("marksheet") || lower.contains("marks card")) {
            hit(DocumentCategories.EDUCATION, 6, "Header: Marksheet")
        }
        if (lower.contains("university") || lower.contains("convocation") || lower.contains("provisional certificate")) {
            hit(DocumentCategories.EDUCATION, 5, "Header: University")
        }
        if (lower.contains("board of secondary") || lower.contains("higher secondary") || lower.contains("cbse") || lower.contains("icse")) {
            hit(DocumentCategories.EDUCATION, 5, "Header: Education Board")
        }
        if (lower.contains("cgpa") || lower.contains("sgpa") || lower.contains("roll no") || lower.contains("semester")) {
            hit(DocumentCategories.EDUCATION, 3, "Field: Academic grades")
        }
        if (lower.contains("bachelor") || lower.contains("master of") || lower.contains("diploma") || lower.contains("degree")) {
            hit(DocumentCategories.EDUCATION, 3, "Keyword: Degree")
        }

        // --- Bank Cards (bonus heuristic) ---
        if (lower.contains("valid thru") || lower.contains("valid from")) {
            hit(DocumentCategories.BANK_CARDS, 4, "Field: Card validity")
        }
        if (lower.contains("rupay") || lower.contains("mastercard") || lower.contains("debit card") || lower.contains("credit card")) {
            hit(DocumentCategories.BANK_CARDS, 4, "Keyword: Card network")
        }

        // --- Layout heuristics ---
        if (layout.isCardLandscape && scores.isNotEmpty()) {
            scores.keys.filter { it in cardCategories }.forEach { cat ->
                hit(cat, 1, "Layout: Card aspect")
            }
        } else if (layout.isDocumentPortrait && scores.isNotEmpty()) {
            listOf(DocumentCategories.INSURANCE, DocumentCategories.EDUCATION, DocumentCategories.PASSPORT)
                .filter { it in scores.keys }
                .forEach { cat -> hit(cat, 1, "Layout: Page aspect") }
        }

        val best = scores.maxByOrNull { it.value }
        val bestCategory = best?.key
        val bestScore = best?.value ?: 0

        if (bestCategory == null || bestScore < 2) {
            return ClassificationResult(
                suggestedCategory = null,
                confidence = ConfidenceLevel.LOW,
                sideHint = detectSideHint(lower, null),
                isLowQuality = effectiveChars < 32,
                score = bestScore,
                matchedSignals = emptyList()
            )
        }

        val confidence = when {
            bestScore >= 8 -> ConfidenceLevel.HIGH
            bestScore >= 4 -> ConfidenceLevel.MEDIUM
            else -> ConfidenceLevel.LOW
        }

        return ClassificationResult(
            suggestedCategory = bestCategory,
            confidence = confidence,
            sideHint = detectSideHint(lower, bestCategory),
            isLowQuality = false,
            score = bestScore,
            matchedSignals = signals[bestCategory].orEmpty().distinct().take(4)
        )
    }

    private fun detectSideHint(lower: String, category: String?): SideHint {
        val backScore = buildList {
            if (lower.contains("address:") || Regex("\\baddress\\b").containsMatchIn(lower)) add(2)
            if (lower.contains("s/o") || lower.contains("d/o") || lower.contains("w/o") || lower.contains("c/o")) add(2)
            if (lower.contains("help@uidai") || lower.contains("www.uidai") || lower.contains("po box")) add(3)
            if (lower.contains("pin code") || Regex("\\bpin\\s*[:\\-]?\\s*\\d{6}\\b").containsMatchIn(lower)) add(1)
            if (lower.contains("assembly constituency") || lower.contains("electoral registration")) add(2)
            if (lower.contains("class of vehicle") || lower.contains("organ donor") || lower.contains("issuing authority")) add(2)
            if (lower.contains("old passport") || lower.contains("name of spouse") || lower.contains("name of mother")) add(2)
            if (category == DocumentCategories.VEHICLE_RC && (lower.contains("chassis") || lower.contains("engine no"))) add(2)
        }.sum()

        val frontScore = buildList {
            if (lower.contains("dob") || lower.contains("date of birth") || lower.contains("year of birth")) add(2)
            if (lower.contains("male") || lower.contains("female") || lower.contains("gender")) add(1)
            if (lower.contains("mera aadhaar") || lower.contains("unique identification")) add(2)
            if (lower.contains("permanent account number") || lower.contains("income tax")) add(2)
            if (lower.contains("elector's photo") || lower.contains("electors photo")) add(2)
            if (lower.contains("indian union driving") || lower.contains("blood group")) add(2)
            if (lower.contains("republic of india") && lower.contains("passport")) add(2)
            if (category == DocumentCategories.VEHICLE_RC && lower.contains("certificate of registration")) add(2)
        }.sum()

        return when {
            backScore >= 2 && backScore > frontScore -> SideHint.BACK
            frontScore >= 2 && frontScore >= backScore -> SideHint.FRONT
            else -> SideHint.UNKNOWN
        }
    }

    /**
     * Suggests Front/Back pairs inside a batch import.
     * Prioritizes complementary FRONT + BACK hints with matching categories.
     */
    fun detectFrontBackPairs(results: List<ClassificationResult?>): List<PairCandidate> {
        val used = mutableSetOf<Int>()
        val candidates = mutableListOf<PairCandidate>()

        for (i in results.indices) {
            if (i in used) continue
            val a = results[i] ?: continue
            val cat = a.suggestedCategory ?: continue
            if (cat !in pairableIdCategories) continue

            // First look for explicit FRONT/BACK complement
            val complementIdx = results.indices.firstOrNull { j ->
                j != i && j !in used && results[j]?.suggestedCategory == cat &&
                    ((a.sideHint == SideHint.FRONT && results[j]?.sideHint == SideHint.BACK) ||
                        (a.sideHint == SideHint.BACK && results[j]?.sideHint == SideHint.FRONT))
            }
            if (complementIdx != null) {
                val frontIdx = if (a.sideHint == SideHint.FRONT) i else complementIdx
                val backIdx = if (frontIdx == i) complementIdx else i
                val minConf = if (a.confidence == ConfidenceLevel.HIGH && results[complementIdx]!!.confidence == ConfidenceLevel.HIGH) {
                    ConfidenceLevel.HIGH
                } else {
                    ConfidenceLevel.MEDIUM
                }
                candidates += PairCandidate(
                    frontIndex = frontIdx,
                    backIndex = backIdx,
                    category = cat,
                    confidence = minConf,
                    reason = "Detected $cat front & back"
                )
                used += i
                used += complementIdx
                continue
            }

            // Second: two matching same-category ID images (even if one side wasn't clearly labeled)
            if (a.confidence != ConfidenceLevel.LOW) {
                val sameCatIdx = results.indices.firstOrNull { j ->
                    j > i && j !in used &&
                        results[j]?.suggestedCategory == cat &&
                        results[j]?.confidence != ConfidenceLevel.LOW
                }
                if (sameCatIdx != null) {
                    candidates += PairCandidate(
                        frontIndex = i,
                        backIndex = sameCatIdx,
                        category = cat,
                        confidence = ConfidenceLevel.MEDIUM,
                        reason = "Two $cat images — group as front & back?"
                    )
                    used += i
                    used += sameCatIdx
                }
            }
        }
        return candidates
    }
}
