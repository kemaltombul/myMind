package com.mymind.app.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.util.Locale
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.serialization.encodeToString

sealed class LocalStoreException(message: String) : Exception(message) {
    data object EmptyEntryText : LocalStoreException("Entry text cannot be empty.")
    data object EmptyCategoryName : LocalStoreException("Category name cannot be empty.")
    data class CategoryNotFound(val id: String) : LocalStoreException("Category not found: $id")
    data class EntryNotFound(val id: String) : LocalStoreException("Entry not found: $id")
    data class CannotDeleteDefaultCategory(val id: String) :
        LocalStoreException("Built-in category cannot be deleted: $id")
    data class CannotModifyDefaultCategory(val id: String) :
        LocalStoreException("Built-in category cannot be renamed: $id")
}

data class MergeResult(
    val previous: SyncDocument,
    val merged: SyncDocument,
    val didChangeLocal: Boolean
)

internal fun writeTextAtomically(target: File, content: String) {
    val dir = target.parentFile ?: File(".")
    if (!dir.exists() && !dir.mkdirs() && !dir.exists()) {
        throw IOException("Failed to create parent directory: ${dir.absolutePath}")
    }

    val tempFile = File(dir, ".${target.name}.${UUID.randomUUID()}.tmp")
    try {
        FileOutputStream(tempFile).use { fos ->
            fos.write(content.toByteArray(Charsets.UTF_8))
            fos.flush()
            fos.fd.sync()
        }
        if (!tempFile.renameTo(target)) {
            try {
                Files.move(
                    tempFile.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    tempFile.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
        }
    } finally {
        if (tempFile.exists()) {
            tempFile.delete()
        }
    }
}

class LocalStore(val file: File) {
    private val lock = ReentrantLock()

    fun load(): SyncDocument = lock.withLock {
        unlockedLoad()
    }

    fun save(doc: SyncDocument) = lock.withLock {
        unlockedSave(doc)
    }

    fun mergeRemote(remote: SyncDocument): MergeResult = lock.withLock {
        val previous = unlockedLoad()
        val merged = SyncEngine.merge(local = previous, remote = remote)
        val didChangeLocal = merged.schemaVersion != previous.schemaVersion ||
            merged.entries.toSet() != previous.entries.toSet() ||
            merged.categories.toSet() != previous.categories.toSet()

        if (merged != previous) {
            unlockedSave(merged)
        }
        MergeResult(
            previous = previous,
            merged = merged,
            didChangeLocal = didChangeLocal
        )
    }

    fun addEntry(text: String, categoryId: String, now: Instant = Instant.now()): Entry {
        val trimmed = validatedText(text, LocalStoreException.EmptyEntryText)
        val timestamp = MyMindJson.formatInstant(now)

        return lock.withLock {
            val doc = unlockedLoad()
            requireActiveCategory(categoryId, doc)

            val entry = Entry(
                id = UUID.randomUUID().toString().lowercase(Locale.ROOT),
                text = trimmed,
                categoryId = categoryId,
                createdAt = timestamp,
                updatedAt = timestamp,
                deletedAt = null
            )
            unlockedSave(doc.copy(entries = doc.entries + entry))
            entry
        }
    }

    fun updateEntry(id: String, text: String, categoryId: String, now: Instant = Instant.now()) {
        val trimmed = validatedText(text, LocalStoreException.EmptyEntryText)
        val timestamp = MyMindJson.formatInstant(now)

        lock.withLock {
            val doc = unlockedLoad()
            requireActiveCategory(categoryId, doc)
            val index = doc.entries.indexOfFirst { it.id == id && it.deletedAt == null }
            if (index < 0) {
                throw LocalStoreException.EntryNotFound(id)
            }

            val updated = doc.entries.toMutableList()
            updated[index] = updated[index].copy(
                text = trimmed,
                categoryId = categoryId,
                updatedAt = timestamp
            )
            unlockedSave(doc.copy(entries = updated))
        }
    }

    fun deleteEntry(id: String, now: Instant = Instant.now()) {
        val timestamp = MyMindJson.formatInstant(now)

        lock.withLock {
            val doc = unlockedLoad()
            val index = doc.entries.indexOfFirst { it.id == id }
            if (index < 0) {
                throw LocalStoreException.EntryNotFound(id)
            }

            val updated = doc.entries.toMutableList()
            updated[index] = updated[index].copy(
                deletedAt = timestamp,
                updatedAt = timestamp
            )
            unlockedSave(doc.copy(entries = updated))
        }
    }

    fun restoreEntry(id: String, now: Instant = Instant.now()) {
        val timestamp = MyMindJson.formatInstant(now)

        lock.withLock {
            val doc = unlockedLoad()
            val index = doc.entries.indexOfFirst { it.id == id }
            if (index < 0) {
                throw LocalStoreException.EntryNotFound(id)
            }

            val existing = doc.entries[index]
            val categoryStillActive = doc.categories.any {
                it.id == existing.categoryId && it.deletedAt == null
            }
            val resolvedCategoryId = if (categoryStillActive) {
                existing.categoryId
            } else {
                DefaultCategory.SENTENCES_ID
            }

            val updated = doc.entries.toMutableList()
            updated[index] = existing.copy(
                categoryId = resolvedCategoryId,
                deletedAt = null,
                updatedAt = timestamp
            )
            unlockedSave(doc.copy(entries = updated))
        }
    }

    fun addCategory(name: String, now: Instant = Instant.now()): Category {
        val trimmed = validatedText(name, LocalStoreException.EmptyCategoryName)
        val timestamp = MyMindJson.formatInstant(now)

        return lock.withLock {
            val doc = unlockedLoad()
            val category = Category(
                id = "cat-${UUID.randomUUID().toString().lowercase(Locale.ROOT)}",
                name = trimmed,
                isDefault = false,
                createdAt = timestamp,
                updatedAt = timestamp,
                deletedAt = null
            )
            unlockedSave(doc.copy(categories = doc.categories + category))
            category
        }
    }

    fun renameCategory(id: String, name: String, now: Instant = Instant.now()) {
        val trimmed = validatedText(name, LocalStoreException.EmptyCategoryName)
        if (id in DefaultCategory.allIds) {
            throw LocalStoreException.CannotModifyDefaultCategory(id)
        }
        val timestamp = MyMindJson.formatInstant(now)

        lock.withLock {
            val doc = unlockedLoad()
            val index = doc.categories.indexOfFirst { it.id == id && it.deletedAt == null }
            if (index < 0) {
                throw LocalStoreException.CategoryNotFound(id)
            }
            if (doc.categories[index].isDefault) {
                throw LocalStoreException.CannotModifyDefaultCategory(id)
            }

            val updated = doc.categories.toMutableList()
            updated[index] = updated[index].copy(
                name = trimmed,
                updatedAt = timestamp
            )
            unlockedSave(doc.copy(categories = updated))
        }
    }

    fun deleteCategory(id: String, now: Instant = Instant.now()) {
        if (id in DefaultCategory.allIds) {
            throw LocalStoreException.CannotDeleteDefaultCategory(id)
        }
        val timestamp = MyMindJson.formatInstant(now)

        lock.withLock {
            val doc = unlockedLoad()
            val index = doc.categories.indexOfFirst { it.id == id && it.deletedAt == null }
            if (index < 0) {
                throw LocalStoreException.CategoryNotFound(id)
            }
            if (doc.categories[index].isDefault) {
                throw LocalStoreException.CannotDeleteDefaultCategory(id)
            }

            val updatedCategories = doc.categories.toMutableList()
            updatedCategories[index] = updatedCategories[index].copy(
                deletedAt = timestamp,
                updatedAt = timestamp
            )

            val updatedEntries = doc.entries.map { entry ->
                if (entry.categoryId == id && entry.deletedAt == null) {
                    entry.copy(
                        categoryId = DefaultCategory.SENTENCES_ID,
                        updatedAt = timestamp
                    )
                } else {
                    entry
                }
            }

            unlockedSave(
                doc.copy(
                    categories = updatedCategories,
                    entries = updatedEntries
                )
            )
        }
    }

    private fun validatedText(raw: String, emptyError: LocalStoreException): String {
        val trimmed = raw.trim { it.isWhitespace() }
        if (trimmed.isEmpty()) {
            throw emptyError
        }
        return trimmed
    }

    private fun requireActiveCategory(categoryId: String, doc: SyncDocument) {
        if (doc.categories.none { it.id == categoryId && it.deletedAt == null }) {
            throw LocalStoreException.CategoryNotFound(categoryId)
        }
    }

    private fun unlockedLoad(): SyncDocument {
        if (file.exists()) {
            val raw = file.readText(Charsets.UTF_8)
            return MyMindJson.prettyJson.decodeFromString<SyncDocument>(raw)
        }

        val initial = SyncDocument(
            schemaVersion = 1,
            categories = DefaultCategory.makeDefaults(Instant.now()),
            entries = emptyList()
        )
        unlockedSave(initial)
        return initial
    }

    private fun unlockedSave(doc: SyncDocument) {
        val jsonText = MyMindJson.prettyJson.encodeToString(doc)
        writeTextAtomically(file, jsonText)
    }
}
