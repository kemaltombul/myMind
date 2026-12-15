package com.mymind.app.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DeckRotatorTest {

    @Rule
    @JvmField
    val tempDir = TemporaryFolder()

    private fun makeStateFile(): File = File(tempDir.newFolder(), "deck-state.json")

    private fun makeEntry(id: String, text: String): Entry {
        val now = "2026-12-15T10:00:00Z"
        return Entry(
            id = id,
            text = text,
            categoryId = DefaultCategory.SENTENCES_ID,
            createdAt = now,
            updatedAt = now,
            deletedAt = null
        )
    }

    @Test
    fun visitsAllEntriesBeforeRepeatingAndNeverRepeatsBackToBackAcrossReshuffles() {
        val stateFile = makeStateFile()
        val rotator = DeckRotator(stateFile)
        val entries = listOf(
            makeEntry(id = "e1", text = "One"),
            makeEntry(id = "e2", text = "Two"),
            makeEntry(id = "e3", text = "Three"),
            makeEntry(id = "e4", text = "Four")
        )
        val expectedIds = entries.map { it.id }.toSet()

        val shownIds = ArrayList<String>(500)
        repeat(500) {
            val next = rotator.advance(entries)
            assertNotNull(next)
            shownIds.add(next!!.id)
        }

        assertEquals(500, shownIds.size)

        for (index in 1 until shownIds.size) {
            assertNotEquals(
                "Repeated back-to-back entry at step $index",
                shownIds[index - 1],
                shownIds[index]
            )
        }

        for (cycleStart in 0 until 500 step 4) {
            val cycle = shownIds.subList(cycleStart, cycleStart + 4).toSet()
            assertEquals("Cycle starting at $cycleStart missed entries", expectedIds, cycle)
        }

        val reloaded = DeckRotator(stateFile)
        assertEquals(shownIds.last(), reloaded.currentEntry(entries)?.id)
    }

    @Test
    fun deletingCurrentEntryImmediatelyAdvancesOrReturnsNullWhenEmpty() {
        val rotator = DeckRotator(makeStateFile())
        val e1 = makeEntry(id = "e1", text = "One")
        val e2 = makeEntry(id = "e2", text = "Two")
        val e3 = makeEntry(id = "e3", text = "Three")

        val first = rotator.currentEntry(listOf(e1, e2, e3))
        assertNotNull(first)
        val remainingAfterFirst = listOf(e1, e2, e3).filter { it.id != first!!.id }

        val second = rotator.onEntryDeleted(id = first!!.id, remaining = remainingAfterFirst)
        assertNotNull(second)
        assertNotEquals(first.id, second!!.id)
        assertTrue(remainingAfterFirst.any { it.id == second.id })
        assertEquals(second.id, rotator.currentEntry(remainingAfterFirst)?.id)

        val remainingAfterSecond = remainingAfterFirst.filter { it.id != second.id }
        val third = rotator.onEntryDeleted(id = second.id, remaining = remainingAfterSecond)
        assertNotNull(third)
        assertEquals(remainingAfterSecond[0].id, third!!.id)

        val afterLast = rotator.onEntryDeleted(id = third.id, remaining = emptyList())
        assertNull(afterLast)
        assertNull(rotator.currentEntry(emptyList()))
    }

    @Test
    fun singleEntryAlwaysReturnsThatEntryAndEmptyReturnsNull() {
        val rotator = DeckRotator(makeStateFile())
        assertNull(rotator.currentEntry(emptyList()))
        assertNull(rotator.advance(emptyList()))

        val solo = makeEntry(id = "solo", text = "Only line")
        assertEquals("solo", rotator.currentEntry(listOf(solo))?.id)

        repeat(10) {
            assertEquals("solo", rotator.advance(listOf(solo))?.id)
        }
    }

    @Test
    fun onEntryAddedIncludesNewEntryInCurrentCycleWithoutRepeatingShown() {
        val rotator = DeckRotator(makeStateFile())
        val e1 = makeEntry(id = "e1", text = "One")
        val e2 = makeEntry(id = "e2", text = "Two")
        val e3 = makeEntry(id = "e3", text = "Three")
        val e4 = makeEntry(id = "e4", text = "Four")

        val first = rotator.advance(listOf(e1, e2, e3))
        assertNotNull(first)
        rotator.onEntryAdded(e4.id)

        val cycleIds = mutableListOf(first!!.id)
        repeat(3) {
            val next = rotator.advance(listOf(e1, e2, e3, e4))
            assertNotNull(next)
            cycleIds.add(next!!.id)
        }

        assertEquals(setOf("e1", "e2", "e3", "e4"), cycleIds.toSet())
    }

    @Test
    fun ignoresSoftDeletedEntriesDuringRotation() {
        val rotator = DeckRotator(makeStateFile())
        val active = makeEntry(id = "a1", text = "Active 1")
        val deleted = Entry(
            id = "del-1",
            text = "Deleted",
            categoryId = DefaultCategory.SENTENCES_ID,
            createdAt = "2026-12-15T10:00:00Z",
            updatedAt = "2026-12-15T10:00:00Z",
            deletedAt = "2026-12-15T10:01:00Z"
        )

        assertEquals("a1", rotator.currentEntry(listOf(active, deleted))?.id)
        repeat(5) {
            assertEquals("a1", rotator.advance(listOf(active, deleted))?.id)
        }
    }
}
