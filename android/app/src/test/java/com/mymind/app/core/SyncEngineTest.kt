package com.mymind.app.core

import java.io.File
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@Serializable
private data class MergeFixtureFile(
    val cases: List<MergeFixtureCase>
)

@Serializable
private data class MergeFixtureCase(
    val name: String,
    val local: SyncDocument,
    val remote: SyncDocument,
    val expected: SyncDocument
)

private class StubGitHubGistClient : GitHubGistClient {
    var findHandler: (suspend (String) -> String?)? = null
    var createHandler: (suspend (String, String) -> RemoteGist)? = null
    var fetchHandler: (suspend (String, String, String?) -> GistFetchResult)? = null
    var updateHandler: (suspend (String, String, String) -> RemoteGist)? = null

    val fetchIfNoneMatchHistory = mutableListOf<String?>()
    val updateContents = mutableListOf<String>()

    override suspend fun findMyMindGist(token: String): String? {
        return findHandler?.invoke(token)
    }

    override suspend fun createGist(token: String, content: String): RemoteGist {
        return createHandler?.invoke(token, content)
            ?: RemoteGist(id = "created-gist", content = content, etag = "\"created-etag\"")
    }

    override suspend fun fetchGist(token: String, gistId: String, ifNoneMatch: String?): GistFetchResult {
        synchronized(fetchIfNoneMatchHistory) {
            fetchIfNoneMatchHistory.add(ifNoneMatch)
        }
        return fetchHandler?.invoke(token, gistId, ifNoneMatch) ?: GistFetchResult.NotModified
    }

    override suspend fun updateGist(token: String, gistId: String, content: String): RemoteGist {
        synchronized(updateContents) {
            updateContents.add(content)
        }
        return updateHandler?.invoke(token, gistId, content)
            ?: RemoteGist(id = gistId, content = content, etag = "\"updated-etag\"")
    }
}

class SyncEngineTest {

    @Rule
    @JvmField
    val tempDir = TemporaryFolder()

    private fun makeStoreFile(): File = File(tempDir.newFolder(), "mymind-data.json")

    private fun locateSharedFixturesFile(): File {
        val candidates = listOf(
            File("shared/fixtures/sync-merge-fixtures.json"),
            File("../shared/fixtures/sync-merge-fixtures.json"),
            File("../../shared/fixtures/sync-merge-fixtures.json")
        )
        candidates.firstOrNull { it.isFile }?.let { return it }

        var cursor: File? = File(".").canonicalFile
        while (cursor != null) {
            val probe = File(cursor, "shared/fixtures/sync-merge-fixtures.json")
            if (probe.isFile) {
                return probe
            }
            cursor = cursor.parentFile
        }
        error("Unable to locate shared/fixtures/sync-merge-fixtures.json from ${File(".").absolutePath}")
    }

    @Test
    fun sharedCrossPlatformMergeFixtures() {
        val fixtureFile = Json.decodeFromString<MergeFixtureFile>(
            locateSharedFixturesFile().readText(Charsets.UTF_8)
        )

        assertEquals(
            listOf(
                "disjoint_adds",
                "lww_newer_wins",
                "offline_delete_tombstone_wins",
                "equal_timestamp_delete_tiebreak",
                "turkish_unicode_preserved"
            ),
            fixtureFile.cases.map { it.name }
        )

        for (testCase in fixtureFile.cases) {
            val merged = SyncEngine.merge(local = testCase.local, remote = testCase.remote)
            assertEquals(
                "Merge mismatch in fixture case '${testCase.name}'",
                testCase.expected,
                merged
            )

            val reMerged = SyncEngine.merge(local = merged, remote = testCase.remote)
            assertEquals(
                "Re-merge failed for '${testCase.name}'",
                testCase.expected,
                reMerged
            )

            val canonicalJson = MyMindJson.encodeCanonical(merged)
            assertTrue(canonicalJson.contains("\"deletedAt\": null"))
            assertTrue(canonicalJson.contains("\"schemaVersion\": 1"))
        }
    }

    @Test
    fun equalTimestampLiveTieBreakChoosesLexicographicallyLargerFields() {
        val ts = "2026-12-15T10:00:00Z"
        val catA = Category(id = "c1", name = "Alpha", isDefault = false, createdAt = ts, updatedAt = ts, deletedAt = null)
        val catB = Category(id = "c1", name = "Zeta", isDefault = false, createdAt = ts, updatedAt = ts, deletedAt = null)
        val entryA = Entry(id = "e1", text = "Alpha", categoryId = "cat-sentences", createdAt = ts, updatedAt = ts, deletedAt = null)
        val entryB = Entry(id = "e1", text = "Zeta", categoryId = "cat-idioms", createdAt = ts, updatedAt = ts, deletedAt = null)

        val merged = SyncEngine.merge(
            local = SyncDocument(schemaVersion = 1, categories = listOf(catA), entries = listOf(entryA)),
            remote = SyncDocument(schemaVersion = 1, categories = listOf(catB), entries = listOf(entryB))
        )

        assertEquals("Zeta", merged.categories.first().name)
        assertEquals("Zeta", merged.entries.first().text)
    }

    @Test
    fun corruptedRemoteJsonPreservesLocalDataAndReturnsError() = runBlocking {
        val store = LocalStore(makeStoreFile())
        val t0 = Instant.parse("2026-12-15T10:00:00Z")
        val saved = store.addEntry(text = "Keep me safe locally", categoryId = DefaultCategory.SENTENCES_ID, now = t0)

        val client = StubGitHubGistClient().apply {
            fetchHandler = { _, gistId, _ ->
                GistFetchResult.Fetched(RemoteGist(id = gistId, content = "{corrupted json!!!", etag = "\"bad\""))
            }
        }

        val coordinator = SyncCoordinator(store, client)
        val outcome = coordinator.sync(token = "ghp_valid", gistId = "gist-123")

        val status = outcome.status
        assertTrue("Expected Error status, got $status", status is SyncStatus.Error)
        assertTrue((status as SyncStatus.Error).message.isNotBlank())
        assertFalse(outcome.didChangeLocal)
        assertEquals(listOf(saved), store.load().entries)
    }

    @Test
    fun unsupportedSchemaVersionOrInvalidTimestampPreservesLocalData() = runBlocking {
        val store = LocalStore(makeStoreFile())
        val t0 = Instant.parse("2026-12-15T10:00:00Z")
        val saved = store.addEntry(text = "Do not wipe me", categoryId = DefaultCategory.SENTENCES_ID, now = t0)

        val client = StubGitHubGistClient()
        val coordinator = SyncCoordinator(store, client)

        client.fetchHandler = { _, gistId, _ ->
            GistFetchResult.Fetched(
                RemoteGist(
                    id = gistId,
                    content = """{"schemaVersion":99,"categories":[],"entries":[]}""",
                    etag = "\"v99\""
                )
            )
        }
        val schemaOutcome = coordinator.sync(token = "ghp_valid", gistId = "gist-123")
        assertEquals(
            SyncStatus.Error("Unsupported remote sync schema version 99 — local data kept safe"),
            schemaOutcome.status
        )
        assertEquals(listOf(saved), store.load().entries)

        client.fetchHandler = { _, gistId, _ ->
            GistFetchResult.Fetched(
                RemoteGist(
                    id = gistId,
                    content = """
                        {
                          "schemaVersion": 1,
                          "categories": [],
                          "entries": [
                            {
                              "id": "bad-ts",
                              "text": "Bad",
                              "categoryId": "cat-sentences",
                              "createdAt": "not-a-date",
                              "updatedAt": "2026-12-15T10:00:00Z",
                              "deletedAt": null
                            }
                          ]
                        }
                    """.trimIndent(),
                    etag = "\"bad-ts\""
                )
            )
        }
        val tsOutcome = coordinator.sync(token = "ghp_valid", gistId = "gist-123")
        assertEquals(
            SyncStatus.Error("Remote sync data is corrupted — local data kept safe"),
            tsOutcome.status
        )
        assertEquals(listOf(saved), store.load().entries)
    }

    @Test
    fun blankTokenReturnsNotConfiguredAndTruncatedGistFetchesRawUrl() = runBlocking {
        val store = LocalStore(makeStoreFile())
        val t0 = Instant.parse("2026-12-15T10:00:00Z")
        val saved = store.addEntry(text = "Local line", categoryId = DefaultCategory.SENTENCES_ID, now = t0)

        val server = MockWebServer()
        server.start()
        try {
            val rawDoc = MyMindJson.encodeCanonical(
                SyncDocument(
                    schemaVersion = 1,
                    categories = DefaultCategory.makeDefaults(now = t0),
                    entries = listOf(
                        Entry(
                            id = "remote-trunc",
                            text = "From truncated raw_url",
                            categoryId = DefaultCategory.LYRICS_ID,
                            createdAt = "2026-12-15T10:00:00Z",
                            updatedAt = "2026-12-15T10:05:00Z",
                            deletedAt = null
                        )
                    )
                )
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("ETag", "\"trunc-1\"")
                    .setBody(
                        """
                        {
                          "id": "gist-trunc",
                          "description": "myMind Sync Data",
                          "files": {
                            "mymind-data.json": {
                              "truncated": true,
                              "raw_url": "${server.url("/raw/mymind-data.json")}"
                            }
                          }
                        }
                        """.trimIndent()
                    )
            )
            server.enqueue(MockResponse().setResponseCode(200).setBody(rawDoc))
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("ETag", "\"trunc-2\"")
                    .setBody(
                        """
                        {
                          "id": "gist-trunc",
                          "description": "myMind Sync Data",
                          "files": {
                            "mymind-data.json": {
                              "content": "{}"
                            }
                          }
                        }
                        """.trimIndent()
                    )
            )

            val client = OkHttpGitHubGistClient(baseUrl = server.url("/").toString())
            val coordinator = SyncCoordinator(store, client)

            val notConfigured = coordinator.sync(token = "   ", gistId = null)
            assertEquals(SyncStatus.NotConfigured, notConfigured.status)
            assertFalse(notConfigured.didChangeLocal)

            val synced = coordinator.sync(token = "ghp_ok", gistId = "gist-trunc")
            assertTrue("Expected Idle, got ${synced.status}", synced.status is SyncStatus.Idle)
            assertTrue(synced.didChangeLocal)
            val entries = store.load().entries.associateBy { it.id }
            assertEquals(saved, entries[saved.id])
            assertEquals("From truncated raw_url", entries["remote-trunc"]?.text)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun http401And403ReturnTokenExpiredMessageWithoutLosingLocalData() = runBlocking {
        val store = LocalStore(makeStoreFile())
        val t0 = Instant.parse("2026-12-15T10:00:00Z")
        val saved = store.addEntry(text = "Survives 401", categoryId = DefaultCategory.SENTENCES_ID, now = t0)

        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"Bad credentials"}"""))
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"message":"Forbidden"}"""))
        server.start()
        try {
            val client = OkHttpGitHubGistClient(baseUrl = server.url("/").toString())
            val coordinator = SyncCoordinator(store, client)

            val outcome401 = coordinator.sync(token = "ghp_expired", gistId = "gist-123")
            assertEquals(
                SyncStatus.Error("GitHub token expired — reconnect in Settings"),
                outcome401.status
            )
            assertFalse(outcome401.didChangeLocal)
            assertEquals(listOf(saved), store.load().entries)

            val recorded = server.takeRequest()
            assertEquals("Bearer ghp_expired", recorded.getHeader("Authorization"))
            assertEquals("application/vnd.github+json", recorded.getHeader("Accept"))

            val outcome403 = coordinator.sync(token = "ghp_expired", gistId = "gist-123")
            assertEquals(
                SyncStatus.Error("GitHub token expired — reconnect in Settings"),
                outcome403.status
            )
            assertEquals(listOf(saved), store.load().entries)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun ioExceptionReturnsOfflineSavedLocallyWithoutLosingLocalData() = runBlocking {
        val store = LocalStore(makeStoreFile())
        val t0 = Instant.parse("2026-12-15T10:00:00Z")
        val saved = store.addEntry(text = "Offline entry", categoryId = DefaultCategory.IDIOMS_ID, now = t0)

        val client = StubGitHubGistClient().apply {
            fetchHandler = { _, _, _ -> throw IOException("Network unreachable") }
        }

        val coordinator = SyncCoordinator(store, client)
        val outcome = coordinator.sync(token = "ghp_token", gistId = "gist-123")

        assertEquals(SyncStatus.OfflineSavedLocally, outcome.status)
        assertFalse(outcome.didChangeLocal)
        assertEquals(listOf(saved), store.load().entries)
    }

    @Test
    fun skipsPatchWhenMergedEqualsRemoteAndUsesEtag() = runBlocking {
        val store = LocalStore(makeStoreFile())
        val t0 = Instant.parse("2026-12-15T10:00:00Z")
        store.addEntry(text = "Already synced line", categoryId = DefaultCategory.SENTENCES_ID, now = t0)
        val canonicalContent = MyMindJson.encodeCanonical(store.load())

        val client = StubGitHubGistClient().apply {
            fetchHandler = { _, gistId, ifNoneMatch ->
                if (ifNoneMatch == "\"etag-v1\"") {
                    GistFetchResult.NotModified
                } else {
                    GistFetchResult.Fetched(RemoteGist(id = gistId, content = canonicalContent, etag = "\"etag-v1\""))
                }
            }
        }

        val coordinator = SyncCoordinator(store, client)

        val first = coordinator.sync(token = "ghp_ok", gistId = "gist-1")
        assertTrue("Expected Idle status, got ${first.status}", first.status is SyncStatus.Idle)
        assertNotNull((first.status as SyncStatus.Idle).lastSyncedIso)
        assertEquals(listOf<String?>(null), client.fetchIfNoneMatchHistory)
        assertEquals(0, client.updateContents.size)

        val second = coordinator.sync(token = "ghp_ok", gistId = "gist-1")
        assertTrue("Expected Idle on 304, got ${second.status}", second.status is SyncStatus.Idle)
        assertEquals(listOf<String?>(null, "\"etag-v1\""), client.fetchIfNoneMatchHistory)
        assertEquals(0, client.updateContents.size)

        val t1 = Instant.parse("2026-12-15T10:01:00Z")
        store.addEntry(text = "Edited offline after ETag", categoryId = DefaultCategory.LYRICS_ID, now = t1)
        val third = coordinator.sync(token = "ghp_ok", gistId = "gist-1")
        assertTrue("Expected Idle after pushing local edit, got ${third.status}", third.status is SyncStatus.Idle)
        assertEquals(1, client.updateContents.size)
    }

    @Test
    fun okHttpClientDiscoversOrCreatesPrivateGistWithExactHeaders() = runBlocking {
        val store = LocalStore(makeStoreFile())
        store.load()

        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        server.enqueue(
            MockResponse()
                .setResponseCode(201)
                .addHeader("ETag", "\"created-1\"")
                .setBody(
                    """
                    {
                      "id": "new-private-gist",
                      "description": "myMind Sync Data",
                      "files": {
                        "mymind-data.json": {
                          "content": "{\"schemaVersion\":1,\"categories\":[],\"entries\":[]}"
                        }
                      }
                    }
                    """.trimIndent()
                )
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    [
                      {
                        "id": "wrong-desc",
                        "description": "Other Gist",
                        "files": { "mymind-data.json": { "filename": "mymind-data.json" } }
                      },
                      {
                        "id": "wrong-file",
                        "description": "myMind Sync Data",
                        "files": { "other.json": { "filename": "other.json" } }
                      },
                      {
                        "id": "matching-gist",
                        "description": "myMind Sync Data",
                        "files": { "mymind-data.json": { "filename": "mymind-data.json" } }
                      }
                    ]
                    """.trimIndent()
                )
        )
        server.start()

        try {
            val client = OkHttpGitHubGistClient(baseUrl = server.url("/").toString())
            val coordinator = SyncCoordinator(store, client)
            val outcome = coordinator.sync(token = "ghp_new", gistId = null)

            assertEquals("new-private-gist", outcome.gistId)
            assertTrue("Expected Idle status, got ${outcome.status}", outcome.status is SyncStatus.Idle)

            val listReq = server.takeRequest()
            assertEquals("GET", listReq.method)
            assertTrue(listReq.path!!.startsWith("/gists"))
            assertEquals("Bearer ghp_new", listReq.getHeader("Authorization"))
            assertEquals("application/vnd.github+json", listReq.getHeader("Accept"))

            val postReq = server.takeRequest()
            assertEquals("POST", postReq.method)
            assertEquals("/gists", postReq.path)
            val postBody = postReq.body.readUtf8()
            assertTrue(postBody.contains("\"public\":false"))
            assertTrue(postBody.contains("myMind Sync Data"))
            assertTrue(postBody.contains("mymind-data.json"))

            val found = client.findMyMindGist(token = "ghp_new")
            assertEquals("matching-gist", found)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun concurrentLocalMutationDuringSyncIsNeverClobbered() = runBlocking {
        val store = LocalStore(makeStoreFile())
        val t0 = Instant.parse("2026-12-15T10:00:00Z")
        repeat(20) { i ->
            store.addEntry(
                text = "Seeded entry $i",
                categoryId = DefaultCategory.SENTENCES_ID,
                now = t0
            )
        }

        val remoteEntry = Entry(
            id = "remote-entry-1",
            text = "Added remotely",
            categoryId = DefaultCategory.IDIOMS_ID,
            createdAt = MyMindJson.formatInstant(t0),
            updatedAt = MyMindJson.formatInstant(t0.plusSeconds(30)),
            deletedAt = null
        )
        val remoteDoc = SyncDocument(
            schemaVersion = 1,
            categories = DefaultCategory.makeDefaults(now = t0),
            entries = listOf(remoteEntry)
        )
        val remoteContent = MyMindJson.encodeCanonical(remoteDoc)

        var capturedMidFetchId: String? = null
        val client = StubGitHubGistClient().apply {
            fetchHandler = { _, gistId, _ ->
                val added = store.addEntry(
                    text = "Added mid-fetch",
                    categoryId = DefaultCategory.LYRICS_ID,
                    now = t0.plusSeconds(60)
                )
                capturedMidFetchId = added.id
                GistFetchResult.Fetched(RemoteGist(id = gistId, content = remoteContent, etag = "\"etag-race\""))
            }
        }
        val coordinator = SyncCoordinator(store, client)

        val syncJob = async(Dispatchers.IO) {
            coordinator.sync(token = "ghp_ok", gistId = "gist-race")
        }
        val writerJobs = (0 until 30).map { i ->
            async(Dispatchers.IO) {
                delay((i % 5).toLong())
                store.addEntry(
                    text = "Racing local write $i",
                    categoryId = DefaultCategory.SENTENCES_ID,
                    now = t0.plusSeconds((100 + i).toLong())
                ).id
            }
        }

        syncJob.await()
        val concurrentIds = writerJobs.awaitAll().toSet()

        client.fetchHandler = { _, gistId, _ ->
            val latestContent = synchronized(client.updateContents) {
                client.updateContents.lastOrNull() ?: remoteContent
            }
            GistFetchResult.Fetched(RemoteGist(id = gistId, content = latestContent, etag = "\"etag-race-2\""))
        }
        val followUp = coordinator.sync(token = "ghp_ok", gistId = "gist-race")
        assertTrue("Expected Idle on follow-up sync, got ${followUp.status}", followUp.status is SyncStatus.Idle)

        val finalLocal = store.load()
        val finalIds = finalLocal.entries.map { it.id }.toSet()

        assertNotNull(capturedMidFetchId)
        assertTrue("Mid-fetch local entry was lost", finalIds.contains(capturedMidFetchId))
        assertTrue("Remote entry was lost", finalIds.contains(remoteEntry.id))
        assertTrue("Concurrent local entries were overwritten by sync", finalIds.containsAll(concurrentIds))
        assertEquals(20 + 1 + 1 + 30, finalLocal.entries.size)
    }
}
