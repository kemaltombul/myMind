package com.mymind.app.core

enum class BulkPasteMode {
    BY_LINE,
    BY_BLANK_LINE
}

object BulkPasteParser {
    fun parse(raw: String, mode: BulkPasteMode): List<String> {
        val normalized = raw
            .replace("\r\n", "\n")
            .replace("\r", "\n")

        val lines = normalized.split("\n")

        return when (mode) {
            BulkPasteMode.BY_LINE -> {
                lines
                    .map { it.trim { ch -> ch.isWhitespace() } }
                    .filter { it.isNotEmpty() }
            }

            BulkPasteMode.BY_BLANK_LINE -> {
                val results = mutableListOf<String>()
                val currentBlock = mutableListOf<String>()

                for (line in lines) {
                    val trimmed = line.trim { ch -> ch.isWhitespace() }
                    if (trimmed.isEmpty()) {
                        if (currentBlock.isNotEmpty()) {
                            results.add(currentBlock.joinToString("\n"))
                            currentBlock.clear()
                        }
                    } else {
                        currentBlock.add(trimmed)
                    }
                }

                if (currentBlock.isNotEmpty()) {
                    results.add(currentBlock.joinToString("\n"))
                }

                results
            }
        }
    }
}
