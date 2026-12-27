package com.vaultx.app

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vaultx.app.data.DateFilter
import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.data.DocumentWithFiles
import com.vaultx.app.data.DuplicateMatch
import com.vaultx.app.data.FileRole
import com.vaultx.app.data.ImportFileSpec
import com.vaultx.app.data.OcrStatus
import com.vaultx.app.data.OrganizerSettings
import com.vaultx.app.data.ThemeMode
import com.vaultx.app.data.VaultRepository
import com.vaultx.app.ocr.ClassificationResult
import com.vaultx.app.ocr.DocumentClassifier
import com.vaultx.app.ocr.LayoutFeatures
import com.vaultx.app.ocr.PairCandidate
import com.vaultx.app.security.PinVerifyResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

private val messageIdCounter = AtomicLong(1L)

data class UiMessage(
    val id: Long = messageIdCounter.getAndIncrement(),
    val text: String,
    val isError: Boolean = false
)

data class StagedImportItem(
    val uri: Uri,
    val displayName: String,
    val mime: String,
    val duplicate: DuplicateMatch? = null,
    val skip: Boolean = false,
    val selectedCategory: String = DocumentCategories.PERSONAL,
    val selectedTitle: String = "",
    val note: String = "",
    val classification: ClassificationResult? = null,
    val ocrState: String = OcrStatus.NONE,
    val pairGroupId: String? = null,
    val assignedRole: String = FileRole.SINGLE
)

data class ImportSession(
    val items: List<StagedImportItem>,
    val inspecting: Boolean = false,
    val ocrRunning: Boolean = false,
    val ocrProgressDone: Int = 0,
    val ocrProgressTotal: Int = 0,
    val suggestedPairs: List<PairCandidate> = emptyList()
)

data class SearchFilterState(
    val query: String = "",
    val category: String? = null,
    val dateFilter: DateFilter = DateFilter.ALL
) {
    val hasActiveFilter: Boolean
        get() = query.isNotBlank() || category != null || dateFilter != DateFilter.ALL
}

data class OrganizerUiState(
    val ready: Boolean = false,
    val fatal: String? = null,
    val documents: List<DocumentWithFiles> = emptyList(),
    val recents: List<DocumentWithFiles> = emptyList(),
    val favorites: List<DocumentWithFiles> = emptyList(),
    val searchResults: List<DocumentWithFiles> = emptyList(),
    val searchFilter: SearchFilterState = SearchFilterState(),
    val totalBytes: Long = 0L,
    val encryptedFileCount: Int = 0,
    val totalFileCount: Int = 0,
    val busy: Boolean = false,
    val migrationRunning: Boolean = false,
    val migrationDone: Int = 0,
    val migrationTotal: Int = 0,
    val hasPin: Boolean = false,
    val appLockStorageUnavailable: Boolean = false,
    val isLocked: Boolean = false,
    val authBusy: Boolean = false,
    val authError: String? = null,
    val lockoutRemainingMs: Long = 0L,
    val message: UiMessage? = null,
    val importSession: ImportSession? = null,
    val settings: OrganizerSettings = OrganizerSettings()
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class VaultViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as VaultXApplication
    private val prefs = app.preferences
    private val pinManager = app.pinManager
    private val ocrEngine = app.ocrEngine
    private val mutationLock = Mutex()
    private val searchFilterFlow = MutableStateFlow(SearchFilterState())
    private val initialSettings = prefs.settings.value
    private val initialHasPin = pinManager.hasPin()
    private val initialAppLockBroken = initialSettings.appLockEnabled && !initialHasPin
    private val mutable = MutableStateFlow(
        OrganizerUiState(
            settings = initialSettings,
            hasPin = initialHasPin,
            appLockStorageUnavailable = initialAppLockBroken,
            isLocked = initialSettings.appLockEnabled,
            authError = if (initialAppLockBroken) {
                "App Lock authentication data is missing or unavailable. Verify with fingerprint or check device security."
            } else null,
            lockoutRemainingMs = pinManager.remainingLockoutMs()
        )
    )
    private var ocrJob: Job? = null
    val state = mutable.asStateFlow()

    var repository: VaultRepository? = null
        private set

    init {
        viewModelScope.launch {
            launch {
                prefs.settings.collect { s ->
                    mutable.update { it.copy(settings = s) }
                }
            }
            try {
                val repo = withContext(Dispatchers.IO) {
                    app.repository.also { it.tidy() }
                }
                repository = repo
                mutable.update { it.copy(ready = true) }
                launch {
                    repo.allDocuments.collect { list ->
                        mutable.update {
                            it.copy(
                                documents = list,
                                totalFileCount = list.sumOf { doc -> doc.files.size }
                            )
                        }
                    }
                }
                launch { repo.recents.collect { list -> mutable.update { it.copy(recents = list) } } }
                launch { repo.favorites.collect { list -> mutable.update { it.copy(favorites = list) } } }
                launch { repo.totalBytes.collect { bytes -> mutable.update { it.copy(totalBytes = bytes) } } }
                launch { repo.encryptedFileCount.collect { cnt -> mutable.update { it.copy(encryptedFileCount = cnt) } } }
                launch {
                    searchFilterFlow
                        .debounce(150L)
                        .distinctUntilChanged()
                        .flatMapLatest { filter ->
                            if (!filter.hasActiveFilter) {
                                flowOf(emptyList())
                            } else {
                                repo.searchDocuments(
                                    rawQuery = filter.query,
                                    category = filter.category,
                                    dateFilter = filter.dateFilter
                                )
                            }
                        }
                        .collect { results ->
                            mutable.update { it.copy(searchResults = results) }
                        }
                }
            } catch (e: Exception) {
                mutable.update { it.copy(fatal = e.message ?: "Unable to open your local document library.") }
            }
        }
    }

    // --- Theme & Organizer Preferences ---
    fun setThemeMode(mode: ThemeMode) = prefs.setThemeMode(mode)
    fun setOcrEnabled(enabled: Boolean) = prefs.setOcrEnabled(enabled)
    fun setFlagSecureEnabled(enabled: Boolean) = prefs.setFlagSecureEnabled(enabled)
    fun setAnimationsEnabled(enabled: Boolean) = prefs.setAnimationsEnabled(enabled)
    fun setSnowfallEnabled(enabled: Boolean) = prefs.setSnowfallEnabled(enabled)
    fun setBiometricEnabled(enabled: Boolean) = prefs.setBiometricEnabled(enabled)
    fun setWalletLockEnabled(enabled: Boolean) = prefs.setWalletLockEnabled(enabled)
    fun setPasswordsLockEnabled(enabled: Boolean) = prefs.setPasswordsLockEnabled(enabled)
    fun setLockTimeoutSeconds(seconds: Int) = prefs.setLockTimeoutSeconds(seconds)
    fun recordLocalBackup(fileName: String) = prefs.recordLocalBackup(fileName)

    fun verifyPinForSection(pin: String, onSuccess: () -> Unit, onError: (String) -> Unit) {
        if (state.value.authBusy) return
        viewModelScope.launch {
            mutable.update { it.copy(authBusy = true) }
            val result = withContext(Dispatchers.Default) {
                pinManager.verify(pin.toCharArray())
            }
            when (result) {
                is PinVerifyResult.Success -> {
                    mutable.update { it.copy(authBusy = false, authError = null, lockoutRemainingMs = 0L) }
                    onSuccess()
                }
                is PinVerifyResult.Invalid -> {
                    mutable.update { it.copy(authBusy = false, lockoutRemainingMs = result.lockoutMs) }
                    onError(
                        if (result.lockoutMs > 0L) "Too many attempts. Wait ${(result.lockoutMs / 1000L).coerceAtLeast(1L)}s."
                        else "Incorrect PIN. ${result.remainingBeforeLock} attempt(s) left."
                    )
                }
                is PinVerifyResult.LockedOut -> {
                    mutable.update { it.copy(authBusy = false, lockoutRemainingMs = result.remainingMs) }
                    onError("Locked out. Try again in ${((result.remainingMs + 999L) / 1000L).coerceAtLeast(1L)}s.")
                }
                is PinVerifyResult.StorageUnavailable -> {
                    mutable.update { it.copy(authBusy = false, appLockStorageUnavailable = true) }
                    onError("PIN storage is unavailable or corrupted. Unlock with fingerprint if enabled.")
                }
            }
        }
    }

    // --- Optional Privacy Mode (Atomic File Encryption Migration) ---
    fun setEncryptionMode(targetEncrypted: Boolean) {
        val repo = repository ?: return
        if (state.value.migrationRunning || state.value.busy) return
        viewModelScope.launch {
            mutable.update {
                it.copy(
                    migrationRunning = true,
                    migrationDone = 0,
                    migrationTotal = it.totalFileCount
                )
            }
            try {
                val result = mutationLock.withLock {
                    repo.migrateEncryption(targetEncrypted) { done, total ->
                        mutable.update { it.copy(migrationDone = done, migrationTotal = total) }
                    }
                }
                prefs.setEncryptionEnabled(targetEncrypted)
                if (targetEncrypted) prefs.setFlagSecureEnabled(true)
                val statusMsg = if (result.isComplete) {
                    if (targetEncrypted) "Privacy Mode enabled — files encrypted" else "Files switched to standard storage"
                } else {
                    val notes = buildList {
                        if (result.missingCount > 0) add("${result.missingCount} missing file(s)")
                        if (result.deleteFailedCount > 0) add("${result.deleteFailedCount} old copy cleanup pending")
                    }.joinToString(", ")
                    if (targetEncrypted) "Privacy Mode partially enabled ($notes)" else "Storage switched with warnings ($notes)"
                }
                mutable.update {
                    it.copy(
                        migrationRunning = false,
                        message = UiMessage(text = statusMsg, isError = !result.isComplete)
                    )
                }
            } catch (e: Exception) {
                mutable.update {
                    it.copy(
                        migrationRunning = false,
                        message = UiMessage(text = e.message ?: "Encryption migration failed.", isError = true)
                    )
                }
            }
        }
    }

    // --- Optional App Lock (PIN + Biometric + Throttling) ---
    fun clearAuthError() {
        mutable.update { it.copy(authError = null) }
    }

    fun setAuthError(message: String?) {
        mutable.update { it.copy(authError = message?.takeIf { text -> text.isNotBlank() }) }
    }

    fun refreshLockout() {
        val remaining = pinManager.remainingLockoutMs()
        mutable.update { current ->
            val clearError = shouldClearExpiredLockoutError(current.lockoutRemainingMs, remaining)
            current.copy(
                lockoutRemainingMs = remaining,
                authError = if (clearError) null else current.authError
            )
        }
    }

    fun enableAppLockWithPin(pin: String, onSuccess: () -> Unit, onError: (String) -> Unit) {
        viewModelScope.launch {
            mutable.update { it.copy(authBusy = true) }
            try {
                withContext(Dispatchers.Default) {
                    pinManager.setPin(pin.toCharArray())
                }
                prefs.setAppLockEnabled(true)
                prefs.setFlagSecureEnabled(true)
                mutable.update {
                    it.copy(
                        authBusy = false,
                        hasPin = true,
                        appLockStorageUnavailable = false,
                        isLocked = false,
                        authError = null,
                        lockoutRemainingMs = 0L,
                        message = UiMessage(text = "App lock enabled")
                    )
                }
                onSuccess()
            } catch (e: Exception) {
                mutable.update { it.copy(authBusy = false) }
                onError(e.message ?: "Could not set PIN.")
            }
        }
    }

    fun disableAppLockWithPin(currentPin: String, onSuccess: () -> Unit, onError: (String) -> Unit) {
        viewModelScope.launch {
            mutable.update { it.copy(authBusy = true) }
            val result = withContext(Dispatchers.Default) {
                pinManager.verify(currentPin.toCharArray())
            }
            when (result) {
                is PinVerifyResult.Success -> {
                    prefs.setAppLockEnabled(false)
                    mutable.update {
                        it.copy(
                            authBusy = false,
                            isLocked = false,
                            authError = null,
                            message = UiMessage(text = "App lock turned off")
                        )
                    }
                    onSuccess()
                }
                is PinVerifyResult.Invalid -> {
                    mutable.update { it.copy(authBusy = false, lockoutRemainingMs = result.lockoutMs) }
                    onError(
                        if (result.lockoutMs > 0L) "Too many attempts. Wait ${(result.lockoutMs / 1000L).coerceAtLeast(1L)}s."
                        else "Incorrect PIN."
                    )
                }
                is PinVerifyResult.LockedOut -> {
                    mutable.update { it.copy(authBusy = false, lockoutRemainingMs = result.remainingMs) }
                    onError("Locked out. Try again in ${((result.remainingMs + 999L) / 1000L).coerceAtLeast(1L)}s.")
                }
                is PinVerifyResult.StorageUnavailable -> {
                    mutable.update { it.copy(authBusy = false, appLockStorageUnavailable = true) }
                    onError("PIN storage is unavailable or corrupted.")
                }
            }
        }
    }

    fun changePin(currentPin: String, newPin: String, onSuccess: () -> Unit, onError: (String) -> Unit) {
        viewModelScope.launch {
            mutable.update { it.copy(authBusy = true) }
            try {
                val result = withContext(Dispatchers.Default) {
                    pinManager.changePin(currentPin.toCharArray(), newPin.toCharArray())
                }
                when (result) {
                    is PinVerifyResult.Success -> {
                        mutable.update {
                            it.copy(authBusy = false, message = UiMessage(text = "PIN updated"))
                        }
                        onSuccess()
                    }
                    is PinVerifyResult.Invalid -> {
                        mutable.update { it.copy(authBusy = false, lockoutRemainingMs = result.lockoutMs) }
                        onError(
                            if (result.lockoutMs > 0L) "Too many attempts. Wait ${(result.lockoutMs / 1000L).coerceAtLeast(1L)}s."
                            else "Current PIN is incorrect."
                        )
                    }
                    is PinVerifyResult.LockedOut -> {
                        mutable.update { it.copy(authBusy = false, lockoutRemainingMs = result.remainingMs) }
                        onError("Locked out. Try again in ${((result.remainingMs + 999L) / 1000L).coerceAtLeast(1L)}s.")
                    }
                    is PinVerifyResult.StorageUnavailable -> {
                        mutable.update { it.copy(authBusy = false, appLockStorageUnavailable = true) }
                        onError("PIN storage is unavailable or corrupted.")
                    }
                }
            } catch (e: Exception) {
                mutable.update { it.copy(authBusy = false) }
                onError(e.message ?: "Could not update PIN.")
            }
        }
    }

    fun unlockWithPin(pin: String, onSuccess: () -> Unit = {}) {
        if (state.value.authBusy) return
        viewModelScope.launch {
            mutable.update { it.copy(authBusy = true, authError = null) }
            val result = withContext(Dispatchers.Default) {
                pinManager.verify(pin.toCharArray())
            }
            try {
                when (result) {
                    is PinVerifyResult.Success -> {
                        try {
                            onSuccess()
                        } finally {
                            mutable.update {
                                it.copy(authBusy = false, isLocked = false, authError = null, lockoutRemainingMs = 0L)
                            }
                        }
                    }
                    is PinVerifyResult.Invalid -> mutable.update {
                        it.copy(
                            authBusy = false,
                            lockoutRemainingMs = result.lockoutMs,
                            authError = formatPinVerifyError(result)
                        )
                    }
                    is PinVerifyResult.LockedOut -> mutable.update {
                        it.copy(
                            authBusy = false,
                            lockoutRemainingMs = result.remainingMs,
                            authError = formatPinVerifyError(result)
                        )
                    }
                    is PinVerifyResult.StorageUnavailable -> mutable.update {
                        it.copy(
                            authBusy = false,
                            appLockStorageUnavailable = true,
                            authError = formatPinVerifyError(result)
                        )
                    }
                }
            } finally {
                mutable.update { if (it.authBusy) it.copy(authBusy = false) else it }
            }
        }
    }

    fun unlockWithBiometric() {
        mutable.update { it.copy(isLocked = false, authError = null, lockoutRemainingMs = 0L) }
    }

    fun lockNow() {
        if (!state.value.settings.appLockEnabled) return
        repository?.evictMemoryCaches()
        mutable.update {
            it.copy(
                isLocked = true,
                authError = null,
                lockoutRemainingMs = pinManager.remainingLockoutMs()
            )
        }
    }

    fun updateSearchQuery(query: String) {
        val next = searchFilterFlow.value.copy(query = query.take(60))
        searchFilterFlow.value = next
        mutable.update { it.copy(searchFilter = next) }
    }

    fun setSearchCategory(category: String?) {
        val current = searchFilterFlow.value
        val next = current.copy(category = if (current.category == category) null else category)
        searchFilterFlow.value = next
        mutable.update { it.copy(searchFilter = next) }
    }

    fun setSearchDateFilter(dateFilter: DateFilter) {
        val next = searchFilterFlow.value.copy(dateFilter = dateFilter)
        searchFilterFlow.value = next
        mutable.update { it.copy(searchFilter = next) }
    }

    fun clearSearchFilters() {
        val next = SearchFilterState()
        searchFilterFlow.value = next
        mutable.update { it.copy(searchFilter = next, searchResults = emptyList()) }
    }

    fun commitRecentSearch(query: String) {
        prefs.addRecentSearch(query)
    }

    fun removeRecentSearch(query: String) {
        prefs.removeRecentSearch(query)
    }

    fun clearRecentSearches() {
        prefs.clearRecentSearches()
    }

    fun setPreferGridView(preferGrid: Boolean) {
        prefs.setPreferGridView(preferGrid)
    }

    fun clearRecents() {
        val repo = repository ?: return
        viewModelScope.launch {
            repo.clearRecents()
            mutable.update { it.copy(message = UiMessage(text = "Recently opened cleared")) }
        }
    }

    fun showMessage(text: String, isError: Boolean = false) {
        mutable.update { it.copy(message = UiMessage(text = text, isError = isError)) }
    }

    fun dismissMessage(id: Long? = null) {
        mutable.update { current ->
            if (id == null || current.message?.id == id) current.copy(message = null) else current
        }
    }

    fun startImport(uris: List<Uri>, presetCategory: String? = null) {
        val repo = repository ?: return
        if (uris.isEmpty()) return
        ocrJob?.cancel()

        val defaultCategory = presetCategory?.takeIf { it in DocumentCategories.ALL }
            ?: DocumentCategories.PERSONAL

        val initialItems = uris.map { uri ->
            StagedImportItem(
                uri = uri,
                displayName = "Loading...",
                mime = "",
                selectedCategory = defaultCategory,
                ocrState = if (state.value.settings.ocrEnabled) OcrStatus.PENDING else OcrStatus.SKIPPED
            )
        }

        mutable.update {
            it.copy(
                importSession = ImportSession(
                    items = initialItems,
                    inspecting = true,
                    ocrRunning = state.value.settings.ocrEnabled,
                    ocrProgressDone = 0,
                    ocrProgressTotal = uris.size
                )
            )
        }

        ocrJob = viewModelScope.launch {
            val inspected = withContext(Dispatchers.IO) {
                uris.map { uri ->
                    val name = repo.resolveDisplayName(uri)
                    val mime = repo.inspectMime(uri)
                    val dup = if (mime.isNotEmpty()) repo.checkDuplicate(uri) else null
                    val cleanTitle = VaultRepository.documentTitle(name)
                    StagedImportItem(
                        uri = uri,
                        displayName = name,
                        mime = mime,
                        duplicate = dup,
                        skip = mime.isEmpty(),
                        selectedCategory = defaultCategory,
                        selectedTitle = cleanTitle,
                        ocrState = when {
                            mime.isEmpty() -> OcrStatus.FAILED
                            state.value.settings.ocrEnabled -> OcrStatus.PENDING
                            else -> OcrStatus.SKIPPED
                        }
                    )
                }
            }

            val runOcr = state.value.settings.ocrEnabled
            val analyzableIndices = inspected.indices.filter { inspected[it].mime.isNotEmpty() }

            mutable.update { current ->
                val session = current.importSession ?: return@update current
                current.copy(
                    importSession = session.copy(
                        items = inspected,
                        inspecting = false,
                        ocrRunning = runOcr && analyzableIndices.isNotEmpty(),
                        ocrProgressDone = 0,
                        ocrProgressTotal = analyzableIndices.size
                    )
                )
            }

            if (!runOcr || analyzableIndices.isEmpty()) return@launch

            val results = arrayOfNulls<ClassificationResult>(inspected.size)
            var done = 0

            for (idx in analyzableIndices) {
                coroutineContext.ensureActive()
                val item = state.value.importSession?.items?.getOrNull(idx) ?: break
                val classification = try {
                    val bitmap = withContext(Dispatchers.IO) {
                        repo.decodeBitmapForOcr(item.uri, maxWidth = 1400)
                    }
                    if (bitmap == null) {
                        null
                    } else {
                        try {
                            val ocrOutput = ocrEngine.recognizeBitmap(bitmap)
                            // Raw OCR text lives ONLY inside this local call and is discarded immediately.
                            DocumentClassifier.classify(
                                rawText = ocrOutput.text,
                                layout = LayoutFeatures(
                                    width = ocrOutput.width,
                                    height = ocrOutput.height,
                                    blockCount = ocrOutput.blockCount,
                                    lineCount = ocrOutput.lineCount,
                                    charCount = ocrOutput.text.count { !it.isWhitespace() }
                                )
                            )
                        } finally {
                            if (!bitmap.isRecycled) bitmap.recycle()
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    null
                }

                results[idx] = classification
                done++

                mutable.update { current ->
                    val session = current.importSession ?: return@update current
                    val updatedList = session.items.toMutableList()
                    if (idx in updatedList.indices) {
                        val existing = updatedList[idx]
                        val suggestedCat = classification?.suggestedCategory
                        val newCategory = when {
                            presetCategory != null -> existing.selectedCategory
                            suggestedCat != null -> suggestedCat
                            else -> existing.selectedCategory
                        }
                        val newTitle = when {
                            existing.selectedTitle.isBlank() && suggestedCat != null -> suggestedCat
                            suggestedCat != null && existing.selectedTitle.startsWith("IMG", ignoreCase = true) -> suggestedCat
                            suggestedCat != null && existing.selectedTitle.startsWith("PXL", ignoreCase = true) -> suggestedCat
                            suggestedCat != null && existing.selectedTitle.startsWith("Screenshot", ignoreCase = true) -> suggestedCat
                            suggestedCat != null && existing.selectedTitle.all { it.isDigit() || it == '_' || it == '-' } -> suggestedCat
                            else -> existing.selectedTitle
                        }
                        updatedList[idx] = existing.copy(
                            classification = classification,
                            selectedCategory = newCategory,
                            selectedTitle = newTitle,
                            ocrState = when {
                                classification == null -> OcrStatus.FAILED
                                classification.isLowQuality -> OcrStatus.FAILED
                                suggestedCat != null -> OcrStatus.SUGGESTED
                                else -> OcrStatus.FAILED
                            }
                        )
                    }
                    current.copy(
                        importSession = session.copy(
                            items = updatedList,
                            ocrProgressDone = done
                        )
                    )
                }
            }

            val pairCandidates = DocumentClassifier.detectFrontBackPairs(results.toList())
            mutable.update { current ->
                val session = current.importSession ?: return@update current
                current.copy(
                    importSession = session.copy(
                        ocrRunning = false,
                        suggestedPairs = pairCandidates
                    )
                )
            }
        }
    }

    fun skipOcrAndOrganizeManually() {
        ocrJob?.cancel()
        mutable.update { current ->
            val session = current.importSession ?: return@update current
            current.copy(
                importSession = session.copy(
                    ocrRunning = false,
                    items = session.items.map { item ->
                        if (item.ocrState == OcrStatus.PENDING) item.copy(ocrState = OcrStatus.SKIPPED) else item
                    }
                )
            )
        }
    }

    fun updateStagedItem(index: Int, transform: (StagedImportItem) -> StagedImportItem) {
        mutable.update { current ->
            val session = current.importSession ?: return@update current
            if (index !in session.items.indices) return@update current
            val updated = session.items.toMutableList()
            updated[index] = transform(updated[index])
            current.copy(importSession = session.copy(items = updated))
        }
    }

    fun applyPair(frontIndex: Int, backIndex: Int, category: String) {
        mutable.update { current ->
            val session = current.importSession ?: return@update current
            if (frontIndex !in session.items.indices || backIndex !in session.items.indices || frontIndex == backIndex) {
                return@update current
            }
            val groupId = UUID.randomUUID().toString()
            val updated = session.items.toMutableList()
            val title = category
            updated[frontIndex] = updated[frontIndex].copy(
                pairGroupId = groupId,
                assignedRole = FileRole.FRONT,
                selectedCategory = category,
                selectedTitle = title,
                skip = false
            )
            updated[backIndex] = updated[backIndex].copy(
                pairGroupId = groupId,
                assignedRole = FileRole.BACK,
                selectedCategory = category,
                selectedTitle = title,
                skip = false
            )
            val remainingPairs = session.suggestedPairs.filterNot {
                it.frontIndex == frontIndex || it.backIndex == frontIndex ||
                    it.frontIndex == backIndex || it.backIndex == backIndex
            }
            current.copy(
                importSession = session.copy(
                    items = updated,
                    suggestedPairs = remainingPairs
                )
            )
        }
    }

    fun dismissPairCandidate(pair: PairCandidate) {
        mutable.update { current ->
            val session = current.importSession ?: return@update current
            current.copy(
                importSession = session.copy(
                    suggestedPairs = session.suggestedPairs.filterNot {
                        it.frontIndex == pair.frontIndex && it.backIndex == pair.backIndex
                    }
                )
            )
        }
    }

    fun swapPairSides(groupId: String) {
        mutable.update { current ->
            val session = current.importSession ?: return@update current
            val updated = session.items.map { item ->
                if (item.pairGroupId == groupId) {
                    val swapped = if (item.assignedRole == FileRole.FRONT) FileRole.BACK else FileRole.FRONT
                    item.copy(assignedRole = swapped)
                } else item
            }
            current.copy(importSession = session.copy(items = updated))
        }
    }

    fun unpairGroup(groupId: String) {
        mutable.update { current ->
            val session = current.importSession ?: return@update current
            val updated = session.items.map { item ->
                if (item.pairGroupId == groupId) {
                    item.copy(pairGroupId = null, assignedRole = FileRole.SINGLE)
                } else item
            }
            current.copy(importSession = session.copy(items = updated))
        }
    }

    fun dismissImportSession() {
        ocrJob?.cancel()
        mutable.update { it.copy(importSession = null) }
    }

    fun confirmImport(onDone: (Int) -> Unit = {}) {
        val repo = repository ?: return
        val session = state.value.importSession ?: return
        if (state.value.busy) return
        ocrJob?.cancel()

        val activeItems = session.items.filter { !it.skip && it.mime.isNotEmpty() }
        if (activeItems.isEmpty()) {
            mutable.update {
                it.copy(
                    importSession = null,
                    message = UiMessage(text = "No supported files selected.", isError = true)
                )
            }
            return
        }

        // Group paired Front+Back items together; each unpaired item becomes its own document.
        val grouped = mutableListOf<List<StagedImportItem>>()
        val emittedGroups = mutableSetOf<String>()
        activeItems.forEach { item ->
            val gid = item.pairGroupId
            if (gid != null) {
                if (gid !in emittedGroups) {
                    emittedGroups += gid
                    grouped += activeItems.filter { it.pairGroupId == gid }
                        .sortedBy { if (it.assignedRole == FileRole.FRONT) 0 else 1 }
                }
            } else {
                grouped += listOf(item)
            }
        }

        viewModelScope.launch {
            mutable.update { it.copy(busy = true) }
            try {
                var savedCount = 0
                mutationLock.withLock {
                    grouped.forEach { docItems ->
                        val lead = docItems.first()
                        val specs = if (docItems.size == 2 && docItems.any { it.assignedRole == FileRole.FRONT } && docItems.any { it.assignedRole == FileRole.BACK }) {
                            docItems.mapIndexed { idx, it ->
                                ImportFileSpec(it.uri, if (idx == 0) FileRole.FRONT else FileRole.BACK, idx)
                            }
                        } else if (docItems.size == 1) {
                            listOf(ImportFileSpec(lead.uri, FileRole.SINGLE, 0))
                        } else {
                            docItems.mapIndexed { idx, it -> ImportFileSpec(it.uri, FileRole.PAGE, idx) }
                        }

                        val finalOcrStatus = when {
                            lead.classification?.suggestedCategory != null && lead.classification.suggestedCategory == lead.selectedCategory ->
                                OcrStatus.CONFIRMED
                            lead.ocrState == OcrStatus.SUGGESTED -> OcrStatus.SKIPPED
                            else -> lead.ocrState
                        }

                        repo.importDocument(
                            title = lead.selectedTitle.ifBlank { lead.selectedCategory },
                            category = lead.selectedCategory,
                            note = lead.note,
                            items = specs,
                            encrypt = state.value.settings.encryptionEnabled,
                            suggestedCategory = lead.classification?.suggestedCategory,
                            ocrStatus = finalOcrStatus
                        )
                        savedCount++
                    }
                }
                mutable.update {
                    it.copy(
                        busy = false,
                        importSession = null,
                        message = UiMessage(
                            text = if (savedCount == 1) "Saved 1 document" else "Saved $savedCount documents"
                        )
                    )
                }
                onDone(savedCount)
            } catch (e: Exception) {
                mutable.update {
                    it.copy(
                        busy = false,
                        message = UiMessage(text = e.message ?: "Import failed.", isError = true)
                    )
                }
            }
        }
    }

    fun addBackSide(documentId: String, uri: Uri) {
        val repo = repository ?: return
        if (state.value.busy) return
        viewModelScope.launch {
            mutable.update { it.copy(busy = true) }
            try {
                mutationLock.withLock {
                    repo.addFileToDocument(
                        documentId = documentId,
                        uri = uri,
                        role = FileRole.BACK,
                        encrypt = state.value.settings.encryptionEnabled
                    )
                }
                mutable.update { it.copy(busy = false, message = UiMessage(text = "Back side added")) }
            } catch (e: Exception) {
                mutable.update {
                    it.copy(busy = false, message = UiMessage(text = e.message ?: "Could not add image.", isError = true))
                }
            }
        }
    }

    fun addPage(documentId: String, uri: Uri) {
        val repo = repository ?: return
        if (state.value.busy) return
        viewModelScope.launch {
            mutable.update { it.copy(busy = true) }
            try {
                mutationLock.withLock {
                    repo.addFileToDocument(
                        documentId = documentId,
                        uri = uri,
                        role = FileRole.PAGE,
                        encrypt = state.value.settings.encryptionEnabled
                    )
                }
                mutable.update { it.copy(busy = false, message = UiMessage(text = "Page added")) }
            } catch (e: Exception) {
                mutable.update {
                    it.copy(busy = false, message = UiMessage(text = e.message ?: "Could not add file.", isError = true))
                }
            }
        }
    }

    fun markAccessed(documentId: String) {
        val repo = repository ?: return
        viewModelScope.launch { repo.touchAccessed(documentId) }
    }

    fun toggleFavorite(documentId: String) {
        val repo = repository ?: return
        viewModelScope.launch {
            try {
                val nowFav = mutationLock.withLock { repo.toggleFavorite(documentId) }
                mutable.update {
                    it.copy(
                        message = UiMessage(
                            text = if (nowFav) "Added to favorites" else "Removed from favorites"
                        )
                    )
                }
            } catch (e: Exception) {
                mutable.update {
                    it.copy(message = UiMessage(text = e.message ?: "Update failed.", isError = true))
                }
            }
        }
    }

    fun updateMeta(documentId: String, title: String, category: String, note: String, onDone: () -> Unit = {}) {
        val repo = repository ?: return
        if (state.value.busy) return
        viewModelScope.launch {
            mutable.update { it.copy(busy = true) }
            try {
                mutationLock.withLock {
                    repo.updateDocumentMeta(documentId, title, category, note)
                }
                mutable.update {
                    it.copy(busy = false, message = UiMessage(text = "Document updated"))
                }
                onDone()
            } catch (e: Exception) {
                mutable.update {
                    it.copy(busy = false, message = UiMessage(text = e.message ?: "Update failed.", isError = true))
                }
            }
        }
    }

    fun deleteDocument(documentId: String, onDone: () -> Unit = {}) {
        val repo = repository ?: return
        if (state.value.busy) return
        viewModelScope.launch {
            mutable.update { it.copy(busy = true) }
            try {
                mutationLock.withLock { repo.deleteDocument(documentId) }
                mutable.update {
                    it.copy(busy = false, message = UiMessage(text = "Document removed"))
                }
                onDone()
            } catch (e: Exception) {
                mutable.update {
                    it.copy(busy = false, message = UiMessage(text = e.message ?: "Delete failed.", isError = true))
                }
            }
        }
    }

    fun clearSharedCache() {
        val repo = repository ?: return
        viewModelScope.launch {
            repo.clearSharedCache()
            mutable.update { it.copy(message = UiMessage(text = "Temporary cache cleared")) }
        }
    }

    companion object {
        fun formatPinVerifyError(result: PinVerifyResult): String? = when (result) {
            is PinVerifyResult.Success -> null
            is PinVerifyResult.Invalid -> {
                if (result.lockoutMs > 0L) {
                    val secs = ((result.lockoutMs + 999L) / 1000L).coerceAtLeast(1L)
                    "Too many attempts. Wait ${secs}s."
                } else {
                    "Incorrect PIN. ${result.remainingBeforeLock} attempt(s) left."
                }
            }
            is PinVerifyResult.LockedOut -> {
                val secs = ((result.remainingMs + 999L) / 1000L).coerceAtLeast(1L)
                "Locked out. Try again in ${secs}s."
            }
            is PinVerifyResult.StorageUnavailable ->
                "PIN storage is unavailable or corrupted. Verify with fingerprint if enabled."
        }

        fun shouldClearExpiredLockoutError(previousRemainingMs: Long, nextRemainingMs: Long): Boolean =
            previousRemainingMs > 0L && nextRemainingMs == 0L
    }
}
