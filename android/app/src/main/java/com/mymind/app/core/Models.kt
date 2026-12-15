package com.mymind.app.core

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object DefaultCategory {
    const val SENTENCES_ID = "cat-sentences"
    const val IDIOMS_ID = "cat-idioms"
    const val LYRICS_ID = "cat-lyrics"

    const val SENTENCES_NAME = "Sentences"
    const val IDIOMS_NAME = "Idioms"
    const val LYRICS_NAME = "Lyrics"

    val allIds: Set<String> = setOf(SENTENCES_ID, IDIOMS_ID, LYRICS_ID)

    fun makeDefaults(now: Instant = Instant.now()): List<Category> {
        val timestamp = MyMindJson.formatInstant(now)
        return listOf(
            Category(
                id = SENTENCES_ID,
                name = SENTENCES_NAME,
                isDefault = true,
                createdAt = timestamp,
                updatedAt = timestamp,
                deletedAt = null
            ),
            Category(
                id = IDIOMS_ID,
                name = IDIOMS_NAME,
                isDefault = true,
                createdAt = timestamp,
                updatedAt = timestamp,
                deletedAt = null
            ),
            Category(
                id = LYRICS_ID,
                name = LYRICS_NAME,
                isDefault = true,
                createdAt = timestamp,
                updatedAt = timestamp,
                deletedAt = null
            )
        )
    }
}

@Serializable
data class Category(
    val id: String,
    val name: String,
    val isDefault: Boolean,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String? = null
)

@Serializable
data class Entry(
    val id: String,
    val text: String,
    val categoryId: String,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String? = null
)

@Serializable
data class SyncDocument(
    val schemaVersion: Int = 1,
    val categories: List<Category>,
    val entries: List<Entry>
) {
    val activeCategories: List<Category>
        get() = categories.filter { it.deletedAt == null }

    val activeEntries: List<Entry>
        get() = entries.filter { it.deletedAt == null }
}

sealed interface SyncStatus {
    data object NotConfigured : SyncStatus
    data class Idle(val lastSyncedIso: String?) : SyncStatus
    data object Syncing : SyncStatus
    data object OfflineSavedLocally : SyncStatus
    data class Error(val message: String) : SyncStatus
}

@OptIn(ExperimentalSerializationApi::class)
object MyMindJson {
    private val secondsFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC)

    private val millisFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    val prettyJson: Json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
        encodeDefaults = true
        explicitNulls = true
        ignoreUnknownKeys = true
    }

    val compactJson: Json = Json {
        prettyPrint = false
        encodeDefaults = true
        explicitNulls = true
        ignoreUnknownKeys = true
    }

    fun encodeCanonical(document: SyncDocument): String {
        val sorted = SyncDocument(
            schemaVersion = document.schemaVersion,
            categories = document.categories.sortedBy { it.id },
            entries = document.entries.sortedBy { it.id }
        )
        return prettyJson.encodeToString(sorted)
    }

    fun formatInstant(instant: Instant): String {
        val millisEpoch = instant.toEpochMilli()
        val rounded = Instant.ofEpochMilli(millisEpoch)
        val remainderMillis = Math.floorMod(millisEpoch, 1000L)
        return if (remainderMillis == 0L) {
            secondsFormatter.format(rounded)
        } else {
            millisFormatter.format(rounded)
        }
    }

    fun parseInstant(raw: String): Instant {
        return try {
            Instant.parse(raw)
        } catch (_: Exception) {
            OffsetDateTime.parse(raw).toInstant()
        }
    }
}
