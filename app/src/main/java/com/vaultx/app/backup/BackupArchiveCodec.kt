package com.vaultx.app.backup

import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.data.FileRole
import com.vaultx.app.data.VaultDocument
import com.vaultx.app.data.VaultDocumentFile
import com.vaultx.app.data.VaultRepository
import com.vaultx.app.passwords.PasswordVaultPayload
import com.vaultx.app.passwords.PasswordVaultRepository
import com.vaultx.app.passwords.VaultEntryType
import com.vaultx.app.security.PortableCrypto
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

data class BackupDocumentFileBlob(
    val meta: VaultDocumentFile,
    val contentBytes: ByteArray
)

/** Non-secret user preferences stored in encrypted backups (never PINs, hashes, or OAuth tokens). */
data class BackupPreferences(
    val themeMode: String = "DARK",
    val preferGridView: Boolean = false,
    val ocrEnabled: Boolean = true,
    val lockTimeoutSeconds: Int = 0
)

/** Exact per-category inventory shown before backup and after restore. */
data class BackupContentsSummary(
    val documents: Int = 0,
    val documentFiles: Int = 0,
    val favoriteDocuments: Int = 0,
    val walletCards: Int = 0,
    val passwords: Int = 0,
    val totpAccounts: Int = 0,
    val wifiRecords: Int = 0,
    val secureNotes: Int = 0,
    val deletedEntries: Int = 0,
    val passkeys: Int = 0
) {
    val hasPasswordVaultData: Boolean
        get() = walletCards > 0 || passwords > 0 || totpAccounts > 0 || wifiRecords > 0 || secureNotes > 0 || deletedEntries > 0 || passkeys > 0
}

data class BackupBundle(
    val createdAt: Long = System.currentTimeMillis(),
    val appVersion: String = "1.0.0",
    val passwordPayload: PasswordVaultPayload = PasswordVaultPayload(),
    val documents: List<VaultDocument> = emptyList(),
    val documentFiles: List<BackupDocumentFileBlob> = emptyList(),
    val preferences: BackupPreferences? = null,
    val truncatedMetadataFields: Int = 0
) {
    fun summary(): BackupContentsSummary {
        val active = passwordPayload.entries.filter { !it.isDeleted }
        return BackupContentsSummary(
            documents = documents.size,
            documentFiles = documentFiles.size,
            favoriteDocuments = documents.count { it.isFavorite },
            walletCards = passwordPayload.walletCards.size,
            passwords = active.count { it.type == VaultEntryType.LOGIN },
            totpAccounts = active.count { it.type == VaultEntryType.TOTP || it.totpSecret.isNotBlank() },
            wifiRecords = active.count { it.type == VaultEntryType.WIFI },
            secureNotes = active.count { it.type == VaultEntryType.SECURE_NOTE },
            deletedEntries = passwordPayload.entries.count { it.isDeleted },
            passkeys = passwordPayload.passkeys.count { !it.isDeleted }
        )
    }
}

/**
 * Portable, Keystore-independent encrypted `.vaultx` backup archive format.
 *
 * Security properties:
 * - Magic header `VXBK`, version `1` (backwards-compatible with existing archives; optional `preferences`)
 * - PBKDF2-HMAC-SHA256 (310,000 iterations default, range-checked 100k–1M on decode)
 * - Random 32-byte salt + random 256-bit archive key + AES-256-GCM with distinct AADs
 * - Inner SHA-256 manifest digest verified on decrypt for defense-in-depth integrity checking
 * - Validates document file IDs against path traversal and restricts MIME types
 */
object BackupArchiveCodec {
    const val FORMAT = "VXBK"
    const val VERSION = 1
    const val MAX_ARCHIVE_BYTES = 128 * 1024 * 1024 // 128 MiB hard cap against OOM DoS
    const val MAX_TITLE_LENGTH = 100
    const val MAX_NOTE_LENGTH = 500
    const val MAX_ORIGINAL_NAME_LENGTH = 180
    val KEY_AAD = "vaultx:backup:key:v1".toByteArray(Charsets.UTF_8)
    val DATA_AAD = "vaultx:backup:data:v1".toByteArray(Charsets.UTF_8)
    private val ALLOWED_MIMES = setOf("application/pdf", "image/jpeg", "image/png", "image/webp")
    private val ALLOWED_ROLES = setOf(FileRole.SINGLE, FileRole.FRONT, FileRole.BACK, FileRole.PAGE)
    private val SAFE_ID_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,119}$")
    private val SHA256_HEX_REGEX = Regex("^[0-9a-fA-F]{64}$")

    fun encryptBackup(
        bundle: BackupBundle,
        passphrase: CharArray,
        iterations: Int = PortableCrypto.DEFAULT_ITERATIONS
    ): ByteArray {
        require(passphrase.size >= 8) { "Backup passphrase must be at least 8 characters." }
        val innerJson = serializeBundle(bundle).toByteArray(Charsets.UTF_8)
        val digestHex = VaultRepository.sha256Hex(innerJson)
        val wrappedManifest = JSONObject()
            .put("sha256", digestHex)
            .put("payloadB64", PortableCrypto.b64Encode(innerJson))
            .toString()
            .toByteArray(Charsets.UTF_8)
        innerJson.fill(0)

        return try {
            val (envelope, archiveKey) = PortableCrypto.sealWithNewKey(
                plaintext = wrappedManifest,
                password = passphrase,
                format = FORMAT,
                version = VERSION,
                keyAad = KEY_AAD,
                dataAad = DATA_AAD,
                iterations = iterations
            )
            archiveKey.fill(0)
            PasswordVaultRepository.encodeEnvelope(envelope).toByteArray(Charsets.UTF_8)
        } finally {
            wrappedManifest.fill(0)
        }
    }

    fun decryptBackup(archiveBytes: ByteArray, passphrase: CharArray): BackupBundle {
        require(archiveBytes.isNotEmpty()) { "Backup archive is empty." }
        require(archiveBytes.size <= MAX_ARCHIVE_BYTES) { "Backup archive exceeds maximum supported size." }
        val envelope = PasswordVaultRepository.decodeEnvelope(String(archiveBytes, Charsets.UTF_8))
        val archiveKey = PortableCrypto.unwrapKey(
            header = envelope.header,
            password = passphrase,
            expectedFormat = FORMAT,
            keyAad = KEY_AAD,
            expectedVersion = VERSION
        )
        return try {
            val manifestBytes = PortableCrypto.decryptPayload(envelope, archiveKey, DATA_AAD)
            val manifestObj = JSONObject(String(manifestBytes, Charsets.UTF_8))
            manifestBytes.fill(0)
            val expectedSha = manifestObj.getString("sha256").lowercase(Locale.ROOT)
            val payloadBytes = PortableCrypto.b64Decode(manifestObj.getString("payloadB64"))
            val actualSha = VaultRepository.sha256Hex(payloadBytes).lowercase(Locale.ROOT)
            check(
                MessageDigest.isEqual(
                    expectedSha.toByteArray(Charsets.US_ASCII),
                    actualSha.toByteArray(Charsets.US_ASCII)
                )
            ) {
                "Backup integrity check failed — archive may be corrupted."
            }
            val bundle = try {
                deserializeBundle(String(payloadBytes, Charsets.UTF_8))
            } finally {
                payloadBytes.fill(0)
            }
            bundle
        } finally {
            archiveKey.fill(0)
        }
    }

    private fun serializeBundle(bundle: BackupBundle): String {
        val docsArr = JSONArray()
        bundle.documents.forEach { d ->
            docsArr.put(
                JSONObject()
                    .put("id", d.id)
                    .put("title", d.title)
                    .put("category", d.category)
                    .put("suggestedCategory", d.suggestedCategory ?: JSONObject.NULL)
                    .put("ocrStatus", d.ocrStatus)
                    .put("isFavorite", d.isFavorite)
                    .put("lastAccessedAt", d.lastAccessedAt)
                    .put("createdAt", d.createdAt)
                    .put("updatedAt", d.updatedAt)
                    .put("note", d.note)
            )
        }
        val filesArr = JSONArray()
        bundle.documentFiles.forEach { blob ->
            val m = blob.meta
            filesArr.put(
                JSONObject()
                    .put("id", m.id)
                    .put("documentId", m.documentId)
                    .put("role", m.role)
                    .put("sortOrder", m.sortOrder)
                    .put("mime", m.mime)
                    .put("sha256", m.sha256)
                    .put("sizeBytes", m.sizeBytes)
                    .put("originalName", m.originalName)
                    .put("addedAt", m.addedAt)
                    .put("dataB64", PortableCrypto.b64Encode(blob.contentBytes))
            )
        }
        val root = JSONObject()
            .put("createdAt", bundle.createdAt)
            .put("appVersion", bundle.appVersion)
            .put("passwordVault", JSONObject(PasswordVaultRepository.serializePayload(bundle.passwordPayload)))
            .put("documents", docsArr)
            .put("documentFiles", filesArr)
        bundle.preferences?.let { p ->
            root.put(
                "preferences",
                JSONObject()
                    .put("themeMode", p.themeMode)
                    .put("preferGridView", p.preferGridView)
                    .put("ocrEnabled", p.ocrEnabled)
                    .put("lockTimeoutSeconds", p.lockTimeoutSeconds)
            )
        }
        return root.toString()
    }

    private fun deserializeBundle(raw: String): BackupBundle {
        val obj = JSONObject(raw)
        val pwPayload = obj.optJSONObject("passwordVault")?.let {
            PasswordVaultRepository.deserializePayload(it.toString())
        } ?: PasswordVaultPayload()

        val docsArr = obj.optJSONArray("documents") ?: JSONArray()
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
                val title = if (rawTitle.length > MAX_TITLE_LENGTH) {
                    truncatedFields++
                    rawTitle.take(MAX_TITLE_LENGTH)
                } else rawTitle
                val rawNote = d.optString("note")
                val note = if (rawNote.length > MAX_NOTE_LENGTH) {
                    truncatedFields++
                    rawNote.take(MAX_NOTE_LENGTH)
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
        val seenFileIds = mutableSetOf<String>()
        val files = buildList {
            for (i in 0 until filesArr.length()) {
                val f = filesArr.getJSONObject(i)
                val rawId = f.getString("id")
                require(SAFE_ID_REGEX.matches(rawId) && !rawId.contains("..")) {
                    "Invalid file identifier in backup archive."
                }
                require(seenFileIds.add(rawId)) {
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
                val data = PortableCrypto.b64Decode(f.getString("dataB64"))
                require(data.isNotEmpty() && data.size.toLong() <= VaultRepository.MAX_DOCUMENT_BYTES) {
                    "Backup document file exceeds maximum allowed size or is empty."
                }
                val detectedMime = VaultRepository.detectMime(data, data.size)
                require(detectedMime == mime) {
                    "Backup file content does not match declared MIME type."
                }
                val declaredSize = if (f.has("sizeBytes") && !f.isNull("sizeBytes")) f.getLong("sizeBytes") else data.size.toLong()
                require(declaredSize == data.size.toLong()) {
                    "Backup file size metadata does not match content length."
                }
                val actualSha = VaultRepository.sha256Hex(data).lowercase(Locale.ROOT)
                val declaredSha = f.optString("sha256", "").trim()
                val verifiedSha = if (declaredSha.isEmpty()) {
                    actualSha
                } else {
                    require(SHA256_HEX_REGEX.matches(declaredSha)) {
                        "Malformed file SHA-256 digest in backup archive."
                    }
                    check(
                        MessageDigest.isEqual(
                            declaredSha.lowercase(Locale.ROOT).toByteArray(Charsets.US_ASCII),
                            actualSha.toByteArray(Charsets.US_ASCII)
                        )
                    ) {
                        "Backup file SHA-256 digest does not match content."
                    }
                    actualSha
                }
                val rawOriginalName = f.optString("originalName")
                val originalName = if (rawOriginalName.length > MAX_ORIGINAL_NAME_LENGTH) {
                    truncatedFields++
                    rawOriginalName.take(MAX_ORIGINAL_NAME_LENGTH)
                } else rawOriginalName
                add(
                    BackupDocumentFileBlob(
                        meta = VaultDocumentFile(
                            id = rawId,
                            documentId = docId,
                            role = role,
                            sortOrder = f.optInt("sortOrder", 0),
                            mime = mime,
                            storageName = "$rawId.dat",
                            sha256 = verifiedSha,
                            sizeBytes = data.size.toLong(),
                            isEncrypted = false,
                            originalName = originalName,
                            addedAt = f.optLong("addedAt")
                        ),
                        contentBytes = data
                    )
                )
            }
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

        return BackupBundle(
            createdAt = obj.optLong("createdAt"),
            appVersion = obj.optString("appVersion", "0.2.0"),
            passwordPayload = pwPayload,
            documents = docs,
            documentFiles = files,
            preferences = prefs,
            truncatedMetadataFields = truncatedFields
        )
    }
}
