package com.mymind.app.core

import java.io.File
import java.io.IOException
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString

@Serializable
private data class DeckState(
    var currentId: String? = null,
    val remainingQueue: MutableList<String> = mutableListOf(),
    val cycleSeenIds: MutableList<String> = mutableListOf()
)

class DeckRotator(val stateFile: File) {
    private val lock = ReentrantLock()

    fun currentEntry(entries: List<Entry>): Entry? = lock.withLock {
        val active = entries.filter { it.deletedAt == null }
        if (active.isEmpty()) {
            saveState(DeckState())
            return null
        }

        val state = loadState()
        val byId = active.associateBy { it.id }
        reconcile(state, active.map { it.id })

        val currentId = state.currentId
        if (currentId != null) {
            val current = byId[currentId]
            if (current != null) {
                saveState(state)
                return current
            }
        }

        return popNextEntry(state = state, active = active, byId = byId, previousId = null)
    }

    fun advance(entries: List<Entry>): Entry? = lock.withLock {
        val active = entries.filter { it.deletedAt == null }
        if (active.isEmpty()) {
            saveState(DeckState())
            return null
        }

        val state = loadState()
        val byId = active.associateBy { it.id }
        val previousId = state.currentId
        reconcile(state, active.map { it.id })

        return popNextEntry(state = state, active = active, byId = byId, previousId = previousId)
    }

    fun onEntryAdded(id: String) = lock.withLock {
        val state = loadState()
        state.cycleSeenIds.removeAll { it == id }
        if (state.currentId != id && id !in state.remainingQueue) {
            val insertionIndex = Random.nextInt(0, state.remainingQueue.size + 1)
            state.remainingQueue.add(insertionIndex, id)
        }
        saveState(state)
    }

    fun onEntryDeleted(id: String, remaining: List<Entry>): Entry? = lock.withLock {
        val state = loadState()
        val wasCurrent = (state.currentId == id)
        if (wasCurrent) {
            state.currentId = null
        }
        state.remainingQueue.removeAll { it == id }
        state.cycleSeenIds.removeAll { it == id }

        val active = remaining.filter { it.deletedAt == null && it.id != id }
        if (active.isEmpty()) {
            saveState(DeckState())
            return null
        }

        val byId = active.associateBy { it.id }
        reconcile(state, active.map { it.id })

        val currentId = state.currentId
        if (!wasCurrent && currentId != null) {
            val current = byId[currentId]
            if (current != null) {
                saveState(state)
                return current
            }
        }

        return popNextEntry(state = state, active = active, byId = byId, previousId = id)
    }

    private fun popNextEntry(
        state: DeckState,
        active: List<Entry>,
        byId: Map<String, Entry>,
        previousId: String?
    ): Entry? {
        if (state.remainingQueue.isEmpty()) {
            state.remainingQueue.addAll(makeFreshDeck(active.map { it.id }, previousId = previousId))
            state.cycleSeenIds.clear()
        }

        val nextId = state.remainingQueue.removeAt(0)
        state.currentId = nextId
        if (nextId !in state.cycleSeenIds) {
            state.cycleSeenIds.add(nextId)
        }
        saveState(state)
        return byId[nextId]
    }

    private fun reconcile(state: DeckState, activeIds: List<String>) {
        val activeSet = activeIds.toSet()

        if (state.currentId != null && state.currentId !in activeSet) {
            state.currentId = null
        }

        val seenSet = LinkedHashSet<String>()
        val filteredSeen = state.cycleSeenIds.filter { id ->
            id in activeSet && seenSet.add(id)
        }
        state.cycleSeenIds.clear()
        state.cycleSeenIds.addAll(filteredSeen)

        val currentId = state.currentId
        if (currentId != null && seenSet.add(currentId)) {
            state.cycleSeenIds.add(currentId)
        }

        val queuedSet = LinkedHashSet<String>()
        val filteredQueue = state.remainingQueue.filter { id ->
            id in activeSet &&
                id != state.currentId &&
                id !in seenSet &&
                queuedSet.add(id)
        }
        state.remainingQueue.clear()
        state.remainingQueue.addAll(filteredQueue)

        for (id in activeIds) {
            if (id != state.currentId && id !in seenSet && id !in queuedSet) {
                val insertionIndex = Random.nextInt(0, state.remainingQueue.size + 1)
                state.remainingQueue.add(insertionIndex, id)
                queuedSet.add(id)
            }
        }
    }

    private fun makeFreshDeck(activeIds: List<String>, previousId: String?): List<String> {
        val uniqueIds = activeIds.distinct().toMutableList()
        uniqueIds.shuffle(Random.Default)
        if (uniqueIds.size >= 2 && previousId != null && uniqueIds[0] == previousId) {
            val swapIndex = Random.nextInt(1, uniqueIds.size)
            val tmp = uniqueIds[0]
            uniqueIds[0] = uniqueIds[swapIndex]
            uniqueIds[swapIndex] = tmp
        }
        return uniqueIds
    }

    private fun loadState(): DeckState {
        if (!stateFile.exists()) {
            return DeckState()
        }
        return try {
            val raw = stateFile.readText(Charsets.UTF_8)
            MyMindJson.compactJson.decodeFromString<DeckState>(raw)
        } catch (_: IOException) {
            DeckState()
        } catch (_: SerializationException) {
            DeckState()
        }
    }

    private fun saveState(state: DeckState) {
        try {
            val json = MyMindJson.compactJson.encodeToString(state)
            writeTextAtomically(stateFile, json)
        } catch (_: IOException) {
            // Best-effort persistence for wallpaper deck rotation state.
        }
    }
}
