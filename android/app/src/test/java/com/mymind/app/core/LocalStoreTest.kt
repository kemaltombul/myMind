package com.mymind.app.core

import java.io.File
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalStoreTest {

    @Rule
    @JvmField
    val tempDir = TemporaryFolder()

    private fun makeStoreFile(): File = File(tempDir.newFolder(), "mymind-data.json")

    @Test
    fun freshStoreBootstrapsThreeDefaultCategoriesAndZeroEntries() {
        val file = makeStoreFile()
        val store = LocalStore(file)

        val doc = store.load()

        assertEquals(1, doc.schemaVersion)
        assertTrue(doc.entries.isEmpty())
        assertEquals(3, doc.categories.size)

        val byId = doc.categories.associateBy { it.id }
        val sentences = byId[DefaultCategory.SENTENCES_ID]
        val idioms = byId[DefaultCategory.IDIOMS_ID]
        val lyrics = byId[DefaultCategory.LYRICS_ID]

        assertEquals("Sentences", sentences?.name)
        assertEquals(true, sentences?.isDefault)
        assertNull(sentences?.deletedAt)

        assertEquals("Idioms", idioms?.name)
        assertEquals(true, idioms?.isDefault)
        assertNull(idioms?.deletedAt)

        assertEquals("Lyrics", lyrics?.name)
        assertEquals(true, lyrics?.isDefault)
        assertNull(lyrics?.deletedAt)

        assertTrue(file.exists())
        val reloaded = store.load()
        assertEquals(doc, reloaded)
    }

    @Test
    fun deletingCustomCategoryReassignsEntriesToSentencesAndUpdatesTimestamps() {
        val store = LocalStore(makeStoreFile())
        val t0 = Instant.parse("2026-12-15T10:00:00Z")
        val t1 = Instant.parse("2026-12-15T10:10:00Z")

        val poetry = store.addCategory(name = "Poetry", now = t0)
        val e1 = store.addEntry(text = "Stillness is where clarity begins.", categoryId = poetry.id, now = t0)
        val e2 = store.addEntry(text = "Quiet minds notice subtle things.", categoryId = poetry.id, now = t0)
        val idiomEntry = store.addEntry(text = "Yoluna baş koy", categoryId = DefaultCategory.IDIOMS_ID, now = t0)

        store.deleteCategory(id = poetry.id, now = t1)

        val doc = store.load()
        val deletedCategory = doc.categories.first { it.id == poetry.id }
        assertEquals("2026-12-15T10:10:00Z", deletedCategory.deletedAt)
        assertEquals("2026-12-15T10:10:00Z", deletedCategory.updatedAt)
        assertFalse(doc.activeCategories.any { it.id == poetry.id })

        val loadedE1 = doc.entries.first { it.id == e1.id }
        assertEquals(DefaultCategory.SENTENCES_ID, loadedE1.categoryId)
        assertEquals("2026-12-15T10:00:00Z", loadedE1.createdAt)
        assertEquals("2026-12-15T10:10:00Z", loadedE1.updatedAt)
        assertNull(loadedE1.deletedAt)

        val loadedE2 = doc.entries.first { it.id == e2.id }
        assertEquals(DefaultCategory.SENTENCES_ID, loadedE2.categoryId)
        assertEquals("2026-12-15T10:00:00Z", loadedE2.createdAt)
        assertEquals("2026-12-15T10:10:00Z", loadedE2.updatedAt)

        val loadedIdiom = doc.entries.first { it.id == idiomEntry.id }
        assertEquals(DefaultCategory.IDIOMS_ID, loadedIdiom.categoryId)
        assertEquals("2026-12-15T10:00:00Z", loadedIdiom.updatedAt)
    }

    @Test
    fun refusesDeletingAndRenamingDefaultCategories() {
        val store = LocalStore(makeStoreFile())
        val t0 = Instant.parse("2026-12-15T10:00:00Z")
        store.load()

        val defaults = listOf(
            DefaultCategory.SENTENCES_ID,
            DefaultCategory.IDIOMS_ID,
            DefaultCategory.LYRICS_ID
        )
        for (defaultId in defaults) {
            try {
                store.deleteCategory(id = defaultId, now = t0)
                fail("Expected CannotDeleteDefaultCategory for $defaultId")
            } catch (expected: LocalStoreException.CannotDeleteDefaultCategory) {
                assertEquals(defaultId, expected.id)
            }

            try {
                store.renameCategory(id = defaultId, name = "Custom Name", now = t0)
                fail("Expected CannotModifyDefaultCategory for $defaultId")
            } catch (expected: LocalStoreException.CannotModifyDefaultCategory) {
                assertEquals(defaultId, expected.id)
            }
        }

        val doc = store.load()
        assertEquals(3, doc.activeCategories.size)
    }

    @Test
    fun softDeleteAndRestoreEntryPreservesTurkishUnicode() {
        val store = LocalStore(makeStoreFile())
        val t0 = Instant.parse("2026-12-15T10:00:00Z")
        val t1 = Instant.parse("2026-12-15T10:02:00Z")
        val t2 = Instant.parse("2026-12-15T10:04:00Z")
        val turkishText = "Küçük yolların kahramanı büyük yolların şaklabanı — İğne Şelale Önü Ünlü Ğ"

        val created = store.addEntry(
            text = turkishText,
            categoryId = DefaultCategory.SENTENCES_ID,
            now = t0
        )
        assertEquals(turkishText, created.text)

        store.deleteEntry(id = created.id, now = t1)
        val afterDelete = store.load()
        val deletedEntry = afterDelete.entries.first { it.id == created.id }
        assertEquals("2026-12-15T10:02:00Z", deletedEntry.deletedAt)
        assertEquals("2026-12-15T10:02:00Z", deletedEntry.updatedAt)
        assertEquals(turkishText, deletedEntry.text)
        assertTrue(afterDelete.activeEntries.isEmpty())

        store.restoreEntry(id = created.id, now = t2)
        val afterRestore = store.load()
        val restoredEntry = afterRestore.entries.first { it.id == created.id }
        assertNull(restoredEntry.deletedAt)
        assertEquals("2026-12-15T10:04:00Z", restoredEntry.updatedAt)
        assertEquals(turkishText, restoredEntry.text)
        assertEquals(1, afterRestore.activeEntries.size)
    }

    @Test
    fun restoreEntryFallsBackToSentencesWhenOriginalCategoryWasDeleted() {
        val store = LocalStore(makeStoreFile())
        val t0 = Instant.parse("2026-12-15T10:00:00Z")
        val t1 = Instant.parse("2026-12-15T10:01:00Z")
        val t2 = Instant.parse("2026-12-15T10:02:00Z")
        val t3 = Instant.parse("2026-12-15T10:03:00Z")

        val custom = store.addCategory(name = "Temp", now = t0)
        val entry = store.addEntry(text = "Line to restore", categoryId = custom.id, now = t0)
        store.deleteEntry(id = entry.id, now = t1)
        store.deleteCategory(id = custom.id, now = t2)
        store.restoreEntry(id = entry.id, now = t3)

        val restored = store.load().entries.first { it.id == entry.id }
        assertNull(restored.deletedAt)
        assertEquals(DefaultCategory.SENTENCES_ID, restored.categoryId)
        assertEquals("2026-12-15T10:03:00Z", restored.updatedAt)
    }

    @Test
    fun updateRenameAndJsonSerializationPreservesNullDeletedAt() {
        val file = makeStoreFile()
        val store = LocalStore(file)
        val t0 = Instant.parse("2026-12-15T10:00:00Z")
        val t1 = Instant.parse("2026-12-15T10:05:00Z")

        val custom = store.addCategory(name = "Quotes", now = t0)
        store.renameCategory(id = custom.id, name = "Şiirler", now = t1)
        val entry = store.addEntry(text = "First", categoryId = custom.id, now = t0)
        store.updateEntry(
            id = entry.id,
            text = "Updated\nSecond line",
            categoryId = DefaultCategory.LYRICS_ID,
            now = t1
        )

        val doc = store.load()
        assertEquals("Şiirler", doc.categories.first { it.id == custom.id }.name)
        assertEquals("2026-12-15T10:05:00Z", doc.categories.first { it.id == custom.id }.updatedAt)
        assertEquals("Updated\nSecond line", doc.entries.first { it.id == entry.id }.text)
        assertEquals(DefaultCategory.LYRICS_ID, doc.entries.first { it.id == entry.id }.categoryId)

        val raw = file.readText(Charsets.UTF_8)
        assertTrue(raw.contains("\"deletedAt\": null") || raw.contains("\"deletedAt\":null"))
        assertTrue(raw.contains("\"schemaVersion\""))
        assertTrue(raw.contains("Z\""))

        val fractionalNow = Instant.parse("2026-12-15T10:05:00.334Z")
        val fractionalEntry = store.addEntry(
            text = "Fractional second round-trip",
            categoryId = DefaultCategory.SENTENCES_ID,
            now = fractionalNow
        )
        val reloaded = store.load()
        assertEquals(fractionalEntry, reloaded.entries.first { it.id == fractionalEntry.id })
    }

    @Test
    fun mergeRemoteAtomicallyPreservesConcurrentMutations() = runBlocking {
        val store = LocalStore(makeStoreFile())
        store.load()

        val baseTime = Instant.parse("2026-12-15T10:00:00Z")
        val remoteEntries = (0 until 25).map { idx ->
            val ts = MyMindJson.formatInstant(baseTime)
            Entry(
                id = "remote-%02d".format(idx),
                text = "Remote entry $idx",
                categoryId = DefaultCategory.SENTENCES_ID,
                createdAt = ts,
                updatedAt = ts,
                deletedAt = null
            )
        }
        val remoteDoc = SyncDocument(
            schemaVersion = 1,
            categories = DefaultCategory.makeDefaults(now = baseTime),
            entries = remoteEntries
        )

        val localCount = 40
        val addTasks = (0 until localCount).map { i ->
            async(Dispatchers.IO) {
                val entry = store.addEntry(
                    text = "Local concurrent $i",
                    categoryId = DefaultCategory.SENTENCES_ID,
                    now = baseTime.plusSeconds((i + 1).toLong())
                )
                entry.id
            }
        }
        val mergeTasks = (0 until 10).map { batch ->
            async(Dispatchers.IO) {
                val slice = SyncDocument(
                    schemaVersion = 1,
                    categories = remoteDoc.categories,
                    entries = remoteEntries.take(batch * 2 + 5)
                )
                store.mergeRemote(slice)
            }
        }

        val createdLocalIds = addTasks.awaitAll().toSet()
        mergeTasks.awaitAll()

        val finalResult = store.mergeRemote(remoteDoc)
        val persisted = store.load()
        assertEquals(finalResult.merged, persisted)

        val persistedIds = persisted.entries.map { it.id }.toSet()
        assertEquals(localCount, createdLocalIds.size)
        assertTrue(
            "Concurrent local entries were overwritten",
            persistedIds.containsAll(createdLocalIds)
        )
        assertTrue(
            "Remote entries missing after merge",
            persistedIds.containsAll(remoteEntries.map { it.id })
        )
    }
}
