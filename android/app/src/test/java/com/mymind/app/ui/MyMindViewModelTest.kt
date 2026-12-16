package com.mymind.app.ui

import com.mymind.app.core.BulkPasteMode
import com.mymind.app.core.DeckRotator
import com.mymind.app.core.DefaultCategory
import com.mymind.app.core.Entry
import com.mymind.app.core.GistFetchResult
import com.mymind.app.core.GitHubGistClient
import com.mymind.app.core.LocalStore
import com.mymind.app.core.MyMindJson
import com.mymind.app.core.QRPairingPayload
import com.mymind.app.core.RemoteGist
import com.mymind.app.core.SyncDocument
import com.mymind.app.core.SyncStatus
import com.mymind.app.sync.GitHubCredentials
import com.mymind.app.sync.SecretTokenStore
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private class InMemoryTokenStore(
    initialCredentials: GitHubCredentials? = null,
    initialLockFallback: Boolean = false
) : SecretTokenStore {
    private var credentials: GitHubCredentials? = initialCredentials
    private var lockFallback: Boolean = initialLockFallback

    override fun loadCredentials(): GitHubCredentials? = credentials

    override fun saveCredentials(token: String, gistId: String?) {
        val trimmedToken = token.trim()
        require(trimmedToken.isNotEmpty()) { "Token cannot be empty" }
        val trimmedGistId = gistId?.trim()?.takeIf { it.isNotEmpty() }
        credentials = GitHubCredentials(token = trimmedToken, gistId = trimmedGistId)
    }

    override fun clearCredentials() {
        credentials = null
    }

    override fun isHyperOsLockFallbackEnabled(): Boolean = lockFallback

    override fun setHyperOsLockFallbackEnabled(enabled: Boolean) {
        lockFallback = enabled
    }
}

private class FakeGitHubGistClient(
    var remoteContentByGistId: MutableMap<String, String> = mutableMapOf(),
    var onBeforeUpdate: (suspend (Int) -> Unit)? = null
) : GitHubGistClient {
    var fetchCalls = 0
        private set
    var updateCalls = 0
        private set
    val updatedPayloads = mutableListOf<String>()
    val requestedTokens = mutableListOf<String>()

    override suspend fun findMyMindGist(token: String): String? {
        requestedTokens.add(token)
        return remoteContentByGistId.keys.firstOrNull()
    }

    override suspend fun createGist(token: String, content: String): RemoteGist {
        requestedTokens.add(token)
        val id = "created-gist-1"
        remoteContentByGistId[id] = content
        return RemoteGist(id = id, content = content, etag = "\"etag-created\"")
    }

    override suspend fun fetchGist(
        token: String,
        gistId: String,
        ifNoneMatch: String?
    ): GistFetchResult {
        fetchCalls += 1
        requestedTokens.add(token)
        val content = remoteContentByGistId[gistId]
            ?: MyMindJson.encodeCanonical(
                SyncDocument(
                    schemaVersion = 1,
                    categories = DefaultCategory.makeDefaults(Instant.parse("2026-12-15T10:00:00Z")),
                    entries = emptyList()
                )
            )
        return GistFetchResult.Fetched(RemoteGist(id = gistId, content = content, etag = "\"etag-$fetchCalls\""))
    }

    override suspend fun updateGist(token: String, gistId: String, content: String): RemoteGist {
        val callIndex = updateCalls + 1
        onBeforeUpdate?.invoke(callIndex)
        updateCalls += 1
        requestedTokens.add(token)
        updatedPayloads.add(content)
        remoteContentByGistId[gistId] = content
        return RemoteGist(id = gistId, content = content, etag = "\"etag-upd-$updateCalls\"")
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MyMindViewModelTest {

    @Rule
    @JvmField
    val tempDir = TemporaryFolder()

    private lateinit var testDispatcher: TestDispatcher

    @Before
    fun setUp() {
        testDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createHarness(
        tokenStore: InMemoryTokenStore = InMemoryTokenStore(),
        gistClient: FakeGitHubGistClient = FakeGitHubGistClient(),
        debounceDelayMs: Long = 1_500L,
        onWallpaperRefresh: () -> Unit = {},
        onSyncScheduled: () -> Unit = {}
    ): Triple<LocalStore, DeckRotator, MyMindViewModel> {
        val dir = tempDir.newFolder()
        val store = LocalStore(File(dir, "mymind-data.json"))
        val deck = DeckRotator(File(dir, "mymind-deck.json"))
        val viewModel = MyMindViewModel(
            store = store,
            deck = deck,
            tokenStore = tokenStore,
            gistClient = gistClient,
            onWallpaperRefresh = onWallpaperRefresh,
            onSyncScheduled = onSyncScheduled,
            ioDispatcher = testDispatcher,
            debounceDelayMs = debounceDelayMs
        )
        return Triple(store, deck, viewModel)
    }

    @Test
    fun testAddEditDeleteAndUndoRestoresEntry() = runTest(testDispatcher) {
        val (store, _, viewModel) = createHarness()
        runCurrent()

        assertTrue(viewModel.uiState.value.entries.isEmpty())
        assertEquals(3, viewModel.uiState.value.categories.size)

        viewModel.addEntry(
            text = "Yoluna baş koy",
            categoryId = DefaultCategory.SENTENCES_ID
        )
        runCurrent()

        val added = viewModel.uiState.value.entries.single()
        assertEquals("Yoluna baş koy", added.text)
        assertEquals(DefaultCategory.SENTENCES_ID, added.categoryId)
        assertEquals(1, store.load().activeEntries.size)

        viewModel.updateEntry(
            id = added.id,
            text = "Küçük yolların kahramanı",
            categoryId = DefaultCategory.IDIOMS_ID
        )
        runCurrent()

        val edited = viewModel.uiState.value.entries.single()
        assertEquals(added.id, edited.id)
        assertEquals("Küçük yolların kahramanı", edited.text)
        assertEquals(DefaultCategory.IDIOMS_ID, edited.categoryId)
        assertEquals("Küçük yolların kahramanı", store.load().activeEntries.single().text)

        viewModel.deleteEntry(added.id)
        runCurrent()

        assertTrue(viewModel.uiState.value.entries.isEmpty())
        assertTrue(store.load().activeEntries.isEmpty())
        assertEquals(added.id, viewModel.uiState.value.undoDeletedEntry?.id)

        viewModel.undoDelete()
        runCurrent()

        val restored = viewModel.uiState.value.entries.single()
        assertEquals(added.id, restored.id)
        assertEquals("Küçük yolların kahramanı", restored.text)
        assertEquals(DefaultCategory.IDIOMS_ID, restored.categoryId)
        assertNull(viewModel.uiState.value.undoDeletedEntry)
        assertEquals(1, store.load().activeEntries.size)
    }

    @Test
    fun testCategoryFilterFiltersListWhileNextWallpaperMixesAllCategories() = runTest(testDispatcher) {
        var wallpaperRefreshCalls = 0
        val (_, _, viewModel) = createHarness(
            onWallpaperRefresh = { wallpaperRefreshCalls += 1 }
        )
        runCurrent()

        viewModel.addEntry("First sentence", DefaultCategory.SENTENCES_ID)
        runCurrent()
        viewModel.addEntry("Second idiom", DefaultCategory.IDIOMS_ID)
        runCurrent()
        viewModel.addEntry("Third lyric", DefaultCategory.LYRICS_ID)
        runCurrent()

        viewModel.selectCategory(DefaultCategory.IDIOMS_ID)
        runCurrent()

        val filtered = viewModel.uiState.value.filteredEntries
        assertEquals(1, filtered.size)
        assertEquals(DefaultCategory.IDIOMS_ID, filtered.single().categoryId)
        assertEquals("Second idiom", filtered.single().text)
        assertEquals(3, viewModel.uiState.value.entries.size)

        val refreshCountBeforeNext = wallpaperRefreshCalls
        val seenCategories = mutableSetOf<String>()
        var previousId: String? = null
        repeat(6) {
            viewModel.nextWallpaper()
            runCurrent()
            val current = viewModel.uiState.value.currentWallpaperEntry
            assertNotNull(current)
            seenCategories.add(current!!.categoryId)
            if (previousId != null) {
                assertNotEquals("nextWallpaper repeated back-to-back", previousId, current.id)
            }
            previousId = current.id
        }

        assertEquals(
            setOf(
                DefaultCategory.SENTENCES_ID,
                DefaultCategory.IDIOMS_ID,
                DefaultCategory.LYRICS_ID
            ),
            seenCategories
        )
        assertEquals(refreshCountBeforeNext + 6, wallpaperRefreshCalls)
        assertEquals(1, viewModel.uiState.value.filteredEntries.size)
    }

    @Test
    fun testPairWithQrPayloadStoresCredentialsAndTriggersSync() = runTest(testDispatcher) {
        val tokenStore = InMemoryTokenStore()
        val remoteTime = Instant.parse("2026-12-15T12:00:00Z")
        val remoteDoc = SyncDocument(
            schemaVersion = 1,
            categories = DefaultCategory.makeDefaults(remoteTime),
            entries = listOf(
                Entry(
                    id = "mac-entry-1",
                    text = "Şehir uyurken ışıklar yanar — İĞÜŞÖÇ",
                    categoryId = DefaultCategory.LYRICS_ID,
                    createdAt = "2026-12-15T12:00:00Z",
                    updatedAt = "2026-12-15T12:00:00Z",
                    deletedAt = null
                )
            )
        )
        val gistClient = FakeGitHubGistClient(
            remoteContentByGistId = mutableMapOf(
                "gist-from-mac-42" to MyMindJson.encodeCanonical(remoteDoc)
            )
        )
        var refreshCalls = 0
        var syncScheduledCalls = 0

        val (store, _, viewModel) = createHarness(
            tokenStore = tokenStore,
            gistClient = gistClient,
            onWallpaperRefresh = { refreshCalls += 1 },
            onSyncScheduled = { syncScheduledCalls += 1 }
        )
        runCurrent()

        assertFalse(viewModel.uiState.value.isGitHubConnected)
        assertEquals(SyncStatus.NotConfigured, viewModel.uiState.value.syncStatus)

        val qrPayload = QRPairingPayload(
            v = 1,
            token = "ghp_macPairedToken999",
            gistId = "gist-from-mac-42"
        ).encode()

        viewModel.pairWithQrPayload(qrPayload)
        advanceUntilIdle()

        val savedCreds = tokenStore.loadCredentials()
        assertEquals(
            GitHubCredentials(token = "ghp_macPairedToken999", gistId = "gist-from-mac-42"),
            savedCreds
        )
        assertTrue(viewModel.uiState.value.isGitHubConnected)
        assertTrue(viewModel.uiState.value.syncStatus is SyncStatus.Idle)
        assertEquals(1, gistClient.fetchCalls)
        assertEquals("Şehir uyurken ışıklar yanar — İĞÜŞÖÇ", viewModel.uiState.value.entries.single().text)
        assertEquals("mac-entry-1", store.load().activeEntries.single().id)
        assertTrue(refreshCalls >= 1)
        assertTrue(syncScheduledCalls >= 1)
    }

    @Test
    fun testBulkPasteAddsMultipleEntriesAndTriggersDebouncedSync() = runTest(testDispatcher) {
        val tokenStore = InMemoryTokenStore(
            initialCredentials = GitHubCredentials(token = "ghp_existing", gistId = "gist-bulk-1")
        )
        val gistClient = FakeGitHubGistClient()
        val (store, _, viewModel) = createHarness(
            tokenStore = tokenStore,
            gistClient = gistClient,
            debounceDelayMs = 1_500L
        )
        runCurrent()

        viewModel.bulkAdd(
            rawText = "  First line  \n\nYoluna baş koy\nThird line  ",
            mode = BulkPasteMode.BY_LINE,
            categoryId = DefaultCategory.LYRICS_ID
        )
        runCurrent()

        val entries = viewModel.uiState.value.entries
        assertEquals(3, entries.size)
        assertEquals(
            setOf("First line", "Yoluna baş koy", "Third line"),
            entries.map { it.text }.toSet()
        )
        assertTrue(entries.all { it.categoryId == DefaultCategory.LYRICS_ID })
        assertEquals(3, store.load().activeEntries.size)

        // Sync must not fire immediately; it is debounced by 1,500ms.
        assertEquals(0, gistClient.fetchCalls)
        assertEquals(0, gistClient.updateCalls)

        advanceTimeBy(1_499L)
        runCurrent()
        assertEquals(0, gistClient.fetchCalls)

        advanceTimeBy(1L)
        advanceUntilIdle()

        assertEquals(1, gistClient.fetchCalls)
        assertEquals(1, gistClient.updateCalls)
        val uploadedJson = gistClient.updatedPayloads.single()
        assertTrue(uploadedJson.contains("First line"))
        assertTrue(uploadedJson.contains("Yoluna baş koy"))
        assertTrue(uploadedJson.contains("Third line"))
    }

    @Test
    fun categoryCrudSearchAndDeleteReassignsEntriesToSentences() = runTest(testDispatcher) {
        val (store, _, viewModel) = createHarness()
        runCurrent()

        var createdCategoryId: String? = null
        viewModel.addCategory("Şiirler") { created ->
            createdCategoryId = created.id
        }
        runCurrent()
        val catId = createdCategoryId!!

        viewModel.addEntry("Bir gece yarısı", catId)
        runCurrent()
        viewModel.addEntry("Another line", DefaultCategory.IDIOMS_ID)
        runCurrent()

        viewModel.selectCategory(catId)
        viewModel.setSearchQuery("GECE")
        runCurrent()
        assertEquals(1, viewModel.uiState.value.filteredEntries.size)
        assertEquals("Bir gece yarısı", viewModel.uiState.value.filteredEntries.single().text)

        viewModel.setSearchQuery("")
        viewModel.renameCategory(catId, "Favoriler")
        runCurrent()
        assertEquals("Favoriler", viewModel.uiState.value.categoryName(catId))

        // Default categories cannot be deleted.
        viewModel.deleteCategory(DefaultCategory.SENTENCES_ID)
        runCurrent()
        assertNotNull(viewModel.uiState.value.errorMessage)
        assertTrue(viewModel.uiState.value.categories.any { it.id == DefaultCategory.SENTENCES_ID })

        // Deleting custom category moves its entries to Sentences and clears active filter.
        viewModel.deleteCategory(catId)
        runCurrent()
        assertNull(viewModel.uiState.value.selectedCategoryId)
        val moved = store.load().activeEntries.first { it.text == "Bir gece yarısı" }
        assertEquals(DefaultCategory.SENTENCES_ID, moved.categoryId)
    }

    @Test
    fun invalidQrPayloadShowsErrorAndDisconnectCancelsPendingSync() = runTest(testDispatcher) {
        val tokenStore = InMemoryTokenStore()
        val gistClient = FakeGitHubGistClient()
        var refreshCalls = 0
        val (_, _, viewModel) = createHarness(
            tokenStore = tokenStore,
            gistClient = gistClient,
            debounceDelayMs = 1_500L,
            onWallpaperRefresh = { refreshCalls += 1 }
        )
        runCurrent()

        viewModel.pairWithQrPayload("""{"v":99,"token":"t","gistId":"g"}""")
        runCurrent()

        assertFalse(viewModel.uiState.value.isGitHubConnected)
        assertTrue(viewModel.uiState.value.syncStatus is SyncStatus.Error)
        assertNull(tokenStore.loadCredentials())

        viewModel.connectWithToken("ghp_manualToken")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isGitHubConnected)

        val fetchesBeforeDisconnect = gistClient.fetchCalls
        viewModel.addEntry("Pending offline edit", DefaultCategory.SENTENCES_ID)
        runCurrent()
        viewModel.disconnectGitHub()
        advanceTimeBy(2_000L)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isGitHubConnected)
        assertEquals(SyncStatus.NotConfigured, viewModel.uiState.value.syncStatus)
        assertNull(tokenStore.loadCredentials())
        assertEquals(fetchesBeforeDisconnect, gistClient.fetchCalls)

        viewModel.setWallpaperActive(true)
        val refreshBeforeToggle = refreshCalls
        viewModel.setHyperOsLockFallbackEnabled(true)
        runCurrent()
        assertTrue(tokenStore.isHyperOsLockFallbackEnabled())
        assertTrue(viewModel.uiState.value.hyperOsLockFallbackEnabled)
        assertEquals(refreshBeforeToggle + 1, refreshCalls)
    }

    @Test
    fun refreshOnResumePicksUpBackgroundSyncAndDeckRotation() = runTest(testDispatcher) {
        val (store, deck, viewModel) = createHarness()
        runCurrent()

        // Simulate background SyncWorker adding entries and MyMindWallpaperService advancing deck.
        val e1 = store.addEntry("Background line 1", DefaultCategory.SENTENCES_ID)
        val e2 = store.addEntry("Background line 2", DefaultCategory.IDIOMS_ID)
        deck.onEntryAdded(e1.id)
        deck.onEntryAdded(e2.id)
        val expectedCurrent = deck.advance(store.load().activeEntries)!!

        viewModel.refreshOnResume(isWallpaperActive = true)
        runCurrent()

        assertTrue(viewModel.uiState.value.isWallpaperActive)
        assertEquals(2, viewModel.uiState.value.entries.size)
        assertEquals(expectedCurrent.id, viewModel.uiState.value.currentWallpaperEntry?.id)
    }

    @Test
    fun editDuringInFlightSyncTriggersFollowUpSync() = runTest(testDispatcher) {
        val tokenStore = InMemoryTokenStore(
            initialCredentials = GitHubCredentials(token = "ghp_inflight", gistId = "gist-inflight")
        )
        val firstUpdateEntered = CompletableDeferred<Unit>()
        val releaseFirstUpdate = CompletableDeferred<Unit>()
        val gistClient = FakeGitHubGistClient(
            onBeforeUpdate = { callIndex ->
                if (callIndex == 1) {
                    firstUpdateEntered.complete(Unit)
                    releaseFirstUpdate.await()
                }
            }
        )
        val (store, _, viewModel) = createHarness(
            tokenStore = tokenStore,
            gistClient = gistClient,
            debounceDelayMs = 1_500L
        )
        runCurrent()

        // Seed an initial local entry so sync #1 reaches updateGist (past mergeRemote).
        store.addEntry("Before sync", DefaultCategory.SENTENCES_ID)
        viewModel.syncNow()
        runCurrent()
        assertTrue(firstUpdateEntered.isCompleted)
        assertEquals(0, gistClient.updateCalls)

        // Add a new entry while sync #1 is suspended in updateGist, and advance past debounce.
        viewModel.addEntry("Added mid-sync", DefaultCategory.LYRICS_ID)
        runCurrent()
        advanceTimeBy(1_500L)
        runCurrent()

        // Release sync #1 and allow follow-up sync to run.
        releaseFirstUpdate.complete(Unit)
        advanceUntilIdle()

        assertEquals(2, gistClient.updateCalls)
        assertTrue(gistClient.updatedPayloads.last().contains("Added mid-sync"))
        assertTrue(viewModel.uiState.value.syncStatus is SyncStatus.Idle)
    }
}
