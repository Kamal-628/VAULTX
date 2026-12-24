package com.vaultx.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface VaultDao {
    @Transaction
    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<DocumentWithFiles>>

    @Transaction
    @Query("SELECT * FROM documents WHERE category = :category ORDER BY updatedAt DESC")
    fun observeByCategory(category: String): Flow<List<DocumentWithFiles>>

    @Transaction
    @Query("SELECT * FROM documents WHERE lastAccessedAt > 0 ORDER BY lastAccessedAt DESC LIMIT :limit")
    fun observeRecents(limit: Int = 25): Flow<List<DocumentWithFiles>>

    @Transaction
    @Query("SELECT * FROM documents WHERE isFavorite = 1 ORDER BY updatedAt DESC")
    fun observeFavorites(): Flow<List<DocumentWithFiles>>

    /**
     * Efficient parameterized search across title, category, notes, and alias-resolved categories,
     * with optional category and updatedAt date-range filters.
     */
    @Transaction
    @Query(
        """
        SELECT * FROM documents
        WHERE (:category IS NULL OR category = :category)
          AND updatedAt >= :minUpdatedAt
          AND (
              :query = ''
              OR title LIKE '%' || :query || '%' COLLATE NOCASE
              OR category LIKE '%' || :query || '%' COLLATE NOCASE
              OR note LIKE '%' || :query || '%' COLLATE NOCASE
              OR (:hasAliases = 1 AND category IN (:aliasCategories))
          )
        ORDER BY
          CASE WHEN title LIKE :query || '%' COLLATE NOCASE AND :query != '' THEN 0 ELSE 1 END,
          CASE WHEN lastAccessedAt > 0 THEN lastAccessedAt ELSE updatedAt END DESC
        """
    )
    fun searchDocuments(
        query: String,
        category: String?,
        minUpdatedAt: Long,
        hasAliases: Int,
        aliasCategories: List<String>
    ): Flow<List<DocumentWithFiles>>

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM document_files")
    fun observeTotalBytes(): Flow<Long>

    @Transaction
    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun getDocumentWithFiles(id: String): DocumentWithFiles?

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun getDocument(id: String): VaultDocument?

    @Query("SELECT * FROM document_files WHERE id = :fileId")
    suspend fun getFile(fileId: String): VaultDocumentFile?

    @Query("SELECT * FROM document_files WHERE sha256 = :sha256 LIMIT 1")
    suspend fun findFileByHash(sha256: String): VaultDocumentFile?

    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    suspend fun getAllDocumentsOnce(): List<VaultDocument>

    @Query("SELECT * FROM document_files")
    suspend fun allFiles(): List<VaultDocumentFile>

    @Query("SELECT COUNT(*) FROM document_files WHERE isEncrypted = 1")
    fun observeEncryptedFileCount(): Flow<Int>

    @Query("SELECT storageName FROM document_files")
    suspend fun allStorageNames(): List<String>

    @Query("SELECT * FROM document_files WHERE documentId = :documentId ORDER BY sortOrder ASC, addedAt ASC")
    suspend fun filesForDocument(documentId: String): List<VaultDocumentFile>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(document: VaultDocument)

    @Update
    suspend fun updateDocument(document: VaultDocument)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFile(file: VaultDocumentFile)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFiles(files: List<VaultDocumentFile>)

    @Update
    suspend fun updateFile(file: VaultDocumentFile)

    @Query("UPDATE documents SET lastAccessedAt = :timestamp WHERE id = :id")
    suspend fun touchAccessed(id: String, timestamp: Long)

    @Query("UPDATE documents SET lastAccessedAt = 0")
    suspend fun clearRecents()

    @Query("UPDATE documents SET isFavorite = :favorite, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean, updatedAt: Long)

    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun deleteDocumentById(id: String)

    @Query("DELETE FROM document_files WHERE id = :fileId")
    suspend fun deleteFileById(fileId: String)
}
