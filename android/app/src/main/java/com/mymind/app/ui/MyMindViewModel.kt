package com.mymind.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mymind.app.core.BulkPasteMode
import com.mymind.app.core.BulkPasteParser
import com.mymind.app.core.Category
import com.mymind.app.core.DeckRotator
import com.mymind.app.core.DefaultCategory
import com.mymind.app.core.Entry
import com.mymind.app.core.GitHubGistClient
import com.mymind.app.core.LocalStore
import com.mymind.app.core.LocalStoreException
import com.mymind.app.core.MyMindJson
import com.mymind.app.core.QRPairingPayload
import com.mymind.app.core.QRPairingPayloadException
import com.mymind.app.core.SyncCoordinator
import com.mymind.app.core.SyncDocument
import com.mymind.app.core.SyncStatus
import com.mymind.app.sync.SecretTokenStore
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class MyMindUiState(
    val categories: List<Category> = emptyList(),
    val entries: List<Entry> = emptyList(),
    val filteredEntries: List<Entry> = emptyList(),
    val selectedCategoryId: String? = null,
    val searchQuery: String = "",
    val categoryCounts: Map<String?, Int> = emptyMap(),
    val syncStatus: SyncStatus = SyncStatus.NotConfigured,
    val isGitHubConnected: Boolean = false,
    val currentWallpaperEntry: Entry? = null,
    val isWallpaperActive: Boolean = false,
    val hyperOsLockFallbackEnabled: Boolean = false,
    val undoDeletedEntry: Entry? = null,
    val errorMessage: String? = null
) {
    fun categoryName(categoryId: String): String {
        return categories.firstOrNull { it.id == categoryId }?.name ?: DefaultCategory.SENTENCES_NAME
    }
}

class MyMindViewModel(
    private val store: LocalStore,
    private val deck: DeckRotator,
    private val tokenStore: SecretTokenStore,
    private val gistClient: GitHubGistClient,
    private val onWallpaperRefresh: () -> Unit = {},
    private val onSyncScheduled: () -> Unit = {},
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val debounceDelayMs: Long = DEFAULT_DEBOUNCE_SYNC_MS
) : ViewModel() {

    private val syncCoordinator = SyncCoordinator(store = store, client = gistClient)
    private val stateMutex = Mutex()
    private val tokenMutex = Mutex()

    private val _uiState = MutableStateFlow(MyMindUiState())
    val uiState: StateFlow<MyMindUiState> = _uiState.asStateFlow()

    private var connectionGeneration: Long = 0L
    private var debouncedSyncJob: Job? = null
    private var activeSyncJob: Job? = null
    private var pendingSyncRequested: Boolean = false
    private var hasSyncedOnOpen: Boolean = false

    private val initialLoadJob: Job = viewModelScope.launch {
        val loadedCredentials = tokenMutex.withLock {
            withContext(ioDispatcher) { tokenStore.loadCredentials() }
        }
        val lockFallback = withContext(ioDispatcher) {
            tokenStore.isHyperOsLockFallbackEnabled()
        }
        _uiState.update { current ->
            if (connectionGeneration == 0L) {
                val hasCreds = loadedCredentials != null
                current.copy(
                    isGitHubConnected = hasCreds,
                    syncStatus = if (hasCreds) {
                        SyncStatus.Idle(lastSyncedIso = null)
                    } else {
                        SyncStatus.NotConfigured
                    },
                    hyperOsLockFallbackEnabled = lockFallback
                )
            } else {
                current.copy(hyperOsLockFallbackEnabled = lockFallback)
            }
        }

        stateMutex.withLock {
            val (doc, currentEntry) = withContext(ioDispatcher) {
                val loaded = store.load()
                loaded to deck.currentEntry(loaded.activeEntries)
            }
            applyDocumentToState(doc, currentEntry)
        }
    }

    fun onAppOpened() {
        if (hasSyncedOnOpen) return
        hasSyncedOnOpen = true
        viewModelScope.launch {
            initialLoadJob.join()
            if (_uiState.value.isGitHubConnected) {
                syncNow()
            } else {
                hasSyncedOnOpen = false
            }
        }
    }

    fun setWallpaperActive(active: Boolean) {
        _uiState.update { state ->
            if (state.isWallpaperActive == active) state else state.copy(isWallpaperActive = active)
        }
    }

    fun refreshOnResume(isWallpaperActive: Boolean) {
        setWallpaperActive(isWallpaperActive)
        viewModelScope.launch {
            stateMutex.withLock {
                runCatching {
                    withContext(ioDispatcher) {
                        val loaded = store.load()
                        loaded to deck.currentEntry(loaded.activeEntries)
                    }
                }.onSuccess { (doc, currentEntry) ->
                    applyDocumentToState(doc, currentEntry)
                }
            }
        }
    }

    fun selectCategory(categoryId: String?) {
        _uiState.update { state ->
            if (state.selectedCategoryId == categoryId) {
                state
            } else {
                recomputeDerived(state.copy(selectedCategoryId = categoryId))
            }
        }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { state ->
            if (state.searchQuery == query) {
                state
            } else {
                recomputeDerived(state.copy(searchQuery = query))
            }
        }
    }

    fun addEntry(
        text: String,
        categoryId: String,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            var succeeded = false
            var shouldRefreshWallpaper = false

            stateMutex.withLock {
                try {
                    val wasEmpty = _uiState.value.entries.isEmpty()
                    val (doc, currentEntry) = withContext(ioDispatcher) {
                        val docBefore = store.load()
                        val targetCategory = resolveActiveCategoryId(docBefore, categoryId)
                        val created = store.addEntry(text = text, categoryId = targetCategory)
                        deck.onEntryAdded(created.id)
                        val reloaded = store.load()
                        reloaded to deck.currentEntry(reloaded.activeEntries)
                    }
                    applyDocumentToState(doc, currentEntry, clearError = true)
                    shouldRefreshWallpaper = wasEmpty
                    succeeded = true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: LocalStoreException) {
                    _uiState.update { it.copy(errorMessage = e.message) }
                } catch (e: Exception) {
                    _uiState.update { it.copy(errorMessage = e.message ?: "Could not add entry.") }
                }
            }

            if (succeeded) {
                if (shouldRefreshWallpaper) {
                    onWallpaperRefresh()
                }
                scheduleDebouncedSync()
                onSuccess()
            }
        }
    }

    fun bulkAdd(
        rawText: String,
        mode: BulkPasteMode,
        categoryId: String,
        onComplete: (Int) -> Unit = {}
    ) {
        val items = BulkPasteParser.parse(rawText, mode)
        if (items.isEmpty()) {
            onComplete(0)
            return
        }

        viewModelScope.launch {
            var addedCount = 0
            var shouldRefreshWallpaper = false

            stateMutex.withLock {
                val wasEmpty = _uiState.value.entries.isEmpty()
                try {
                    val (doc, currentEntry) = withContext(ioDispatcher) {
                        val docBefore = store.load()
                        val targetCategory = resolveActiveCategoryId(docBefore, categoryId)
                        val baseInstant = Instant.now()
                        items.forEachIndexed { index, item ->
                            val created = store.addEntry(
                                text = item,
                                categoryId = targetCategory,
                                now = baseInstant.plusMillis(index.toLong())
                            )
                            deck.onEntryAdded(created.id)
                            addedCount += 1
                        }
                        val reloaded = store.load()
                        reloaded to deck.currentEntry(reloaded.activeEntries)
                    }
                    applyDocumentToState(doc, currentEntry, clearError = true)
                    shouldRefreshWallpaper = wasEmpty && addedCount > 0
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    runCatching {
                        withContext(ioDispatcher) {
                            val reloaded = store.load()
                            reloaded to deck.currentEntry(reloaded.activeEntries)
                        }
                    }.onSuccess { (doc, currentEntry) ->
                        applyDocumentToState(doc, currentEntry)
                    }
                    _uiState.update { it.copy(errorMessage = e.message ?: "Could not import entries.") }
                    shouldRefreshWallpaper = wasEmpty && addedCount > 0
                }
            }

            if (shouldRefreshWallpaper) {
                onWallpaperRefresh()
            }
            if (addedCount > 0) {
                scheduleDebouncedSync()
            }
            onComplete(addedCount)
        }
    }

    fun updateEntry(
        id: String,
        text: String,
        categoryId: String,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            var succeeded = false
            var shouldRefreshWallpaper = false

            stateMutex.withLock {
                try {
                    val (doc, currentEntry, updatedActiveWallpaper) = withContext(ioDispatcher) {
                        val docBefore = store.load()
                        val currentBeforeId = deck.currentEntry(docBefore.activeEntries)?.id
                        val targetCategory = resolveActiveCategoryId(docBefore, categoryId)
                        store.updateEntry(id = id, text = text, categoryId = targetCategory)
                        val reloaded = store.load()
                        val afterCurrent = deck.currentEntry(reloaded.activeEntries)
                        Triple(reloaded, afterCurrent, currentBeforeId == id)
                    }
                    applyDocumentToState(doc, currentEntry, clearError = true)
                    shouldRefreshWallpaper = updatedActiveWallpaper
                    succeeded = true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: LocalStoreException) {
                    _uiState.update { it.copy(errorMessage = e.message) }
                } catch (e: Exception) {
                    _uiState.update { it.copy(errorMessage = e.message ?: "Could not update entry.") }
                }
            }

            if (succeeded) {
                if (shouldRefreshWallpaper) {
                    onWallpaperRefresh()
                }
                scheduleDebouncedSync()
                onSuccess()
            }
        }
    }

    fun deleteEntry(id: String) {
        viewModelScope.launch {
            var deleted = false
            var shouldRefreshWallpaper = false

            stateMutex.withLock {
                try {
                    val deletedEntry = _uiState.value.entries.firstOrNull { it.id == id }
                    val result = withContext(ioDispatcher) {
                        val beforeEntries = store.load().activeEntries
                        val currentBeforeId = deck.currentEntry(beforeEntries)?.id
                        store.deleteEntry(id = id)
                        val reloaded = store.load()
                        val nextAfterDelete = deck.onEntryDeleted(id, reloaded.activeEntries)
                        Triple(reloaded, nextAfterDelete, currentBeforeId == id || nextAfterDelete == null)
                    }
                    val (doc, nextAfterDelete, needsRefresh) = result
                    applyDocumentToState(doc, nextAfterDelete, clearError = true)
                    _uiState.update { it.copy(undoDeletedEntry = deletedEntry) }
                    shouldRefreshWallpaper = needsRefresh
                    deleted = true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: LocalStoreException) {
                    _uiState.update { it.copy(errorMessage = e.message) }
                } catch (e: Exception) {
                    _uiState.update { it.copy(errorMessage = e.message ?: "Could not delete entry.") }
                }
            }

            if (deleted) {
                if (shouldRefreshWallpaper) {
                    onWallpaperRefresh()
                }
                scheduleDebouncedSync()
            }
        }
    }

    fun undoDelete() {
        val candidate = _uiState.value.undoDeletedEntry ?: return
        viewModelScope.launch {
            var restored = false
            var shouldRefreshWallpaper = false

            stateMutex.withLock {
                try {
                    val wasEmpty = _uiState.value.entries.isEmpty()
                    val (doc, currentEntry) = withContext(ioDispatcher) {
                        store.restoreEntry(candidate.id)
                        deck.onEntryAdded(candidate.id)
                        val reloaded = store.load()
                        reloaded to deck.currentEntry(reloaded.activeEntries)
                    }
                    applyDocumentToState(doc, currentEntry, clearError = true)
                    _uiState.update { it.copy(undoDeletedEntry = null) }
                    shouldRefreshWallpaper = wasEmpty
                    restored = true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: LocalStoreException) {
                    _uiState.update { it.copy(undoDeletedEntry = null, errorMessage = e.message) }
                } catch (e: Exception) {
                    _uiState.update {
                        it.copy(
                            undoDeletedEntry = null,
                            errorMessage = e.message ?: "Could not restore entry."
                        )
                    }
                }
            }

            if (restored) {
                if (shouldRefreshWallpaper) {
                    onWallpaperRefresh()
                }
                scheduleDebouncedSync()
            }
        }
    }

    fun clearUndoCandidate() {
        _uiState.update { state ->
            if (state.undoDeletedEntry == null) state else state.copy(undoDeletedEntry = null)
        }
    }

    fun addCategory(name: String, onSuccess: (Category) -> Unit = {}) {
        viewModelScope.launch {
            var createdCategory: Category? = null
            stateMutex.withLock {
                try {
                    val (created, doc, currentEntry) = withContext(ioDispatcher) {
                        val category = store.addCategory(name = name)
                        val reloaded = store.load()
                        Triple(category, reloaded, deck.currentEntry(reloaded.activeEntries))
                    }
                    applyDocumentToState(doc, currentEntry, clearError = true)
                    createdCategory = created
                } catch (e: CancellationException) {
                    throw e
                } catch (e: LocalStoreException) {
                    _uiState.update { it.copy(errorMessage = e.message) }
                } catch (e: Exception) {
                    _uiState.update { it.copy(errorMessage = e.message ?: "Could not create category.") }
                }
            }

            createdCategory?.let { created ->
                scheduleDebouncedSync()
                onSuccess(created)
            }
        }
    }

    fun renameCategory(id: String, name: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            var succeeded = false
            stateMutex.withLock {
                try {
                    val (doc, currentEntry) = withContext(ioDispatcher) {
                        store.renameCategory(id = id, name = name)
                        val reloaded = store.load()
                        reloaded to deck.currentEntry(reloaded.activeEntries)
                    }
                    applyDocumentToState(doc, currentEntry, clearError = true)
                    succeeded = true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: LocalStoreException) {
                    _uiState.update { it.copy(errorMessage = e.message) }
                } catch (e: Exception) {
                    _uiState.update { it.copy(errorMessage = e.message ?: "Could not rename category.") }
                }
            }

            if (succeeded) {
                scheduleDebouncedSync()
                onSuccess()
            }
        }
    }

    fun deleteCategory(id: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            var succeeded = false
            stateMutex.withLock {
                try {
                    val (doc, currentEntry) = withContext(ioDispatcher) {
                        store.deleteCategory(id = id)
                        val reloaded = store.load()
                        reloaded to deck.currentEntry(reloaded.activeEntries)
                    }
                    val selectedAfter = if (_uiState.value.selectedCategoryId == id) {
                        null
                    } else {
                        _uiState.value.selectedCategoryId
                    }
                    _uiState.update { it.copy(selectedCategoryId = selectedAfter) }
                    applyDocumentToState(doc, currentEntry, clearError = true)
                    succeeded = true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: LocalStoreException) {
                    _uiState.update { it.copy(errorMessage = e.message) }
                } catch (e: Exception) {
                    _uiState.update { it.copy(errorMessage = e.message ?: "Could not delete category.") }
                }
            }

            if (succeeded) {
                scheduleDebouncedSync()
                onSuccess()
            }
        }
    }

    fun nextWallpaper() {
        viewModelScope.launch {
            var shouldRefresh = false
            stateMutex.withLock {
                val (doc, nextEntry) = withContext(ioDispatcher) {
                    val loaded = store.load()
                    val advanced = deck.advance(loaded.activeEntries)
                    loaded to advanced
                }
                applyDocumentToState(doc, nextEntry)
                shouldRefresh = nextEntry != null || doc.activeEntries.isEmpty()
            }
            if (shouldRefresh) {
                onWallpaperRefresh()
            }
        }
    }

    fun setHyperOsLockFallbackEnabled(enabled: Boolean) {
        _uiState.update { it.copy(hyperOsLockFallbackEnabled = enabled) }
        viewModelScope.launch {
            withContext(ioDispatcher) {
                tokenStore.setHyperOsLockFallbackEnabled(enabled)
            }
            if (enabled && _uiState.value.isWallpaperActive) {
                onWallpaperRefresh()
            }
        }
    }

    fun pairWithQrPayload(rawPayload: String, onSuccess: () -> Unit = {}) {
        val payload = try {
            QRPairingPayload.decode(rawPayload)
        } catch (e: QRPairingPayloadException) {
            _uiState.update {
                it.copy(
                    errorMessage = e.message ?: "Invalid myMind QR pairing code.",
                    syncStatus = if (it.isGitHubConnected) it.syncStatus else SyncStatus.Error(
                        e.message ?: "Invalid myMind QR pairing code."
                    )
                )
            }
            return
        }
        connectInternal(token = payload.token, gistId = payload.gistId, onSuccess = onSuccess)
    }

    fun connectWithToken(token: String, onSuccess: () -> Unit = {}) {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(syncStatus = SyncStatus.Error("GitHub token cannot be empty.")) }
            return
        }
        connectInternal(token = trimmed, gistId = null, onSuccess = onSuccess)
    }

    fun syncNow() {
        if (activeSyncJob?.isActive == true) {
            pendingSyncRequested = true
            return
        }

        val activeGeneration = connectionGeneration
        debouncedSyncJob?.cancel()
        debouncedSyncJob = null

        activeSyncJob = viewModelScope.launch {
            initialLoadJob.join()
            do {
                pendingSyncRequested = false
                val credentials = tokenMutex.withLock {
                    withContext(ioDispatcher) { tokenStore.loadCredentials() }
                }
                if (connectionGeneration != activeGeneration) {
                    pendingSyncRequested = false
                    break
                }
                if (credentials == null) {
                    pendingSyncRequested = false
                    _uiState.update {
                        it.copy(
                            isGitHubConnected = false,
                            syncStatus = SyncStatus.NotConfigured
                        )
                    }
                    break
                }

                _uiState.update { it.copy(syncStatus = SyncStatus.Syncing, errorMessage = null) }

                val outcome = withContext(ioDispatcher) {
                    syncCoordinator.sync(token = credentials.token, gistId = credentials.gistId)
                }

                if (connectionGeneration != activeGeneration) {
                    pendingSyncRequested = false
                    break
                }

                val hasCredentials = tokenMutex.withLock {
                    withContext(ioDispatcher) { tokenStore.loadCredentials() != null }
                }
                if (!hasCredentials) {
                    pendingSyncRequested = false
                    break
                }

                val resolvedGistId = outcome.gistId ?: credentials.gistId
                if (!resolvedGistId.isNullOrBlank() &&
                    resolvedGistId != credentials.gistId &&
                    outcome.status !is SyncStatus.Error
                ) {
                    runCatching {
                        tokenMutex.withLock {
                            withContext(ioDispatcher) {
                                tokenStore.saveCredentials(credentials.token, resolvedGistId)
                            }
                        }
                    }
                }

                stateMutex.withLock {
                    runCatching {
                        withContext(ioDispatcher) {
                            val loaded = store.load()
                            loaded to deck.currentEntry(loaded.activeEntries)
                        }
                    }.onSuccess { (doc, currentEntry) ->
                        applyDocumentToState(doc, currentEntry)
                    }
                }

                val willContinue = pendingSyncRequested && connectionGeneration == activeGeneration
                _uiState.update {
                    it.copy(syncStatus = if (willContinue) SyncStatus.Syncing else outcome.status)
                }

                if (outcome.didChangeLocal) {
                    onWallpaperRefresh()
                }
            } while (pendingSyncRequested && connectionGeneration == activeGeneration)
        }
    }

    fun disconnectGitHub() {
        connectionGeneration += 1
        pendingSyncRequested = false
        debouncedSyncJob?.cancel()
        debouncedSyncJob = null
        activeSyncJob?.cancel()
        activeSyncJob = null
        hasSyncedOnOpen = false

        _uiState.update {
            it.copy(
                isGitHubConnected = false,
                syncStatus = SyncStatus.NotConfigured
            )
        }

        viewModelScope.launch {
            runCatching {
                tokenMutex.withLock {
                    withContext(ioDispatcher) { tokenStore.clearCredentials() }
                }
            }.onFailure { error ->
                _uiState.update { it.copy(errorMessage = error.message ?: "Failed to clear credentials.") }
            }
        }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun reportError(message: String) {
        _uiState.update { it.copy(errorMessage = message) }
    }

    private fun connectInternal(
        token: String,
        gistId: String?,
        onSuccess: () -> Unit
    ) {
        val trimmedToken = token.trim()
        val normalizedGistId = gistId?.trim()?.takeIf { it.isNotEmpty() }

        pendingSyncRequested = false
        debouncedSyncJob?.cancel()
        debouncedSyncJob = null
        activeSyncJob?.cancel()
        connectionGeneration += 1
        val activeGeneration = connectionGeneration

        activeSyncJob = viewModelScope.launch {
            initialLoadJob.join()
            _uiState.update { it.copy(syncStatus = SyncStatus.Syncing, errorMessage = null) }

            val outcome = withContext(ioDispatcher) {
                syncCoordinator.sync(token = trimmedToken, gistId = normalizedGistId)
            }

            if (connectionGeneration != activeGeneration) {
                return@launch
            }

            val resolvedGistId = outcome.gistId ?: normalizedGistId

            when (val status = outcome.status) {
                is SyncStatus.Idle,
                SyncStatus.OfflineSavedLocally -> {
                    val saveError = runCatching {
                        tokenMutex.withLock {
                            withContext(ioDispatcher) {
                                tokenStore.saveCredentials(trimmedToken, resolvedGistId)
                            }
                        }
                    }.exceptionOrNull()

                    if (saveError != null) {
                        _uiState.update {
                            it.copy(
                                syncStatus = SyncStatus.Error(
                                    saveError.message ?: "Could not save encrypted credentials."
                                )
                            )
                        }
                        return@launch
                    }

                    hasSyncedOnOpen = true
                    stateMutex.withLock {
                        runCatching {
                            withContext(ioDispatcher) {
                                val loaded = store.load()
                                loaded to deck.currentEntry(loaded.activeEntries)
                            }
                        }.onSuccess { (doc, currentEntry) ->
                            applyDocumentToState(doc, currentEntry, clearError = true)
                        }
                    }

                    _uiState.update {
                        it.copy(
                            isGitHubConnected = true,
                            syncStatus = status
                        )
                    }

                    onSyncScheduled()
                    if (outcome.didChangeLocal) {
                        onWallpaperRefresh()
                    }
                    onSuccess()

                    if (pendingSyncRequested && connectionGeneration == activeGeneration) {
                        activeSyncJob = null
                        syncNow()
                    }
                }

                is SyncStatus.Error -> {
                    val hasExistingCreds = tokenMutex.withLock {
                        withContext(ioDispatcher) { tokenStore.loadCredentials() != null }
                    }
                    _uiState.update {
                        it.copy(
                            isGitHubConnected = hasExistingCreds,
                            syncStatus = status
                        )
                    }
                }

                SyncStatus.NotConfigured -> {
                    _uiState.update {
                        it.copy(
                            isGitHubConnected = false,
                            syncStatus = SyncStatus.NotConfigured
                        )
                    }
                }

                SyncStatus.Syncing -> {
                    _uiState.update { it.copy(syncStatus = SyncStatus.Syncing) }
                }
            }
        }
    }

    private fun scheduleDebouncedSync() {
        debouncedSyncJob?.cancel()
        lateinit var job: Job
        job = viewModelScope.launch {
            initialLoadJob.join()
            if (!_uiState.value.isGitHubConnected && _uiState.value.syncStatus !is SyncStatus.Syncing) {
                if (debouncedSyncJob === job) {
                    debouncedSyncJob = null
                }
                return@launch
            }
            delay(debounceDelayMs)
            if (debouncedSyncJob === job) {
                debouncedSyncJob = null
            }
            syncNow()
        }
        debouncedSyncJob = job
    }

    private fun resolveActiveCategoryId(doc: SyncDocument, candidateId: String): String {
        val activeCategories = doc.activeCategories
        if (activeCategories.any { it.id == candidateId }) {
            return candidateId
        }
        if (activeCategories.any { it.id == DefaultCategory.SENTENCES_ID }) {
            return DefaultCategory.SENTENCES_ID
        }
        return activeCategories.firstOrNull()?.id ?: DefaultCategory.SENTENCES_ID
    }

    private fun applyDocumentToState(
        doc: SyncDocument,
        currentWallpaperEntry: Entry?,
        clearError: Boolean = false
    ) {
        val sortedCategories = sortCategories(doc.activeCategories)
        val sortedEntries = sortEntriesNewestFirst(doc.activeEntries)

        _uiState.update { current ->
            val validSelectedId = current.selectedCategoryId?.takeIf { selected ->
                sortedCategories.any { it.id == selected }
            }
            val updated = current.copy(
                categories = sortedCategories,
                entries = sortedEntries,
                selectedCategoryId = validSelectedId,
                currentWallpaperEntry = currentWallpaperEntry,
                errorMessage = if (clearError) null else current.errorMessage
            )
            recomputeDerived(updated)
        }
    }

    private fun recomputeDerived(state: MyMindUiState): MyMindUiState {
        val trimmedQuery = state.searchQuery.trim()
        val filtered = state.entries.filter { entry ->
            val matchesCategory = state.selectedCategoryId == null || entry.categoryId == state.selectedCategoryId
            val matchesQuery = trimmedQuery.isEmpty() || entry.text.contains(trimmedQuery, ignoreCase = true)
            matchesCategory && matchesQuery
        }

        val counts = LinkedHashMap<String?, Int>(state.categories.size + 1)
        counts[null] = state.entries.size
        for (category in state.categories) {
            counts[category.id] = 0
        }
        for (entry in state.entries) {
            counts[entry.categoryId] = (counts[entry.categoryId] ?: 0) + 1
        }

        return state.copy(
            filteredEntries = filtered,
            categoryCounts = counts
        )
    }

    private fun sortCategories(active: List<Category>): List<Category> {
        val defaultOrder = mapOf(
            DefaultCategory.SENTENCES_ID to 0,
            DefaultCategory.IDIOMS_ID to 1,
            DefaultCategory.LYRICS_ID to 2
        )
        return active.sortedWith { lhs, rhs ->
            val lOrder = defaultOrder[lhs.id]
            val rOrder = defaultOrder[rhs.id]
            when {
                lOrder != null && rOrder != null -> lOrder.compareTo(rOrder)
                lOrder != null -> -1
                rOrder != null -> 1
                else -> {
                    val createdCmp = compareIsoTimestamps(lhs.createdAt, rhs.createdAt)
                    if (createdCmp != 0) {
                        createdCmp
                    } else {
                        val nameCmp = lhs.name.compareTo(rhs.name, ignoreCase = true)
                        if (nameCmp != 0) nameCmp else lhs.id.compareTo(rhs.id)
                    }
                }
            }
        }
    }

    private fun sortEntriesNewestFirst(active: List<Entry>): List<Entry> {
        return active.sortedWith { lhs, rhs ->
            val createdCmp = compareIsoTimestamps(rhs.createdAt, lhs.createdAt)
            if (createdCmp != 0) {
                createdCmp
            } else {
                val updatedCmp = compareIsoTimestamps(rhs.updatedAt, lhs.updatedAt)
                if (updatedCmp != 0) updatedCmp else lhs.id.compareTo(rhs.id)
            }
        }
    }

    private fun compareIsoTimestamps(lhs: String, rhs: String): Int {
        if (lhs == rhs) return 0
        val lInstant = runCatching { MyMindJson.parseInstant(lhs) }.getOrNull()
        val rInstant = runCatching { MyMindJson.parseInstant(rhs) }.getOrNull()
        return if (lInstant != null && rInstant != null) {
            lInstant.compareTo(rInstant)
        } else {
            lhs.compareTo(rhs)
        }
    }

    class Factory(
        private val store: LocalStore,
        private val deck: DeckRotator,
        private val tokenStore: SecretTokenStore,
        private val gistClient: GitHubGistClient,
        private val onWallpaperRefresh: () -> Unit,
        private val onSyncScheduled: () -> Unit
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(MyMindViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return MyMindViewModel(
                store = store,
                deck = deck,
                tokenStore = tokenStore,
                gistClient = gistClient,
                onWallpaperRefresh = onWallpaperRefresh,
                onSyncScheduled = onSyncScheduled
            ) as T
        }
    }

    companion object {
        const val DEFAULT_DEBOUNCE_SYNC_MS = 1_500L
    }
}
