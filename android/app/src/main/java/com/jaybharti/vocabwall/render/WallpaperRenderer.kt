package com.jaybharti.vocabwall.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Vertical extent of the drawn text block (canvas px) plus a few fit decisions, for tests. */
data class BlockMetrics(
    val top: Float,
    val bottom: Float,
    val headwordSizePx: Float,
    val headwordLines: Int,
    val exampleShown: Boolean,
)

/**
 * Plain-Canvas wallpaper renderer (design.md, "Wallpaper layout").
 *
 * Pure black background; one centred text block (part of speech, headword, hairline divider,
 * definition, example) placed in the middle 40% of the height. Every size is relative to the
 * canvas width and multiplied by the user font scale, then the fit algorithm shrinks/drops parts
 * until the block fits the 0.30 H … 0.70 H band.
 *
 * Vertical spacing is measured between *optical* text edges (ascender line of the first line to
 * descender line of the last line, measured from the actual font), not StaticLayout's padded
 * boxes, so the block is centred by what the eye sees.
 *
 * Composed frames are cached by (word, size, font scale), so fade frames only re-draw.
 * Thread-safe: public methods are synchronized.
 */
class WallpaperRenderer(private val fonts: Typefaces.Set) {

    fun draw(canvas: Canvas, width: Int, height: Int, word: RenderWord?, fontScale: Float, alpha: Float = 1f) {
        canvas.drawColor(Color.BLACK)
        if (width <= 0 || height <= 0) return
        val a = alpha.coerceIn(0f, 1f)
        if (a <= 0f) return
        synchronized(this) {
            drawFrame(canvas, frameFor(width, height, word, fontScale), width, a)
        }
    }

    fun measureBlock(width: Int, height: Int, word: RenderWord?, fontScale: Float): BlockMetrics {
        if (width <= 0 || height <= 0) return BlockMetrics(0f, 0f, 0f, 0, false)
        synchronized(this) {
            val f = frameFor(width, height, word, fontScale)
            return BlockMetrics(
                top = f.top,
                bottom = f.bottom,
                headwordSizePx = f.headSizePx,
                headwordLines = f.headLayout.lineCount,
                exampleShown = f.exampleShown,
            )
        }
    }

    fun renderBitmap(width: Int, height: Int, word: RenderWord?, fontScale: Float): Bitmap {
        val bitmap = Bitmap.createBitmap(max(1, width), max(1, height), Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap), width, height, word, fontScale)
        return bitmap
    }

    /** The headword exactly as it is broken into lines (for tests: no mid-word breaks). */
    internal fun headwordLineTexts(width: Int, height: Int, word: RenderWord?, fontScale: Float): List<String> {
        synchronized(this) {
            val l = frameFor(width, height, word, fontScale).headLayout
            val text = l.text
            return (0 until l.lineCount).map { text.subSequence(l.getLineStart(it), l.getLineEnd(it)).toString() }
        }
    }

    /** True if the headword had to be ellipsized (for tests; should never happen for real words). */
    internal fun headwordEllipsized(width: Int, height: Int, word: RenderWord?, fontScale: Float): Boolean {
        synchronized(this) {
            val l = frameFor(width, height, word, fontScale).headLayout
            return (0 until l.lineCount).any { l.getEllipsisCount(it) > 0 }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Model
    // ---------------------------------------------------------------------------------------------

    private data class CacheKey(val word: RenderWord?, val width: Int, val height: Int, val fontScale: Float)

    private sealed class Item {
        abstract val height: Float
    }

    /** A StaticLayout plus the optical top/bottom of its ink, relative to the layout's own top. */
    private class TextItem(
        val layout: StaticLayout,
        val paint: TextPaint,
        val baseColor: Int,
        val inkTop: Float,
        val inkBottom: Float,
    ) : Item() {
        override val height: Float get() = inkBottom - inkTop
    }

    private class DividerItem(val width: Float, val thickness: Float) : Item() {
        override val height: Float get() = thickness
    }

    private class Frame(
        val items: List<Item>,
        /** Item tops in canvas px (optical), parallel to [items]. */
        val tops: FloatArray,
        val top: Float,
        val bottom: Float,
        val headLayout: StaticLayout,
        val headSizePx: Float,
        val exampleShown: Boolean,
    )

    /** Pre-placement result of one fit attempt. */
    private class Block(
        val items: List<Item>,
        val gaps: FloatArray,
        val head: TextItem,
        val headSizePx: Float,
        val exampleShown: Boolean,
    ) {
        val contentHeight: Float = items.fold(0f) { acc, item -> acc + item.height } + gaps.sum()
    }

    private val cache = object : LinkedHashMap<CacheKey, Frame>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, Frame>?): Boolean = size > CACHE_SIZE
    }

    private val bounds = Rect()
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private fun frameFor(width: Int, height: Int, word: RenderWord?, fontScale: Float): Frame {
        val scale = if (fontScale.isNaN()) 1f else fontScale.coerceIn(MIN_SCALE, MAX_SCALE)
        val key = CacheKey(word, width, height, scale)
        cache[key]?.let { return it }
        val frame = place(compose(width, height, word, scale), width, height)
        cache[key] = frame
        return frame
    }

    // ---------------------------------------------------------------------------------------------
    // Drawing
    // ---------------------------------------------------------------------------------------------

    private fun drawFrame(canvas: Canvas, f: Frame, width: Int, alpha: Float) {
        val left = (width - columnWidth(width)) / 2f
        val centreX = width / 2f
        for (i in f.items.indices) {
            when (val item = f.items[i]) {
                is TextItem -> {
                    // StaticLayout re-reads its paint at draw time, so the cached layout can be faded
                    // by changing only the paint colour's alpha.
                    item.paint.color = withAlpha(item.baseColor, alpha)
                    canvas.save()
                    canvas.translate(left, (f.tops[i] - item.inkTop).roundToInt().toFloat())
                    item.layout.draw(canvas)
                    canvas.restore()
                }
                is DividerItem -> {
                    dividerPaint.color = withAlpha(DIVIDER_COLOR, alpha)
                    // Snap to whole pixels so the hairline stays crisp.
                    val y = f.tops[i].roundToInt().toFloat()
                    val half = (item.width / 2f).roundToInt().toFloat()
                    canvas.drawRect(centreX - half, y, centreX + half, y + item.thickness, dividerPaint)
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Composition and fit algorithm
    // ---------------------------------------------------------------------------------------------

    /**
     * Sizes are relative to a reference width: the canvas width, capped at 0.62 H so landscape or
     * unusually wide canvases don't blow the type up past the band. On every phone portrait
     * canvas (H/W ≥ 1.6) this is exactly W, as design.md specifies.
     */
    private fun unitOf(width: Int, height: Int): Float = min(width.toFloat(), height * 0.62f)

    private fun columnWidth(width: Int): Int = max(1, (width * COLUMN_FRACTION).roundToInt())

    private fun compose(width: Int, height: Int, word: RenderWord?, s: Float): Block {
        val u = unitOf(width, height)
        val column = columnWidth(width)
        val bandHeight = height * BAND_FRACTION

        if (word == null || word.word.isBlank()) return composeEmpty(u, column, s)

        val headText = word.word.trim()
        val pos = word.partOfSpeech?.trim()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.ENGLISH)
        val definition = word.definition.trim().takeIf { it.isNotEmpty() }
        val example = word.example?.let { quoteExample(it) }

        // Headword: largest size (3% steps) at which it fits the column in ≤ 2 lines without
        // breaking a word; below the floor only if a single word still cannot fit.
        val absMin = HEAD_ABS_MIN * u
        var headSize = fitHeadword(headText, HEAD_TARGET * u * s, max(absMin, HEAD_FLOOR * u * s), column)
        if (!headwordFits(headText, headSize, column)) {
            headSize = fitHeadword(headText, headSize, absMin, column)
        }

        var bodyScale = 1f
        var exampleLines = EXAMPLE_MAX_LINES
        var showExample = example != null
        var definitionLines = DEFINITION_MAX_LINES

        fun build(bs: Float = bodyScale) = buildBlock(
            u, column, s, pos, headText, headSize, definition, if (showExample) example else null,
            bs, definitionLines, exampleLines,
        )

        var block = build()
        if (block.contentHeight <= bandHeight) return block

        // (1) Shrink body + example together in 4% steps down to 75%.
        while (block.contentHeight > bandHeight && bodyScale > BODY_MIN_SCALE + EPS) {
            bodyScale = max(BODY_MIN_SCALE, bodyScale - BODY_STEP)
            block = build()
        }

        // (2) Example to 2 lines, then drop it.
        if (block.contentHeight > bandHeight && showExample && exampleLines > 2) {
            exampleLines = 2
            block = build()
        }
        if (block.contentHeight > bandHeight && showExample) {
            showExample = false
            block = build()
            // With the example gone there may be room to give the body back some size.
            if (block.contentHeight <= bandHeight) {
                var candidate = 1f
                while (candidate > bodyScale + EPS) {
                    val bigger = build(candidate)
                    if (bigger.contentHeight <= bandHeight) {
                        bodyScale = candidate
                        block = bigger
                        break
                    }
                    candidate -= BODY_STEP
                }
            }
        }

        // (3) Definition: ellipsized at 4 lines already; go to 3.
        if (block.contentHeight > bandHeight && definitionLines > 3) {
            definitionLines = 3
            block = build()
        }

        // (4) Shrink the headword further.
        while (block.contentHeight > bandHeight && headSize * HEAD_STEP >= absMin) {
            headSize *= HEAD_STEP
            block = build()
        }
        return block
    }

    private fun composeEmpty(u: Float, column: Int, s: Float): Block {
        val head = textItem(
            EMPTY_TITLE, wordPaint(EMPTY_HEAD * u * s), Color.WHITE, column,
            lineHeight = HEAD_LINE_HEIGHT, maxLines = 2, hyphenate = false, sample = SAMPLE_LOWER,
        )
        val message = textItem(
            EMPTY_MESSAGE,
            textPaint(fonts.body, EMPTY_BODY * u * s, BODY_TRACKING), EMPTY_MESSAGE_COLOR, column,
            lineHeight = DEFINITION_LINE_HEIGHT, maxLines = 3, hyphenate = false, sample = SAMPLE_LOWER,
        )
        val divider = divider(u)
        return Block(
            items = listOf(head, divider, message),
            gaps = floatArrayOf(GAP_HEAD_DIVIDER * u * s, GAP_DIVIDER_DEFINITION * u * s),
            head = head,
            headSizePx = head.paint.textSize,
            exampleShown = false,
        )
    }

    private fun buildBlock(
        u: Float,
        column: Int,
        s: Float,
        pos: String?,
        headText: String,
        headSize: Float,
        definition: String?,
        example: String?,
        bodyScale: Float,
        definitionLines: Int,
        exampleLines: Int,
    ): Block {
        val items = ArrayList<Item>(5)
        val gaps = ArrayList<Float>(4)

        if (pos != null) {
            items += textItem(
                pos, textPaint(fonts.label, POS_SIZE * u * s, POS_TRACKING), POS_COLOR, column,
                lineHeight = 1.2f, maxLines = 1, hyphenate = false, sample = SAMPLE_CAPS,
            )
            gaps += GAP_POS_HEAD * u * s
        }

        val head = headwordItem(headText, headSize, column)
        items += head
        gaps += GAP_HEAD_DIVIDER * u * s
        items += divider(u)

        if (definition != null) {
            gaps += GAP_DIVIDER_DEFINITION * u * s
            items += textItem(
                definition, textPaint(fonts.body, DEFINITION_SIZE * u * s * bodyScale, BODY_TRACKING),
                DEFINITION_COLOR, column,
                lineHeight = DEFINITION_LINE_HEIGHT, maxLines = definitionLines, hyphenate = true,
                sample = SAMPLE_LOWER,
            )
        }
        if (example != null) {
            gaps += (if (definition != null) GAP_DEFINITION_EXAMPLE else GAP_DIVIDER_DEFINITION) * u * s
            items += textItem(
                example, textPaint(fonts.example, EXAMPLE_SIZE * u * s * bodyScale, 0f),
                EXAMPLE_COLOR, column,
                lineHeight = EXAMPLE_LINE_HEIGHT, maxLines = exampleLines, hyphenate = true,
                sample = SAMPLE_LOWER,
            )
        }
        return Block(items, gaps.toFloatArray(), head, headSize, exampleShown = example != null)
    }

    /** Centres the block on 0.50 H, keeping it inside the band when it can't fully fit. */
    private fun place(block: Block, width: Int, height: Int): Frame {
        val bandTop = height * BAND_TOP
        val bandBottom = height * (BAND_TOP + BAND_FRACTION)
        var y = height / 2f - block.contentHeight / 2f
        if (y < bandTop) y = bandTop
        if (y + block.contentHeight > bandBottom) y = max(bandTop, bandBottom - block.contentHeight)
        val top = y
        val tops = FloatArray(block.items.size)
        for (i in block.items.indices) {
            tops[i] = y
            y += block.items[i].height
            if (i < block.gaps.size) y += block.gaps[i]
        }
        return Frame(
            items = block.items,
            tops = tops,
            top = top,
            bottom = top + block.contentHeight,
            headLayout = block.head.layout,
            headSizePx = block.headSizePx,
            exampleShown = block.exampleShown,
        )
    }

    // ---------------------------------------------------------------------------------------------
    // Headword fitting
    // ---------------------------------------------------------------------------------------------

    /** Shrinks from [start] in 3% steps until the headword fits or the next step would pass [floor]. */
    private fun fitHeadword(text: String, start: Float, floor: Float, column: Int): Float {
        var size = start
        while (!headwordFits(text, size, column) && size * HEAD_STEP >= floor) size *= HEAD_STEP
        return size
    }

    /**
     * Fits when every unbreakable token (split at spaces, and after hyphens) is narrower than the
     * column, so StaticLayout never has to break inside a word, and the result is ≤ 2 lines.
     */
    private fun headwordFits(text: String, size: Float, column: Int): Boolean {
        val paint = wordPaint(size)
        val limit = column - 1f
        for (token in headwordTokens(text)) {
            if (paint.measureText(token) > limit) return false
        }
        return buildLayout(text, paint, column, HEAD_LINE_HEIGHT, Int.MAX_VALUE, hyphenate = false, ellipsize = false)
            .lineCount <= HEAD_MAX_LINES
    }

    private fun headwordItem(text: String, size: Float, column: Int): TextItem =
        textItem(
            text, wordPaint(size), Color.WHITE, column,
            lineHeight = HEAD_LINE_HEIGHT, maxLines = HEAD_MAX_LINES, hyphenate = false, sample = SAMPLE_LOWER,
        )

    private fun wordPaint(size: Float): TextPaint = textPaint(fonts.word, size, HEAD_TRACKING)

    // ---------------------------------------------------------------------------------------------
    // Text helpers
    // ---------------------------------------------------------------------------------------------

    private fun textPaint(typeface: Typeface, sizePx: Float, tracking: Float): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.typeface = typeface
            textSize = max(1f, sizePx)
            letterSpacing = tracking // em
            color = Color.WHITE
        }

    private fun textItem(
        text: String,
        paint: TextPaint,
        color: Int,
        column: Int,
        lineHeight: Float,
        maxLines: Int,
        hyphenate: Boolean,
        sample: String,
    ): TextItem {
        paint.color = color
        val layout = buildLayout(text, paint, column, lineHeight, maxLines, hyphenate, ellipsize = true)
        paint.getTextBounds(sample, 0, sample.length, bounds)
        val ascender = -bounds.top.toFloat()
        paint.getTextBounds(SAMPLE_DESCENDERS, 0, SAMPLE_DESCENDERS.length, bounds)
        val descender = if (sample == SAMPLE_CAPS) 0f else bounds.bottom.toFloat()
        val last = layout.lineCount - 1
        val inkTop = layout.getLineBaseline(0) - ascender
        val inkBottom = layout.getLineBaseline(max(0, last)) + descender
        return TextItem(layout, paint, color, inkTop, inkBottom)
    }

    /**
     * Centred StaticLayout without font padding. [lineHeight] is a multiple of the font size; it
     * is converted to StaticLayout's multiplier of the font's natural (ascent + descent) height.
     */
    private fun buildLayout(
        text: CharSequence,
        paint: TextPaint,
        width: Int,
        lineHeight: Float,
        maxLines: Int,
        hyphenate: Boolean,
        ellipsize: Boolean,
    ): StaticLayout {
        val fm = paint.fontMetrics
        val natural = fm.descent - fm.ascent
        val multiplier = if (natural > 0f) (lineHeight * paint.textSize) / natural else 1f
        val builder = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .setLineSpacing(0f, multiplier)
            .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
            .setHyphenationFrequency(
                if (hyphenate) Layout.HYPHENATION_FREQUENCY_NORMAL else Layout.HYPHENATION_FREQUENCY_NONE
            )
            .setMaxLines(maxLines)
        if (ellipsize) {
            builder.setEllipsize(TextUtils.TruncateAt.END).setEllipsizedWidth(width)
        }
        return builder.build()
    }

    private fun divider(u: Float): DividerItem =
        DividerItem(width = DIVIDER_WIDTH * u, thickness = max(1f, (DIVIDER_THICKNESS * u).roundToInt().toFloat()))

    companion object {
        // Band (fractions of H)
        private const val BAND_TOP = 0.30f
        private const val BAND_FRACTION = 0.40f

        // Fractions of the reference width
        private const val COLUMN_FRACTION = 0.80f
        private const val POS_SIZE = 0.026f
        private const val HEAD_TARGET = 0.178f
        private const val HEAD_FLOOR = 0.080f
        private const val HEAD_ABS_MIN = 0.030f
        private const val DEFINITION_SIZE = 0.040f
        private const val EXAMPLE_SIZE = 0.045f
        private const val EMPTY_HEAD = 0.12f
        private const val EMPTY_BODY = 0.036f
        private const val DIVIDER_WIDTH = 0.10f
        private const val DIVIDER_THICKNESS = 0.0010f
        private const val GAP_POS_HEAD = 0.022f
        private const val GAP_HEAD_DIVIDER = 0.050f
        private const val GAP_DIVIDER_DEFINITION = 0.050f
        private const val GAP_DEFINITION_EXAMPLE = 0.036f

        // Tracking (em)
        private const val POS_TRACKING = 0.22f
        private const val HEAD_TRACKING = -0.01f
        private const val BODY_TRACKING = 0.005f

        // Line heights (multiples of font size)
        private const val HEAD_LINE_HEIGHT = 1.04f
        private const val DEFINITION_LINE_HEIGHT = 1.42f
        private const val EXAMPLE_LINE_HEIGHT = 1.40f

        private const val HEAD_MAX_LINES = 2
        private const val DEFINITION_MAX_LINES = 4
        private const val EXAMPLE_MAX_LINES = 3

        // Fit steps
        private const val HEAD_STEP = 0.97f
        private const val BODY_STEP = 0.04f
        private const val BODY_MIN_SCALE = 0.75f
        private const val EPS = 0.0001f

        private const val MIN_SCALE = 0.5f
        private const val MAX_SCALE = 2.0f
        private const val CACHE_SIZE = 6

        // Colours
        private val POS_COLOR = Color.rgb(0x8A, 0x8A, 0x8A)
        private val DEFINITION_COLOR = Color.rgb(0xCF, 0xCF, 0xCF)
        private val EXAMPLE_COLOR = Color.rgb(0x9A, 0x9A, 0x9A)
        private val EMPTY_MESSAGE_COLOR = Color.rgb(0x8A, 0x8A, 0x8A)
        private val DIVIDER_COLOR = Color.argb(46, 0xFF, 0xFF, 0xFF) // white @ 18%

        // Glyph samples for optical ascender / descender lines
        private const val SAMPLE_LOWER = "Hdlbkfth"
        private const val SAMPLE_CAPS = "HEXT"
        private const val SAMPLE_DESCENDERS = "gjpqyf"

        internal const val EMPTY_TITLE = "vocab wall"
        internal const val EMPTY_MESSAGE = "Open the app to connect your word list."

        private val WHITESPACE = Regex("\\s+")
        private val AFTER_HYPHEN = Regex("(?<=[-\u2010\u2011])")

        /** Tokens StaticLayout may not break inside: words split at spaces and after hyphens. */
        internal fun headwordTokens(text: String): List<String> =
            text.trim().split(WHITESPACE)
                .flatMap { it.split(AFTER_HYPHEN) }
                .filter { it.isNotEmpty() }

        /** Wraps the example in typographic quotes, removing any quotes it already has. */
        internal fun quoteExample(raw: String): String? {
            val inner = raw.trim().trim('"', '\u201C', '\u201D', '\u00AB', '\u00BB').trim()
            return if (inner.isEmpty()) null else "\u201C$inner\u201D"
        }

        private fun withAlpha(color: Int, alpha: Float): Int {
            val a = (Color.alpha(color) * alpha).roundToInt().coerceIn(0, 255)
            return (color and 0x00FFFFFF) or (a shl 24)
        }
    }
}
