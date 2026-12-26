package com.vaultx.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vaultx.app.BiometricRequest
import com.vaultx.app.VaultViewModel
import com.vaultx.app.VaultXApplication
import com.vaultx.app.backup.BackupDialog
import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.passwords.PasswordsScreen
import com.vaultx.app.security.SecureClipboard
import com.vaultx.app.wallet.WalletScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import javax.crypto.Cipher

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultXApp(
    vm: VaultViewModel,
    canUseBiometric: () -> Boolean = { false },
    onRequestBiometric: (
        request: BiometricRequest,
        onSuccess: (Cipher?) -> Unit,
        onError: (String?) -> Unit
    ) -> Unit = { _, _, _ -> }
) {
    val context = LocalContext.current
    val app = context.applicationContext as VaultXApplication
    val pwRepo = app.passwordVault
    val driveManager = app.driveBackupManager
    val authSession = app.authSession
    val scope = rememberCoroutineScope()

    val state by vm.state.collectAsStateWithLifecycle()
    val authSessionState by authSession.state.collectAsStateWithLifecycle()
    val pwUnlocked by pwRepo.unlocked.collectAsStateWithLifecycle()
    val pwHasVault by pwRepo.hasVault.collectAsStateWithLifecycle()
    val pwPayload by pwRepo.payload.collectAsStateWithLifecycle()
    var pwBiometricEnabled by remember(pwUnlocked) { mutableStateOf(pwRepo.hasBiometricKey()) }

    VaultXTheme(themeMode = state.settings.themeMode) {
        val colors = VXColors
        val repo = vm.repository

        if (state.fatal != null) {
            Box(Modifier.fillMaxSize().background(colors.background).padding(28.dp), contentAlignment = Alignment.Center) {
                Text(state.fatal ?: "Unable to open your document library.", color = colors.dangerRed, style = MaterialTheme.typography.bodyLarge)
            }
            return@VaultXTheme
        }

        if (!state.ready || repo == null) {
            Box(Modifier.fillMaxSize().background(colors.background), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = colors.accentBlue)
            }
            return@VaultXTheme
        }

        var suppressLock by rememberSaveable { mutableStateOf(false) }

        val lockEverything = {
            authSession.invalidate()
            pwRepo.lock()
            repo.evictMemoryCaches()
            scope.launch { repo.clearSharedCache() }
            SecureClipboard.clearNowIfOurs(context)
            if (state.settings.appLockEnabled) vm.lockNow()
        }

        // Single helper: attaches hardware-bound CryptoObject directly when vault bio key is enrolled
        // so ONE single fingerprint touch unlocks App Lock, shared session, AND passwords.vaultx!
        val runUnifiedBiometric: (
            title: String,
            subtitle: String,
            negativeText: String,
            onDone: () -> Unit,
            onErr: (String?) -> Unit
        ) -> Unit = { title, subtitle, negativeText, onDone, onErr ->
            suppressLock = true
            val cipherAttempt = if (!pwUnlocked && pwRepo.hasBiometricKey()) {
                pwRepo.prepareBiometricUnlockCipher()
            } else null

            val attachCipher = cipherAttempt?.getOrNull()
            if (cipherAttempt != null && cipherAttempt.isFailure) {
                // Invalidated biometric enrollment: fall back cleanly to UI biometric + master password recovery
                pwBiometricEnabled = false
                vm.showMessage(
                    cipherAttempt.exceptionOrNull()?.message
                        ?: "Fingerprints changed. Unlock Passwords once with your master password to re-bind.",
                    isError = true
                )
            }

            onRequestBiometric(
                BiometricRequest(
                    title = title,
                    subtitle = subtitle,
                    negativeButtonText = negativeText,
                    cipher = attachCipher
                ),
                { authedCipher ->
                    suppressLock = false
                    authSession.markAuthenticated(com.vaultx.app.security.AuthMethod.BIOMETRIC)
                    if (authedCipher != null && !pwUnlocked) {
                        scope.launch {
                            pwRepo.unlockWithBiometricCipher(authedCipher)
                            onDone()
                        }
                    } else {
                        onDone()
                    }
                },
                { err ->
                    suppressLock = false
                    onErr(err)
                }
            )
        }

        LockOnBackground(
            enabled = state.settings.appLockEnabled ||
                pwUnlocked ||
                authSessionState.isAuthenticated,
            timeoutSeconds = state.settings.lockTimeoutSeconds,
            suppressLock = suppressLock,
            onClearSuppress = { suppressLock = false },
            onBackgrounded = { wasSuppressed -> authSession.onAppBackgrounded(suppressed = wasSuppressed) },
            onResumed = { timeoutSecs ->
                if (authSession.onAppResumed(timeoutSecs)) {
                    pwRepo.lock()
                    repo.evictMemoryCaches()
                    scope.launch { repo.clearSharedCache() }
                    SecureClipboard.clearNowIfOurs(context)
                    if (state.settings.appLockEnabled) vm.lockNow()
                }
            }
        )

        if (state.isLocked && state.settings.appLockEnabled && !authSessionState.isAuthenticated) {
            val bioAvailable = state.settings.biometricEnabled && canUseBiometric()
            AppLockScreen(
                authBusy = state.authBusy,
                authError = state.authError,
                lockoutRemainingMs = state.lockoutRemainingMs,
                biometricAvailable = bioAvailable,
                onRefreshLockout = vm::refreshLockout,
                onClearError = vm::clearAuthError,
                onUnlockWithPin = { pin ->
                    vm.unlockWithPin(pin) {
                        authSession.markAuthenticated(com.vaultx.app.security.AuthMethod.PIN)
                    }
                },
                onRequestBiometric = {
                    vm.clearAuthError()
                    runUnifiedBiometric(
                        "Unlock VAULTX",
                        if (pwRepo.hasBiometricKey()) "One fingerprint unlocks VAULTX, Wallet, and Passwords"
                        else "Verify your fingerprint to open VAULTX",
                        "Use PIN",
                        { vm.unlockWithBiometric() },
                        { err -> if (err != null) vm.setAuthError(err) }
                    )
                }
            )
            return@VaultXTheme
        }

        // Consistent 4-tab native bottom navigation: Home | Wallet | Passwords | Documents
        val navTabs = remember {
            listOf(
                VaultNavTab("Home", Icons.Rounded.Home),
                VaultNavTab("Wallet", Icons.Rounded.CreditCard),
                VaultNavTab("Passwords", Icons.Rounded.Key),
                VaultNavTab("Documents", Icons.Rounded.Folder)
            )
        }

        var tab by rememberSaveable { mutableIntStateOf(0) }
        var docsSubTab by rememberSaveable { mutableIntStateOf(0) }
        var selectedCategory by rememberSaveable { mutableStateOf<String?>(null) }
        var showSearch by rememberSaveable { mutableStateOf(false) }
        var showSettings by rememberSaveable { mutableStateOf(false) }
        var showBackup by rememberSaveable { mutableStateOf(false) }
        var favoritesCategoryFilter by rememberSaveable { mutableStateOf<String?>(null) }
        var openDocumentId by rememberSaveable { mutableStateOf<String?>(null) }
        var showImportSheet by rememberSaveable { mutableStateOf(false) }
        var pendingPresetCategory by rememberSaveable { mutableStateOf<String?>(null) }
        var celebrationTriggerId by remember { mutableStateOf(0L) }
        var prevDocCount by remember { mutableIntStateOf(-1) }
        val systemMotion = rememberSystemMotionState()
        val tabStateHolder = rememberSaveableStateHolder()
        var homeEntrancePlayed by rememberSaveable { mutableStateOf(false) }
        val allowDecorative = MotionPolicy.shouldRunDecorativeEffects(
            effectsEnabled = state.settings.animationsEnabled,
            batterySaverActive = systemMotion.batterySaverActive,
            reduceMotion = systemMotion.reduceMotion
        )
        val allowSnowfall = MotionPolicy.shouldRunSnowfall(
            effectsEnabled = state.settings.animationsEnabled,
            snowfallEnabled = state.settings.snowfallEnabled,
            batterySaverActive = systemMotion.batterySaverActive,
            reduceMotion = systemMotion.reduceMotion
        )
        val triggerCelebration = {
            if (allowDecorative) {
                celebrationTriggerId = System.nanoTime().coerceAtLeast(1L)
            }
        }
        // Celebrate once when user imports their very first document
        LaunchedEffect(state.documents.size) {
            if (prevDocCount == 0 && state.documents.isNotEmpty()) {
                triggerCelebration()
            }
            prevDocCount = state.documents.size
        }

        val isGrid = state.settings.preferGridView
        val toggleViewMode = { vm.setPreferGridView(!isGrid) }

        BackHandler(enabled = selectedCategory != null) { selectedCategory = null }
        BackHandler(enabled = selectedCategory == null && tab != 0) { tab = 0 }

        val snackbarHostState = remember { SnackbarHostState() }
        LaunchedEffect(state.message?.id) {
            val msg = state.message ?: return@LaunchedEffect
            try {
                snackbarHostState.showSnackbar(msg.text, duration = SnackbarDuration.Short)
            } finally {
                vm.dismissMessage(msg.id)
            }
        }

        val galleryPicker = rememberLauncherForActivityResult(
            ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
        ) { uris ->
            suppressLock = false
            if (uris.isNotEmpty()) vm.startImport(uris, presetCategory = pendingPresetCategory)
            pendingPresetCategory = null
        }

        val filePicker = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenMultipleDocuments()
        ) { uris ->
            suppressLock = false
            if (uris.isNotEmpty()) vm.startImport(uris, presetCategory = pendingPresetCategory)
            pendingPresetCategory = null
        }

        val launchGallery = { preset: String? ->
            pendingPresetCategory = preset
            showImportSheet = false
            suppressLock = true
            galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }

        val launchFiles = { preset: String? ->
            pendingPresetCategory = preset
            showImportSheet = false
            suppressLock = true
            filePicker.launch(arrayOf("application/pdf", "image/jpeg", "image/png", "image/webp"))
        }

        val openDocument = { id: String ->
            vm.markAccessed(id)
            openDocumentId = id
        }

        CompositionLocalProvider(LocalSystemMotionState provides systemMotion) {
        GlassAmbientBackdrop {
        Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = {
                SnackbarHost(snackbarHostState) { data ->
                    val isError = state.message?.isError == true
                    Snackbar(
                        containerColor = if (isError) MaterialTheme.colorScheme.errorContainer else colors.surface,
                        contentColor = if (isError) MaterialTheme.colorScheme.onErrorContainer else colors.textPrimary,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (isError) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = if (isError) MaterialTheme.colorScheme.error else colors.accentMint,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = data.visuals.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isError) MaterialTheme.colorScheme.onErrorContainer else colors.textPrimary
                            )
                        }
                    }
                }
            },
            bottomBar = {
                VaultBottomBar(
                    tabs = navTabs,
                    selectedIndex = tab,
                    onSelect = { next ->
                        tab = next
                        selectedCategory = null
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (state.busy || state.migrationRunning) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = colors.accentBlue,
                        trackColor = colors.surface
                    )
                }

                val routeKey = selectedCategory?.let { "cat:$it" } ?: "tab_$tab"
                fun routeOrder(key: String): Int = when {
                    key.startsWith("tab_") -> key.removePrefix("tab_").toIntOrNull() ?: 0
                    else -> 100 // Category drills forward from Documents tab
                }
                AnimatedContent(
                    targetState = routeKey,
                    modifier = Modifier.fillMaxSize(),
                    contentKey = { it },
                    transitionSpec = {
                        val forward = VaultXMotionSpecs.navigationDirection(
                            fromIndex = routeOrder(initialState),
                            toIndex = routeOrder(targetState)
                        ) >= 0
                        VaultXMotionSpecs.routeTransition(
                            forward = forward,
                            reduceMotion = systemMotion.reduceMotion
                        )
                    },
                    label = "MainNavigation"
                ) { key ->
                    tabStateHolder.SaveableStateProvider(key) {
                    when {
                        key.startsWith("cat:") -> {
                            val cat = key.removePrefix("cat:")
                            val catDocs = remember(state.documents, cat) {
                                state.documents.filter { it.document.category == cat }
                            }
                            CategoryScreen(
                                category = cat,
                                items = catDocs,
                                isGrid = isGrid,
                                repository = repo,
                                onToggleViewMode = toggleViewMode,
                                onBack = { selectedCategory = null },
                                onOpenDocument = openDocument,
                                onToggleFavorite = vm::toggleFavorite,
                                onPickGallery = { launchGallery(cat) },
                                onPickFiles = { launchFiles(cat) }
                            )
                        }
                        key == "tab_0" -> {
                            val playHomeEntrance = !homeEntrancePlayed
                            LaunchedEffect(Unit) {
                                if (!homeEntrancePlayed) {
                                    homeEntrancePlayed = true
                                }
                            }
                            HomeScreen(
                                allDocuments = state.documents,
                                recents = state.recents.take(10),
                                favorites = state.favorites,
                                passwordCount = pwPayload.entries.count { !it.isDeleted },
                                walletCardCount = pwPayload.walletCards.size,
                                totalBytes = state.totalBytes,
                                encryptionEnabled = state.settings.encryptionEnabled,
                                appLockEnabled = state.settings.appLockEnabled && state.hasPin,
                                repository = repo,
                                onOpenSearch = { showSearch = true },
                                onOpenSettings = { showSettings = true },
                                onOpenImport = { showImportSheet = true },
                                onOpenWallet = { tab = 1 },
                                onOpenPasswords = { tab = 2 },
                                onOpenDocsCategories = { tab = 3; docsSubTab = 0 },
                                onSeeAllRecents = { tab = 3; docsSubTab = 2 },
                                onSeeAllFavorites = { tab = 3; docsSubTab = 1 },
                                onOpenDocument = openDocument,
                                onOpenCategory = { selectedCategory = it },
                                onPickGallery = { launchGallery(null) },
                                onPickFiles = { launchFiles(null) },
                                playEntrance = playHomeEntrance
                            )
                        }
                        key == "tab_1" -> {
                            val bioOk = canUseBiometric() && state.settings.biometricEnabled
                            val sessionOk = authSessionState.isAuthenticated
                            if (state.settings.walletLockEnabled && !sessionOk) {
                                SectionLockOverlay(
                                    title = "Wallet Locked",
                                    subtitle = "Verify once with fingerprint or PIN to unlock your session.",
                                    biometricAvailable = bioOk,
                                    hasPinFallback = state.hasPin,
                                    authBusy = state.authBusy,
                                    lockoutRemainingMs = state.lockoutRemainingMs,
                                    onRequestBiometric = { onErr ->
                                        runUnifiedBiometric(
                                            "Unlock Card Wallet",
                                            "Authenticate once for Wallet & Passwords",
                                            if (state.hasPin) "Use PIN" else "Cancel",
                                            { vm.unlockWithBiometric() },
                                            onErr
                                        )
                                    },
                                    onVerifyPin = { pin, onErr ->
                                        vm.verifyPinForSection(
                                            pin,
                                            {
                                                authSession.markAuthenticated(com.vaultx.app.security.AuthMethod.PIN)
                                                vm.unlockWithBiometric()
                                            },
                                            onErr
                                        )
                                    },
                                    onCancel = { tab = 0 }
                                )
                            } else {
                                WalletScreen(
                                    cards = pwPayload.walletCards,
                                    vaultUnlocked = pwUnlocked,
                                    // Avoid duplicate prompt when session is already freshly authenticated!
                                    requireAuthForSensitive = state.settings.walletLockEnabled && bioOk && !sessionOk,
                                    onAuthenticateSensitive = { reason, onOk ->
                                        runUnifiedBiometric(reason, "Confirm your fingerprint to continue", "Cancel", onOk) { err ->
                                            err?.let { vm.showMessage(it, isError = true) }
                                        }
                                    },
                                    onUnlockVault = { tab = 2 },
                                    onSaveCard = { card, onDone ->
                                        scope.launch {
                                            try {
                                                pwRepo.saveCard(card)
                                                onDone(true)
                                                vm.showMessage("Card saved encrypted", false)
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                onDone(false)
                                                vm.showMessage(
                                                    e.message?.takeIf { it.isNotBlank() }?.let { "Could not save card: $it" }
                                                        ?: "Could not save card. Please try again.",
                                                    isError = true
                                                )
                                            }
                                        }
                                    },
                                    onDeleteCard = { id ->
                                        scope.launch {
                                            try {
                                                pwRepo.deleteCard(id)
                                                vm.showMessage("Card removed", false)
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                vm.showMessage(
                                                    e.message?.takeIf { it.isNotBlank() }?.let { "Could not remove card: $it" }
                                                        ?: "Could not remove card. Please try again.",
                                                    isError = true
                                                )
                                            }
                                        }
                                    },
                                    onToggleFavorite = { id ->
                                        scope.launch {
                                            try {
                                                pwRepo.toggleCardFavorite(id)
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                vm.showMessage(
                                                    e.message?.takeIf { it.isNotBlank() }?.let { "Could not update card: $it" }
                                                        ?: "Could not update card. Please try again.",
                                                    isError = true
                                                )
                                            }
                                        }
                                    },
                                    onCopied = { msg -> vm.showMessage(msg, false) },
                                    flagSecureEnabled = state.settings.flagSecureEnabled
                                )
                            }
                        }
                        key == "tab_2" -> {
                            val bioOk = canUseBiometric() && state.settings.biometricEnabled
                            val sessionOk = authSessionState.isAuthenticated
                            if (state.settings.passwordsLockEnabled && !sessionOk) {
                                SectionLockOverlay(
                                    title = "Passwords Locked",
                                    subtitle = "Verify once with fingerprint or PIN to unlock your session.",
                                    biometricAvailable = bioOk,
                                    hasPinFallback = state.hasPin,
                                    authBusy = state.authBusy,
                                    lockoutRemainingMs = state.lockoutRemainingMs,
                                    onRequestBiometric = { onErr ->
                                        runUnifiedBiometric(
                                            "Unlock Passwords",
                                            if (pwRepo.hasBiometricKey()) "One fingerprint unlocks your encrypted vault"
                                            else "Authenticate once for Passwords & Wallet",
                                            if (state.hasPin) "Use PIN" else "Cancel",
                                            { vm.unlockWithBiometric() },
                                            onErr
                                        )
                                    },
                                    onVerifyPin = { pin, onErr ->
                                        vm.verifyPinForSection(
                                            pin,
                                            {
                                                authSession.markAuthenticated(com.vaultx.app.security.AuthMethod.PIN)
                                                vm.unlockWithBiometric()
                                            },
                                            onErr
                                        )
                                    },
                                    onCancel = { tab = 0 }
                                )
                            } else {
                                PasswordsScreen(
                                    repo = pwRepo,
                                    hasVault = pwHasVault,
                                    unlocked = pwUnlocked,
                                    payload = pwPayload,
                                    canUseBiometric = canUseBiometric(),
                                    flagSecureEnabled = state.settings.flagSecureEnabled,
                                    // Avoid duplicate prompt when user just authenticated the session!
                                    requireAuthForSensitive = state.settings.passwordsLockEnabled && bioOk && !sessionOk,
                                    onAuthenticateSensitive = { reason, onOk ->
                                        runUnifiedBiometric(reason, "Confirm your fingerprint to continue", "Cancel", onOk) { err ->
                                            err?.let { vm.showMessage(it, isError = true) }
                                        }
                                    },
                                    onRequestBiometricUnlock = { cipher, onOk, onErr ->
                                        suppressLock = true
                                        onRequestBiometric(
                                            BiometricRequest(
                                                title = "Unlock Password Vault",
                                                subtitle = "Verify fingerprint to decrypt your vault key",
                                                negativeButtonText = "Use Master Password",
                                                cipher = cipher
                                            ),
                                            { authed ->
                                                suppressLock = false
                                                authSession.markAuthenticated(com.vaultx.app.security.AuthMethod.BIOMETRIC)
                                                onOk(authed)
                                            },
                                            { err -> suppressLock = false; onErr(err) }
                                        )
                                    },
                                    onBeforeExternalIntent = { suppressLock = true },
                                    onShowMessage = { msg, err -> vm.showMessage(msg, err) },
                                    onVaultUnlocked = {
                                        authSession.markAuthenticated(com.vaultx.app.security.AuthMethod.MASTER_PASSWORD)
                                    }
                                )
                            }
                        }
                        else -> Column(modifier = Modifier.fillMaxSize()) {
                            VaultLargeHeader(
                                title = "Documents",
                                trailing = {
                                    IconButton(onClick = { showImportSheet = true }) {
                                        Icon(Icons.Rounded.Add, contentDescription = "Import document", tint = colors.accentBlue, modifier = Modifier.size(28.dp))
                                    }
                                }
                            )
                            VaultSearchButton(
                                placeholder = "Search documents",
                                onClick = { showSearch = true },
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                            VaultSegmentedControl(
                                options = listOf("Categories", "Favorites", "Recents"),
                                selectedIndex = docsSubTab,
                                onSelect = { docsSubTab = it },
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                            )
                            val categoryPairs = remember { DocumentCategories.ALL.chunked(2) }
                            val categoryCounts = remember(state.documents) {
                                state.documents.groupingBy { it.document.category }.eachCount()
                            }
                            AnimatedContent(
                                targetState = docsSubTab,
                                modifier = Modifier.fillMaxSize(),
                                contentKey = { it },
                                transitionSpec = {
                                    VaultXMotionSpecs.subTabTransition(
                                        forward = targetState >= initialState,
                                        reduceMotion = systemMotion.reduceMotion
                                    )
                                },
                                label = "DocumentsSubTab"
                            ) { subTab ->
                                when (subTab) {
                                    0 -> LazyColumn(
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 32.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        items(
                                            items = categoryPairs,
                                            key = { pair -> pair.joinToString("_") },
                                            contentType = { "category_pair" }
                                        ) { pair ->
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                                pair.forEach { cat ->
                                                    CategoryTile(cat, categoryCounts[cat] ?: 0, { selectedCategory = cat }, Modifier.weight(1f))
                                                }
                                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                    1 -> {
                                        val favDocs = remember(state.favorites, favoritesCategoryFilter) {
                                            if (favoritesCategoryFilter == null) state.favorites
                                            else state.favorites.filter { it.document.category == favoritesCategoryFilter }
                                        }
                                        val favCats = remember(state.favorites) {
                                            state.favorites.map { it.document.category }.distinct()
                                        }
                                        Column(modifier = Modifier.fillMaxSize()) {
                                            if (favCats.size > 1) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .horizontalScroll(rememberScrollState())
                                                        .padding(horizontal = 16.dp, vertical = 4.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    FilterChip(favoritesCategoryFilter == null, { favoritesCategoryFilter = null }, { Text("All") })
                                                    favCats.forEach { cat ->
                                                        FilterChip(
                                                            selected = favoritesCategoryFilter == cat,
                                                            onClick = { favoritesCategoryFilter = if (favoritesCategoryFilter == cat) null else cat },
                                                            label = { Text(DocumentCategories.displayLabel(cat)) }
                                                        )
                                                    }
                                                }
                                            }
                                            DocumentCollectionList(
                                                items = favDocs,
                                                repository = repo,
                                                isGrid = isGrid,
                                                emptyContent = {
                                                    EmptyOrganizerCard(
                                                        title = "No favorites yet",
                                                        subtitle = "Star Aadhaar, PAN Card, or your most-used IDs so they stay pinned right here.",
                                                        onPickGallery = { launchGallery(null) },
                                                        onPickFiles = { launchFiles(null) }
                                                    )
                                                },
                                                onOpenDocument = openDocument,
                                                onToggleFavorite = vm::toggleFavorite
                                            )
                                        }
                                    }
                                    else -> RecentsScreen(
                                        items = state.recents,
                                        repository = repo,
                                        isGrid = isGrid,
                                        onToggleViewMode = toggleViewMode,
                                        onBack = { docsSubTab = 0 },
                                        onOpenDocument = openDocument,
                                        onToggleFavorite = vm::toggleFavorite,
                                        onClearRecents = vm::clearRecents,
                                        onPickGallery = { launchGallery(null) },
                                        onPickFiles = { launchFiles(null) },
                                        flagSecureEnabled = state.settings.flagSecureEnabled
                                    )
                                }
                            }
                        }
                    }
                    } // SaveableStateProvider
                }
            }
        }

        if (showSearch) {
            SearchDialog(
                filter = state.searchFilter,
                results = state.searchResults,
                recentSearches = state.settings.recentSearches,
                isGrid = isGrid,
                repository = repo,
                flagSecureEnabled = state.settings.flagSecureEnabled,
                onQueryChange = vm::updateSearchQuery,
                onCategorySelect = vm::setSearchCategory,
                onDateFilterSelect = vm::setSearchDateFilter,
                onClearFilters = vm::clearSearchFilters,
                onCommitRecent = vm::commitRecentSearch,
                onRemoveRecent = vm::removeRecentSearch,
                onClearRecents = vm::clearRecentSearches,
                onToggleViewMode = toggleViewMode,
                onOpenDocument = { id -> showSearch = false; openDocument(id) },
                onToggleFavorite = vm::toggleFavorite,
                onDismiss = { showSearch = false }
            )
        }

        if (showSettings) {
            SettingsDialog(
                state = state,
                canUseBiometric = canUseBiometric(),
                pwUnlocked = pwUnlocked,
                pwBiometricEnabled = pwBiometricEnabled,
                flagSecureEnabled = state.settings.flagSecureEnabled,
                onTogglePwBiometric = { enabled ->
                    if (enabled) {
                        val encCipher = pwRepo.prepareBiometricEnableCipher()
                        if (encCipher == null) {
                            vm.showMessage("Biometric Keystore key unavailable on this device.", isError = true)
                        } else {
                            suppressLock = true
                            onRequestBiometric(
                                BiometricRequest(
                                    title = "Enable Vault Fingerprint Unlock",
                                    subtitle = "Bind your encrypted vault key to your fingerprint",
                                    negativeButtonText = "Cancel",
                                    cipher = encCipher
                                ),
                                { authedCipher ->
                                    suppressLock = false
                                    val ok = authedCipher != null && pwRepo.finalizeBiometricEnable(authedCipher)
                                    pwBiometricEnabled = ok
                                    vm.showMessage(
                                        if (ok) "Fingerprint unlock enabled (${pwRepo.biometricKeySecurityLevel().label})"
                                        else "Unable to bind fingerprint key",
                                        isError = !ok
                                    )
                                },
                                { err ->
                                    suppressLock = false
                                    err?.let { vm.showMessage(it, isError = true) }
                                }
                            )
                        }
                    } else {
                        pwRepo.disableBiometricUnlock()
                        pwBiometricEnabled = false
                        vm.showMessage("Fingerprint unlock disabled for Password Vault", false)
                    }
                },
                onSelectTheme = vm::setThemeMode,
                onSetGridView = vm::setPreferGridView,
                onSetOcrEnabled = vm::setOcrEnabled,
                onSetAnimationsEnabled = vm::setAnimationsEnabled,
                onSetSnowfallEnabled = vm::setSnowfallEnabled,
                onSetEncryptionMode = vm::setEncryptionMode,
                onSetBiometricEnabled = vm::setBiometricEnabled,
                onSetWalletLockEnabled = vm::setWalletLockEnabled,
                onSetPasswordsLockEnabled = vm::setPasswordsLockEnabled,
                onSetLockTimeoutSeconds = vm::setLockTimeoutSeconds,
                onSetFlagSecure = vm::setFlagSecureEnabled,
                onEnableLockWithPin = vm::enableAppLockWithPin,
                onDisableLockWithPin = vm::disableAppLockWithPin,
                onChangePin = vm::changePin,
                onLockNow = {
                    lockEverything()
                },
                onClearCache = vm::clearSharedCache,
                onOpenBackup = { showSettings = false; showBackup = true },
                onDismiss = { showSettings = false }
            )
        }

        if (showBackup) {
            BackupDialog(
                docRepo = repo,
                pwRepo = pwRepo,
                backupManager = driveManager,
                documentCount = state.documents.size,
                documentFileCount = state.totalFileCount,
                currentPreferences = com.vaultx.app.backup.BackupPreferences(
                    themeMode = state.settings.themeMode.name,
                    preferGridView = state.settings.preferGridView,
                    ocrEnabled = state.settings.ocrEnabled,
                    lockTimeoutSeconds = state.settings.lockTimeoutSeconds
                ),
                onApplyRestoredPreferences = { bp ->
                    vm.setThemeMode(com.vaultx.app.data.ThemeMode.fromName(bp.themeMode))
                    vm.setPreferGridView(bp.preferGridView)
                    vm.setOcrEnabled(bp.ocrEnabled)
                    // Never allow a restored backup to silently lengthen/weaken auto-lock timeout.
                    val mergedTimeout = com.vaultx.app.data.SecurityTimeout.mergeRestoredTimeoutSeconds(
                        currentSeconds = state.settings.lockTimeoutSeconds,
                        restoredSeconds = bp.lockTimeoutSeconds
                    )
                    vm.setLockTimeoutSeconds(mergedTimeout)
                },
                lastLocalBackupAtMs = state.settings.lastLocalBackupAtMs,
                lastLocalBackupName = state.settings.lastLocalBackupName,
                onLocalBackupSaved = vm::recordLocalBackup,
                encryptRestoredFiles = state.settings.encryptionEnabled,
                flagSecureEnabled = state.settings.flagSecureEnabled,
                canUseBiometric = canUseBiometric(),
                onRequestBiometricUnlock = { cipher, onOk, onErr ->
                    suppressLock = true
                    onRequestBiometric(
                        BiometricRequest(
                            title = "Unlock Password & Card Vault",
                            subtitle = "Verify fingerprint to include or restore Wallet Cards & Passwords",
                            negativeButtonText = "Use Master Password",
                            cipher = cipher
                        ),
                        { authed ->
                            suppressLock = false
                            authSession.markAuthenticated(com.vaultx.app.security.AuthMethod.BIOMETRIC)
                            onOk(authed)
                        },
                        { err -> suppressLock = false; onErr(err) }
                    )
                },
                onBeforeExternalIntent = { suppressLock = true },
                onCelebrate = triggerCelebration,
                onShowMessage = { msg, err -> vm.showMessage(msg, err) },
                onDismiss = { showBackup = false }
            )
        }

        if (showImportSheet) {
            ModalBottomSheet(onDismissRequest = { showImportSheet = false }, containerColor = colors.surface) {
                ProtectDialogWindow(state.settings.flagSecureEnabled)
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Import to VAULTX", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
                    Text(
                        text = "Only the photos or files you select are copied into VAULTX. No broad gallery permission needed.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textMuted
                    )
                    ImportSourceOptionRow(
                        icon = Icons.Rounded.PhotoLibrary,
                        title = "From Gallery",
                        subtitle = "Android Photo Picker — select up to 20 photos",
                        tint = colors.accentBlue,
                        onClick = { launchGallery(selectedCategory) }
                    )
                    ImportSourceOptionRow(
                        icon = Icons.Rounded.UploadFile,
                        title = "From Files or PDF",
                        subtitle = "Import PDF, JPEG, PNG or WebP documents",
                        tint = colors.accentMint,
                        onClick = { launchFiles(selectedCategory) }
                    )
                }
            }
        }

        state.importSession?.let { session ->
            ImportReviewDialog(
                session = session,
                repository = repo,
                busy = state.busy,
                flagSecureEnabled = state.settings.flagSecureEnabled,
                onUpdateItem = vm::updateStagedItem,
                onApplyPair = vm::applyPair,
                onDismissPair = vm::dismissPairCandidate,
                onSwapPair = vm::swapPairSides,
                onUnpairGroup = vm::unpairGroup,
                onSkipOcr = vm::skipOcrAndOrganizeManually,
                onDismiss = vm::dismissImportSession,
                onConfirm = { vm.confirmImport() },
                onOpenExisting = { existingId ->
                    vm.dismissImportSession()
                    openDocument(existingId)
                }
            )
        }

        openDocumentId?.let { id ->
            val current = state.documents.find { it.document.id == id }
            if (current != null) {
                DocumentDetailDialog(
                    item = current,
                    repository = repo,
                    flagSecureEnabled = state.settings.flagSecureEnabled,
                    onClose = { openDocumentId = null },
                    onToggleFavorite = { vm.toggleFavorite(id) },
                    onUpdateMeta = { title, cat, note -> vm.updateMeta(id, title, cat, note) },
                    onAddBackSide = { uri -> vm.addBackSide(id, uri) },
                    onBeforeExternalIntent = { suppressLock = true },
                    onShareError = { msg -> suppressLock = false; vm.showMessage(msg, isError = true) },
                    onDelete = { vm.deleteDocument(id) { openDocumentId = null } }
                )
            } else {
                openDocumentId = null
            }
        }

        // Optional lightweight snowfall (non-interactive; pauses automatically on Battery Saver / Reduce Motion)
        SnowfallOverlay(enabled = allowSnowfall)
        // Short-duration fireworks celebration strictly on completed meaningful actions
        CelebrationOverlay(
            triggerId = celebrationTriggerId,
            enabled = allowDecorative,
            onFinished = { celebrationTriggerId = 0L }
        )
        } // root Box
        } // GlassAmbientBackdrop
        } // CompositionLocalProvider
    }
}
