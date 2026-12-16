package com.mymind.app.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil

class WallpaperTextLayoutTest {

    private fun estimateTokenWidthPx(token: String, fontSizePx: Float): Float {
        return token.length * fontSizePx * 0.54f
    }

    private fun estimateWrappedHeightPx(
        text: String,
        fontSizePx: Float,
        maxWidthPx: Int
    ): Float {
        if (text.isEmpty() || maxWidthPx <= 0) return 0f
        val spaceWidth = fontSizePx * 0.28f
        val paragraphs = text.split("\n")
        var totalLines = 0

        for (paragraph in paragraphs) {
            val words = paragraph.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) {
                totalLines += 1
                continue
            }
            var currentLineWidth = 0f
            var linesInParagraph = 1
            for (word in words) {
                val wordWidth = estimateTokenWidthPx(word, fontSizePx)
                if (wordWidth > maxWidthPx) {
                    if (currentLineWidth > 0f) {
                        linesInParagraph += 1
                        currentLineWidth = 0f
                    }
                    val wrappedLinesForWord = ceil((wordWidth / maxWidthPx).toDouble()).toInt().coerceAtLeast(1)
                    linesInParagraph += (wrappedLinesForWord - 1)
                    currentLineWidth = wordWidth % maxWidthPx
                    if (currentLineWidth == 0f) {
                        currentLineWidth = maxWidthPx.toFloat()
                    }
                } else if (currentLineWidth == 0f) {
                    currentLineWidth = wordWidth
                } else if (currentLineWidth + spaceWidth + wordWidth <= maxWidthPx) {
                    currentLineWidth += spaceWidth + wordWidth
                } else {
                    linesInParagraph += 1
                    currentLineWidth = wordWidth
                }
            }
            totalLines += linesInParagraph
        }

        val singleLineHeight = fontSizePx * 1.25f * WallpaperSpec.LINE_HEIGHT_MULTIPLIER
        return totalLines * singleLineHeight
    }

    @Test
    fun computeBoxMatchesXiaomi13TSafeMargins() {
        assertEquals(0xFF1E1F22.toInt(), WallpaperSpec.BG_COLOR)
        assertEquals(0xFFECEEF2.toInt(), WallpaperSpec.TEXT_COLOR)
        assertEquals(0.09f, WallpaperSpec.HORIZONTAL_INSET_RATIO, 0.0001f)
        assertEquals(0.82f, WallpaperSpec.MAX_WIDTH_RATIO, 0.0001f)
        assertEquals(0.44f, WallpaperSpec.TOP_INSET_RATIO, 0.0001f)
        assertEquals(0.17f, WallpaperSpec.BOTTOM_INSET_RATIO, 0.0001f)
        assertEquals(1.45f, WallpaperSpec.LINE_HEIGHT_MULTIPLIER, 0.0001f)

        val box = WallpaperTextLayout.computeBox(widthPx = 1220, heightPx = 2712)

        assertEquals(110, box.left)
        assertEquals(1000, box.width)
        assertEquals(1193, box.top)
        assertEquals(2251, box.bottom)
        assertEquals(1110, box.right)
        assertEquals(1058, box.height)

        val emptyBox = WallpaperTextLayout.computeBox(widthPx = 0, heightPx = -100)
        assertEquals(0, emptyBox.left)
        assertEquals(0, emptyBox.top)
        assertEquals(0, emptyBox.width)
        assertEquals(0, emptyBox.height)
    }

    @Test
    fun longTenLineTurkishLyricScalesDownToFitInsideSafeBoxWithoutClipping() {
        val box = WallpaperTextLayout.computeBox(widthPx = 1220, heightPx = 2712)
        val startSizePx = 2712 * WallpaperSpec.INITIAL_FONT_HEIGHT_RATIO
        val minSizePx = WallpaperSpec.MIN_FONT_SIZE_PX

        val tenLineTurkishLyric = listOf(
            "Küçük yolların kahramanı olur bazen insan hiç beklemeden",
            "Büyük yolların şaklabanı kalır ardında sessiz gecelerden",
            "İnce bir yağmur yağar şehrin taş sokaklarına sabaha karşı",
            "Ğ harfi gibi yumuşak geçer zamanın izi eski duvarlardan",
            "Ümit dediğin şey bir kıvılcımdır karanlık pencerenin ardında",
            "Şarkılar susunca başlar asıl hikaye kalbin derinliklerinde",
            "Ömür dediğin bir nefeslik rüzgar gibidir dağların yamacında",
            "Çiçekler açar yine de en soğuk kışların tam ortasında",
            "Yoluna baş koymuş olanlar dönmez bir adım bile geriye",
            "Aydınlık yarınlar bekler sabırla yürüyenleri her sabah"
        ).joinToString("\n")

        val fittedSize = WallpaperTextLayout.fitFontSize(
            text = tenLineTurkishLyric,
            boxWidth = box.width,
            boxHeight = box.height,
            startSizePx = startSizePx,
            minSizePx = minSizePx,
            measureTokenWidth = ::estimateTokenWidthPx,
            measureHeight = ::estimateWrappedHeightPx
        )

        assertTrue("Expected font size ($fittedSize) to scale down below start ($startSizePx)", fittedSize < startSizePx)
        assertTrue("Expected font size ($fittedSize) >= min ($minSizePx)", fittedSize >= minSizePx)

        val renderedHeight = estimateWrappedHeightPx(tenLineTurkishLyric, fittedSize, box.width)
        assertTrue(
            "Expected rendered height ($renderedHeight) to fit inside safe box height (${box.height})",
            renderedHeight <= box.height
        )
    }

    @Test
    fun unbrokenFortyFiveCharTurkishWordFitsWithinBoxWidthWithoutOverflow() {
        val box = WallpaperTextLayout.computeBox(widthPx = 1220, heightPx = 2712)
        val startSizePx = 2712 * WallpaperSpec.INITIAL_FONT_HEIGHT_RATIO
        val minSizePx = WallpaperSpec.MIN_FONT_SIZE_PX

        val unbrokenWord = "Muvaffakiyetsizleştiriveremeyebileceklerimizd"
        assertEquals(45, unbrokenWord.length)

        val fittedSize = WallpaperTextLayout.fitFontSize(
            text = unbrokenWord,
            boxWidth = box.width,
            boxHeight = box.height,
            startSizePx = startSizePx,
            minSizePx = minSizePx,
            measureTokenWidth = ::estimateTokenWidthPx,
            measureHeight = ::estimateWrappedHeightPx
        )

        assertTrue("Expected font size ($fittedSize) to scale down below start ($startSizePx)", fittedSize < startSizePx)
        assertTrue("Expected font size ($fittedSize) >= min ($minSizePx)", fittedSize >= minSizePx)

        val wordWidth = estimateTokenWidthPx(unbrokenWord, fittedSize)
        assertTrue(
            "Expected 45-char Turkish word width ($wordWidth) to fit within safe box width (${box.width})",
            wordWidth <= box.width
        )

        val renderedHeight = estimateWrappedHeightPx(unbrokenWord, fittedSize, box.width)
        assertTrue(
            "Expected rendered height ($renderedHeight) to fit inside safe box height (${box.height})",
            renderedHeight <= box.height
        )
    }

    @Test
    fun sixArgFitFontSizeWorksForPureHeightFittingAndGuardsEmptyText() {
        val box = WallpaperTextLayout.computeBox(widthPx = 1220, heightPx = 2712)
        val startSizePx = 96f
        val minSizePx = 18f

        val blankResult = WallpaperTextLayout.fitFontSize(
            text = "   \n  ",
            boxWidth = box.width,
            boxHeight = box.height,
            startSizePx = startSizePx,
            minSizePx = minSizePx
        ) { _, _, _ -> 0f }
        assertEquals(startSizePx, blankResult, 0.01f)

        val multiLineResult = WallpaperTextLayout.fitFontSize(
            text = "Line 1\nLine 2\nLine 3\nLine 4\nLine 5\nLine 6\nLine 7\nLine 8\nLine 9\nLine 10",
            boxWidth = box.width,
            boxHeight = box.height,
            startSizePx = startSizePx,
            minSizePx = minSizePx
        ) { text, fontSizePx, maxWidthPx ->
            estimateWrappedHeightPx(text, fontSizePx, maxWidthPx)
        }
        assertTrue(multiLineResult < startSizePx)
        assertTrue(multiLineResult >= minSizePx)

        assertEquals("Line 1\nLine 2", WallpaperTextLayout.normalizeText("  Line 1\r\nLine 2  \r"))
        assertEquals(
            minSizePx,
            WallpaperTextLayout.fitFontSize(
                text = "Yoluna baş koy",
                boxWidth = 0,
                boxHeight = 0,
                startSizePx = Float.NaN,
                minSizePx = minSizePx
            ) { _, _, _ -> 0f },
            0.01f
        )
    }

    @Test
    fun resolveDimensionsPrefersSurfaceThenDisplayContextThenFallback() {
        assertEquals(
            1220 to 2712,
            WallpaperTextLayout.resolveDimensions(
                surfaceWidth = 1220,
                surfaceHeight = 2712,
                displayWidth = 1080,
                displayHeight = 2400,
                fallbackWidth = 720,
                fallbackHeight = 1280
            )
        )

        assertEquals(
            1080 to 2400,
            WallpaperTextLayout.resolveDimensions(
                surfaceWidth = 0,
                surfaceHeight = 0,
                displayWidth = 1080,
                displayHeight = 2400,
                fallbackWidth = 720,
                fallbackHeight = 1280
            )
        )

        assertEquals(
            720 to 1280,
            WallpaperTextLayout.resolveDimensions(
                surfaceWidth = 0,
                surfaceHeight = 2712,
                displayWidth = null,
                displayHeight = null,
                fallbackWidth = 720,
                fallbackHeight = 1280
            )
        )

        assertEquals(
            0 to 0,
            WallpaperTextLayout.resolveDimensions(
                surfaceWidth = -1,
                surfaceHeight = 0,
                displayWidth = 0,
                displayHeight = -10,
                fallbackWidth = -5,
                fallbackHeight = -1
            )
        )
    }
}
