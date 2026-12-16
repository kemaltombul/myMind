package com.mymind.app.sync

import androidx.work.ListenableWorker
import com.mymind.app.core.DefaultCategory
import com.mymind.app.core.Entry
import com.mymind.app.core.GistFetchResult
import com.mymind.app.core.GitHubGistClient
import com.mymind.app.core.GitHubGistException
import com.mymind.app.core.LocalStore
import com.mymind.app.core.MyMindJson
import com.mymind.app.core.RemoteGist
import com.mymind.app.core.SyncDocument
import java.io.File
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private class FakeWorkerTokenStore(
    private var credentials: GitHubCredentials?
) : SecretTokenStore {
    private var lockFallback = false

    override fun loadCredentials(): GitHubCredentials? = credentials

    override fun saveCredentials(token: String, gistId: String?) {
        credentials = GitHubCredentials(token = token.trim(), gistId = gistId?.trim())
    }

    override fun clearCredentials() {
        credentials = null
    }

    override fun isHyperOsLockFallbackEnabled(): Boolean = lockFallback

    override fun setHyperOsLockFallbackEnabled(enabled: Boolean) {
        lockFallback = enabled
    }
}

private class StubWorkerGistClient(
    private val onFind: suspend (String) -> String? = { null },
    private val onFetch: suspend (String, String, String?) -> GistFetchResult = { _, _, _ ->
        GistFetchResult.NotModified
    },
    private val onUpdate: suspend (String, String, String) -> RemoteGist = { _, gistId, content ->
        RemoteGist(id = gistId, content = content, etag = "\"upd\"")
    }
) : GitHubGistClient {
    var findCount = 0
        private set

    override suspend fun findMyMindGist(token: String): String? {
        findCount += 1
        return onFind(token)
    }

    override suspend fun createGist(token: String, content: String): RemoteGist {
        return RemoteGist(id = "created-1", content = content, etag = "\"created\"")
    }

    override suspend fun fetchGist(token: String, gistId: String, ifNoneMatch: String?): GistFetchResult {
        return onFetch(token, gistId, ifNoneMatch)
    }

    override suspend fun updateGist(token: String, gistId: String, content: String): RemoteGist {
        return onUpdate(token, gistId, content)
    }
}

class SyncWorkerTest {

    @Rule
    @JvmField
    val tempDir = TemporaryFolder()

    private fun makeStore(): LocalStore = LocalStore(File(tempDir.newFolder(), "mymind-data.json"))

    @Test
    fun skipsNetworkAndSucceedsWhenNotConfigured() = runBlocking {
        val tokenStore = FakeWorkerTokenStore(credentials = null)
        val client = StubWorkerGistClient()
        var refreshCalled = false

        val result = SyncWorker.executeSync(
            tokenStore = tokenStore,
            localStore = makeStore(),
            gistClient = client,
            onLocalDataChanged = { refreshCalled = true }
        )

        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(0, client.findCount)
        assertFalse(refreshCalled)
    }

    @Test
    fun discoversGistSavesIdAndRefreshesWallpaperWhenRemoteChangesArrive() = runBlocking {
        val tokenStore = FakeWorkerTokenStore(
            credentials = GitHubCredentials(token = "ghp_worker", gistId = null)
        )
        val t0 = Instant.parse("2026-12-15T10:00:00Z")
        val remoteDoc = SyncDocument(
            schemaVersion = 1,
            categories = DefaultCategory.makeDefaults(t0),
            entries = listOf(
                Entry(
                    id = "remote-worker-1",
                    text = "Synced in background",
                    categoryId = DefaultCategory.SENTENCES_ID,
                    createdAt = "2026-12-15T10:00:00Z",
                    updatedAt = "2026-12-15T10:05:00Z",
                    deletedAt = null
                )
            )
        )
        val client = StubWorkerGistClient(
            onFind = { "discovered-gist-77" },
            onFetch = { _, gistId, _ ->
                GistFetchResult.Fetched(
                    RemoteGist(id = gistId, content = MyMindJson.encodeCanonical(remoteDoc), etag = "\"e1\"")
                )
            }
        )
        val store = makeStore()
        var refreshCalled = false

        val result = SyncWorker.executeSync(
            tokenStore = tokenStore,
            localStore = store,
            gistClient = client,
            onLocalDataChanged = { refreshCalled = true }
        )

        assertEquals(ListenableWorker.Result.success(), result)
        assertTrue(refreshCalled)
        assertEquals("discovered-gist-77", tokenStore.loadCredentials()?.gistId)
        assertEquals("Synced in background", store.load().activeEntries.single().text)
    }

    @Test
    fun returnsRetryOnNetworkFailureAndFailureOnUnauthorized() = runBlocking {
        val tokenStore = FakeWorkerTokenStore(
            credentials = GitHubCredentials(token = "ghp_worker", gistId = "gist-1")
        )
        val offlineClient = StubWorkerGistClient(
            onFetch = { _, _, _ -> throw IOException("No internet") }
        )
        val retryResult = SyncWorker.executeSync(
            tokenStore = tokenStore,
            localStore = makeStore(),
            gistClient = offlineClient,
            runAttemptCount = 0,
            onLocalDataChanged = {}
        )
        assertEquals(ListenableWorker.Result.retry(), retryResult)

        val authClient = StubWorkerGistClient(
            onFetch = { _, _, _ -> throw GitHubGistException.Unauthorized }
        )
        val failureResult = SyncWorker.executeSync(
            tokenStore = tokenStore,
            localStore = makeStore(),
            gistClient = authClient,
            runAttemptCount = 0,
            onLocalDataChanged = {}
        )
        assertEquals(ListenableWorker.Result.failure(), failureResult)
    }
}
