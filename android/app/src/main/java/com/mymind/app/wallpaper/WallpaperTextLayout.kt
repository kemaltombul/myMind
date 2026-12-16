package com.mymind.app.wallpaper

import kotlin.math.roundToInt

object WallpaperSpec {
    const val BG_COLOR: Int = 0xFF1E1F22.toInt()
    const val TEXT_COLOR: Int = 0xFFECEEF2.toInt()
    const val HORIZONTAL_INSET_RATIO: Float = 0.09f
    const val MAX_WIDTH_RATIO: Float = 0.82f
    const val TOP_INSET_RATIO: Float = 0.44f
    const val BOTTOM_INSET_RATIO: Float = 0.17f
    const val LINE_HEIGHT_MULTIPLIER: Float = 1.45f
    const val INITIAL_FONT_HEIGHT_RATIO: Float = 0.036f
    const val MIN_FONT_SIZE_PX: Float = 18f
    const val FONT_SIZE_STEP_PX: Float = 2f
}

data class SafeBox(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int
) {
    val right: Int
        get() = left + width

    val bottom: Int
        get() = top + height
}

object WallpaperTextLayout {
    private val WHITESPACE_REGEX = Regex("\\s+")

    fun computeBox(widthPx: Int, heightPx: Int): SafeBox {
        if (widthPx <= 0 || heightPx <= 0) {
            return SafeBox(left = 0, top = 0, width = 0, height = 0)
        }

        val left = (widthPx * WallpaperSpec.HORIZONTAL_INSET_RATIO)
            .roundToInt()
            .coerceIn(0, widthPx)
        val width = (widthPx * WallpaperSpec.MAX_WIDTH_RATIO)
            .roundToInt()
            .coerceIn(0, widthPx - left)

        val top = (heightPx * WallpaperSpec.TOP_INSET_RATIO)
            .roundToInt()
            .coerceIn(0, heightPx)
        val bottom = (heightPx - (heightPx * WallpaperSpec.BOTTOM_INSET_RATIO).roundToInt())
            .coerceIn(top, heightPx)
        val height = (bottom - top).coerceAtLeast(0)

        return SafeBox(
            left = left,
            top = top,
            width = width,
            height = height
        )
    }

    fun normalizeText(raw: String?): String {
        if (raw == null) return ""
        return raw
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trim()
    }

    fun fitFontSize(
        text: String,
        boxWidth: Int,
        boxHeight: Int,
        startSizePx: Float,
        minSizePx: Float,
        measureHeight: (text: String, fontSizePx: Float, maxWidthPx: Int) -> Float
    ): Float {
        return fitFontSizeInternal(
            text = text,
            boxWidth = boxWidth,
            boxHeight = boxHeight,
            startSizePx = startSizePx,
            minSizePx = minSizePx,
            stepPx = WallpaperSpec.FONT_SIZE_STEP_PX,
            measureTokenWidth = null,
            measureHeight = measureHeight
        )
    }

    fun fitFontSize(
        text: String,
        boxWidth: Int,
        boxHeight: Int,
        startSizePx: Float,
        minSizePx: Float,
        stepPx: Float = WallpaperSpec.FONT_SIZE_STEP_PX,
        measureTokenWidth: (token: String, fontSizePx: Float) -> Float,
        measureHeight: (text: String, fontSizePx: Float, maxWidthPx: Int) -> Float
    ): Float {
        return fitFontSizeInternal(
            text = text,
            boxWidth = boxWidth,
            boxHeight = boxHeight,
            startSizePx = startSizePx,
            minSizePx = minSizePx,
            stepPx = stepPx,
            measureTokenWidth = measureTokenWidth,
            measureHeight = measureHeight
        )
    }

    private fun fitFontSizeInternal(
        text: String,
        boxWidth: Int,
        boxHeight: Int,
        startSizePx: Float,
        minSizePx: Float,
        stepPx: Float,
        measureTokenWidth: ((token: String, fontSizePx: Float) -> Float)?,
        measureHeight: (text: String, fontSizePx: Float, maxWidthPx: Int) -> Float
    ): Float {
        val safeMin = if (minSizePx.isFinite() && minSizePx > 0f) {
            minSizePx
        } else {
            WallpaperSpec.MIN_FONT_SIZE_PX
        }
        val safeStart = if (startSizePx.isFinite()) {
            startSizePx.coerceAtLeast(safeMin)
        } else {
            safeMin
        }
        val effectiveStep = if (stepPx.isFinite() && stepPx > 0f) {
            stepPx
        } else {
            WallpaperSpec.FONT_SIZE_STEP_PX
        }

        val normalized = normalizeText(text)
        if (normalized.isEmpty()) {
            return safeStart
        }
        if (boxWidth <= 0 || boxHeight <= 0) {
            return safeMin
        }

        val tokens = if (measureTokenWidth != null) {
            normalized.split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
        } else {
            emptyList()
        }

        var candidateSize = safeStart
        while (true) {
            val allTokensFit = measureTokenWidth == null || tokens.all { token ->
                val tokenWidth = measureTokenWidth(token, candidateSize)
                tokenWidth.isFinite() && tokenWidth <= boxWidth.toFloat()
            }

            if (!allTokensFit && candidateSize > safeMin) {
                candidateSize = (candidateSize - effectiveStep).coerceAtLeast(safeMin)
                continue
            }

            val measuredHeight = measureHeight(normalized, candidateSize, boxWidth)
            if (measuredHeight.isFinite() && measuredHeight <= boxHeight.toFloat()) {
                return candidateSize
            }

            if (candidateSize <= safeMin) {
                return safeMin
            }
            candidateSize = (candidateSize - effectiveStep).coerceAtLeast(safeMin)
        }
    }

    fun resolveDimensions(
        surfaceWidth: Int,
        surfaceHeight: Int,
        displayWidth: Int?,
        displayHeight: Int?,
        fallbackWidth: Int,
        fallbackHeight: Int
    ): Pair<Int, Int> {
        if (surfaceWidth > 0 && surfaceHeight > 0) {
            return surfaceWidth to surfaceHeight
        }
        if (displayWidth != null && displayHeight != null && displayWidth > 0 && displayHeight > 0) {
            return displayWidth to displayHeight
        }
        return fallbackWidth.coerceAtLeast(0) to fallbackHeight.coerceAtLeast(0)
    }
}
