package com.mymind.app.core

import android.content.Context
import java.io.File
import java.util.concurrent.ConcurrentHashMap

object MyMindStorage {
    const val DATA_FILE_NAME = "mymind-data.json"
    const val DECK_FILE_NAME = "mymind-deck.json"

    private val localStores = ConcurrentHashMap<String, LocalStore>()
    private val deckRotators = ConcurrentHashMap<String, DeckRotator>()

    fun dataFile(context: Context): File {
        val baseContext = context.applicationContext ?: context
        return File(baseContext.filesDir, DATA_FILE_NAME)
    }

    fun deckFile(context: Context): File {
        val baseContext = context.applicationContext ?: context
        return File(baseContext.filesDir, DECK_FILE_NAME)
    }

    fun localStore(context: Context): LocalStore {
        val file = dataFile(context)
        return localStores.computeIfAbsent(file.absolutePath) { LocalStore(file) }
    }

    fun deckRotator(context: Context): DeckRotator {
        val file = deckFile(context)
        return deckRotators.computeIfAbsent(file.absolutePath) { DeckRotator(file) }
    }
}
