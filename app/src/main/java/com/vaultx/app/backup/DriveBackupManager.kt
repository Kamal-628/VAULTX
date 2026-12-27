package com.vaultx.app.backup

import android.content.Context
import androidx.core.content.edit
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.vaultx.app.data.SecurityTimeout
import com.vaultx.app.data.VaultDocument
import com.vaultx.app.data.VaultDocumentFile
import com.vaultx.app.data.VaultRepository
import com.vaultx.app.passwords.PasswordVaultPayload
import com.vaultx.app.passwords.PasswordVaultRepository
import com.vaultx.app.passwords.VaultMergeResult
import com.vaultx.app.security.MetadataCipher
import com.vaultx.app.storage.AtomicFileWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class VaultLockedForBackupException(
    message: String = "Unlock your Passwords & Card Vault before creating a full backup."
) : IllegalStateException(message)

data class BackupBuildResult(
    val fileName: String,
    val bytes: ByteArray,
    val summary: BackupContentsSummary,
    val passwordVaultIncluded: Boolean,
    val failedFiles: List<String> = emptyList()
) {
    val isComplete: Boolean get() = passwordVaultIncluded && failedFiles.isEmpty()
}

data class RestoreSummary(
    val restoredDocs: Int = 0,
    val skippedDocs: Int = 0,
    val restoredDocFiles: Int = 0,
    val failedDocFiles: Int = 0,
    val vaultMerge: VaultMergeResult = VaultMergeResult(),
    val passwordVaultWasLocked: Boolean = false,
    val passwordVaultCreated: Boolean = false,
    val restoredPreferences: BackupPreferences? = null,
    val archiveSummary: BackupContentsSummary? = null,
    val skippedReasons: List<String> = emptyList(),
    val failedReasons: List<String> = emptyList()
) {
    val restoredCards: Int get() = vaultMerge.addedCards
    val restoredPasswords: Int get() = vaultMerge.addedLogins
    val restoredTotp: Int get() = vaultMerge.addedTotp
    val restoredWifi: Int get() = vaultMerge.addedWifi
    val restoredNotes: Int get() = vaultMerge.addedNotes
    val restoredDeleted: Int get() = vaultMerge.addedDeleted
    val restoredPasskeys: Int get() = vaultMerge.addedPasskeys
    val isComplete: Boolean get() = !passwordVaultWasLocked && failedDocFiles == 0 && failedReasons.isEmpty()
}

/** Pre-restore check indicating whether authentication is required before mutating local data. */
enum class RestoreGate {
    READY,
    NEEDS_VAULT_UNLOCK,
    ARCHIVE_EMPTY_OF_CARDS_AND_PASSWORDS
}

data class DriveBackupState(
    val connectedEmail: String? = null,
    val oauthConfigured: Boolean = true,
    val hasActiveToken: Boolean = false,
    val wifiOnly: Boolean = true,
    val autoBackupEnabled: Boolean = false,
    val lastBackupAt: Long = 0L,
    val lastBackupName: String? = null,
    val history: List<DriveBackupFile> = emptyList()
)

/**
 * Multi-user coordinator for FULL-VAULT portable `.vaultx` encrypted backup & per-account Google Drive sync.
 *
 * Guarantees:
 * - Never silently excludes locked Passwords/Wallet data from a backup (throws [VaultLockedForBackupException]
 *   unless caller explicitly opts into a partial backup flagged `isComplete = false`).
 * - Never silently drops unreadable document files — records exact failure reasons.
 * - Restores ALL categories (documents, files, front/back links, wallet cards, passwords, history,
 *   TOTP accounts, Wi-Fi creds, secure notes, trash, and non-secret preferences).
 * - Creates a fresh encrypted `passwords.vaultx` on a new/wiped device if the backup carries vault data.
 * - Wraps document + file inserts in an atomic Room transaction and cleans up written files on rollback.
 * - Isolates Drive folder IDs, timestamps, and history per Google account via SHA-256 namespace.
 */
class DriveBackupManager(
    private val context: Context,
    private val driveClient: GoogleDriveClient = GoogleDriveClient()
) {
    private val prefs = context.applicationContext.getSharedPreferences("vaultx_drive_prefs", Context.MODE_PRIVATE)
    private val metadataCipher = MetadataCipher.createDefault()

    @Volatile private var activeAccessToken: String? = null
    @Volatile private var activeTokenEmail: String? = null

    private fun readEncryptedPref(key: String, contextAad: String): String? {
        val stored = prefs.getString(key, null) ?: return null
        if (stored.isEmpty()) return ""
        val decoded = metadataCipher.decryptIfEncrypted(stored, contextAad)
        if (!MetadataCipher.isEncryptedV2(stored)) {
            val upgraded = metadataCipher.upgradeToV2IfNeeded(stored, contextAad)
            if (upgraded != stored) {
                prefs.edit { putString(key, upgraded) }
            }
        }
        return if (decoded == MetadataCipher.UNREADABLE_FALLBACK) null else decoded
    }

    private fun writeEncryptedPref(key: String, value: String, contextAad: String) {
        val encoded = if (value.isEmpty()) "" else metadataCipher.encryptIfPlain(value, contextAad)
        prefs.edit { putString(key, encoded) }
    }

    fun currentAccessTokenFor(email: String?): String? {
        val norm = normalizeEmail(email) ?: return null
        return if (activeTokenEmail == norm) activeAccessToken else null
    }

    fun setActiveSession(email: String, accessToken: String): String? {
        val norm = normalizeEmail(email) ?: return null
        val previousEmail = readEncryptedPref(KEY_ACTIVE_EMAIL, EMAIL_AAD_CONTEXT)
        val staleToken = if (previousEmail != null && previousEmail != norm) {
            prefs.edit { putBoolean(KEY_AUTO_BACKUP, false) }
            activeAccessToken
        } else null
        activeTokenEmail = norm
        activeAccessToken = accessToken
        writeEncryptedPref(KEY_ACTIVE_EMAIL, norm, EMAIL_AAD_CONTEXT)
        return staleToken
    }

    fun clearActiveToken() {
        activeAccessToken = null
        activeTokenEmail = null
    }

    fun loadState(): DriveBackupState {
        val email = readEncryptedPref(KEY_ACTIVE_EMAIL, EMAIL_AAD_CONTEXT)
        val hasToken = currentAccessTokenFor(email) != null
        return DriveBackupState(
            connectedEmail = email,
            oauthConfigured = true,
            hasActiveToken = hasToken,
            wifiOnly = prefs.getBoolean(KEY_WIFI_ONLY, true),
            autoBackupEnabled = if (email != null) prefs.getBoolean(KEY_AUTO_BACKUP, false) else false,
            lastBackupAt = if (email != null) prefs.getLong(acctKey(email, "last_at"), 0L) else 0L,
            lastBackupName = if (email != null) readEncryptedPref(acctKey(email, "last_name"), "drive|${accountNamespace(email)}|last_name") else null,
            history = if (email != null) readHistory(email) else emptyList()
        )
    }

    fun setWifiOnly(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_WIFI_ONLY, enabled) }
    }

    fun setAutoBackupEnabled(enabled: Boolean) {
        val email = readEncryptedPref(KEY_ACTIVE_EMAIL, EMAIL_AAD_CONTEXT)
        prefs.edit { putBoolean(KEY_AUTO_BACKUP, enabled && email != null) }
    }

    suspend fun disconnectAccount() {
        val oldToken = activeAccessToken
        clearActiveToken()
        prefs.edit {
            remove(KEY_ACTIVE_EMAIL)
            putBoolean(KEY_AUTO_BACKUP, false)
        }
        GoogleIdentityDriveAuth.clearCachedToken(context, oldToken)
    }

    fun isOnWifi(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    suspend fun buildEncryptedArchive(
        docRepo: VaultRepository,
        pwRepo: PasswordVaultRepository,
        passphrase: CharArray,
        appVersion: String,
        preferences: BackupPreferences? = null,
        allowLockedPartial: Boolean = false
    ): BackupBuildResult = withContext(Dispatchers.IO) {
        val pwVaultExists = pwRepo.vaultExists()
        val pwUnlocked = pwRepo.unlocked.value
        val pwIncluded = pwUnlocked || !pwVaultExists

        if (pwVaultExists && !pwUnlocked && !allowLockedPartial) {
            throw VaultLockedForBackupException()
        }

        val docFiles = docRepo.getDecryptedFilesOnce()
        val docRows = docRepo.getDecryptedDocumentsOnce()
        val blobs = mutableListOf<BackupDocumentFileBlob>()
        val failedFiles = mutableListOf<String>()

        docFiles.forEach { file ->
            try {
                // Decrypt strictly in memory with hard size cap — never stage plaintext in cacheDir/preview/.
                blobs += BackupDocumentFileBlob(file, docRepo.readFileBytes(file))
            } catch (e: Exception) {
                failedFiles += "File ${file.originalName.ifBlank { file.id }} unreadable (${e.message ?: "error"})"
            }
        }

        val bundle = BackupBundle(
            createdAt = System.currentTimeMillis(),
            appVersion = appVersion,
            passwordPayload = if (pwUnlocked) pwRepo.payload.value else PasswordVaultPayload(),
            documents = docRows,
            documentFiles = blobs,
            preferences = preferences
        )
        val encrypted = try {
            BackupArchiveCodec.encryptBackup(bundle, passphrase)
        } finally {
            blobs.forEach { it.contentBytes.fill(0) }
        }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        BackupBuildResult(
            fileName = "vaultx-backup-$stamp.vaultx",
            bytes = encrypted,
            summary = bundle.summary(),
            passwordVaultIncluded = pwIncluded,
            failedFiles = failedFiles
        )
    }

    /**
     * Decrypts and verifies a `.vaultx` archive strictly in memory without modifying Room,
     * disk files, or the password/card vault. Used to inspect exact contents before restore.
     */
    suspend fun inspectEncryptedArchive(
        archiveBytes: ByteArray,
        passphrase: CharArray
    ): BackupBundle = withContext(Dispatchers.IO) {
        BackupArchiveCodec.decryptBackup(archiveBytes, passphrase)
    }

    /**
     * Safely restores ALL categories inside the archive with atomic Room transaction + file rollback.
     * - If `passwords.vaultx` does not exist yet on a fresh device and the archive carries vault data,
     *   initializes `passwords.vaultx` using the backup passphrase (never silently skips cards/logins!).
     * - If `passwords.vaultx` exists and is locked, records explicit `passwordVaultWasLocked` + reason.
     */
    suspend fun restoreFromArchive(
        archiveBytes: ByteArray,
        passphrase: CharArray,
        docRepo: VaultRepository,
        pwRepo: PasswordVaultRepository,
        encryptFiles: Boolean = false
    ): RestoreSummary = withContext(Dispatchers.IO) {
        val bundle = inspectEncryptedArchive(archiveBytes, passphrase)
        restoreFromBundle(
            bundle = bundle,
            newVaultPassphrase = passphrase,
            docRepo = docRepo,
            pwRepo = pwRepo,
            encryptFiles = encryptFiles
        )
    }

    /** Restores an already-verified [BackupBundle] atomically without re-running PBKDF2 decryption. */
    suspend fun restoreFromBundle(
        bundle: BackupBundle,
        newVaultPassphrase: CharArray? = null,
        docRepo: VaultRepository,
        pwRepo: PasswordVaultRepository,
        encryptFiles: Boolean = false,
        currentLockTimeoutSeconds: Int? = null
    ): RestoreSummary = withContext(Dispatchers.IO) {
        validateNoDuplicateDocumentOrFileIds(bundle)
        val bundleSummary = bundle.summary()
        val skippedReasons = mutableListOf<String>()
        val failedReasons = mutableListOf<String>()
        if (bundle.truncatedMetadataFields > 0) {
            skippedReasons += "${bundle.truncatedMetadataFields} over-long metadata field(s) (title, note, or filename) were truncated to safe limits"
        }

        // 1–3. Share VaultRepository's importLock so tidy(), imports, and migrations cannot race restore.
        val docsDir = File(context.applicationContext.noBackupFilesDir, "vault_docs").apply { mkdirs() }
        var restoredDocsCount = 0
        var skippedDocsCount = 0
        val writtenFiles = mutableListOf<File>()
        val filesToInsertMeta = mutableListOf<VaultDocumentFile>()
        var failedDocFiles = 0

        docRepo.withImportLock {
            val existingDocs = docRepo.dao.getAllDocumentsOnce()
            val existingFiles = docRepo.dao.allFiles()
            val existingStorageNamesOnDisk = docsDir.listFiles()
                ?.filter { it.isFile }
                ?.mapTo(mutableSetOf()) { it.name }
                .orEmpty()
            val plan = planDocumentRestore(
                bundle = bundle,
                existingDocIds = existingDocs.mapTo(mutableSetOf()) { it.id },
                existingFileIds = existingFiles.mapTo(mutableSetOf()) { it.id },
                existingStorageNames = existingFiles.mapTo(mutableSetOf()) { it.storageName } + existingStorageNamesOnDisk
            )
            skippedDocsCount = plan.skippedDocsCount
            if (plan.skippedAlreadyExistingDocsCount > 0) {
                skippedReasons += "${plan.skippedAlreadyExistingDocsCount} document(s) already exist locally"
            }
            if (plan.skippedCollidingFilesCount > 0) {
                skippedReasons += "${plan.skippedCollidingFilesCount} file(s) skipped because their file ID already exists locally (existing local files preserved)"
            }
            if (plan.skippedCollidingStorageNamesCount > 0) {
                skippedReasons += "${plan.skippedCollidingStorageNamesCount} file(s) skipped because their storage name already exists locally (existing local files preserved)"
            }
            if (plan.skippedEmptyAfterCollisionDocsCount > 0) {
                skippedReasons += "${plan.skippedEmptyAfterCollisionDocsCount} document(s) skipped because all attached files collided with existing local files"
            }

            val docsCanon = docsDir.canonicalFile
            plan.filesToWrite.forEach { blob ->
                val safeName = blob.meta.storageName
                require(!safeName.contains('/') && !safeName.contains('\\') && !safeName.contains("..") && !safeName.contains('\u0000')) {
                    "Unsafe file name in backup archive."
                }
                val candidate = File(docsDir, safeName).canonicalFile
                require(candidate.parentFile == docsCanon) {
                    "Archive file escaped VAULTX storage directory."
                }
            }

            // 2. Write new document files only, tracking every path we created for rollback on failure
            try {
                val codec = docRepo.codecFor(encryptFiles)
                plan.filesToWrite.forEach { blob ->
                    val target = File(docsDir, blob.meta.storageName)
                    check(!target.exists()) {
                        "Refusing to overwrite existing local file during restore."
                    }
                    val bytesToWrite = if (encryptFiles) {
                        val out = ByteArrayOutputStream()
                        codec.wrapOutput(out, blob.meta.id.toByteArray(Charsets.UTF_8)).use { enc ->
                            enc.write(blob.contentBytes)
                        }
                        out.toByteArray()
                    } else {
                        blob.contentBytes
                    }
                    AtomicFileWriter.writeBytes(target, bytesToWrite, keepBackup = false)
                    writtenFiles += target
                    filesToInsertMeta += blob.meta.copy(isEncrypted = encryptFiles)
                }

                // 3. Atomic SQLite transaction for documents + file records (encrypts metadata at rest via Android Keystore)
                docRepo.runInTransaction {
                    plan.docsToInsert.forEach { docRepo.dao.insertDocument(docRepo.encryptDocumentForStorage(it)) }
                    filesToInsertMeta.forEach { docRepo.dao.insertFile(docRepo.encryptFileForStorage(it)) }
                }
                restoredDocsCount = plan.docsToInsert.size
            } catch (e: Exception) {
                writtenFiles.forEach { runCatching { it.delete() } }
                failedDocFiles = plan.filesToWrite.size
                failedReasons += "Document restore rolled back: ${e.message ?: "storage error"}"
                throw e
            }
        }

        // 4. Restore Wallet Cards, Passwords, TOTP, Wi-Fi, Secure Notes, and Trash
        var vaultMerge = VaultMergeResult()
        var pwWasLocked = false
        var pwCreated = false

        when {
            pwRepo.unlocked.value -> {
                vaultMerge = pwRepo.mergePayloadFromRestore(bundle.passwordPayload)
            }
            !pwRepo.vaultExists() && bundleSummary.hasPasswordVaultData -> {
                // Fresh/wiped phone: initialize encrypted vault using the backup passphrase so cards & logins restore!
                if (newVaultPassphrase != null && newVaultPassphrase.size >= 8) {
                    pwRepo.createVault(newVaultPassphrase.copyOf())
                    vaultMerge = pwRepo.mergePayloadFromRestore(bundle.passwordPayload)
                    pwCreated = true
                } else {
                    pwWasLocked = true
                    skippedReasons += "No unlocked Password & Card Vault available — unlock or set a master password to merge ${bundleSummary.walletCards} card(s) and ${bundleSummary.passwords} login(s)"
                }
            }
            bundleSummary.hasPasswordVaultData -> {
                pwWasLocked = true
                skippedReasons += "Password & Card Vault was locked — ${bundleSummary.walletCards} card(s), ${bundleSummary.passwords} login(s), ${bundleSummary.totpAccounts} 2FA code(s), ${bundleSummary.wifiRecords} Wi-Fi, ${bundleSummary.secureNotes} note(s) waiting to be merged"
            }
        }

        if (vaultMerge.skippedCards > 0) skippedReasons += "${vaultMerge.skippedCards} wallet card(s) already exist"
        if (vaultMerge.skippedLogins > 0) skippedReasons += "${vaultMerge.skippedLogins} login(s) already exist"
        if (vaultMerge.skippedTotp > 0) skippedReasons += "${vaultMerge.skippedTotp} 2FA account(s) already exist"
        if (vaultMerge.skippedWifi > 0) skippedReasons += "${vaultMerge.skippedWifi} Wi-Fi record(s) already exist"
        if (vaultMerge.skippedNotes > 0) skippedReasons += "${vaultMerge.skippedNotes} secure note(s) already exist"
        if (vaultMerge.skippedPasskeys > 0) skippedReasons += "${vaultMerge.skippedPasskeys} passkey metadata record(s) already exist"
        if (vaultMerge.metadataOnlyPasskeys > 0) {
            skippedReasons += "${vaultMerge.metadataOnlyPasskeys} passkey(s) restored as metadata only — hardware-bound private keys never leave their original device; re-register on this device"
        }

        // Never silently weaken the device's auto-lock timeout during restore (keep the stricter/shorter value).
        val effectivePreferences = bundle.preferences?.let { prefs ->
            if (currentLockTimeoutSeconds == null) {
                prefs
            } else {
                val mergedTimeout = SecurityTimeout.mergeRestoredTimeoutSeconds(
                    currentSeconds = currentLockTimeoutSeconds,
                    restoredSeconds = prefs.lockTimeoutSeconds
                )
                val safeRestored = prefs.lockTimeoutSeconds.coerceAtLeast(0)
                if (safeRestored > mergedTimeout) {
                    val keptLabel = formatTimeoutLabel(mergedTimeout)
                    val backupLabel = formatTimeoutLabel(safeRestored)
                    skippedReasons += "Kept stricter auto-lock timeout ($keptLabel) instead of backup value ($backupLabel)"
                }
                prefs.copy(lockTimeoutSeconds = mergedTimeout)
            }
        }

        RestoreSummary(
            restoredDocs = restoredDocsCount,
            skippedDocs = skippedDocsCount,
            restoredDocFiles = filesToInsertMeta.size,
            failedDocFiles = failedDocFiles,
            vaultMerge = vaultMerge,
            passwordVaultWasLocked = pwWasLocked,
            passwordVaultCreated = pwCreated,
            restoredPreferences = effectivePreferences,
            archiveSummary = bundleSummary,
            skippedReasons = skippedReasons,
            failedReasons = failedReasons
        )
    }

    /** Finishes merging only the encrypted Password/Card vault portion of a previously partial restore. */
    suspend fun mergePendingVaultFromBundle(
        bundle: BackupBundle,
        pwRepo: PasswordVaultRepository,
        previous: RestoreSummary
    ): RestoreSummary = withContext(Dispatchers.IO) {
        check(pwRepo.unlocked.value) { "Unlock your Password & Card Vault first." }
        val merge = pwRepo.mergePayloadFromRestore(bundle.passwordPayload)
        val reasons = mutableListOf<String>()
        if (previous.skippedDocs > 0) reasons += "${previous.skippedDocs} document(s) already exist locally"
        if (merge.skippedCards > 0) reasons += "${merge.skippedCards} wallet card(s) already exist"
        if (merge.skippedLogins > 0) reasons += "${merge.skippedLogins} login(s) already exist"
        if (merge.skippedTotp > 0) reasons += "${merge.skippedTotp} 2FA account(s) already exist"
        if (merge.skippedWifi > 0) reasons += "${merge.skippedWifi} Wi-Fi record(s) already exist"
        if (merge.skippedNotes > 0) reasons += "${merge.skippedNotes} secure note(s) already exist"
        if (merge.skippedPasskeys > 0) reasons += "${merge.skippedPasskeys} passkey metadata record(s) already exist"
        if (merge.metadataOnlyPasskeys > 0) {
            reasons += "${merge.metadataOnlyPasskeys} passkey(s) restored as metadata only — hardware-bound private keys remain on their original device"
        }

        previous.copy(
            vaultMerge = merge,
            passwordVaultWasLocked = false,
            skippedReasons = reasons
        )
    }

    suspend fun refreshCloudBackups(email: String, accessToken: String): List<DriveBackupFile> =
        withContext(Dispatchers.IO) {
            val norm = normalizeEmail(email) ?: error("Invalid Google account.")
            val files = withStaleFolderRetry(
                getOrCreateFolderId = { ensureAccountFolderId(norm, accessToken) },
                clearCachedFolderId = { clearAccountFolderId(norm) },
                operation = { folderId ->
                    driveClient.listBackups(accessToken, folderId)
                        .filter { it.name.endsWith(".vaultx") }
                }
            )
            saveHistory(norm, files)
            files
        }

    suspend fun uploadToDrive(
        email: String,
        accessToken: String,
        fileName: String,
        encryptedBytes: ByteArray
    ): DriveBackupFile = withContext(Dispatchers.IO) {
        val norm = normalizeEmail(email) ?: error("Invalid Google account.")
        if (prefs.getBoolean(KEY_WIFI_ONLY, true)) {
            check(isOnWifi()) { "Wi-Fi-only backup is enabled. Connect to Wi-Fi and retry." }
        }
        val uploaded = withStaleFolderRetry(
            getOrCreateFolderId = { ensureAccountFolderId(norm, accessToken) },
            clearCachedFolderId = { clearAccountFolderId(norm) },
            operation = { folderId ->
                driveClient.uploadEncryptedBackup(accessToken, folderId, fileName, encryptedBytes)
            }
        )
        val updatedHistory = (listOf(uploaded) + readHistory(norm).filterNot { it.id == uploaded.id }).take(20)
        prefs.edit {
            putLong(acctKey(norm, "last_at"), System.currentTimeMillis())
        }
        writeEncryptedPref(acctKey(norm, "last_name"), uploaded.name, "drive|${accountNamespace(norm)}|last_name")
        saveHistory(norm, updatedHistory)
        uploaded
    }

    suspend fun downloadFromDrive(accessToken: String, fileId: String): ByteArray =
        withContext(Dispatchers.IO) {
            driveClient.downloadBackup(accessToken, fileId)
        }

    private fun ensureAccountFolderId(normEmail: String, accessToken: String): String {
        val key = acctKey(normEmail, "folder_id")
        val existing = prefs.getString(key, null)
        if (!existing.isNullOrBlank()) return existing
        return driveClient.ensureBackupFolder(accessToken).also {
            prefs.edit { putString(key, it) }
        }
    }

    private fun clearAccountFolderId(normEmail: String) {
        prefs.edit { remove(acctKey(normEmail, "folder_id")) }
    }

    private fun readHistory(normEmail: String): List<DriveBackupFile> {
        val raw = readEncryptedPref(acctKey(normEmail, "history"), "drive|${accountNamespace(normEmail)}|history")
            ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        DriveBackupFile(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            modifiedTime = o.optString("modifiedTime"),
                            sizeBytes = o.optLong("sizeBytes", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveHistory(normEmail: String, files: List<DriveBackupFile>) {
        val arr = JSONArray()
        files.take(20).forEach { f ->
            arr.put(
                JSONObject()
                    .put("id", f.id)
                    .put("name", f.name)
                    .put("modifiedTime", f.modifiedTime)
                    .put("sizeBytes", f.sizeBytes)
            )
        }
        writeEncryptedPref(acctKey(normEmail, "history"), arr.toString(), "drive|${accountNamespace(normEmail)}|history")
    }

    companion object {
        private const val KEY_ACTIVE_EMAIL = "drive_active_email"
        private const val EMAIL_AAD_CONTEXT = "drive|active_email"
        private const val KEY_WIFI_ONLY = "drive_wifi_only"
        private const val KEY_AUTO_BACKUP = "drive_auto_backup"

        fun normalizeEmail(raw: String?): String? =
            raw?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.contains('@') }

        fun accountNamespace(email: String): String {
            val norm = email.trim().lowercase(Locale.ROOT)
            val digest = MessageDigest.getInstance("SHA-256").digest(norm.toByteArray(Charsets.UTF_8))
            return "acct_" + digest.take(10).joinToString("") { "%02x".format(it) }
        }

        fun acctKey(email: String, field: String): String = "${accountNamespace(email)}_$field"

        /** Pure decision logic for pre-restore authentication and empty-vault warnings. */
        fun evaluateRestoreGate(
            summary: BackupContentsSummary,
            pwVaultExists: Boolean,
            pwUnlocked: Boolean
        ): RestoreGate = when {
            pwVaultExists && !pwUnlocked && summary.hasPasswordVaultData -> RestoreGate.NEEDS_VAULT_UNLOCK
            !summary.hasPasswordVaultData && summary.documents > 0 -> RestoreGate.ARCHIVE_EMPTY_OF_CARDS_AND_PASSWORDS
            else -> RestoreGate.READY
        }

        /** Rejects duplicate document IDs or file IDs inside a single backup bundle. */
        fun validateNoDuplicateDocumentOrFileIds(bundle: BackupBundle) {
            val docIds = mutableSetOf<String>()
            bundle.documents.forEach { d ->
                require(docIds.add(d.id)) {
                    "Duplicate document identifier in backup archive."
                }
            }
            val fileIds = mutableSetOf<String>()
            bundle.documentFiles.forEach { f ->
                require(fileIds.add(f.meta.id)) {
                    "Duplicate file identifier in backup archive."
                }
            }
        }

        /**
         * Pure restore planner that skips existing documents, never lets a restored `file.id`
         * or `storageName` collide with an existing local file/Room row, and avoids inserting
         * a new document whose attached files all collided.
         */
        fun planDocumentRestore(
            bundle: BackupBundle,
            existingDocIds: Set<String>,
            existingFileIds: Set<String>,
            existingStorageNames: Set<String> = emptySet()
        ): DocumentRestorePlan {
            validateNoDuplicateDocumentOrFileIds(bundle)
            val candidateDocs = bundle.documents.filter { it.id !in existingDocIds }
            val alreadyExistingDocs = bundle.documents.size - candidateDocs.size
            val candidateDocIds = candidateDocs.mapTo(mutableSetOf()) { it.id }

            var collidingFiles = 0
            var collidingStorageNames = 0
            val acceptedFiles = mutableListOf<BackupDocumentFileBlob>()
            val acceptedStorageNames = mutableSetOf<String>()
            val docsWithAnyFileInBundle = mutableSetOf<String>()
            val docsWithAcceptedFile = mutableSetOf<String>()

            bundle.documentFiles.forEach { blob ->
                val docId = blob.meta.documentId
                if (docId !in candidateDocIds) return@forEach
                docsWithAnyFileInBundle += docId
                when {
                    blob.meta.id in existingFileIds -> collidingFiles++
                    blob.meta.storageName in existingStorageNames -> collidingStorageNames++
                    !acceptedStorageNames.add(blob.meta.storageName) -> collidingStorageNames++
                    else -> {
                        acceptedFiles += blob
                        docsWithAcceptedFile += docId
                    }
                }
            }

            // Skip any new document that originally had files in the bundle if every file collided.
            val docsToInsert = candidateDocs.filter { doc ->
                doc.id !in docsWithAnyFileInBundle || doc.id in docsWithAcceptedFile
            }
            val emptyAfterCollision = candidateDocs.size - docsToInsert.size
            val finalDocIds = docsToInsert.mapTo(mutableSetOf()) { it.id }

            return DocumentRestorePlan(
                docsToInsert = docsToInsert,
                filesToWrite = acceptedFiles.filter { it.meta.documentId in finalDocIds },
                skippedAlreadyExistingDocsCount = alreadyExistingDocs,
                skippedEmptyAfterCollisionDocsCount = emptyAfterCollision,
                skippedCollidingFilesCount = collidingFiles,
                skippedCollidingStorageNamesCount = collidingStorageNames
            )
        }

        /**
         * Retries a Drive folder operation once after clearing a stale cached folder ID on HTTP 404.
         */
        fun <R> withStaleFolderRetry(
            getOrCreateFolderId: () -> String,
            clearCachedFolderId: () -> Unit,
            operation: (folderId: String) -> R
        ): R {
            val initialFolderId = getOrCreateFolderId()
            return try {
                operation(initialFolderId)
            } catch (_: DriveNotFoundException) {
                clearCachedFolderId()
                val refreshedFolderId = getOrCreateFolderId()
                operation(refreshedFolderId)
            }
        }

        private fun formatTimeoutLabel(seconds: Int): String {
            val safe = seconds.coerceAtLeast(0)
            return SecurityTimeout.OPTIONS.firstOrNull { it.first == safe }?.second ?: "${safe}s"
        }
    }
}

data class DocumentRestorePlan(
    val docsToInsert: List<VaultDocument>,
    val filesToWrite: List<BackupDocumentFileBlob>,
    val skippedAlreadyExistingDocsCount: Int = 0,
    val skippedEmptyAfterCollisionDocsCount: Int = 0,
    val skippedCollidingFilesCount: Int = 0,
    val skippedCollidingStorageNamesCount: Int = 0
) {
    val skippedDocsCount: Int
        get() = skippedAlreadyExistingDocsCount + skippedEmptyAfterCollisionDocsCount
}
