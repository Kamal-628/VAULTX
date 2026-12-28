package com.vaultx.app.backup

import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.data.FileRole
import com.vaultx.app.data.VaultDocument
import com.vaultx.app.data.VaultDocumentFile
import com.vaultx.app.data.VaultRepository
import com.vaultx.app.passwords.PasswordVaultPayload
import com.vaultx.app.passwords.PasswordVaultRepository
import com.vaultx.app.security.PortableCrypto
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/**
 * Streaming reader-only implementation for `VXBK v2` archives (Phase A of H2 design proposal).
 *
 * Production backup writing remains exclusively `VXBK v1` ([BackupArchiveCodec]); this class
 * exposes only version detection, authenticated frame streaming, and staged restore parsing.
 *
 * Binary layout:
 * - Magic: `"VXBK"` (4 bytes US-ASCII)
 * - Version: uint16 BE (`2`)
 * - HeaderLen: uint32 BE (capped at [MAX_HEADER_BYTES])
 * - HeaderJSON: UTF-8 JSON containing `format`, `version`, `kdf`, `iterations`, `saltB64`,
 *   `keyIvB64`, `wrappedKeyB64`, `chunkSize`, `createdAt`, `appVersion`
 * - Zero or more sequential AEAD frames, each encoded as:
 *   `[isLastFrame: u8 (0|1)][iv: 12 bytes][ctLen: u32 BE][AES-256-GCM ciphertext + 16B tag]`
 *   with AAD = `"VXBK"(4) || uint16BE(2) || headerHash(32) || uint64BE(frameIndex) || uint8(isLastFrame)`
 *   where `headerHash` is SHA-256 over the exact raw prefix bytes `[Magic .. HeaderJSON]`.
 *
 * Decrypted TLV payload stream:
 * - `TYPE_MANIFEST (0x01)`: `[len: u32 BE][UTF-8 manifest JSON]` (metadata only, no file bytes)
 * - `TYPE_FILE_BLOB (0x02)`: `[fileIdLen: u16 BE][fileId UTF-8][byteLen: u64 BE][raw bytes]`
 * - `TYPE_END (0x03)`: `[recordCount: u64 BE][sha256: 32 bytes]` over all preceding TLV bytes
 */
object BackupArchiveV2Reader {
    const val MAGIC_TEXT = "VXBK"
    val MAGIC_BYTES: ByteArray = MAGIC_TEXT.toByteArray(Charsets.US_ASCII)
    const val VERSION_V2 = 2
    val KEY_AAD_V2: ByteArray = "vaultx:backup:key:v2".toByteArray(Charsets.UTF_8)

    const val DEFAULT_CHUNK_BYTES = 64 * 1024
    const val MIN_CHUNK_BYTES = 1024
    const val MAX_CHUNK_BYTES = 1024 * 1024
    const val MAX_HEADER_BYTES = 64 * 1024
    const val MAX_MANIFEST_BYTES = 16 * 1024 * 1024
    const val MAX_MANIFEST_DOCUMENTS = 10_000
    const val MAX_MANIFEST_FILES = 20_000
    const val MAX_FRAME_COUNT = 65_536L
    const val MAX_TOTAL_PLAINTEXT_BYTES = 512L * 1024 * 1024
    const val MAX_FILE_ID_BYTES = 256
    const val GCM_TAG_BYTES = PortableCrypto.TAG_BITS / 8
    const val STREAM_COPY_BUFFER_BYTES = 16 * 1024

    const val RECORD_TYPE_MANIFEST = 0x01
    const val RECORD_TYPE_FILE_BLOB = 0x02
    const val RECORD_TYPE_END = 0x03

    private const val MIN_PREFIX_BYTES = 6 // 4-byte magic + 2-byte version
    private const val HEADER_LEN_BYTES = 4
    private const val MIME_SNIFF_BYTES = 16
    private const val SHA256_BYTES = 32

    private val ALLOWED_MIMES = setOf("application/pdf", "image/jpeg", "image/png", "image/webp")
    private val ALLOWED_ROLES = setOf(FileRole.SINGLE, FileRole.FRONT, FileRole.BACK, FileRole.PAGE)
    private val SAFE_ID_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,119}$")
    private val SHA256_HEX_REGEX = Regex("^[0-9a-fA-F]{64}$")

    enum class DetectedFormat {
        V1_JSON,
        V2_STREAMING,
        UNKNOWN
    }

    data class V2Header(
        val envelopeHeader: PortableCrypto.EnvelopeHeader,
        val chunkSize: Int,
        val createdAt: Long,
        val appVersion: String,
        val headerSha256: ByteArray
    )

    data class StagedFile(
        val meta: VaultDocumentFile,
        val tempFile: File
    )

    /**
     * Parsed and fully authenticated `VXBK v2` archive whose file blobs reside in temporary
     * files under the caller-provided staging directory. Always call [close] (e.g. via `use`)
     * to delete any remaining staged temp files if they were not moved during commit.
     */
    class StagedV2Restore internal constructor(
        val createdAt: Long,
        val appVersion: String,
        val passwordPayload: PasswordVaultPayload,
        val documents: List<VaultDocument>,
        val stagedFiles: List<StagedFile>,
        val preferences: BackupPreferences?,
        val truncatedMetadataFields: Int = 0
    ) : Closeable {
        @Volatile
        private var closed = false

        override fun close() {
            if (closed) return
            closed = true
            stagedFiles.forEach { sf ->
                runCatching {
                    if (sf.tempFile.exists()) sf.tempFile.delete()
                }
            }
        }
    }

    private data class ParsedManifest(
        val createdAt: Long,
        val appVersion: String,
        val passwordPayload: PasswordVaultPayload,
        val documents: List<VaultDocument>,
        val fileMetaById: Map<String, VaultDocumentFile>,
        val preferences: BackupPreferences?,
        val truncatedMetadataFields: Int = 0
    )

    /** Classifies an archive strictly from its first bytes without allocating or reading the body. */
    fun detectFormat(prefix: ByteArray): DetectedFormat {
        if (prefix.isEmpty()) return DetectedFormat.UNKNOWN
        if (prefix.size >= MIN_PREFIX_BYTES &&
            prefix[0] == MAGIC_BYTES[0] &&
            prefix[1] == MAGIC_BYTES[1] &&
            prefix[2] == MAGIC_BYTES[2] &&
            prefix[3] == MAGIC_BYTES[3]
        ) {
            val version = ((prefix[4].toInt() and 0xFF) shl 8) or (prefix[5].toInt() and 0xFF)
            return if (version == VERSION_V2) DetectedFormat.V2_STREAMING else DetectedFormat.UNKNOWN
        }
        val firstNonWs = prefix.firstOrNull { b ->
            b != ' '.code.toByte() && b != '\t'.code.toByte() && b != '\r'.code.toByte() && b != '\n'.code.toByte()
        }
        return if (firstNonWs == '{'.code.toByte()) DetectedFormat.V1_JSON else DetectedFormat.UNKNOWN
    }

    /**
     * Builds the exact binary AAD binding every AEAD frame to format, version, header hash,
     * sequential frame index, and end-of-stream flag.
     */
    fun buildFrameAad(
        headerSha256: ByteArray,
        frameIndex: Long,
        isLastFrame: Boolean
    ): ByteArray {
        require(headerSha256.size == SHA256_BYTES) { "Header SHA-256 must be 32 bytes." }
        require(frameIndex >= 0L) { "Frame index must be non-negative." }
        val buf = ByteBuffer.allocate(4 + 2 + SHA256_BYTES + 8 + 1)
        buf.put(MAGIC_BYTES)
        buf.putShort(VERSION_V2.toShort())
        buf.put(headerSha256)
        buf.putLong(frameIndex)
        buf.put(if (isLastFrame) 1.toByte() else 0.toByte())
        return buf.array()
    }

    /**
     * Reads and validates the `VXBK v2` prefix + JSON header, computing SHA-256 over the exact
     * raw header bytes so every subsequent AEAD frame is cryptographically bound to the header.
     */
    fun readHeader(input: InputStream): V2Header {
        val prefix = readExact(input, MIN_PREFIX_BYTES, "Truncated VXBK v2 header prefix.")
        if (prefix[0] != MAGIC_BYTES[0] ||
            prefix[1] != MAGIC_BYTES[1] ||
            prefix[2] != MAGIC_BYTES[2] ||
            prefix[3] != MAGIC_BYTES[3]
        ) {
            throw IllegalArgumentException("Invalid VXBK magic header.")
        }
        val version = ((prefix[4].toInt() and 0xFF) shl 8) or (prefix[5].toInt() and 0xFF)
        require(version == VERSION_V2) { "Unsupported VXBK streaming version: $version." }

        val lenBytes = readExact(input, HEADER_LEN_BYTES, "Truncated VXBK v2 header length.")
        val headerLen = ByteBuffer.wrap(lenBytes).int
        require(headerLen in 1..MAX_HEADER_BYTES) {
            "VXBK v2 header length out of allowed range."
        }
        val headerBytes = readExact(input, headerLen, "Truncated VXBK v2 header JSON.")

        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(prefix)
        digest.update(lenBytes)
        digest.update(headerBytes)
        val headerSha = digest.digest()

        val obj = runCatching { JSONObject(String(headerBytes, Charsets.UTF_8)) }.getOrElse {
            throw IllegalArgumentException("Malformed VXBK v2 header JSON.", it)
        }
        val format = obj.optString("format", "")
        require(format == MAGIC_TEXT) { "Unexpected VXBK v2 header format." }
        val jsonVersion = obj.optInt("version", -1)
        require(jsonVersion == VERSION_V2) { "VXBK v2 header version mismatch." }
        val chunkSize = obj.optInt("chunkSize", -1)
        require(chunkSize in MIN_CHUNK_BYTES..MAX_CHUNK_BYTES) {
            "VXBK v2 chunk size out of allowed range."
        }

        val envHeader = PortableCrypto.EnvelopeHeader(
            format = format,
            version = jsonVersion,
            kdf = obj.getString("kdf"),
            iterations = obj.getInt("iterations"),
            saltB64 = obj.getString("saltB64"),
            keyIvB64 = obj.getString("keyIvB64"),
            wrappedKeyB64 = obj.getString("wrappedKeyB64"),
            dataIvB64 = ""
        )
        require(envHeader.kdf == PortableCrypto.KDF_NAME) { "Unsupported KDF algorithm." }
        require(envHeader.iterations in PortableCrypto.MIN_ALLOWED_ITERATIONS..PortableCrypto.MAX_ALLOWED_ITERATIONS) {
            "Unsafe KDF iteration count."
        }
        val saltLen = runCatching { PortableCrypto.b64Decode(envHeader.saltB64).size }.getOrDefault(-1)
        require(saltLen == PortableCrypto.SALT_BYTES) { "Invalid salt length in VXBK v2 header." }
        val keyIvLen = runCatching { PortableCrypto.b64Decode(envHeader.keyIvB64).size }.getOrDefault(-1)
        require(keyIvLen == PortableCrypto.IV_BYTES) { "Invalid key nonce length in VXBK v2 header." }

        return V2Header(
            envelopeHeader = envHeader,
            chunkSize = chunkSize,
            createdAt = obj.optLong("createdAt", 0L),
            appVersion = obj.optString("appVersion", "0.0.0"),
            headerSha256 = headerSha
        )
    }

    /**
     * Opens a streaming, frame-authenticating [InputStream] over a `VXBK v2` encrypted stream.
     * Each frame is decrypted and AEAD-authenticated before any plaintext byte is returned, and
     * EOF is rejected unless the final frame had `isLastFrame = 1` and zero trailing bytes follow.
     */
    fun openAuthenticatedFrameStream(
        input: InputStream,
        header: V2Header,
        archiveKey: ByteArray,
        maxFrames: Long = MAX_FRAME_COUNT,
        maxTotalPlaintextBytes: Long = MAX_TOTAL_PLAINTEXT_BYTES
    ): InputStream = AuthenticatedFrameInputStream(
        source = input,
        header = header,
        archiveKey = archiveKey,
        maxFrames = maxFrames,
        maxTotalPlaintextBytes = maxTotalPlaintextBytes
    )

    /**
     * Streams and fully authenticates a `VXBK v2` backup from [input] into temporary files inside
     * [stagingDir]. Throws on any error (wrong passphrase, tampered header/frame, truncation,
     * reordered/duplicated frame, trailing bytes, metadata violation, MIME/SHA mismatch, or size
     * overflow) after deleting every staged temp file so no partial restore can ever be applied.
     */
    fun readToStaging(
        input: InputStream,
        passphrase: CharArray,
        stagingDir: File,
        maxFrames: Long = MAX_FRAME_COUNT,
        maxTotalPlaintextBytes: Long = MAX_TOTAL_PLAINTEXT_BYTES
    ): StagedV2Restore {
        require(passphrase.size >= 8) { "Backup passphrase must be at least 8 characters." }
        val header = readHeader(input)
        val archiveKey = PortableCrypto.unwrapKey(
            header = header.envelopeHeader,
            password = passphrase,
            expectedFormat = MAGIC_TEXT,
            keyAad = KEY_AAD_V2,
            expectedVersion = VERSION_V2
        )
        val stagedFiles = mutableListOf<StagedFile>()
        var committed = false
        try {
            require(archiveKey.size == PortableCrypto.KEY_BYTES) {
                "Unwrapped archive key has unexpected length."
            }
            if (!stagingDir.exists()) {
                check(stagingDir.mkdirs()) { "Unable to create backup staging directory." }
            }
            openAuthenticatedFrameStream(
                input = input,
                header = header,
                archiveKey = archiveKey,
                maxFrames = maxFrames,
                maxTotalPlaintextBytes = maxTotalPlaintextBytes
            ).use { frameStream ->
                val payloadDigest = MessageDigest.getInstance("SHA-256")
                val tlvIn = DigestInputStream(frameStream, payloadDigest)

                val manifest = readManifestRecord(tlvIn, payloadDigest, header, maxTotalPlaintextBytes)
                var recordCount = 1L
                val seenBlobIds = mutableSetOf<String>()

                while (true) {
                    tlvIn.on(false)
                    val recordType = tlvIn.read()
                    if (recordType < 0) {
                        throw EOFException("Truncated VXBK v2 stream: missing TYPE_END record.")
                    }
                    when (recordType) {
                        RECORD_TYPE_FILE_BLOB -> {
                            payloadDigest.update(recordType.toByte())
                            tlvIn.on(true)
                            val fileIdLen = readU16(tlvIn, "Truncated file ID length.")
                            require(fileIdLen in 1..MAX_FILE_ID_BYTES) {
                                "Invalid file ID length in VXBK v2 stream."
                            }
                            val fileIdBytes = readExact(tlvIn, fileIdLen, "Truncated file ID.")
                            val fileId = String(fileIdBytes, Charsets.UTF_8)
                            val meta = manifest.fileMetaById[fileId]
                                ?: throw IllegalArgumentException("VXBK v2 blob references unknown file metadata.")
                            require(seenBlobIds.add(fileId)) {
                                "Duplicate file blob in VXBK v2 stream."
                            }
                            val byteLen = readU64(tlvIn, "Truncated file blob length.")
                            require(byteLen in 1L..VaultRepository.MAX_DOCUMENT_BYTES) {
                                "VXBK v2 file blob exceeds maximum allowed size or is empty."
                            }
                            require(byteLen == meta.sizeBytes) {
                                "VXBK v2 file blob length does not match manifest metadata."
                            }
                            val tempFile = File(stagingDir, ".v2-restore-${UUID.randomUUID()}.tmp")
                            stagedFiles += StagedFile(meta = meta, tempFile = tempFile)
                            streamAndVerifyBlob(tlvIn, tempFile, byteLen, meta)
                            recordCount++
                        }
                        RECORD_TYPE_END -> {
                            val expectedRecords = readU64(tlvIn, "Truncated TYPE_END record count.")
                            val expectedSha = readExact(tlvIn, SHA256_BYTES, "Truncated TYPE_END SHA-256 digest.")
                            val actualSha = payloadDigest.digest()
                            check(expectedRecords == recordCount) {
                                "VXBK v2 record count mismatch."
                            }
                            check(MessageDigest.isEqual(expectedSha, actualSha)) {
                                "VXBK v2 plaintext integrity digest mismatch."
                            }
                            if (seenBlobIds.size != manifest.fileMetaById.size) {
                                throw IllegalArgumentException("VXBK v2 archive is missing one or more declared file blobs.")
                            }
                            // Drain/verify final AEAD frame tag + EOF + zero trailing bytes.
                            if (frameStream.read() >= 0) {
                                throw IllegalArgumentException("Unexpected trailing bytes inside VXBK v2 payload after TYPE_END.")
                            }
                            committed = true
                            return StagedV2Restore(
                                createdAt = manifest.createdAt,
                                appVersion = manifest.appVersion,
                                passwordPayload = manifest.passwordPayload,
                                documents = manifest.documents,
                                stagedFiles = stagedFiles.toList(),
                                preferences = manifest.preferences,
                                truncatedMetadataFields = manifest.truncatedMetadataFields
                            )
                        }
                        else -> throw IllegalArgumentException("Unknown VXBK v2 record type: $recordType.")
                    }
                }
            }
        } finally {
            archiveKey.fill(0)
            if (!committed) {
                stagedFiles.forEach { sf ->
                    runCatching {
                        if (sf.tempFile.exists()) sf.tempFile.delete()
                    }
                }
            }
        }
    }

    private fun readManifestRecord(
        tlvIn: DigestInputStream,
        payloadDigest: MessageDigest,
        header: V2Header,
        maxTotalPlaintextBytes: Long
    ): ParsedManifest {
        tlvIn.on(false)
        val firstType = tlvIn.read()
        if (firstType < 0) {
            throw EOFException("Truncated VXBK v2 stream: missing TYPE_MANIFEST record.")
        }
        require(firstType == RECORD_TYPE_MANIFEST) {
            "Expected TYPE_MANIFEST as first VXBK v2 record."
        }
        payloadDigest.update(firstType.toByte())
        tlvIn.on(true)
        val manifestLen = readU32(tlvIn, "Truncated manifest length.")
        require(manifestLen in 1..MAX_MANIFEST_BYTES) {
            "VXBK v2 manifest length out of allowed range."
        }
        val manifestBytes = readExact(tlvIn, manifestLen, "Truncated VXBK v2 manifest JSON.")
        return try {
            deserializeManifest(String(manifestBytes, Charsets.UTF_8), header, maxTotalPlaintextBytes)
        } finally {
            manifestBytes.fill(0)
        }
    }

    private fun deserializeManifest(
        raw: String,
        header: V2Header,
        maxTotalPlaintextBytes: Long
    ): ParsedManifest {
        val obj = runCatching { JSONObject(raw) }.getOrElse {
            throw IllegalArgumentException("Malformed VXBK v2 manifest JSON.", it)
        }
        val pwPayload = obj.optJSONObject("passwordVault")?.let {
            PasswordVaultRepository.deserializePayload(it.toString())
        } ?: PasswordVaultPayload()

        val docsArr = obj.optJSONArray("documents") ?: JSONArray()
        require(docsArr.length() <= MAX_MANIFEST_DOCUMENTS) {
            "VXBK v2 manifest exceeds maximum document count."
        }
        val seenDocIds = mutableSetOf<String>()
        var truncatedFields = 0
        val docs = buildList {
            for (i in 0 until docsArr.length()) {
                val d = docsArr.getJSONObject(i)
                val docId = d.getString("id")
                require(SAFE_ID_REGEX.matches(docId) && !docId.contains("..")) {
                    "Invalid document identifier in backup archive."
                }
                require(seenDocIds.add(docId)) {
                    "Duplicate document identifier in backup archive."
                }
                val category = d.getString("category")
                require(category in DocumentCategories.ALL) {
                    "Unsupported document category in backup archive."
                }
                val rawTitle = d.getString("title")
                val title = if (rawTitle.length > BackupArchiveCodec.MAX_TITLE_LENGTH) {
                    truncatedFields++
                    rawTitle.take(BackupArchiveCodec.MAX_TITLE_LENGTH)
                } else rawTitle
                val rawNote = d.optString("note")
                val note = if (rawNote.length > BackupArchiveCodec.MAX_NOTE_LENGTH) {
                    truncatedFields++
                    rawNote.take(BackupArchiveCodec.MAX_NOTE_LENGTH)
                } else rawNote
                add(
                    VaultDocument(
                        id = docId,
                        title = title,
                        category = category,
                        suggestedCategory = if (d.isNull("suggestedCategory")) null else d.optString("suggestedCategory"),
                        ocrStatus = d.optString("ocrStatus", "NONE"),
                        isFavorite = d.optBoolean("isFavorite", false),
                        lastAccessedAt = d.optLong("lastAccessedAt", 0L),
                        createdAt = d.optLong("createdAt"),
                        updatedAt = d.optLong("updatedAt"),
                        note = note
                    )
                )
            }
        }
        val validDocIds = docs.mapTo(mutableSetOf()) { it.id }

        val filesArr = obj.optJSONArray("documentFiles") ?: JSONArray()
        require(filesArr.length() <= MAX_MANIFEST_FILES) {
            "VXBK v2 manifest exceeds maximum file count."
        }
        val fileMetaById = linkedMapOf<String, VaultDocumentFile>()
        var declaredTotalBytes = 0L
        for (i in 0 until filesArr.length()) {
            val f = filesArr.getJSONObject(i)
            val rawId = f.getString("id")
            require(SAFE_ID_REGEX.matches(rawId) && !rawId.contains("..")) {
                "Invalid file identifier in backup archive."
            }
            require(rawId !in fileMetaById) {
                "Duplicate file identifier in backup archive."
            }
            val docId = f.getString("documentId")
            require(SAFE_ID_REGEX.matches(docId) && !docId.contains("..")) {
                "Invalid document reference in backup archive."
            }
            require(docId in validDocIds) {
                "Backup archive file references a missing document."
            }
            val role = f.getString("role")
            require(role in ALLOWED_ROLES) {
                "Unsupported file role in backup archive."
            }
            val mime = f.getString("mime")
            require(mime in ALLOWED_MIMES) { "Unsupported MIME type in backup archive." }
            val sizeBytes = f.getLong("sizeBytes")
            require(sizeBytes in 1L..VaultRepository.MAX_DOCUMENT_BYTES) {
                "Backup document file exceeds maximum allowed size or is empty."
            }
            require(sizeBytes <= maxTotalPlaintextBytes - declaredTotalBytes) {
                "VXBK v2 manifest declared file sizes exceed maximum total plaintext size."
            }
            declaredTotalBytes += sizeBytes
            val declaredSha = f.getString("sha256").trim()
            require(SHA256_HEX_REGEX.matches(declaredSha)) {
                "Malformed file SHA-256 digest in backup archive."
            }
            val rawOriginalName = f.optString("originalName")
            val originalName = if (rawOriginalName.length > BackupArchiveCodec.MAX_ORIGINAL_NAME_LENGTH) {
                truncatedFields++
                rawOriginalName.take(BackupArchiveCodec.MAX_ORIGINAL_NAME_LENGTH)
            } else rawOriginalName
            fileMetaById[rawId] = VaultDocumentFile(
                id = rawId,
                documentId = docId,
                role = role,
                sortOrder = f.optInt("sortOrder", 0),
                mime = mime,
                storageName = "$rawId.dat",
                sha256 = declaredSha.lowercase(Locale.ROOT),
                sizeBytes = sizeBytes,
                isEncrypted = false,
                originalName = originalName,
                addedAt = f.optLong("addedAt")
            )
        }

        val prefsObj = obj.optJSONObject("preferences")
        val prefs = prefsObj?.let {
            BackupPreferences(
                themeMode = it.optString("themeMode", "DARK"),
                preferGridView = it.optBoolean("preferGridView", false),
                ocrEnabled = it.optBoolean("ocrEnabled", true),
                lockTimeoutSeconds = it.optInt("lockTimeoutSeconds", 0).coerceAtLeast(0)
            )
        }

        return ParsedManifest(
            createdAt = obj.optLong("createdAt", header.createdAt),
            appVersion = obj.optString("appVersion", header.appVersion),
            passwordPayload = pwPayload,
            documents = docs,
            fileMetaById = fileMetaById,
            preferences = prefs,
            truncatedMetadataFields = truncatedFields
        )
    }

    private fun streamAndVerifyBlob(
        input: InputStream,
        tempFile: File,
        expectedBytes: Long,
        meta: VaultDocumentFile
    ) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(STREAM_COPY_BUFFER_BYTES)
        val sniff = ByteArray(MIME_SNIFF_BYTES)
        var sniffed = 0
        var remaining = expectedBytes
        try {
            tempFile.outputStream().use { out ->
                while (remaining > 0L) {
                    val toRead = minOf(buf.size.toLong(), remaining).toInt()
                    val read = input.read(buf, 0, toRead)
                    if (read < 0) {
                        throw EOFException("Truncated VXBK v2 file blob.")
                    }
                    if (sniffed < sniff.size) {
                        val copyLen = minOf(sniff.size - sniffed, read)
                        System.arraycopy(buf, 0, sniff, sniffed, copyLen)
                        sniffed += copyLen
                    }
                    digest.update(buf, 0, read)
                    out.write(buf, 0, read)
                    remaining -= read
                }
            }
            val detectedMime = VaultRepository.detectMime(sniff, sniffed)
            require(detectedMime == meta.mime) {
                "Backup file content does not match declared MIME type."
            }
            val actualHex = digest.digest().joinToString("") { "%02x".format(it) }
            check(
                MessageDigest.isEqual(
                    meta.sha256.lowercase(Locale.ROOT).toByteArray(Charsets.US_ASCII),
                    actualHex.toByteArray(Charsets.US_ASCII)
                )
            ) {
                "Backup file SHA-256 digest does not match content."
            }
        } finally {
            buf.fill(0)
            sniff.fill(0)
        }
    }

    private class AuthenticatedFrameInputStream(
        private val source: InputStream,
        private val header: V2Header,
        private val archiveKey: ByteArray,
        private val maxFrames: Long,
        private val maxTotalPlaintextBytes: Long
    ) : InputStream() {
        private var currentPlain: ByteArray = ByteArray(0)
        private var currentPos: Int = 0
        private var nextFrameIndex: Long = 0L
        private var totalPlainBytes: Long = 0L
        private var sawLastFrame: Boolean = false
        private var finished: Boolean = false

        override fun read(): Int {
            val single = ByteArray(1)
            val n = read(single, 0, 1)
            return if (n < 0) -1 else single[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (currentPos >= currentPlain.size) {
                if (finished) return -1
                if (!loadNextFrame()) return -1
            }
            val toCopy = minOf(len, currentPlain.size - currentPos)
            System.arraycopy(currentPlain, currentPos, b, off, toCopy)
            currentPos += toCopy
            if (currentPos >= currentPlain.size) {
                wipeCurrentPlain()
            }
            return toCopy
        }

        override fun close() {
            wipeCurrentPlain()
            finished = true
        }

        private fun wipeCurrentPlain() {
            if (currentPlain.isNotEmpty()) {
                currentPlain.fill(0)
                currentPlain = ByteArray(0)
            }
            currentPos = 0
        }

        private fun loadNextFrame(): Boolean {
            wipeCurrentPlain()
            if (sawLastFrame) {
                finished = true
                return false
            }
            val isLastByte = source.read()
            if (isLastByte < 0) {
                throw EOFException("Truncated VXBK v2 stream: missing final authenticated frame.")
            }
            require(isLastByte == 0 || isLastByte == 1) {
                "Invalid VXBK v2 frame flag."
            }
            val isLastFrame = isLastByte == 1
            if (nextFrameIndex >= maxFrames) {
                throw IllegalArgumentException("VXBK v2 stream exceeded maximum frame count.")
            }

            val iv = readExact(source, PortableCrypto.IV_BYTES, "Truncated VXBK v2 frame nonce.")
            val ctLen = readU32(source, "Truncated VXBK v2 frame length.")
            val maxCtLen = header.chunkSize + GCM_TAG_BYTES
            require(ctLen in GCM_TAG_BYTES..maxCtLen) {
                "VXBK v2 frame ciphertext length out of allowed range."
            }
            val ciphertext = readExact(source, ctLen, "Truncated VXBK v2 frame ciphertext.")
            val aad = buildFrameAad(header.headerSha256, nextFrameIndex, isLastFrame)
            val plaintext = try {
                PortableCrypto.aesGcmDecrypt(ciphertext, archiveKey, iv, aad)
            } finally {
                ciphertext.fill(0)
                iv.fill(0)
            }
            totalPlainBytes += plaintext.size.toLong()
            if (totalPlainBytes > maxTotalPlaintextBytes) {
                plaintext.fill(0)
                throw IllegalArgumentException("VXBK v2 stream exceeded maximum plaintext size.")
            }
            nextFrameIndex++
            if (isLastFrame) {
                sawLastFrame = true
                if (source.read() >= 0) {
                    plaintext.fill(0)
                    throw IOException("Unexpected trailing bytes after final VXBK v2 frame.")
                }
            }
            currentPlain = plaintext
            currentPos = 0
            if (currentPlain.isEmpty() && sawLastFrame) {
                finished = true
                return false
            }
            return true
        }
    }

    private fun readExact(input: InputStream, count: Int, eofMessage: String): ByteArray {
        val out = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = input.read(out, offset, count - offset)
            if (read < 0) throw EOFException(eofMessage)
            offset += read
        }
        return out
    }

    private fun readU16(input: InputStream, eofMessage: String): Int {
        val b = readExact(input, 2, eofMessage)
        return ((b[0].toInt() and 0xFF) shl 8) or (b[1].toInt() and 0xFF)
    }

    private fun readU32(input: InputStream, eofMessage: String): Int {
        val b = readExact(input, 4, eofMessage)
        val value = ByteBuffer.wrap(b).int
        require(value >= 0) { "Negative or overflowing 32-bit length in VXBK v2 stream." }
        return value
    }

    private fun readU64(input: InputStream, eofMessage: String): Long {
        val b = readExact(input, 8, eofMessage)
        val value = ByteBuffer.wrap(b).long
        require(value >= 0L) { "Negative or overflowing 64-bit length in VXBK v2 stream." }
        return value
    }
}
