package com.vaultx.app.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

object DocumentCategories {
    const val AADHAAR = "Aadhaar"
    const val PAN = "PAN"
    const val DRIVING_LICENCE = "Driving Licence"
    const val PASSPORT = "Passport"
    const val VOTER_ID = "Voter ID"
    const val VEHICLE_RC = "Vehicle RC"
    const val INSURANCE = "Insurance"
    const val BANK_CARDS = "Bank Cards"
    const val EDUCATION = "Education Certificates"
    const val PERSONAL = "Personal Documents"
    const val OTHER = "Other"

    val ALL: List<String> = listOf(
        AADHAAR,
        PAN,
        DRIVING_LICENCE,
        PASSPORT,
        VOTER_ID,
        VEHICLE_RC,
        INSURANCE,
        BANK_CARDS,
        EDUCATION,
        PERSONAL,
        OTHER
    )

    /** Polished user-facing labels preserving existing DB category keys with zero migration needed. */
    fun displayLabel(category: String): String = when (category) {
        PAN -> "PAN Card"
        OTHER -> "Other Documents"
        else -> category
    }
}

object FileRole {
    const val SINGLE = "SINGLE"
    const val FRONT = "FRONT"
    const val BACK = "BACK"
    const val PAGE = "PAGE"
}

object OcrStatus {
    const val NONE = "NONE"
    const val PENDING = "PENDING"
    const val SUGGESTED = "SUGGESTED"
    const val CONFIRMED = "CONFIRMED"
    const val SKIPPED = "SKIPPED"
    const val FAILED = "FAILED"
}

@Entity(
    tableName = "documents",
    indices = [
        Index(value = ["category"]),
        Index(value = ["lastAccessedAt"]),
        Index(value = ["isFavorite"])
    ]
)
data class VaultDocument(
    @PrimaryKey val id: String,
    val title: String,
    val category: String,
    val suggestedCategory: String? = null,
    val ocrStatus: String = OcrStatus.NONE,
    val isFavorite: Boolean = false,
    val lastAccessedAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val note: String = ""
)

@Entity(
    tableName = "document_files",
    foreignKeys = [
        ForeignKey(
            entity = VaultDocument::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["documentId"]),
        Index(value = ["sha256"])
    ]
)
data class VaultDocumentFile(
    @PrimaryKey val id: String,
    val documentId: String,
    val role: String,
    val sortOrder: Int,
    val mime: String,
    val storageName: String,
    val sha256: String,
    val sizeBytes: Long,
    val isEncrypted: Boolean = false,
    val originalName: String = "",
    val addedAt: Long = System.currentTimeMillis()
)

data class DocumentWithFiles(
    @Embedded val document: VaultDocument,
    @Relation(
        parentColumn = "id",
        entityColumn = "documentId"
    )
    val files: List<VaultDocumentFile>
) {
    val orderedFiles: List<VaultDocumentFile>
        get() = files.sortedWith(compareBy({ it.sortOrder }, { it.addedAt }))

    val coverFile: VaultDocumentFile?
        get() = orderedFiles.firstOrNull { it.role == FileRole.FRONT } ?: orderedFiles.firstOrNull()

    val frontFile: VaultDocumentFile?
        get() = orderedFiles.firstOrNull { it.role == FileRole.FRONT }

    val backFile: VaultDocumentFile?
        get() = orderedFiles.firstOrNull { it.role == FileRole.BACK }

    val isTwoSided: Boolean
        get() = frontFile != null && backFile != null

    val isPdf: Boolean
        get() = coverFile?.mime == "application/pdf"

    val totalBytes: Long
        get() = files.sumOf { it.sizeBytes }
}

data class DuplicateMatch(
    val existingDocument: VaultDocument,
    val existingFile: VaultDocumentFile
)

object DocumentValidation {
    fun titleError(title: String): String? = when {
        title.trim().isEmpty() -> "Enter a document name."
        title.trim().length > 100 -> "Keep the name under 100 characters."
        else -> null
    }

    fun isValidCategory(category: String): Boolean = category in DocumentCategories.ALL
}

fun readableSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1048576 -> "%.1f KB".format(bytes / 1024.0)
    else -> "%.1f MB".format(bytes / 1048576.0)
}
