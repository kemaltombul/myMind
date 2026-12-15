package com.mymind.app.core

import org.junit.Assert.assertEquals
import org.junit.Test

class BulkPasteParserTest {

    @Test
    fun byLineTrimsAndSkipsBlankLines() {
        val raw = "  First line  \r\n\n   \t  \nYoluna baş koy\r\n\n  Last line \n"
        val parsed = BulkPasteParser.parse(raw, BulkPasteMode.BY_LINE)

        assertEquals(
            listOf(
                "First line",
                "Yoluna baş koy",
                "Last line"
            ),
            parsed
        )
    }

    @Test
    fun byBlankLinePreservesMultiLineLyrics() {
        val raw = """
              First verse line 1  
              First verse line 2  

               
            Küçük yolların kahramanı${"\r"}
            büyük yolların şaklabanı${"\r\n\r\n"}
            Final single line
        """.trimIndent()

        val parsed = BulkPasteParser.parse(raw, BulkPasteMode.BY_BLANK_LINE)

        assertEquals(
            listOf(
                "First verse line 1\nFirst verse line 2",
                "Küçük yolların kahramanı\nbüyük yolların şaklabanı",
                "Final single line"
            ),
            parsed
        )
    }

    @Test
    fun emptyInputReturnsEmptyList() {
        assertEquals(emptyList<String>(), BulkPasteParser.parse("   \n\t\n  ", BulkPasteMode.BY_LINE))
        assertEquals(emptyList<String>(), BulkPasteParser.parse("   \n\n\t  ", BulkPasteMode.BY_BLANK_LINE))
    }
}
