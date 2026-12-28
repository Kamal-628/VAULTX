package com.vaultx.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.LruCache
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.room.Room
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.vaultx.app.security.MetadataCipher
import com.vaultx.app.storage.BoundedStreamReader
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

data class ImportFileSpec(
    val uri: Uri,
    val role: String,
    val sortOrder: Int
)

data class MigrationResult(
    val migratedCount: Int = 0,
    val missingCount: Int = 0,
    val deleteFailedCount: Int = 0
) {
    val isComplete: Boolean get() = missingCount == 0 && deleteFailedCount == 0
}

/**
 * Offline-first personal document organizer repository.
 * - Stores imported images/PDFs in app-private noBackupFilesDir (never uploaded, hidden from Gallery).
 * - Uses PlainStorageCodec by default; supports optional TinkStorageCodec per file when Privacy Mode is enabled.
 * - Detects duplicates via SHA-256, verifies MIME via magic bytes, renders PDFs natively via PdfRenderer.
 * - Never logs document titles, filenames, or contents.
 */
class VaultRepository(context: Context) {
    private val appContext = context.applicationContext
    private val root = File(appContext.noBackupFilesDir, "vault_docs").apply { mkdirs() }
    private val importLock = Mutex()
    private val plainCodec: StorageCodec = PlainStorageCodec()
    private val tinkCodec: StorageCodec by lazy { TinkStorageCodec(appContext) }
    private val metadataCipher: MetadataCipher = MetadataCipher.createDefault()

    private val previewCache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 16L).toInt().coerceIn(8 * 1024 * 1024, 32 * 1024 * 1024)
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    private val database: VaultDatabase = Room.databaseBuilder(
        appContext,
        VaultDatabase::class.java,
        File(appContext.noBackupFilesDir, "vaultx_organizer.db").absolutePath
    ).build()

    val dao: VaultDao = database.dao()

    /** Runs [block] inside an atomic Room SQLite transaction (rolls back completely on exception). */
    suspend fun <R> runInTransaction(block: suspend () -> R): R = database.withTransaction(block)

    /** Runs [block] exclusively under [importLock] so imports, migrations, restores, and tidy() never race. */
    suspend fun <R> withImportLock(block: suspend () -> R): R = importLock.withLock { block() }

    private fun docTitleAad(docId: String): String = "documents|$docId|title"
    private fun docNoteAad(docId: String): String = "documents|$docId|note"
    private fun fileNameAad(fileId: String): String = "document_files|$fileId|originalName"

    private fun decryptDoc(doc: VaultDocument): VaultDocument = doc.copy(
        title = metadataCipher.decryptIfEncrypted(doc.title, docTitleAad(doc.id)),
        note = metadataCipher.decryptIfEncrypted(doc.note, docNoteAad(doc.id))
    )

    private fun decryptFile(file: VaultDocumentFile): VaultDocumentFile = file.copy(
        originalName = metadataCipher.decryptIfEncrypted(file.originalName, fileNameAad(file.id))
    )

    private fun decryptDocWithFiles(item: DocumentWithFiles): DocumentWithFiles = DocumentWithFiles(
        document = decryptDoc(item.document),
        files = item.files.map(::decryptFile)
    )

    fun encryptDocumentForStorage(doc: VaultDocument): VaultDocument = doc.copy(
        title = metadataCipher.encryptIfPlain(doc.title, docTitleAad(doc.id)),
        note = metadataCipher.encryptIfPlain(doc.note, docNoteAad(doc.id))
    )

    fun encryptFileForStorage(file: VaultDocumentFile): VaultDocumentFile = file.copy(
        originalName = metadataCipher.encryptIfPlain(file.originalName, fileNameAad(file.id))
    )

    suspend fun getDecryptedDocumentsOnce(): List<VaultDocument> = withContext(Dispatchers.IO) {
        dao.getAllDocumentsOnce().map(::decryptDoc)
    }

    suspend fun getDecryptedFilesOnce(): List<VaultDocumentFile> = withContext(Dispatchers.IO) {
        dao.allFiles().map(::decryptFile)
    }

    /**
     * Non-destructive one-pass migration upgrading any legacy plaintext or `enc:v1:`
     * `title`, `note`, or `originalName` rows to contextual `enc:v2:` AAD inside a single Room transaction.
     */
    suspend fun migratePlaintextMetadataIfNeeded() = withContext(Dispatchers.IO) {
        runCatching {
            val docs = dao.getAllDocumentsOnce()
            val files = dao.allFiles()
            val docsToUpdate = docs.mapNotNull { d ->
                val nextTitle = metadataCipher.upgradeToV2IfNeeded(d.title, docTitleAad(d.id))
                val nextNote = metadataCipher.upgradeToV2IfNeeded(d.note, docNoteAad(d.id))
                if (nextTitle != d.title || nextNote != d.note) d.copy(title = nextTitle, note = nextNote) else null
            }
            val filesToUpdate = files.mapNotNull { f ->
                val nextName = metadataCipher.upgradeToV2IfNeeded(f.originalName, fileNameAad(f.id))
                if (nextName != f.originalName) f.copy(originalName = nextName) else null
            }
            if (docsToUpdate.isEmpty() && filesToUpdate.isEmpty()) return@withContext
            database.withTransaction {
                docsToUpdate.forEach { dao.updateDocument(it) }
                filesToUpdate.forEach { dao.updateFile(it) }
            }
        }
    }

    val allDocuments: Flow<List<DocumentWithFiles>>
        get() = dao.observeAll().map { list -> list.map(::decryptDocWithFiles) }
    val recents: Flow<List<DocumentWithFiles>>
        get() = dao.observeRecents(30).map { list -> list.map(::decryptDocWithFiles) }
    val favorites: Flow<List<DocumentWithFiles>>
        get() = dao.observeFavorites().map { list -> list.map(::decryptDocWithFiles) }
    val totalBytes get() = dao.observeTotalBytes()
    val encryptedFileCount get() = dao.observeEncryptedFileCount()

    /**
     * Atomically migrates every stored document file between PlainStorageCodec and TinkStorageCodec.
     * Writes to a temp file, verifies completion, replaces via rename, and updates DB per file.
     */
    suspend fun migrateEncryption(
        targetEncrypted: Boolean,
        onProgress: (done: Int, total: Int) -> Unit
    ): MigrationResult = withContext(Dispatchers.IO) {
        importLock.withLock {
            val all = dao.allFiles()
            val toMigrate = all.filter { it.isEncrypted != targetEncrypted }
            val total = toMigrate.size
            if (total == 0) {
                onProgress(0, 0)
                return@withLock MigrationResult()
            }
            var done = 0
            var migratedCount = 0
            var missingCount = 0
            var deleteFailedCount = 0
            onProgress(0, total)
            for (file in toMigrate) {
                val srcFile = File(root, file.storageName)
                if (!srcFile.exists()) {
                    missingCount++
                    done++
                    onProgress(done, total)
                    continue
                }
                val newName = "${file.id}-${if (targetEncrypted) "enc" else "pln"}.dat"
                val staging = File(root, "$newName.mig")
                val dest = File(root, newName)
                val aad = file.id.toByteArray(Charsets.UTF_8)
                try {
                    val readCodec = codecFor(file.isEncrypted)
                    val writeCodec = codecFor(targetEncrypted)
                    val srcDigest = MessageDigest.getInstance("SHA-256")
                    var writtenBytes = 0L
                    srcFile.inputStream().use { rawIn ->
                        readCodec.wrapInput(rawIn, aad).use { decoded ->
                            staging.outputStream().use { rawOut ->
                                writeCodec.wrapOutput(rawOut, aad).use { encoded ->
                                    val buf = ByteArray(65536)
                                    while (true) {
                                        val read = decoded.read(buf)
                                        if (read < 0) break
                                        writtenBytes += read
                                        srcDigest.update(buf, 0, read)
                                        encoded.write(buf, 0, read)
                                    }
                                }
                            }
                        }
                    }
                    val expectedHash = file.sha256.ifBlank {
                        srcDigest.digest().joinToString("") { "%02x".format(it) }
                    }
                    // Strictly verify read-back integrity BEFORE replacing or deleting the original file!
                    val verified = staging.inputStream().use { rawIn ->
                        writeCodec.wrapInput(rawIn, aad).use { checkIn ->
                            verifyStreamMatchesSha256(checkIn, expectedHash, writtenBytes)
                        }
                    }
                    check(verified) { "Integrity verification failed while migrating file — original kept untouched." }
                    check(staging.renameTo(dest)) { "Could not replace stored file during migration." }
                    dao.updateFile(file.copy(storageName = dest.name, isEncrypted = targetEncrypted))
                    if (srcFile.absolutePath != dest.absolutePath && !srcFile.delete()) {
                        deleteFailedCount++
                    }
                    evictFileFromCache(file.id)
                    migratedCount++
                } catch (e: Exception) {
                    staging.delete()
                    if (dest.absolutePath != srcFile.absolutePath) dest.delete()
                    throw e
                }
                done++
                onProgress(done, total)
            }
            evictMemoryCaches()
            MigrationResult(
                migratedCount = migratedCount,
                missingCount = missingCount,
                deleteFailedCount = deleteFailedCount
            )
        }
    }

    fun searchDocuments(
        rawQuery: String,
        category: String?,
        dateFilter: DateFilter
    ): Flow<List<DocumentWithFiles>> {
        val trimmed = rawQuery.trim()
        val qLower = trimmed.lowercase()
        val aliases = if (trimmed.isNotEmpty()) SearchEngine.resolveAliasCategories(trimmed).toSet() else emptySet()
        val minUpdated = dateFilter.minTimestampMs()
        // Filter over decrypted in-memory metadata so SQLite never holds plaintext titles or notes.
        return allDocuments.map { list ->
            list.filter { item ->
                val d = item.document
                val catOk = category == null || d.category == category
                val dateOk = d.updatedAt >= minUpdated
                val qOk = qLower.isEmpty() ||
                    d.title.lowercase().contains(qLower) ||
                    d.category.lowercase().contains(qLower) ||
                    d.note.lowercase().contains(qLower) ||
                    d.category in aliases
                catOk && dateOk && qOk
            }.sortedWith(
                compareBy<DocumentWithFiles>(
                    { if (qLower.isNotEmpty() && it.document.title.lowercase().startsWith(qLower)) 0 else 1 },
                    { -(if (it.document.lastAccessedAt > 0L) it.document.lastAccessedAt else it.document.updatedAt) }
                )
            )
        }
    }

    suspend fun clearRecents() = withContext(Dispatchers.IO) {
        dao.clearRecents()
    }

    /**
     * Produces scoped FileProvider content:// URIs backed ONLY by cacheDir/shared/.
     * Never exposes private noBackupFilesDir paths to external apps.
     */
    suspend fun prepareShareUris(files: List<VaultDocumentFile>): List<Pair<Uri, String>> =
        withContext(Dispatchers.IO) {
            files.map { docFile ->
                val temp = readableTempFile(docFile, share = true)
                val uri = FileProvider.getUriForFile(
                    appContext,
                    "${appContext.packageName}.files",
                    temp
                )
                uri to docFile.mime
            }
        }

    fun codecFor(encrypted: Boolean): StorageCodec = if (encrypted) tinkCodec else plainCodec

    fun evictMemoryCaches() {
        previewCache.evictAll()
        File(appContext.cacheDir, "preview").deleteRecursively()
    }

    suspend fun clearSharedCache() = withContext(Dispatchers.IO) {
        File(appContext.cacheDir, "shared").deleteRecursively()
    }

    suspend fun tidy() = withContext(Dispatchers.IO) {
        importLock.withLock {
            migratePlaintextMetadataIfNeeded()
            evictMemoryCaches()
            File(appContext.cacheDir, "shared").deleteRecursively()
            val valid = dao.allStorageNames().toSet()
            root.listFiles()?.filter { it.name !in valid }?.forEach { it.delete() }
        }
    }

    suspend fun resolveDisplayName(uri: Uri): String = withContext(Dispatchers.IO) {
        runCatching {
            appContext.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0)?.trim()?.takeIf { it.isNotEmpty() } else null
                } ?: uri.lastPathSegment?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull() ?: "Document"
    }

    suspend fun inspectMime(uri: Uri): String = withContext(Dispatchers.IO) {
        runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                val header = ByteArray(12)
                var count = 0
                while (count < header.size) {
                    val read = input.read(header, count, header.size - count)
                    if (read <= 0) break
                    count += read
                }
                detectMime(header, count)
            }.orEmpty()
        }.getOrDefault("")
    }

    suspend fun checkDuplicate(uri: Uri): DuplicateMatch? = withContext(Dispatchers.IO) {
        runCatching {
            val hash = computeSha256(uri) ?: return@runCatching null
            val existingFile = dao.findFileByHash(hash) ?: return@runCatching null
            val existingDoc = dao.getDocument(existingFile.documentId) ?: return@runCatching null
            DuplicateMatch(decryptDoc(existingDoc), decryptFile(existingFile))
        }.getOrNull()
    }

    private fun computeSha256(uri: Uri): String? {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = appContext.contentResolver.openInputStream(uri)?.buffered() ?: return null
        var size = 0L
        input.use { source ->
            val buffer = ByteArray(65536)
            while (true) {
                val read = source.read(buffer)
                if (read < 0) break
                size += read
                if (size > MAX_DOCUMENT_BYTES) return null
                digest.update(buffer, 0, read)
            }
        }
        if (size <= 0L) return null
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    suspend fun importDocument(
        title: String,
        category: String,
        note: String,
        items: List<ImportFileSpec>,
        encrypt: Boolean,
        suggestedCategory: String? = null,
        ocrStatus: String = OcrStatus.NONE
    ): VaultDocument = withContext(Dispatchers.IO) {
        require(items.isNotEmpty()) { "Select at least one image or PDF." }
        DocumentValidation.titleError(title)?.let { error(it) }
        require(DocumentValidation.isValidCategory(category)) { "Choose a valid category." }

        importLock.withLock {
            val docId = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val storedFiles = mutableListOf<VaultDocumentFile>()
            try {
                items.forEachIndexed { idx, spec ->
                    storedFiles += storeSingleFile(
                        documentId = docId,
                        uri = spec.uri,
                        role = spec.role,
                        sortOrder = spec.sortOrder.takeIf { it >= 0 } ?: idx,
                        encrypt = encrypt
                    )
                }
                val doc = VaultDocument(
                    id = docId,
                    title = title.trim().take(100),
                    category = category,
                    suggestedCategory = suggestedCategory,
                    ocrStatus = ocrStatus,
                    isFavorite = false,
                    lastAccessedAt = now,
                    createdAt = now,
                    updatedAt = now,
                    note = note.trim().take(500)
                )
                commitWithFileRollback(
                    writtenFiles = storedFiles.map { File(root, it.storageName) },
                    runTransaction = { tx -> database.withTransaction(tx) },
                    dbWrite = {
                        dao.insertDocument(encryptDocumentForStorage(doc))
                        dao.insertFiles(storedFiles.map(::encryptFileForStorage))
                    },
                    result = doc
                )
            } catch (e: Exception) {
                storedFiles.forEach { File(root, it.storageName).delete() }
                throw e
            }
        }
    }

    suspend fun addFileToDocument(
        documentId: String,
        uri: Uri,
        role: String,
        encrypt: Boolean
    ): VaultDocumentFile = withContext(Dispatchers.IO) {
        importLock.withLock {
            val existing = dao.filesForDocument(documentId)
            val nextOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
            val stored = storeSingleFile(
                documentId = documentId,
                uri = uri,
                role = role,
                sortOrder = nextOrder,
                encrypt = encrypt
            )
            commitWithFileRollback(
                writtenFiles = listOf(File(root, stored.storageName)),
                runTransaction = { tx -> database.withTransaction(tx) },
                dbWrite = {
                    // If promoting a SINGLE photo document to FRONT + BACK, update the original file's role
                    if (role == FileRole.BACK && existing.size == 1 && existing[0].role == FileRole.SINGLE) {
                        dao.updateFile(existing[0].copy(role = FileRole.FRONT, sortOrder = 0))
                    }
                    dao.insertFile(encryptFileForStorage(stored))
                    dao.getDocument(documentId)?.let {
                        dao.updateDocument(it.copy(updatedAt = System.currentTimeMillis()))
                    }
                },
                result = stored
            )
        }
    }

    private suspend fun storeSingleFile(
        documentId: String,
        uri: Uri,
        role: String,
        sortOrder: Int,
        encrypt: Boolean
    ): VaultDocumentFile {
        val originalName = resolveDisplayName(uri)
        val fileId = UUID.randomUUID().toString()
        val staging = File(root, "$fileId.part")
        val destination = File(root, "$fileId.dat")
        val codec = codecFor(encrypt)
        try {
            var size = 0L
            val digest = MessageDigest.getInstance("SHA-256")
            var mime = ""
            val input = appContext.contentResolver.openInputStream(uri)?.buffered()
                ?: error("Cannot open the selected file.")
            input.use { source ->
                source.mark(16)
                val header = ByteArray(12)
                var count = 0
                while (count < header.size) {
                    val read = source.read(header, count, header.size - count)
                    if (read <= 0) break
                    count += read
                }
                source.reset()
                mime = detectMime(header, count)
                require(mime.isNotEmpty()) { "Choose a PDF, JPEG, PNG or WebP file." }
                staging.outputStream().use { raw ->
                    codec.wrapOutput(raw, fileId.toByteArray(Charsets.UTF_8)).use { output ->
                        val buffer = ByteArray(65536)
                        while (true) {
                            val read = source.read(buffer)
                            if (read < 0) break
                            size += read
                            require(size <= MAX_DOCUMENT_BYTES) { "Maximum file size is 100 MB." }
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                        }
                    }
                }
            }
            require(size > 0L) { "The selected file is empty." }
            check(staging.renameTo(destination)) { "Could not save file. Check available storage." }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            return VaultDocumentFile(
                id = fileId,
                documentId = documentId,
                role = role,
                sortOrder = sortOrder,
                mime = mime,
                storageName = destination.name,
                sha256 = hash,
                sizeBytes = size,
                isEncrypted = encrypt,
                originalName = originalName.take(180)
            )
        } catch (e: Exception) {
            staging.delete()
            destination.delete()
            throw e
        }
    }

    /**
     * Decrypts a stored document file directly in memory with a hard size bound, avoiding
     * plaintext staging in `cacheDir/preview/` during encrypted backups.
     */
    suspend fun readFileBytes(file: VaultDocumentFile): ByteArray = withContext(Dispatchers.IO) {
        val sourceFile = File(root, file.storageName)
        check(sourceFile.exists()) { "Stored file is missing." }
        val codec = codecFor(file.isEncrypted)
        sourceFile.inputStream().use { rawIn ->
            codec.wrapInput(rawIn, file.id.toByteArray(Charsets.UTF_8)).use { decoded ->
                BoundedStreamReader.readBytesBounded(
                    decoded,
                    MAX_DOCUMENT_BYTES.toInt(),
                    "Document exceeds maximum allowed size (100 MB)."
                )
            }
        }
    }

    suspend fun readableTempFile(file: VaultDocumentFile, share: Boolean = false): File =
        withContext(Dispatchers.IO) {
            val dir = File(appContext.cacheDir, if (share) "shared" else "preview").apply { mkdirs() }
            if (share) pruneOldSharedFiles(dir)
            val ext = when (file.mime) {
                "application/pdf" -> "pdf"
                "image/png" -> "png"
                "image/webp" -> "webp"
                else -> "jpg"
            }
            val sourceFile = File(root, file.storageName)
            check(sourceFile.exists()) { "Stored file is missing." }
            val target = File(dir, "${file.id}-${UUID.randomUUID()}.$ext")
            try {
                if (!file.isEncrypted && !share) {
                    // For plain internal previews, return a direct read handle via copy only when PdfRenderer/EXIF needs File
                    sourceFile.copyTo(target, overwrite = true)
                } else {
                    val codec = codecFor(file.isEncrypted)
                    sourceFile.inputStream().use { input ->
                        codec.wrapInput(input, file.id.toByteArray(Charsets.UTF_8)).use { decoded ->
                            target.outputStream().use { out -> decoded.copyTo(out) }
                        }
                    }
                }
                target
            } catch (e: Exception) {
                target.delete()
                throw e
            }
        }

    /** Returns the stored file directly if unencrypted, or a decrypted temp copy if encrypted. */
    private fun withPlainFile(file: VaultDocumentFile, block: (File) -> Unit) {
        val source = File(root, file.storageName)
        check(source.exists()) { "Stored file is missing." }
        if (!file.isEncrypted) {
            block(source)
            return
        }
        val dir = File(appContext.cacheDir, "preview").apply { mkdirs() }
        val ext = if (file.mime == "application/pdf") "pdf" else "tmp"
        val temp = File(dir, "${file.id}-${UUID.randomUUID()}.$ext")
        try {
            source.inputStream().use { input ->
                tinkCodec.wrapInput(input, file.id.toByteArray(Charsets.UTF_8)).use { decoded ->
                    temp.outputStream().use { out -> decoded.copyTo(out) }
                }
            }
            block(temp)
        } finally {
            temp.delete()
        }
    }

    suspend fun thumbnail(file: VaultDocumentFile, maxWidth: Int = 520): Bitmap =
        withContext(Dispatchers.IO) {
            val key = "${file.id}:$maxWidth"
            previewCache.get(key)?.takeIf { !it.isRecycled }?.let { return@withContext it }
            val bitmap = if (file.mime != "application/pdf") {
                renderImageFromStoredStream(file, maxWidth)
            } else {
                var rendered: Bitmap? = null
                withPlainFile(file) { localFile ->
                    rendered = renderLocalFile(localFile, file.mime, page = 0, width = maxWidth).first
                }
                rendered ?: error("Preview unavailable.")
            }
            previewCache.put(key, bitmap)
            bitmap
        }

    suspend fun renderPage(file: VaultDocumentFile, page: Int, width: Int = 1400): Pair<Bitmap, Int> =
        withContext(Dispatchers.IO) {
            if (file.mime != "application/pdf") {
                return@withContext renderImageFromStoredStream(file, width) to 1
            }
            var result: Pair<Bitmap, Int>? = null
            withPlainFile(file) { localFile ->
                result = renderLocalFile(localFile, file.mime, page = page, width = width)
            }
            result ?: error("Preview unavailable.")
        }

    /**
     * Decodes encrypted or plain stored images strictly via streams (zero plaintext temp files
     * written to `cacheDir/preview/`).
     */
    private fun renderImageFromStoredStream(file: VaultDocumentFile, width: Int): Bitmap {
        val source = File(root, file.storageName)
        check(source.exists()) { "Stored file is missing." }
        val codec = codecFor(file.isEncrypted)
        val aad = file.id.toByteArray(Charsets.UTF_8)
        val openDecoded: () -> InputStream = {
            codec.wrapInput(source.inputStream(), aad)
        }
        return decodeImageFromStreamProvider(openDecoded, width)
    }

    private fun decodeImageFromStreamProvider(openStream: () -> InputStream, width: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream().use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth > 0) { "This image cannot be displayed." }
        var sample = 1
        while (bounds.outWidth / sample > width * 2 || bounds.outHeight / sample > width * 3) {
            sample *= 2
        }
        val orientation = runCatching {
            openStream().use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val decoded = openStream().use { input ->
            BitmapFactory.decodeStream(
                input,
                null,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
        } ?: error("This image cannot be displayed.")
        return applyExifOrientationValue(orientation, decoded)
    }

    /** Decodes a picked content URI into a small preview bitmap (supports images and PDF page 1). */
    suspend fun decodeUriPreview(uri: Uri, maxWidth: Int = 560): Bitmap? = withContext(Dispatchers.IO) {
        decodeBitmapFromUri(uri, maxWidth)
    }

    /** Decodes a picked content URI at higher resolution for on-device OCR (EXIF-aware + PDF page 1). */
    suspend fun decodeBitmapForOcr(uri: Uri, maxWidth: Int = 1400): Bitmap? = withContext(Dispatchers.IO) {
        decodeBitmapFromUri(uri, maxWidth)
    }

    private suspend fun decodeBitmapFromUri(uri: Uri, maxWidth: Int): Bitmap? = runCatching {
        val mime = inspectMime(uri)
        if (mime.isEmpty()) return@runCatching null
        if (mime != "application/pdf") {
            return@runCatching decodeImageFromStreamProvider(
                openStream = {
                    appContext.contentResolver.openInputStream(uri)
                        ?: error("Cannot open selected image.")
                },
                width = maxWidth
            )
        }
        val dir = File(appContext.cacheDir, "preview").apply { mkdirs() }
        val temp = File.createTempFile("pick-", ".pdf", dir)
        try {
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { out ->
                    BoundedStreamReader.copyStreamBounded(
                        input = input,
                        output = out,
                        maxBytes = MAX_DOCUMENT_BYTES,
                        limitMessage = "PDF preview exceeds maximum allowed size."
                    )
                }
            } ?: return@runCatching null
            renderLocalFile(temp, mime, page = 0, width = maxWidth).first
        } finally {
            temp.delete()
        }
    }.getOrNull()

    private fun renderLocalFile(file: File, mime: String, page: Int, width: Int): Pair<Bitmap, Int> {
        if (mime == "application/pdf") {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    require(renderer.pageCount > 0) { "This PDF has no pages." }
                    renderer.openPage(page.coerceIn(0, renderer.pageCount - 1)).use { pdf ->
                        require(pdf.width > 0 && pdf.height > 0) { "This PDF page has invalid dimensions." }
                        val height = (width.toFloat() * pdf.height / pdf.width).toInt().coerceIn(1, 4000)
                        val bitmap = createBitmap(width, height)
                        bitmap.eraseColor(android.graphics.Color.WHITE)
                        pdf.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        return bitmap to renderer.pageCount
                    }
                }
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        require(bounds.outWidth > 0) { "This image cannot be displayed." }
        var sample = 1
        while (bounds.outWidth / sample > width * 2 || bounds.outHeight / sample > width * 3) {
            sample *= 2
        }
        val decoded = BitmapFactory.decodeFile(
            file.path,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: error("This image cannot be displayed.")
        return applyExifOrientation(file, decoded) to 1
    }

    private fun applyExifOrientation(file: File, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            ExifInterface(file.path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        return applyExifOrientationValue(orientation, bitmap)
    }

    private fun applyExifOrientationValue(orientation: Int, bitmap: Bitmap): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
            else -> return bitmap
        }
        val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (transformed !== bitmap) bitmap.recycle()
        return transformed
    }

    suspend fun touchAccessed(documentId: String) = withContext(Dispatchers.IO) {
        dao.touchAccessed(documentId, System.currentTimeMillis())
    }

    suspend fun toggleFavorite(documentId: String): Boolean = withContext(Dispatchers.IO) {
        val doc = dao.getDocument(documentId) ?: return@withContext false
        val next = !doc.isFavorite
        dao.setFavorite(documentId, next, System.currentTimeMillis())
        next
    }

    suspend fun updateDocumentMeta(id: String, title: String, category: String, note: String) =
        withContext(Dispatchers.IO) {
            DocumentValidation.titleError(title)?.let { error(it) }
            require(DocumentValidation.isValidCategory(category)) { "Choose a valid category." }
            val existing = dao.getDocument(id) ?: error("Document not found.")
            val nextTitle = metadataCipher.preserveIfUnreadable(
                rawStored = existing.title,
                newUserValue = title.trim().take(100),
                contextAad = docTitleAad(id)
            )
            val nextNote = metadataCipher.preserveIfUnreadable(
                rawStored = existing.note,
                newUserValue = note.trim().take(500),
                contextAad = docNoteAad(id)
            )
            dao.updateDocument(
                existing.copy(
                    title = nextTitle,
                    category = category,
                    note = nextNote,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }

    private fun evictFileFromCache(fileId: String) {
        val prefix = "$fileId:"
        previewCache.snapshot().keys
            .filter { it.startsWith(prefix) }
            .forEach { previewCache.remove(it) }
    }

    suspend fun deleteDocument(id: String) = withContext(Dispatchers.IO) {
        val files = dao.filesForDocument(id)
        dao.deleteDocumentById(id)
        files.forEach { file ->
            evictFileFromCache(file.id)
            File(root, file.storageName).delete()
        }
    }

    suspend fun deleteFile(fileId: String) = withContext(Dispatchers.IO) {
        val file = dao.getFile(fileId) ?: return@withContext
        dao.deleteFileById(fileId)
        evictFileFromCache(file.id)
        File(root, file.storageName).delete()
        val remaining = dao.filesForDocument(file.documentId)
        if (remaining.size == 1 && (remaining[0].role == FileRole.FRONT || remaining[0].role == FileRole.BACK)) {
            dao.updateFile(remaining[0].copy(role = FileRole.SINGLE, sortOrder = 0))
        }
        dao.getDocument(file.documentId)?.let {
            dao.updateDocument(it.copy(updatedAt = System.currentTimeMillis()))
        }
    }

    private fun pruneOldSharedFiles(dir: File) {
        val cutoff = System.currentTimeMillis() - SHARED_FILE_TTL_MS
        dir.listFiles()?.forEach { candidate ->
            if (candidate.isFile && candidate.lastModified() < cutoff) {
                candidate.delete()
            }
        }
    }

    companion object {
        const val MAX_DOCUMENT_BYTES = 100L * 1024 * 1024
        private const val SHARED_FILE_TTL_MS = 10L * 60L * 1000L

        /** Executes [dbWrite] inside [runTransaction] and deletes newly [writtenFiles] if it throws. */
        suspend fun <R> commitWithFileRollback(
            writtenFiles: List<File>,
            runTransaction: suspend (suspend () -> Unit) -> Unit,
            dbWrite: suspend () -> Unit,
            result: R
        ): R = try {
            runTransaction(dbWrite)
            result
        } catch (e: Exception) {
            writtenFiles.forEach { runCatching { it.delete() } }
            throw e
        }

        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        /** Verifies a decrypted/re-read stream matches [expectedSha256Hex] and [expectedBytes] (> 0). */
        fun verifyStreamMatchesSha256(
            input: java.io.InputStream,
            expectedSha256Hex: String,
            expectedBytes: Long
        ): Boolean {
            if (expectedBytes <= 0L || expectedSha256Hex.isBlank()) return false
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            val buf = ByteArray(65536)
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                total += read
                digest.update(buf, 0, read)
            }
            if (total != expectedBytes) return false
            val actualHex = digest.digest().joinToString("") { "%02x".format(it) }
            return actualHex.equals(expectedSha256Hex, ignoreCase = true)
        }

        fun documentTitle(originalName: String): String =
            originalName.substringBeforeLast('.').trim().take(100).ifEmpty { "Document" }

        fun detectMime(header: ByteArray, length: Int): String = when {
            length >= 5 && String(header, 0, 5, Charsets.US_ASCII) == "%PDF-" -> "application/pdf"
            length >= 8 && header.copyOfRange(0, 8).contentEquals(
                byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10)
            ) -> "image/png"
            length >= 3 && header[0] == 255.toByte() && header[1] == 216.toByte() && header[2] == 255.toByte() ->
                "image/jpeg"
            length >= 12 &&
                String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(header, 8, 4, Charsets.US_ASCII) == "WEBP" -> "image/webp"
            else -> ""
        }
    }
}
