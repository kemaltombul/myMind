package com.mymind.app.core

import java.io.IOException
import java.time.Instant
import java.time.format.DateTimeParseException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

data class RemoteGist(
    val id: String,
    val content: String,
    val etag: String? = null
)

sealed interface GistFetchResult {
    data class Fetched(val gist: RemoteGist) : GistFetchResult
    data object NotModified : GistFetchResult
}

sealed class GitHubGistException(message: String) : Exception(message) {
    data object Unauthorized :
        GitHubGistException("GitHub token expired — reconnect in Settings")
    data object NotFound :
        GitHubGistException("GitHub sync Gist not found — reconnect in Settings")
    data class HttpError(val statusCode: Int, val apiMessage: String?) :
        GitHubGistException(
            if (!apiMessage.isNullOrBlank()) {
                "GitHub sync failed (HTTP $statusCode): $apiMessage"
            } else {
                "GitHub sync failed (HTTP $statusCode)"
            }
        )
    data object InvalidResponse :
        GitHubGistException("Unexpected response from GitHub")
    data object MissingDataFile :
        GitHubGistException("Remote sync Gist is missing ${OkHttpGitHubGistClient.DATA_FILE_NAME}")
    data object EmptyResponseContent :
        GitHubGistException("Remote sync file is empty")
}

interface GitHubGistClient {
    suspend fun findMyMindGist(token: String): String?
    suspend fun createGist(token: String, content: String): RemoteGist
    suspend fun fetchGist(token: String, gistId: String, ifNoneMatch: String?): GistFetchResult
    suspend fun updateGist(token: String, gistId: String, content: String): RemoteGist
}

data class SyncOutcome(
    val status: SyncStatus,
    val gistId: String?,
    val document: SyncDocument?,
    val didChangeLocal: Boolean
)

object SyncEngine {
    fun merge(local: SyncDocument, remote: SyncDocument): SyncDocument {
        return SyncDocument(
            schemaVersion = maxOf(local.schemaVersion, remote.schemaVersion),
            categories = mergeRecords(local.categories, remote.categories, { it.id }, ::pickCategoryWinner),
            entries = mergeRecords(local.entries, remote.entries, { it.id }, ::pickEntryWinner)
        )
    }

    private inline fun <T> mergeRecords(
        local: List<T>,
        remote: List<T>,
        crossinline idSelector: (T) -> String,
        pickWinner: (T, T) -> T
    ): List<T> {
        val merged = LinkedHashMap<String, T>()
        for (record in local) {
            val id = idSelector(record)
            val existing = merged[id]
            merged[id] = if (existing == null) record else pickWinner(existing, record)
        }
        for (record in remote) {
            val id = idSelector(record)
            val existing = merged[id]
            merged[id] = if (existing == null) record else pickWinner(existing, record)
        }
        return merged.values.sortedBy(idSelector)
    }

    private fun pickCategoryWinner(lhs: Category, rhs: Category): Category {
        val updatedCmp = compareTimestamps(lhs.updatedAt, rhs.updatedAt)
        if (updatedCmp != 0) {
            return if (updatedCmp > 0) lhs else rhs
        }

        val lhsDeleted = lhs.deletedAt != null
        val rhsDeleted = rhs.deletedAt != null
        if (lhsDeleted != rhsDeleted) {
            return if (lhsDeleted) lhs else rhs
        }

        if (lhs.name != rhs.name) {
            return if (lhs.name > rhs.name) lhs else rhs
        }
        if (lhs.isDefault != rhs.isDefault) {
            return if (lhs.isDefault) lhs else rhs
        }

        val lDel = lhs.deletedAt
        val rDel = rhs.deletedAt
        if (lDel != null && rDel != null) {
            val deletedCmp = compareTimestamps(lDel, rDel)
            if (deletedCmp != 0) {
                return if (deletedCmp > 0) lhs else rhs
            }
        }

        val createdCmp = compareTimestamps(lhs.createdAt, rhs.createdAt)
        if (createdCmp != 0) {
            return if (createdCmp > 0) lhs else rhs
        }
        return lhs
    }

    private fun pickEntryWinner(lhs: Entry, rhs: Entry): Entry {
        val updatedCmp = compareTimestamps(lhs.updatedAt, rhs.updatedAt)
        if (updatedCmp != 0) {
            return if (updatedCmp > 0) lhs else rhs
        }

        val lhsDeleted = lhs.deletedAt != null
        val rhsDeleted = rhs.deletedAt != null
        if (lhsDeleted != rhsDeleted) {
            return if (lhsDeleted) lhs else rhs
        }

        if (lhs.text != rhs.text) {
            return if (lhs.text > rhs.text) lhs else rhs
        }
        if (lhs.categoryId != rhs.categoryId) {
            return if (lhs.categoryId > rhs.categoryId) lhs else rhs
        }

        val lDel = lhs.deletedAt
        val rDel = rhs.deletedAt
        if (lDel != null && rDel != null) {
            val deletedCmp = compareTimestamps(lDel, rDel)
            if (deletedCmp != 0) {
                return if (deletedCmp > 0) lhs else rhs
            }
        }

        val createdCmp = compareTimestamps(lhs.createdAt, rhs.createdAt)
        if (createdCmp != 0) {
            return if (createdCmp > 0) lhs else rhs
        }
        return lhs
    }

    private fun compareTimestamps(lhsRaw: String, rhsRaw: String): Int {
        if (lhsRaw == rhsRaw) return 0
        val lhsInstant = try {
            MyMindJson.parseInstant(lhsRaw)
        } catch (_: Exception) {
            null
        }
        val rhsInstant = try {
            MyMindJson.parseInstant(rhsRaw)
        } catch (_: Exception) {
            null
        }
        return if (lhsInstant != null && rhsInstant != null) {
            lhsInstant.compareTo(rhsInstant)
        } else {
            lhsRaw.compareTo(rhsRaw)
        }
    }
}

class OkHttpGitHubGistClient(
    private val httpClient: OkHttpClient = OkHttpClient(),
    private val baseHttpUrl: HttpUrl = DEFAULT_BASE_URL.toHttpUrl()
) : GitHubGistClient {

    constructor(
        httpClient: OkHttpClient = OkHttpClient(),
        baseUrl: String
    ) : this(httpClient = httpClient, baseHttpUrl = baseUrl.toHttpUrl())

    override suspend fun findMyMindGist(token: String): String? {
        for (page in 1..10) {
            val url = baseHttpUrl.newBuilder()
                .addPathSegment("gists")
                .addQueryParameter("per_page", "100")
                .addQueryParameter("page", page.toString())
                .build()

            val request = baseRequestBuilder(url, token).get().build()
            val (_, body) = executeForBody(request, allowNotModified = false)
            val list = MyMindJson.compactJson.decodeFromString<List<GistSummaryPayload>>(body)
            val match = list.firstOrNull {
                it.description == GIST_DESCRIPTION && it.files.containsKey(DATA_FILE_NAME)
            }
            if (match != null) {
                return match.id
            }
            if (list.size < 100) {
                break
            }
        }
        return null
    }

    override suspend fun createGist(token: String, content: String): RemoteGist {
        val url = baseHttpUrl.newBuilder()
            .addPathSegment("gists")
            .build()
        val payload = CreateGistRequest(
            description = GIST_DESCRIPTION,
            isPublic = false,
            files = mapOf(DATA_FILE_NAME to GistFileContentPayload(content))
        )
        val requestBody = MyMindJson.compactJson.encodeToString(payload).toRequestBody(JSON_MEDIA_TYPE)
        val request = baseRequestBuilder(url, token)
            .post(requestBody)
            .build()

        val (etag, body) = executeForBody(request, allowNotModified = false)
        val decoded = MyMindJson.compactJson.decodeFromString<GistDetailPayload>(body)
        val returnedContent = decoded.files[DATA_FILE_NAME]?.content ?: content
        return RemoteGist(id = decoded.id, content = returnedContent, etag = etag)
    }

    override suspend fun fetchGist(
        token: String,
        gistId: String,
        ifNoneMatch: String?
    ): GistFetchResult {
        val url = baseHttpUrl.newBuilder()
            .addPathSegment("gists")
            .addPathSegment(gistId)
            .build()

        val builder = baseRequestBuilder(url, token).get()
        if (!ifNoneMatch.isNullOrBlank()) {
            builder.header("If-None-Match", ifNoneMatch)
        }

        val result = execute(builder.build(), allowNotModified = true)
        if (result.statusCode == 304) {
            return GistFetchResult.NotModified
        }

        val decoded = MyMindJson.compactJson.decodeFromString<GistDetailPayload>(result.body)
        val file = decoded.files[DATA_FILE_NAME] ?: throw GitHubGistException.MissingDataFile

        val content = when {
            file.truncated == true && !file.rawUrl.isNullOrBlank() -> {
                val rawRequest = baseRequestBuilder(file.rawUrl.toHttpUrl(), token)
                    .header("Accept", "text/plain; charset=utf-8")
                    .get()
                    .build()
                executeForBody(rawRequest, allowNotModified = false).second
            }
            file.content != null -> file.content
            else -> throw GitHubGistException.EmptyResponseContent
        }

        return GistFetchResult.Fetched(
            RemoteGist(id = decoded.id, content = content, etag = result.etag)
        )
    }

    override suspend fun updateGist(token: String, gistId: String, content: String): RemoteGist {
        val url = baseHttpUrl.newBuilder()
            .addPathSegment("gists")
            .addPathSegment(gistId)
            .build()
        val payload = UpdateGistRequest(
            description = GIST_DESCRIPTION,
            files = mapOf(DATA_FILE_NAME to GistFileContentPayload(content))
        )
        val requestBody = MyMindJson.compactJson.encodeToString(payload).toRequestBody(JSON_MEDIA_TYPE)
        val request = baseRequestBuilder(url, token)
            .patch(requestBody)
            .build()

        val (etag, body) = executeForBody(request, allowNotModified = false)
        val decoded = MyMindJson.compactJson.decodeFromString<GistDetailPayload>(body)
        val returnedContent = decoded.files[DATA_FILE_NAME]?.content ?: content
        return RemoteGist(id = decoded.id, content = returnedContent, etag = etag)
    }

    private fun baseRequestBuilder(url: HttpUrl, token: String): Request.Builder {
        return Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "myMind-Android")
    }

    private suspend fun executeForBody(
        request: Request,
        allowNotModified: Boolean
    ): Pair<String?, String> {
        val result = execute(request, allowNotModified)
        return result.etag to result.body
    }

    private data class HttpResult(
        val statusCode: Int,
        val etag: String?,
        val body: String
    )

    private suspend fun execute(request: Request, allowNotModified: Boolean): HttpResult {
        val result = suspendCancellableCoroutine { continuation ->
            val call = httpClient.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { res ->
                        try {
                            val bodyString = res.body?.string().orEmpty()
                            val etag = res.header("ETag")
                            if (continuation.isActive) {
                                continuation.resume(
                                    HttpResult(
                                        statusCode = res.code,
                                        etag = etag,
                                        body = bodyString
                                    )
                                )
                            }
                        } catch (e: IOException) {
                            if (continuation.isActive) {
                                continuation.resumeWithException(e)
                            }
                        }
                    }
                }
            })
        }

        validateStatus(result.statusCode, result.body, allowNotModified)
        return result
    }

    private fun validateStatus(statusCode: Int, body: String, allowNotModified: Boolean) {
        if (allowNotModified && statusCode == 304) return
        if (statusCode in 200..299) return
        if (statusCode == 401 || statusCode == 403) {
            throw GitHubGistException.Unauthorized
        }
        if (statusCode == 404) {
            throw GitHubGistException.NotFound
        }
        val apiError = try {
            MyMindJson.compactJson.decodeFromString<GitHubErrorPayload>(body)
        } catch (_: Exception) {
            null
        }
        throw GitHubGistException.HttpError(statusCode, apiError?.message)
    }

    companion object {
        const val GIST_DESCRIPTION = "myMind Sync Data"
        const val DATA_FILE_NAME = "mymind-data.json"
        const val DEFAULT_BASE_URL = "https://api.github.com"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

class SyncCoordinator(
    private val store: LocalStore,
    private val client: GitHubGistClient
) {
    private val syncMutex = Mutex()
    private val etagByGistId = HashMap<String, String>()
    private val cachedRemoteDocByGistId = HashMap<String, SyncDocument>()

    suspend fun sync(token: String, gistId: String?): SyncOutcome = syncMutex.withLock {
        performSync(token = token, gistId = gistId)
    }

    private suspend fun performSync(token: String, gistId: String?): SyncOutcome {
        val trimmedToken = token.trim { it.isWhitespace() }
        if (trimmedToken.isEmpty()) {
            return SyncOutcome(
                status = SyncStatus.NotConfigured,
                gistId = gistId,
                document = null,
                didChangeLocal = false
            )
        }

        val initialLocal = try {
            store.load()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return SyncOutcome(
                status = SyncStatus.Error("Failed to load local data: ${e.message ?: "unknown error"}"),
                gistId = gistId,
                document = null,
                didChangeLocal = false
            )
        }

        var resolvedGistIdForError = gistId
        return try {
            val trimmedGistId = gistId?.trim { it.isWhitespace() }?.takeIf { it.isNotEmpty() }
            val resolvedGistId = trimmedGistId
                ?: client.findMyMindGist(trimmedToken)
                ?: run {
                    val latestLocal = store.load()
                    val canonicalContent = MyMindJson.encodeCanonical(latestLocal)
                    val created = client.createGist(trimmedToken, canonicalContent)
                    val canonicalLocal = SyncEngine.merge(local = latestLocal, remote = latestLocal)
                    created.etag?.let { etagByGistId[created.id] = it }
                    cachedRemoteDocByGistId[created.id] = canonicalLocal
                    return SyncOutcome(
                        status = SyncStatus.Idle(MyMindJson.formatInstant(Instant.now())),
                        gistId = created.id,
                        document = latestLocal,
                        didChangeLocal = false
                    )
                }

            resolvedGistIdForError = resolvedGistId

            val fetchResult = client.fetchGist(
                token = trimmedToken,
                gistId = resolvedGistId,
                ifNoneMatch = etagByGistId[resolvedGistId]
            )

            val remoteDoc = when (fetchResult) {
                is GistFetchResult.NotModified -> {
                    val cached = cachedRemoteDocByGistId[resolvedGistId]
                    if (cached != null) {
                        cached
                    } else {
                        when (val freshResult = client.fetchGist(trimmedToken, resolvedGistId, null)) {
                            is GistFetchResult.NotModified -> {
                                return SyncOutcome(
                                    status = SyncStatus.Idle(MyMindJson.formatInstant(Instant.now())),
                                    gistId = resolvedGistId,
                                    document = initialLocal,
                                    didChangeLocal = false
                                )
                            }
                            is GistFetchResult.Fetched -> {
                                val parsed = decodeRemoteDocument(freshResult.gist.content)
                                freshResult.gist.etag?.let { etagByGistId[resolvedGistId] = it }
                                cachedRemoteDocByGistId[resolvedGistId] = parsed
                                parsed
                            }
                        }
                    }
                }

                is GistFetchResult.Fetched -> {
                    val parsed = decodeRemoteDocument(fetchResult.gist.content)
                    fetchResult.gist.etag?.let { etagByGistId[resolvedGistId] = it }
                    cachedRemoteDocByGistId[resolvedGistId] = parsed
                    parsed
                }
            }

            val mergeResult = store.mergeRemote(remoteDoc)
            val mergedCanonical = MyMindJson.encodeCanonical(mergeResult.merged)
            val remoteCanonical = MyMindJson.encodeCanonical(remoteDoc)

            if (mergedCanonical != remoteCanonical) {
                val updated = client.updateGist(
                    token = trimmedToken,
                    gistId = resolvedGistId,
                    content = mergedCanonical
                )
                updated.etag?.let { etagByGistId[resolvedGistId] = it }
                cachedRemoteDocByGistId[resolvedGistId] = mergeResult.merged
            }

            SyncOutcome(
                status = SyncStatus.Idle(MyMindJson.formatInstant(Instant.now())),
                gistId = resolvedGistId,
                document = mergeResult.merged,
                didChangeLocal = mergeResult.didChangeLocal
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SyncOutcome(
                status = mapSyncError(e),
                gistId = resolvedGistIdForError,
                document = null,
                didChangeLocal = false
            )
        }
    }

    private fun decodeRemoteDocument(rawContent: String): SyncDocument {
        val decoded = MyMindJson.prettyJson.decodeFromString<SyncDocument>(rawContent)
        if (decoded.schemaVersion != 1) {
            throw RemoteSyncDataException.UnsupportedSchemaVersion(decoded.schemaVersion)
        }
        for (category in decoded.categories) {
            MyMindJson.parseInstant(category.createdAt)
            MyMindJson.parseInstant(category.updatedAt)
            category.deletedAt?.let { MyMindJson.parseInstant(it) }
        }
        for (entry in decoded.entries) {
            MyMindJson.parseInstant(entry.createdAt)
            MyMindJson.parseInstant(entry.updatedAt)
            entry.deletedAt?.let { MyMindJson.parseInstant(it) }
        }
        return decoded
    }

    private fun mapSyncError(error: Throwable): SyncStatus {
        return when (error) {
            is GitHubGistException.Unauthorized ->
                SyncStatus.Error("GitHub token expired — reconnect in Settings")
            is GitHubGistException ->
                SyncStatus.Error(error.message ?: "GitHub sync failed")
            is RemoteSyncDataException ->
                SyncStatus.Error(error.message ?: "Remote sync data is corrupted — local data kept safe")
            is SerializationException, is DateTimeParseException, is IllegalArgumentException ->
                SyncStatus.Error("Remote sync data is corrupted — local data kept safe")
            is IOException ->
                SyncStatus.OfflineSavedLocally
            else ->
                SyncStatus.Error(error.message ?: "Sync failed")
        }
    }
}

private sealed class RemoteSyncDataException(message: String) : Exception(message) {
    class UnsupportedSchemaVersion(version: Int) : RemoteSyncDataException(
        "Unsupported remote sync schema version $version — local data kept safe"
    )
}

@Serializable
private data class GistSummaryPayload(
    val id: String,
    val description: String? = null,
    val files: Map<String, GistSummaryFilePayload> = emptyMap()
)

@Serializable
private data class GistSummaryFilePayload(
    val filename: String? = null
)

@Serializable
private data class GistDetailPayload(
    val id: String,
    val description: String? = null,
    val files: Map<String, GistDetailFilePayload> = emptyMap()
)

@Serializable
private data class GistDetailFilePayload(
    val content: String? = null,
    val truncated: Boolean? = null,
    @SerialName("raw_url") val rawUrl: String? = null
)

@Serializable
private data class CreateGistRequest(
    val description: String,
    @SerialName("public") val isPublic: Boolean,
    val files: Map<String, GistFileContentPayload>
)

@Serializable
private data class UpdateGistRequest(
    val description: String,
    val files: Map<String, GistFileContentPayload>
)

@Serializable
private data class GistFileContentPayload(
    val content: String
)

@Serializable
private data class GitHubErrorPayload(
    val message: String? = null
)
