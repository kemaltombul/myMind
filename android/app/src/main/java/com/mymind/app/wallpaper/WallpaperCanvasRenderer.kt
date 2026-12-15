package com.mymind.app.wallpaper

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import com.mymind.app.R

class WallpaperCanvasRenderer(context: Context) {
    private val appContext: Context = context.applicationContext ?: context
    private val loraTypeface: Typeface =
        ResourcesCompat.getFont(appContext, R.font.lora_regular) ?: Typeface.SERIF

    fun draw(canvas: Canvas, width: Int, height: Int, text: String?) {
        canvas.drawColor(WallpaperSpec.BG_COLOR)

        val normalized = WallpaperTextLayout.normalizeText(text)
        if (width <= 0 || height <= 0 || normalized.isEmpty()) {
            return
        }

        val box = WallpaperTextLayout.computeBox(widthPx = width, heightPx = height)
        if (box.width <= 0 || box.height <= 0) {
            return
        }

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = WallpaperSpec.TEXT_COLOR
            typeface = loraTypeface
            letterSpacing = 0f
        }

        val minSizePx = WallpaperSpec.MIN_FONT_SIZE_PX
        val startSizePx = (height * WallpaperSpec.INITIAL_FONT_HEIGHT_RATIO).coerceAtLeast(minSizePx)

        var cachedSize = -1f
        var cachedLayout: StaticLayout? = null

        val fittedSize = WallpaperTextLayout.fitFontSize(
            text = normalized,
            boxWidth = box.width,
            boxHeight = box.height,
            startSizePx = startSizePx,
            minSizePx = minSizePx,
            measureTokenWidth = { token, fontSizePx ->
                paint.textSize = fontSizePx
                paint.measureText(token)
            },
            measureHeight = { body, fontSizePx, maxWidthPx ->
                val layout = buildStaticLayout(
                    text = body,
                    paint = paint,
                    fontSizePx = fontSizePx,
                    maxWidthPx = maxWidthPx
                )
                cachedSize = fontSizePx
                cachedLayout = layout

                val lineOverflow = fontSizePx > minSizePx &&
                    (0 until layout.lineCount).any { idx ->
                        layout.getLineMax(idx) > maxWidthPx.toFloat()
                    }
                if (lineOverflow) {
                    Float.POSITIVE_INFINITY
                } else {
                    layout.height.toFloat()
                }
            }
        )

        val layout = cachedLayout?.takeIf { cachedSize == fittedSize } ?: buildStaticLayout(
            text = normalized,
            paint = paint,
            fontSizePx = fittedSize,
            maxWidthPx = box.width
        )

        val drawTop = (box.bottom - layout.height).coerceAtLeast(box.top).toFloat()
        canvas.withClip(box.left, box.top, box.right, box.bottom) {
            translate(box.left.toFloat(), drawTop)
            layout.draw(this)
        }
    }

    fun renderBitmap(width: Int, height: Int, text: String?): Bitmap {
        require(width > 0 && height > 0) {
            "Wallpaper dimensions must be positive: ${width}x${height}"
        }
        val bitmap = createBitmap(width, height)
        draw(Canvas(bitmap), width = width, height = height, text = text)
        return bitmap
    }

    private fun buildStaticLayout(
        text: String,
        paint: TextPaint,
        fontSizePx: Float,
        maxWidthPx: Int
    ): StaticLayout {
        paint.textSize = fontSizePx
        val builder = StaticLayout.Builder
            .obtain(text, 0, text.length, paint, maxWidthPx.coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, WallpaperSpec.LINE_HEIGHT_MULTIPLIER)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .setIncludePad(true)
        applyBreakStrategy(builder)
        return builder.build()
    }

    @SuppressLint("WrongConstant")
    private fun applyBreakStrategy(builder: StaticLayout.Builder) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setBreakStrategy(LineBreaker.BREAK_STRATEGY_HIGH_QUALITY)
        } else {
            builder.setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
        }
    }
}
