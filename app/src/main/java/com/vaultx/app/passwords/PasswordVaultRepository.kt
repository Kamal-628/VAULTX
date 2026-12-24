package com.vaultx.app.passwords

import android.content.Context
import androidx.core.content.edit
import android.util.Base64
import com.vaultx.app.passwords.passkeys.PasskeyKeystore
import com.vaultx.app.passwords.passkeys.PasskeyRecord
import com.vaultx.app.security.PortableCrypto
import com.vaultx.app.security.VaultCrypto
import com.vaultx.app.storage.AtomicFileWriter
import com.vaultx.app.wallet.WalletBankCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

import javax.crypto.Cipher

data class VaultMergeResult(
    val addedLogins: Int = 0,
    val skippedLogins: Int = 0,
    val addedTotp: Int = 0,
    val skippedTotp: Int = 0,
    val addedWifi: Int = 0,
    val skippedWifi: Int = 0,
    val addedNotes: Int = 0,
    val skippedNotes: Int = 0,
    val addedDeleted: Int = 0,
    val skippedDeleted: Int = 0,
    val addedCards: Int = 0,
    val skippedCards: Int = 0,
    val addedPasskeys: Int = 0,
    val skippedPasskeys: Int = 0,
    val metadataOnlyPasskeys: Int = 0
) {
    val totalAddedEntries: Int get() = addedLogins + addedTotp + addedWifi + addedNotes + addedDeleted
    val totalSkippedEntries: Int get() = skippedLogins + skippedTotp + skippedWifi + skippedNotes + skippedDeleted
}

/**
 * Zero-plaintext encrypted store for passwords, TOTP secrets, Wi-Fi credentials,
 * secure notes, recently deleted entries, and reference-only wallet bank cards.
 *
 * - Entire payload lives inside `noBackupFilesDir/passwords.vaultx` encrypted with AES-256-GCM.
 * - Nothing is written to Room SQLite or logs in plaintext.
 * - Biometric unlock wraps the random 32-byte vault key in a hardware-bound, user-auth-required
 *   Android Keystore key (`vaultx_pw_bio_vk_v2`). Enrollment changes invalidate ONLY the biometric
 *   wrapper — never the portable master-password envelope in `passwords.vaultx`.
 */
class PasswordVaultRepository(
    context: Context,
    private val storeFile: File = File(context.applicationContext.noBackupFilesDir, "passwords.vaultx"),
    private val bioCrypto: VaultCrypto = VaultCrypto(alias = "vaultx_pw_bio_vk_v2", requireUserAuth = true)
) {
    private val prefs = context.applicationContext.getSharedPreferences("vaultx_pw_meta", Context.MODE_PRIVATE)
    private val lock = Mutex()

    private var activeKey: ByteArray? = null
    private var activeHeader: PortableCrypto.EnvelopeHeader? = null

    private val _unlocked = MutableStateFlow(false)
    val unlocked = _unlocked.asStateFlow()

    private val _payload = MutableStateFlow(PasswordVaultPayload())
    val payload = _payload.asStateFlow()

    private val _hasVault = MutableStateFlow(storeFile.exists() || File(storeFile.parentFile, "${storeFile.name}.bak").exists())
    val hasVault = _hasVault.asStateFlow()

    fun vaultExists(): Boolean =
        storeFile.exists() || File(storeFile.parentFile, "${storeFile.name}.bak").exists()

    fun hasBiometricKey(): Boolean =
        prefs.contains(KEY_BIO_V2_IV) && prefs.contains(KEY_BIO_V2_CT)

    fun hasLegacyBiometricKey(): Boolean =
        !hasBiometricKey() && prefs.contains(KEY_BIO_IV) && prefs.contains(KEY_BIO_CT)

    suspend fun createVault(masterPassword: CharArray): Unit = withContext(Dispatchers.Default) {
        lock.withLock {
            require(masterPassword.size >= 8) { "Master password must be at least 8 characters." }
            try {
                val empty = PasswordVaultPayload()
                val jsonBytes = serializePayload(empty).toByteArray(Charsets.UTF_8)
                val (envelope, vaultKey) = PortableCrypto.sealWithNewKey(
                    plaintext = jsonBytes,
                    password = masterPassword,
                    format = FORMAT,
                    version = VERSION,
                    keyAad = KEY_AAD,
                    dataAad = DATA_AAD
                )
                jsonBytes.fill(0)
                AtomicFileWriter.writeBytes(storeFile, encodeEnvelope(envelope).toByteArray(Charsets.UTF_8))
                activeKey?.fill(0)
                activeKey = vaultKey
                activeHeader = envelope.header
                _hasVault.value = true
                _payload.value = empty
                _unlocked.value = true
            } finally {
                masterPassword.fill('\u0000')
            }
        }
    }

    suspend fun unlock(masterPassword: CharArray): Boolean = withContext(Dispatchers.Default) {
        lock.withLock {
            try {
                val raw = AtomicFileWriter.readBytesWithFallback(storeFile) ?: return@withLock false
                val envelope = decodeEnvelope(String(raw, Charsets.UTF_8))
                val vk = runCatching {
                    PortableCrypto.unwrapKey(envelope.header, masterPassword, FORMAT, KEY_AAD)
                }.getOrNull() ?: return@withLock false
                val plain = PortableCrypto.decryptPayload(envelope, vk, DATA_AAD)
                val parsed = purgeExpiredTrash(deserializePayload(String(plain, Charsets.UTF_8)))
                plain.fill(0)
                activeKey?.fill(0)
                activeKey = vk
                activeHeader = envelope.header
                _payload.value = parsed
                _unlocked.value = true
                true
            } finally {
                masterPassword.fill('\u0000')
            }
        }
    }

    /** Creates an ENCRYPT cipher bound to BIOMETRIC_STRONG for enrolling vault biometric unlock. */
    fun prepareBiometricEnableCipher(): Cipher? {
        if (activeKey == null) return null
        return runCatching { bioCrypto.createEncryptCipher() }.getOrElse { err ->
            if (bioCrypto.isKeyInvalidatedError(err)) {
                bioCrypto.deleteKey()
                runCatching { bioCrypto.createEncryptCipher() }.getOrNull()
            } else null
        }
    }

    /** Wraps the unlocked 32-byte vault key using the freshly biometric-authenticated [cipher]. */
    fun finalizeBiometricEnable(cipher: Cipher): Boolean {
        val vk = activeKey ?: return false
        return runCatching {
            val ct = cipher.doFinal(vk)
            prefs.edit {
                remove(KEY_BIO_IV)
                remove(KEY_BIO_CT)
                putString(KEY_BIO_V2_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                putString(KEY_BIO_V2_CT, Base64.encodeToString(ct, Base64.NO_WRAP))
            }
            true
        }.getOrDefault(false)
    }

    /**
     * Creates a DECRYPT cipher bound to BIOMETRIC_STRONG for unlocking `passwords.vaultx`.
     * If biometric enrollment changed (`KeyPermanentlyInvalidatedException`), safely clears the
     * invalidated wrapper while preserving `passwords.vaultx` for master-password recovery.
     */
    fun prepareBiometricUnlockCipher(): Result<Cipher> {
        val ivB64 = prefs.getString(KEY_BIO_V2_IV, null)
            ?: return Result.failure(IllegalStateException("Biometric unlock is not enabled."))
        val iv = runCatching { Base64.decode(ivB64, Base64.NO_WRAP) }.getOrNull()
            ?: return Result.failure(IllegalStateException("Biometric key metadata is corrupted."))
        return runCatching {
            bioCrypto.createDecryptCipher(iv)
        }.onFailure { err ->
            if (bioCrypto.isKeyInvalidatedError(err)) {
                disableBiometricUnlock()
            }
        }.recoverCatching { err ->
            if (bioCrypto.isKeyInvalidatedError(err)) {
                throw IllegalStateException(
                    "Fingerprints changed on this device. Unlock with your master password once and re-enable fingerprint unlock."
                )
            }
            throw err
        }
    }

    fun disableBiometricUnlock() {
        prefs.edit {
            remove(KEY_BIO_IV)
            remove(KEY_BIO_CT)
            remove(KEY_BIO_V2_IV)
            remove(KEY_BIO_V2_CT)
        }
        bioCrypto.deleteKey()
    }

    /** Unwraps the 32-byte vault key with a freshly biometric-authenticated [cipher] and opens the vault. */
    suspend fun unlockWithBiometricCipher(cipher: Cipher): Boolean = withContext(Dispatchers.Default) {
        lock.withLock {
            val ctB64 = prefs.getString(KEY_BIO_V2_CT, null) ?: return@withLock false
            val raw = AtomicFileWriter.readBytesWithFallback(storeFile) ?: return@withLock false
            runCatching {
                val envelope = decodeEnvelope(String(raw, Charsets.UTF_8))
                val vk = cipher.doFinal(Base64.decode(ctB64, Base64.NO_WRAP))
                val plain = PortableCrypto.decryptPayload(envelope, vk, DATA_AAD)
                val parsed = purgeExpiredTrash(deserializePayload(String(plain, Charsets.UTF_8)))
                plain.fill(0)
                activeKey?.fill(0)
                activeKey = vk
                activeHeader = envelope.header
                _payload.value = parsed
                _unlocked.value = true
                true
            }.getOrDefault(false)
        }
    }

    suspend fun changeMasterPassword(currentPassword: CharArray, newPassword: CharArray): Boolean =
        withContext(Dispatchers.Default) {
            lock.withLock {
                try {
                    require(newPassword.size >= 8) { "New master password must be at least 8 characters." }
                    val raw = AtomicFileWriter.readBytesWithFallback(storeFile) ?: return@withLock false
                    val envelope = decodeEnvelope(String(raw, Charsets.UTF_8))
                    val vk = runCatching {
                        PortableCrypto.unwrapKey(envelope.header, currentPassword, FORMAT, KEY_AAD)
                    }.getOrNull() ?: return@withLock false
                    val plain = serializePayload(_payload.value).toByteArray(Charsets.UTF_8)
                    val rewrapped = PortableCrypto.sealWithExistingKey(
                        plaintext = plain,
                        vaultKey = vk,
                        password = newPassword,
                        format = FORMAT,
                        version = VERSION,
                        keyAad = KEY_AAD,
                        dataAad = DATA_AAD
                    )
                    plain.fill(0)
                    AtomicFileWriter.writeBytes(storeFile, encodeEnvelope(rewrapped).toByteArray(Charsets.UTF_8))
                    activeKey?.fill(0)
                    activeKey = vk
                    activeHeader = rewrapped.header
                    true
                } finally {
                    currentPassword.fill('\u0000')
                    newPassword.fill('\u0000')
                }
            }
        }

    fun lock() {
        activeKey?.fill(0)
        activeKey = null
        activeHeader = null
        _payload.value = PasswordVaultPayload()
        _unlocked.value = false
    }

    suspend fun saveEntry(entry: VaultEntry) = mutate { current ->
        val exists = current.entries.any { it.id == entry.id }
        val updated = if (exists) {
            current.entries.map { old ->
                if (old.id == entry.id) {
                    val withHist = old.withUpdatedPassword(entry.password)
                    entry.copy(passwordHistory = withHist.passwordHistory, updatedAt = System.currentTimeMillis())
                } else old
            }
        } else {
            listOf(entry.copy(updatedAt = System.currentTimeMillis())) + current.entries
        }
        current.copy(entries = updated, updatedAt = System.currentTimeMillis())
    }

    suspend fun importEntries(newEntries: List<VaultEntry>) = mutate { current ->
        if (newEntries.isEmpty()) return@mutate current
        current.copy(entries = newEntries + current.entries, updatedAt = System.currentTimeMillis())
    }

    suspend fun moveToTrash(entryId: String) = mutate { current ->
        val now = System.currentTimeMillis()
        current.copy(
            entries = current.entries.map { if (it.id == entryId) it.copy(deletedAt = now) else it },
            updatedAt = now
        )
    }

    suspend fun restoreFromTrash(entryId: String) = mutate { current ->
        current.copy(
            entries = current.entries.map { if (it.id == entryId) it.copy(deletedAt = 0L) else it },
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun deletePermanently(entryId: String) = mutate { current ->
        current.copy(
            entries = current.entries.filterNot { it.id == entryId },
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun toggleEntryFavorite(entryId: String) = mutate { current ->
        current.copy(
            entries = current.entries.map { if (it.id == entryId) it.copy(isFavorite = !it.isFavorite) else it },
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun saveCard(card: WalletBankCard) = mutate { current ->
        val exists = current.walletCards.any { it.id == card.id }
        val updated = if (exists) {
            current.walletCards.map { if (it.id == card.id) card else it }
        } else {
            listOf(card) + current.walletCards
        }
        current.copy(walletCards = updated, updatedAt = System.currentTimeMillis())
    }

    suspend fun deleteCard(cardId: String) = mutate { current ->
        current.copy(
            walletCards = current.walletCards.filterNot { it.id == cardId },
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun toggleCardFavorite(cardId: String) = mutate { current ->
        current.copy(
            walletCards = current.walletCards.map { if (it.id == cardId) it.copy(isFavorite = !it.isFavorite) else it },
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun savePasskey(record: PasskeyRecord) = mutate { current ->
        val exists = current.passkeys.any { it.id == record.id }
        val updated = if (exists) {
            current.passkeys.map { if (it.id == record.id) record else it }
        } else {
            listOf(record) + current.passkeys
        }
        current.copy(passkeys = updated, updatedAt = System.currentTimeMillis())
    }

    suspend fun markPasskeyUsed(passkeyId: String, newSignCount: Long, nowMs: Long = System.currentTimeMillis()) = mutate { current ->
        current.copy(
            passkeys = current.passkeys.map {
                if (it.id == passkeyId) it.copy(signCount = newSignCount, lastUsedAt = nowMs) else it
            },
            updatedAt = nowMs
        )
    }

    suspend fun togglePasskeyFavorite(passkeyId: String) = mutate { current ->
        current.copy(
            passkeys = current.passkeys.map {
                if (it.id == passkeyId) it.copy(isFavorite = !it.isFavorite) else it
            },
            updatedAt = System.currentTimeMillis()
        )
    }

    /** Deletes both the encrypted passkey metadata AND its hardware-bound Android Keystore key. */
    suspend fun deletePasskeyPermanently(passkeyId: String) {
        var aliasToDelete: String? = null
        mutate { current ->
            val target = current.passkeys.firstOrNull { it.id == passkeyId }
            aliasToDelete = target?.keystoreAlias
            current.copy(
                passkeys = current.passkeys.filterNot { it.id == passkeyId },
                updatedAt = System.currentTimeMillis()
            )
        }
        aliasToDelete?.takeIf { it.isNotBlank() }?.let { PasskeyKeystore.deleteKey(it) }
    }

    /**
     * Safe non-destructive merge restore preserving existing entries/cards/passkeys and returning
     * exact added vs skipped counts. Checks local Android Keystore for each passkey alias via
     * [passkeyKeyExists] so restored passkeys without a local private key are flagged metadata-only.
     */
    suspend fun mergePayloadFromRestore(
        restored: PasswordVaultPayload,
        passkeyKeyExists: (String) -> Boolean = { alias -> PasskeyKeystore.hasKey(alias) }
    ): VaultMergeResult {
        var result = VaultMergeResult()
        mutate { current ->
            val (merged, stats) = mergePayloads(current, restored, passkeyKeyExists)
            result = stats
            merged
        }
        return result
    }

    /** Returns matching non-deleted login entries for AutofillService while unlocked (strict boundary matching). */
    fun findMatchingLoginsForAutofill(packageNameOrDomain: String): List<VaultEntry> {
        if (!_unlocked.value) return emptyList()
        val target = packageNameOrDomain.lowercase().trim()
        if (target.isEmpty()) return emptyList()
        return _payload.value.entries.filter { entry ->
            !entry.isDeleted &&
                entry.type == VaultEntryType.LOGIN &&
                entry.password.isNotEmpty() &&
                matchesAutofillTarget(target, entry.url, entry.title)
        }
    }

    private suspend fun mutate(transform: (PasswordVaultPayload) -> PasswordVaultPayload) =
        withContext(Dispatchers.Default) {
            lock.withLock {
                val vk = activeKey ?: error("Password vault is locked.")
                val header = activeHeader ?: error("Password vault header missing.")
                val next = transform(_payload.value)
                val plain = serializePayload(next).toByteArray(Charsets.UTF_8)
                val updated = PortableCrypto.updatePayloadOnly(header, plain, vk, DATA_AAD)
                plain.fill(0)
                AtomicFileWriter.writeBytes(storeFile, encodeEnvelope(updated).toByteArray(Charsets.UTF_8))
                activeHeader = updated.header
                _payload.value = next
            }
        }

    private fun purgeExpiredTrash(payload: PasswordVaultPayload): PasswordVaultPayload {
        val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(30)
        return payload.copy(
            entries = payload.entries.filter { it.deletedAt == 0L || it.deletedAt >= cutoff }
        )
    }

    companion object {
        const val FORMAT = "VAULTX_PW"
        const val VERSION = 1
        val KEY_AAD = "vaultx:pw:key:v1".toByteArray(Charsets.UTF_8)
        val DATA_AAD = "vaultx:pw:data:v1".toByteArray(Charsets.UTF_8)
        private const val KEY_BIO_IV = "bio_vk_iv"
        private const val KEY_BIO_CT = "bio_vk_ct"
        private const val KEY_BIO_V2_IV = "bio_vk_v2_iv"
        private const val KEY_BIO_V2_CT = "bio_vk_v2_ct"
        private val PASSKEY_ALIAS_REGEX = Regex("^vaultx_pk_[a-f0-9]{16,48}$")

        /**
         * Strict phishing-resistant domain/package matcher for Autofill and Credential Manager.
         * - Web domains: exact host equality OR dot-bounded subdomain (`login.example.com` matches `example.com`,
         *   while `evil-example.com` and `com.phish.example.com.fake` do NOT match).
         * - Android packages: exact package match when `entry.url` stores a package name, OR exact
         *   registrable host label match against a valid package segment (never raw substring match!).
         */
        fun matchesAutofillTarget(targetRaw: String, entryUrl: String, entryTitle: String): Boolean {
            val target = targetRaw.lowercase()
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore('/')
                .substringBefore(':')
                .substringBefore('?')
                .trimEnd('.')
                .removePrefix("www.")
            if (target.length < 3) return false

            val urlHost = entryUrl.lowercase()
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore('/')
                .substringBefore(':')
                .substringBefore('?')
                .trimEnd('.')
                .removePrefix("www.")

            if (urlHost.length >= 3) {
                if (urlHost == target) return true
                if (target.endsWith(".$urlHost") || urlHost.endsWith(".$target")) return true
                // Android package format: e.g. com.github.android matching github.com -> match SLD label exactly
                val targetParts = target.split('.')
                val urlParts = urlHost.split('.')
                if (urlParts.size == 2 && targetParts.size >= 3) {
                    val sld = urlParts[0]
                    val tld = urlParts[1]
                    if (sld.length >= 4 && targetParts[0] == tld && targetParts[1] == sld) return true
                }
            }

            // Fallback: only exact alphanumeric equality on title (never substring contains!)
            val titleKey = entryTitle.lowercase().filter { it.isLetterOrDigit() }
            val targetSimple = target.filter { it.isLetterOrDigit() }
            return titleKey.length >= 4 && titleKey == targetSimple
        }

        /**
         * Pure Kotlin non-destructive merge function (directly unit-testable without Android Context).
         * Deduplicates entries and wallet cards by ID while preserving existing records untouched.
         */
        fun mergePayloads(
            current: PasswordVaultPayload,
            restored: PasswordVaultPayload,
            passkeyKeyExists: (String) -> Boolean = { false }
        ): Pair<PasswordVaultPayload, VaultMergeResult> {
            val existingEntryIds = current.entries.mapTo(mutableSetOf()) { it.id }
            val seenNewEntryIds = mutableSetOf<String>()
            val newEntries = mutableListOf<VaultEntry>()

            var addedLogins = 0; var skippedLogins = 0
            var addedTotp = 0; var skippedTotp = 0
            var addedWifi = 0; var skippedWifi = 0
            var addedNotes = 0; var skippedNotes = 0
            var addedDeleted = 0; var skippedDeleted = 0

            restored.entries.forEach { e ->
                val isDup = e.id in existingEntryIds || !seenNewEntryIds.add(e.id)
                when {
                    e.isDeleted -> if (isDup) skippedDeleted++ else addedDeleted++
                    e.type == VaultEntryType.WIFI -> if (isDup) skippedWifi++ else addedWifi++
                    e.type == VaultEntryType.SECURE_NOTE -> if (isDup) skippedNotes++ else addedNotes++
                    e.type == VaultEntryType.TOTP -> if (isDup) skippedTotp++ else addedTotp++
                    else -> {
                        if (isDup) skippedLogins++ else addedLogins++
                        if (e.totpSecret.isNotBlank()) {
                            if (isDup) skippedTotp++ else addedTotp++
                        }
                    }
                }
                if (!isDup) newEntries += e
            }

            val existingCardIds = current.walletCards.mapTo(mutableSetOf()) { it.id }
            val seenNewCardIds = mutableSetOf<String>()
            val newCards = mutableListOf<WalletBankCard>()
            var addedCards = 0; var skippedCards = 0
            restored.walletCards.forEach { c ->
                val isDup = c.id in existingCardIds || !seenNewCardIds.add(c.id)
                if (isDup) skippedCards++ else {
                    addedCards++
                    newCards += c
                }
            }

            // Passkeys: metadata only in backups; private key NEVER exported.
            // Mark restored passkeys metadata-only whenever the Keystore key is absent on this device.
            val existingPkIds = current.passkeys.mapTo(mutableSetOf()) { it.id }
            val existingCredIds = current.passkeys.mapTo(mutableSetOf()) { it.credentialIdB64Url }
            val seenNewPkIds = mutableSetOf<String>()
            val newPasskeys = mutableListOf<PasskeyRecord>()
            var addedPasskeys = 0; var skippedPasskeys = 0; var metadataOnlyPasskeys = 0
            restored.passkeys.forEach { pk ->
                val isDup = pk.id in existingPkIds ||
                    pk.credentialIdB64Url in existingCredIds ||
                    !seenNewPkIds.add(pk.id)
                if (isDup) {
                    skippedPasskeys++
                } else {
                    val hasLocalKey = pk.keystoreAlias.isNotBlank() && passkeyKeyExists(pk.keystoreAlias)
                    if (!hasLocalKey) metadataOnlyPasskeys++
                    newPasskeys += pk.copy(isBackupRestoredMetadataOnly = !hasLocalKey)
                    addedPasskeys++
                }
            }

            val merged = current.copy(
                entries = newEntries + current.entries,
                walletCards = newCards + current.walletCards,
                passkeys = newPasskeys + current.passkeys,
                updatedAt = System.currentTimeMillis()
            )
            val stats = VaultMergeResult(
                addedLogins = addedLogins,
                skippedLogins = skippedLogins,
                addedTotp = addedTotp,
                skippedTotp = skippedTotp,
                addedWifi = addedWifi,
                skippedWifi = skippedWifi,
                addedNotes = addedNotes,
                skippedNotes = skippedNotes,
                addedDeleted = addedDeleted,
                skippedDeleted = skippedDeleted,
                addedCards = addedCards,
                skippedCards = skippedCards,
                addedPasskeys = addedPasskeys,
                skippedPasskeys = skippedPasskeys,
                metadataOnlyPasskeys = metadataOnlyPasskeys
            )
            return merged to stats
        }

        fun encodeEnvelope(env: PortableCrypto.Envelope): String = JSONObject()
            .put("format", env.header.format)
            .put("version", env.header.version)
            .put("kdf", env.header.kdf)
            .put("iterations", env.header.iterations)
            .put("salt", env.header.saltB64)
            .put("keyIv", env.header.keyIvB64)
            .put("wrappedKey", env.header.wrappedKeyB64)
            .put("dataIv", env.header.dataIvB64)
            .put("ciphertext", env.ciphertextB64)
            .toString()

        fun decodeEnvelope(raw: String): PortableCrypto.Envelope {
            val obj = JSONObject(raw)
            return PortableCrypto.Envelope(
                header = PortableCrypto.EnvelopeHeader(
                    format = obj.getString("format"),
                    version = obj.getInt("version"),
                    kdf = obj.getString("kdf"),
                    iterations = obj.getInt("iterations"),
                    saltB64 = obj.getString("salt"),
                    keyIvB64 = obj.getString("keyIv"),
                    wrappedKeyB64 = obj.getString("wrappedKey"),
                    dataIvB64 = obj.getString("dataIv")
                ),
                ciphertextB64 = obj.getString("ciphertext")
            )
        }

        fun serializePayload(payload: PasswordVaultPayload): String {
            val entriesArr = JSONArray()
            payload.entries.forEach { e ->
                val histArr = JSONArray()
                e.passwordHistory.forEach { h ->
                    histArr.put(JSONObject().put("p", h.password).put("t", h.changedAt))
                }
                entriesArr.put(
                    JSONObject()
                        .put("id", e.id)
                        .put("type", e.type.name)
                        .put("title", e.title)
                        .put("category", e.category)
                        .put("url", e.url)
                        .put("username", e.username)
                        .put("email", e.email)
                        .put("password", e.password)
                        .put("totpSecret", e.totpSecret)
                        .put("totpDigits", e.totpDigits)
                        .put("totpPeriod", e.totpPeriod)
                        .put("totpAlgorithm", e.totpAlgorithm)
                        .put("wifiSsid", e.wifiSsid)
                        .put("wifiSecurity", e.wifiSecurity)
                        .put("notes", e.notes)
                        .put("isFavorite", e.isFavorite)
                        .put("history", histArr)
                        .put("createdAt", e.createdAt)
                        .put("updatedAt", e.updatedAt)
                        .put("deletedAt", e.deletedAt)
                )
            }
            val cardsArr = JSONArray()
            payload.walletCards.forEach { c ->
                cardsArr.put(
                    JSONObject()
                        .put("id", c.id)
                        .put("title", c.title)
                        .put("bank", c.bank)
                        .put("holder", c.holder)
                        .put("number", c.number)
                        .put("expiry", c.expiry)
                        .put("network", c.network)
                        .put("notes", c.notes)
                        .put("colorIndex", c.colorIndex)
                        .put("isFavorite", c.isFavorite)
                        .put("createdAt", c.createdAt)
                )
            }
            val passkeysArr = JSONArray()
            payload.passkeys.forEach { pk ->
                // Metadata + public key ONLY — never private keys.
                passkeysArr.put(
                    JSONObject()
                        .put("id", pk.id)
                        .put("credentialId", pk.credentialIdB64Url)
                        .put("rpId", pk.rpId)
                        .put("rpName", pk.rpName)
                        .put("userId", pk.userIdB64Url)
                        .put("userName", pk.userName)
                        .put("userDisplayName", pk.userDisplayName)
                        .put("publicKeySpki", pk.publicKeySpkiB64Url)
                        .put("alg", pk.algorithm)
                        .put("keystoreAlias", pk.keystoreAlias)
                        .put("origin", pk.origin)
                        .put("signCount", pk.signCount)
                        .put("deviceBound", pk.isDeviceBound)
                        .put("metadataOnly", pk.isBackupRestoredMetadataOnly)
                        .put("isFavorite", pk.isFavorite)
                        .put("notes", pk.notes)
                        .put("createdAt", pk.createdAt)
                        .put("lastUsedAt", pk.lastUsedAt)
                        .put("deletedAt", pk.deletedAt)
                )
            }
            return JSONObject()
                .put("entries", entriesArr)
                .put("walletCards", cardsArr)
                .put("passkeys", passkeysArr)
                .put("updatedAt", payload.updatedAt)
                .toString()
        }

        fun deserializePayload(json: String): PasswordVaultPayload {
            val obj = JSONObject(json)
            val entriesArr = obj.optJSONArray("entries") ?: JSONArray()
            val entries = buildList {
                for (i in 0 until entriesArr.length()) {
                    val e = entriesArr.getJSONObject(i)
                    val histArr = e.optJSONArray("history") ?: JSONArray()
                    val hist = buildList {
                        for (j in 0 until histArr.length()) {
                            val h = histArr.getJSONObject(j)
                            add(PasswordHistoryItem(h.getString("p"), h.getLong("t")))
                        }
                    }
                    add(
                        VaultEntry(
                            id = e.getString("id"),
                            type = runCatching { VaultEntryType.valueOf(e.optString("type", "LOGIN")) }
                                .getOrDefault(VaultEntryType.LOGIN),
                            title = e.getString("title"),
                            category = e.optString("category", LoginCategories.OTHER),
                            url = e.optString("url"),
                            username = e.optString("username"),
                            email = e.optString("email"),
                            password = e.optString("password"),
                            totpSecret = e.optString("totpSecret"),
                            totpDigits = e.optInt("totpDigits", 6),
                            totpPeriod = e.optInt("totpPeriod", 30),
                            totpAlgorithm = e.optString("totpAlgorithm", "SHA1"),
                            wifiSsid = e.optString("wifiSsid"),
                            wifiSecurity = e.optString("wifiSecurity", "WPA2/WPA3"),
                            notes = e.optString("notes"),
                            isFavorite = e.optBoolean("isFavorite", false),
                            passwordHistory = hist,
                            createdAt = e.optLong("createdAt"),
                            updatedAt = e.optLong("updatedAt"),
                            deletedAt = e.optLong("deletedAt", 0L)
                        )
                    )
                }
            }
            val cardsArr = obj.optJSONArray("walletCards") ?: JSONArray()
            val cards = buildList {
                for (i in 0 until cardsArr.length()) {
                    val c = cardsArr.getJSONObject(i)
                    add(
                        WalletBankCard(
                            id = c.getString("id"),
                            title = c.getString("title"),
                            bank = c.getString("bank"),
                            holder = c.getString("holder"),
                            number = c.optString("number"),
                            expiry = c.optString("expiry"),
                            network = c.optString("network", "RuPay"),
                            notes = c.optString("notes"),
                            colorIndex = c.optInt("colorIndex", 0),
                            isFavorite = c.optBoolean("isFavorite", false),
                            createdAt = c.optLong("createdAt")
                        )
                    )
                }
            }
            val passkeysArr = obj.optJSONArray("passkeys") ?: JSONArray()
            val passkeys = buildList {
                for (i in 0 until passkeysArr.length()) {
                    val p = passkeysArr.getJSONObject(i)
                    val rawAlias = p.optString("keystoreAlias")
                    val safeAlias = if (rawAlias.isEmpty() || PASSKEY_ALIAS_REGEX.matches(rawAlias)) rawAlias else ""
                    add(
                        PasskeyRecord(
                            id = p.getString("id"),
                            credentialIdB64Url = p.getString("credentialId"),
                            rpId = p.getString("rpId"),
                            rpName = p.optString("rpName"),
                            userIdB64Url = p.optString("userId"),
                            userName = p.optString("userName"),
                            userDisplayName = p.optString("userDisplayName"),
                            publicKeySpkiB64Url = p.optString("publicKeySpki"),
                            algorithm = p.optInt("alg", PasskeyRecord.COSE_ALG_ES256),
                            keystoreAlias = safeAlias,
                            origin = p.optString("origin"),
                            signCount = p.optLong("signCount", 0L),
                            isDeviceBound = p.optBoolean("deviceBound", true),
                            isBackupRestoredMetadataOnly = p.optBoolean("metadataOnly", false),
                            isFavorite = p.optBoolean("isFavorite", false),
                            notes = p.optString("notes"),
                            createdAt = p.optLong("createdAt"),
                            lastUsedAt = p.optLong("lastUsedAt", 0L),
                            deletedAt = p.optLong("deletedAt", 0L)
                        )
                    )
                }
            }
            return PasswordVaultPayload(
                entries = entries,
                walletCards = cards,
                passkeys = passkeys,
                updatedAt = obj.optLong("updatedAt")
            )
        }
    }
}
