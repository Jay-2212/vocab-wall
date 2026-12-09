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
 * Tips ([RenderWord.isTip]) use the same canvas and fit machinery with their own layout: a
 * "TIP · TAG" label, a short hairline, a smaller serif title, the body and an optional italic
 * example, centred in the tighter 0.33 H … 0.67 H band.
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

    /**
     * The headword exactly as it is broken into lines (for tests: no mid-word breaks). The
     * internal U+200B break hints are stripped, so the lines join back to the original text.
     */
    internal fun headwordLineTexts(width: Int, height: Int, word: RenderWord?, fontScale: Float): List<String> {
        synchronized(this) {
            val l = frameFor(width, height, word, fontScale).headLayout
            val text = l.text
            return (0 until l.lineCount).map {
                stripBreakHints(text.subSequence(l.getLineStart(it), l.getLineEnd(it)).toString())
            }
        }
    }

    /** Full text of every text layout in the frame, top to bottom, with break hints stripped (for tests). */
    internal fun drawnTexts(width: Int, height: Int, word: RenderWord?, fontScale: Float): List<String> {
        synchronized(this) {
            return frameFor(width, height, word, fontScale).items
                .filterIsInstance<TextItem>()
                .map { stripBreakHints(it.layout.text.toString()) }
        }
    }

    /**
     * True if any text in the frame was shortened: either a StaticLayout ellipsis or the
     * word-boundary truncation of the definition (for tests).
     */
    internal fun anyTextEllipsized(width: Int, height: Int, word: RenderWord?, fontScale: Float): Boolean {
        synchronized(this) {
            return frameFor(width, height, word, fontScale).items.filterIsInstance<TextItem>().any { item ->
                item.truncated || (0 until item.layout.lineCount).any { item.layout.getEllipsisCount(it) > 0 }
            }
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
        /** True when the text was cut short at a word boundary and ends with "…". */
        val truncated: Boolean = false,
    ) : Item() {
        override val height: Float get() = inkBottom - inkTop
    }

    private class DividerItem(val width: Float, val thickness: Float, val color: Int = DIVIDER_COLOR) : Item() {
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
        val definition: TextItem? = null,
        val example: TextItem? = null,
        /** Band the block must stay in, as fractions of the canvas height. */
        val bandTop: Float = BAND_TOP,
        val bandFraction: Float = BAND_FRACTION,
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
                    dividerPaint.color = withAlpha(item.color, alpha)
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

    /**
     * Fit algorithm. Text is never ellipsized while any other option is left:
     *
     * 1. Headword: largest size (3% steps from 0.178 W × scale, floor 0.080 W × scale) at which it
     *    fits the column in ≤ 2 lines, breaking only at spaces or after hyphens. A single word that
     *    can't fit at the floor shrinks further rather than breaking.
     * 2. With the example: try body + example at 100%, 96%, … 75% and take the first scale at
     *    which the block fits the band, the example needs ≤ 3 lines and the definition needs ≤ 4
     *    lines (≤ 5 lines once the body is at ≤ 85%). The example is never ellipsized.
     * 3. Otherwise drop the example and take the largest body scale (100% … 75%) that fits under
     *    the same definition line rule.
     * 4. Last resorts, at 75% body: if the definition still needs more lines than allowed, cut it
     *    at a word boundary with "…" at 5 lines; if the block is still too tall, shrink the
     *    headword to its design floor, then cut the definition to 4 and 3 lines, then shrink the
     *    headword below the floor.
     */
    private fun compose(width: Int, height: Int, word: RenderWord?, s: Float): Block {
        val u = unitOf(width, height)
        val column = columnWidth(width)
        val bandHeight = height * BAND_FRACTION

        if (word == null || word.word.isBlank()) return composeEmpty(u, column, s)
        if (word.isTip) return composeTip(width, height, word, s)

        val headText = word.word.trim()
        val pos = word.partOfSpeech?.trim()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.ENGLISH)
        val definition = word.definition.trim().takeIf { it.isNotEmpty() }
        val example = word.example?.let { quoteExample(it) }

        val absMin = HEAD_ABS_MIN * u
        val designFloor = max(absMin, HEAD_FLOOR * u * s)
        var headSize = fitHeadword(headText, HEAD_TARGET * u * s, designFloor, column)
        if (!headwordFits(headText, headSize, column)) {
            headSize = fitHeadword(headText, headSize, absMin, column)
        }

        fun build(bodyScale: Float, withExample: Boolean, definitionCut: Int? = null) = buildBlock(
            u, column, s, pos, headText, headSize, definition, if (withExample) example else null,
            bodyScale, definitionCut,
        )

        fun fitsHeight(b: Block) = b.contentHeight <= bandHeight
        fun linesOk(b: Block, bodyScale: Float) =
            (b.definition?.layout?.lineCount ?: 0) <= allowedDefinitionLines(bodyScale) &&
                (b.example?.layout?.lineCount ?: 0) <= EXAMPLE_MAX_LINES

        // (2) Shrink body + example together; the example is never cut.
        if (example != null) {
            for (bodyScale in BODY_SCALES) {
                val b = build(bodyScale, withExample = true)
                if (fitsHeight(b) && linesOk(b, bodyScale)) return b
            }
        }

        // (3) Drop the example; give the body back as much size as fits.
        for (bodyScale in BODY_SCALES) {
            val b = build(bodyScale, withExample = false)
            if (fitsHeight(b) && linesOk(b, bodyScale)) return b
        }

        // (4) Last resorts at the smallest body size.
        val bodyScale = BODY_MIN_SCALE
        var definitionCut: Int? = null
        var block = build(bodyScale, withExample = false)
        if (!linesOk(block, bodyScale)) {
            definitionCut = allowedDefinitionLines(bodyScale)
            block = build(bodyScale, withExample = false, definitionCut)
        }
        while (!fitsHeight(block) && headSize * HEAD_STEP >= designFloor) {
            headSize *= HEAD_STEP
            block = build(bodyScale, withExample = false, definitionCut)
        }
        var lines = block.definition?.layout?.lineCount ?: 0
        while (!fitsHeight(block) && lines > DEFINITION_MIN_LINES) {
            lines--
            definitionCut = lines
            block = build(bodyScale, withExample = false, definitionCut)
        }
        while (!fitsHeight(block) && headSize * HEAD_STEP >= absMin) {
            headSize *= HEAD_STEP
            block = build(bodyScale, withExample = false, definitionCut)
        }
        return block
    }

    // ---------------------------------------------------------------------------------------------
    // Tips
    // ---------------------------------------------------------------------------------------------

    private fun titlePaint(size: Float): TextPaint = textPaint(fonts.wordSemibold, size, TITLE_TRACKING)

    /** Title fits in ≤ 3 lines, every line inside the column, and no word is broken (see [tokensFit]). */
    private fun titleFits(text: String, size: Float, column: Int): Boolean =
        tokensFit(text, titlePaint(size), column, TITLE_LINE_HEIGHT, TIP_TITLE_MAX_LINES)

    /** Shrinks from [start] in 3% steps until the title fits or the next step would pass [floor]. */
    private fun fitTitle(text: String, start: Float, floor: Float, column: Int): Float {
        var size = start
        while (!titleFits(text, size, column) && size * HEAD_STEP >= floor) size *= HEAD_STEP
        return size
    }

    /** "TIP · LR", or just "TIP" when there is no tag. */
    private fun tipLabel(tag: String?): String {
        val clean = tag?.trim()?.replace(WHITESPACE, " ")?.takeIf { it.isNotEmpty() }?.uppercase(Locale.ENGLISH)
        return if (clean == null) "TIP" else "TIP \u00B7 $clean"
    }

    /**
     * Fit algorithm for tips. Everything shrinks together by a factor g (100% … 60% in 4% steps);
     * the title additionally shrinks on its own until it fits 3 lines without breaking a word.
     *
     * 1. With the example: first g at which the block fits 0.33 H … 0.67 H, the body needs ≤ 5
     *    lines and the example ≤ 2 lines.
     * 2. Without the example: the same search.
     * 3. Last resort: cut the body at a word boundary with "…" at 5 lines and keep shrinking
     *    (96% steps, down to 30%) until the block fits. The block never leaves the band.
     */
    private fun composeTip(width: Int, height: Int, tip: RenderWord, s: Float): Block {
        val u = unitOf(width, height)
        val column = columnWidth(width)
        val bandHeight = height * TIP_BAND_FRACTION

        val title = tip.word.trim()
        val label = tipLabel(tip.tag)
        val body = tip.definition.trim().takeIf { it.isNotEmpty() }
        val example = tip.example?.trim()?.takeIf { it.isNotEmpty() }

        fun build(g: Float, withExample: Boolean, bodyCut: Int? = null) =
            buildTipBlock(u, column, s, g, label, title, body, if (withExample) example else null, bodyCut)

        fun fits(b: Block) =
            b.contentHeight <= bandHeight &&
                (b.definition?.layout?.lineCount ?: 0) <= TIP_BODY_MAX_LINES &&
                (b.example?.layout?.lineCount ?: 0) <= TIP_EXAMPLE_MAX_LINES

        if (example != null) {
            for (g in TIP_SCALES) {
                val b = build(g, withExample = true)
                if (fits(b)) return b
            }
        }
        for (g in TIP_SCALES) {
            val b = build(g, withExample = false)
            if (fits(b)) return b
        }

        var g = TIP_SCALES.last()
        var block = build(g, withExample = false, bodyCut = TIP_BODY_MAX_LINES)
        while (!fits(block) && g * TIP_LAST_STEP >= TIP_MIN_SCALE) {
            g *= TIP_LAST_STEP
            block = build(g, withExample = false, bodyCut = TIP_BODY_MAX_LINES)
        }
        return block
    }

    private fun buildTipBlock(
        u: Float,
        column: Int,
        s: Float,
        g: Float,
        label: String,
        title: String,
        body: String?,
        example: String?,
        /** Null: the body is laid out in full. Otherwise cut at a word boundary to this many lines. */
        bodyCut: Int?,
    ): Block {
        val k = s * g
        val items = ArrayList<Item>(5)
        val gaps = ArrayList<Float>(4)

        items += textItem(
            label, textPaint(fonts.label, POS_SIZE * u * s * max(g, TIP_LABEL_MIN_SCALE), POS_TRACKING),
            TIP_LABEL_COLOR, column,
            lineHeight = 1.2f, maxLines = 1, hyphenate = false, sample = SAMPLE_CAPS, ellipsize = true,
        )
        gaps += TIP_GAP_LABEL_RULE * u * k
        items += DividerItem(
            width = TIP_RULE_WIDTH * u,
            thickness = max(1f, (DIVIDER_THICKNESS * u).roundToInt().toFloat()),
            color = TIP_RULE_COLOR,
        )
        gaps += TIP_GAP_RULE_TITLE * u * k

        val titleSize = fitTitle(title, TIP_TITLE_SIZE * u * k, HEAD_ABS_MIN * u, column)
        val titleItem = textItem(
            withBreakHints(title), titlePaint(titleSize), Color.WHITE, column,
            lineHeight = TITLE_LINE_HEIGHT, maxLines = TIP_TITLE_MAX_LINES, hyphenate = false,
            sample = SAMPLE_LOWER,
            ellipsize = true, // safety net only; fitTitle keeps real titles from reaching it
        )
        items += titleItem

        var bodyItem: TextItem? = null
        if (body != null) {
            gaps += TIP_GAP_TITLE_BODY * u * k
            val paint = textPaint(fonts.body, DEFINITION_SIZE * u * k, BODY_TRACKING)
            val text = if (bodyCut != null) {
                truncateAtWord(body, paint, column, DEFINITION_LINE_HEIGHT, bodyCut)
            } else {
                body
            }
            bodyItem = textItem(
                text, paint, TIP_BODY_COLOR, column,
                lineHeight = DEFINITION_LINE_HEIGHT, maxLines = Int.MAX_VALUE, hyphenate = true,
                sample = SAMPLE_LOWER, truncated = text != body,
            )
            items += bodyItem
        }

        var exampleItem: TextItem? = null
        if (example != null) {
            gaps += (if (body != null) TIP_GAP_BODY_EXAMPLE else TIP_GAP_TITLE_BODY) * u * k
            // Manrope has no italic cut, so the example is a synthetic oblique of Manrope Regular.
            val paint = textPaint(fonts.body, TIP_EXAMPLE_SIZE * u * k, BODY_TRACKING).apply {
                textSkewX = ITALIC_SKEW
            }
            exampleItem = textItem(
                example, paint, TIP_EXAMPLE_COLOR, column,
                lineHeight = EXAMPLE_LINE_HEIGHT, maxLines = Int.MAX_VALUE, hyphenate = true,
                sample = SAMPLE_LOWER,
            )
            items += exampleItem
        }

        return Block(
            items = items,
            gaps = gaps.toFloatArray(),
            head = titleItem,
            headSizePx = titleSize,
            exampleShown = exampleItem != null,
            definition = bodyItem,
            example = exampleItem,
            bandTop = TIP_BAND_TOP,
            bandFraction = TIP_BAND_FRACTION,
        )
    }

    /** The definition may take a 5th line only once the body has shrunk to ≤ 85%. */
    private fun allowedDefinitionLines(bodyScale: Float): Int =
        if (bodyScale <= DEFINITION_EXTRA_LINE_SCALE + EPS) DEFINITION_MAX_LINES + 1 else DEFINITION_MAX_LINES

    private fun composeEmpty(u: Float, column: Int, s: Float): Block {
        val head = textItem(
            EMPTY_TITLE, wordPaint(EMPTY_HEAD * u * s), Color.WHITE, column,
            lineHeight = HEAD_LINE_HEIGHT, maxLines = Int.MAX_VALUE, hyphenate = false, sample = SAMPLE_LOWER,
        )
        val message = textItem(
            EMPTY_MESSAGE,
            textPaint(fonts.body, EMPTY_BODY * u * s, BODY_TRACKING), EMPTY_MESSAGE_COLOR, column,
            lineHeight = DEFINITION_LINE_HEIGHT, maxLines = Int.MAX_VALUE, hyphenate = false, sample = SAMPLE_LOWER,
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
        /** Null: the definition is laid out in full. Otherwise cut at a word boundary to this many lines. */
        definitionCut: Int?,
    ): Block {
        val items = ArrayList<Item>(5)
        val gaps = ArrayList<Float>(4)

        if (pos != null) {
            items += textItem(
                pos, textPaint(fonts.label, POS_SIZE * u * s, POS_TRACKING), POS_COLOR, column,
                lineHeight = 1.2f, maxLines = 1, hyphenate = false, sample = SAMPLE_CAPS, ellipsize = true,
            )
            gaps += GAP_POS_HEAD * u * s
        }

        val head = headwordItem(headText, headSize, column)
        items += head
        gaps += GAP_HEAD_DIVIDER * u * s
        items += divider(u)

        var definitionItem: TextItem? = null
        if (definition != null) {
            gaps += GAP_DIVIDER_DEFINITION * u * s
            val paint = textPaint(fonts.body, DEFINITION_SIZE * u * s * bodyScale, BODY_TRACKING)
            val text = if (definitionCut != null) {
                truncateAtWord(definition, paint, column, DEFINITION_LINE_HEIGHT, definitionCut)
            } else {
                definition
            }
            definitionItem = textItem(
                text, paint, DEFINITION_COLOR, column,
                lineHeight = DEFINITION_LINE_HEIGHT, maxLines = Int.MAX_VALUE, hyphenate = true,
                sample = SAMPLE_LOWER, truncated = text != definition,
            )
            items += definitionItem
        }
        var exampleItem: TextItem? = null
        if (example != null) {
            gaps += (if (definition != null) GAP_DEFINITION_EXAMPLE else GAP_DIVIDER_DEFINITION) * u * s
            exampleItem = textItem(
                example, textPaint(fonts.example, EXAMPLE_SIZE * u * s * bodyScale, 0f),
                EXAMPLE_COLOR, column,
                lineHeight = EXAMPLE_LINE_HEIGHT, maxLines = Int.MAX_VALUE, hyphenate = true,
                sample = SAMPLE_LOWER,
            )
            items += exampleItem
        }
        return Block(
            items, gaps.toFloatArray(), head, headSize, exampleShown = example != null,
            definition = definitionItem, example = exampleItem,
        )
    }

    /** Centres the block on 0.50 H, keeping it inside the band when it can't fully fit. */
    private fun place(block: Block, width: Int, height: Int): Frame {
        val bandTop = height * block.bandTop
        val bandBottom = height * (block.bandTop + block.bandFraction)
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
     * Fits when the actual StaticLayout of the headword (with U+200B break hints after hyphens)
     * has ≤ 2 lines, every line is within the column, and every line break falls on a token
     * boundary (after a space or a hyphen), so no word is broken in the middle. Token widths are
     * checked first as a cheap early exit.
     */
    private fun headwordFits(text: String, size: Float, column: Int): Boolean =
        tokensFit(text, wordPaint(size), column, HEAD_LINE_HEIGHT, HEAD_MAX_LINES)

    /** The check behind [headwordFits] and [titleFits]: see there. */
    private fun tokensFit(text: String, paint: TextPaint, column: Int, lineHeight: Float, maxLines: Int): Boolean {
        val limit = column - 1f
        for (token in headwordTokens(text)) {
            if (paint.measureText(token) > limit) return false
        }
        val display = withBreakHints(text)
        val layout = buildLayout(display, paint, column, lineHeight, Int.MAX_VALUE, hyphenate = false, ellipsize = false)
        if (layout.lineCount > maxLines) return false
        for (i in 0 until layout.lineCount) {
            if (layout.getLineWidth(i) > column + 0.5f) return false
            if (i < layout.lineCount - 1 && !isTokenBoundary(display, layout.getLineEnd(i))) return false
        }
        return true
    }

    private fun headwordItem(text: String, size: Float, column: Int): TextItem =
        textItem(
            withBreakHints(text), wordPaint(size), Color.WHITE, column,
            lineHeight = HEAD_LINE_HEIGHT, maxLines = HEAD_MAX_LINES, hyphenate = false, sample = SAMPLE_LOWER,
            ellipsize = true, // safety net only; headwordFits keeps real words from reaching it
        )

    /** True if a line ending at [end] does not split a token: it follows a space, a hyphen or a break hint. */
    private fun isTokenBoundary(text: CharSequence, end: Int): Boolean {
        if (end <= 0 || end >= text.length) return true
        val prev = text[end - 1]
        return prev.isWhitespace() || prev == ZWSP || prev in BREAKING_HYPHENS || text[end].isWhitespace()
    }

    /**
     * Cuts [text] so it fills at most [maxLines] lines ending in "…", always at a word boundary
     * (never mid-word, never on an automatic hyphen), dropping trailing punctuation before the "…".
     */
    private fun truncateAtWord(text: String, paint: TextPaint, column: Int, lineHeight: Float, maxLines: Int): String {
        fun lines(t: String) =
            buildLayout(t, paint, column, lineHeight, Int.MAX_VALUE, hyphenate = true, ellipsize = false).lineCount
        val full = buildLayout(text, paint, column, lineHeight, Int.MAX_VALUE, hyphenate = true, ellipsize = false)
        if (full.lineCount <= maxLines) return text
        val end = full.getLineEnd(maxLines - 1)
        var cut = text.substring(0, end)
        // The line may end inside a hyphenated word: back up to the previous space.
        if (end < text.length && !text[end].isWhitespace() && !cut.last().isWhitespace()) {
            val space = cut.indexOfLast { it.isWhitespace() }
            cut = if (space > 0) cut.substring(0, space) else cut
        }
        while (true) {
            cut = cut.trimEnd()
            val candidate = cut.trimEnd(*TRAILING_PUNCTUATION) + ELLIPSIS
            val space = cut.indexOfLast { it.isWhitespace() }
            if (space <= 0 || lines(candidate) <= maxLines) return candidate
            cut = cut.substring(0, space)
        }
    }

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
        ellipsize: Boolean = false,
        truncated: Boolean = false,
    ): TextItem {
        paint.color = color
        val layout = buildLayout(text, paint, column, lineHeight, maxLines, hyphenate, ellipsize)
        paint.getTextBounds(sample, 0, sample.length, bounds)
        val ascender = -bounds.top.toFloat()
        paint.getTextBounds(SAMPLE_DESCENDERS, 0, SAMPLE_DESCENDERS.length, bounds)
        val descender = if (sample == SAMPLE_CAPS) 0f else bounds.bottom.toFloat()
        val last = layout.lineCount - 1
        val inkTop = layout.getLineBaseline(0) - ascender
        val inkBottom = layout.getLineBaseline(max(0, last)) + descender
        return TextItem(layout, paint, color, inkTop, inkBottom, truncated)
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
        private const val POS_SIZE = 0.030f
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
        private const val DEFINITION_MIN_LINES = 3
        private const val EXAMPLE_MAX_LINES = 3
        /** At or below this body scale the definition may use one extra (5th) line. */
        private const val DEFINITION_EXTRA_LINE_SCALE = 0.85f

        // Fit steps
        private const val HEAD_STEP = 0.97f
        private const val BODY_STEP = 0.04f
        private const val BODY_MIN_SCALE = 0.75f
        private const val EPS = 0.0001f

        /** Body + example scales tried in order: 100%, 96%, … 76%, 75%. */
        private val BODY_SCALES: List<Float> = buildList {
            var i = 0
            while (1f - i * BODY_STEP > BODY_MIN_SCALE + EPS) {
                add(1f - i * BODY_STEP)
                i++
            }
            add(BODY_MIN_SCALE)
        }

        // Tips: band (fractions of H), sizes (fractions of the reference width) and spacing
        private const val TIP_BAND_TOP = 0.33f
        private const val TIP_BAND_FRACTION = 0.34f
        /** Title is about 0.55× the vocab headword. */
        private const val TIP_TITLE_SIZE = 0.55f * HEAD_TARGET
        private const val TIP_EXAMPLE_SIZE = 0.036f
        /** 24 dp on the 411 dp-wide reference phone. */
        private const val TIP_RULE_WIDTH = 24f / 411f
        private const val TIP_GAP_LABEL_RULE = 0.026f
        private const val TIP_GAP_RULE_TITLE = 0.034f
        private const val TIP_GAP_TITLE_BODY = 0.040f
        private const val TIP_GAP_BODY_EXAMPLE = 0.032f
        private const val TITLE_TRACKING = -0.005f
        private const val TITLE_LINE_HEIGHT = 1.10f
        private const val ITALIC_SKEW = -0.2f
        private const val TIP_TITLE_MAX_LINES = 3
        private const val TIP_BODY_MAX_LINES = 5
        private const val TIP_EXAMPLE_MAX_LINES = 2
        private const val TIP_LABEL_MIN_SCALE = 0.85f
        private const val TIP_STEP = 0.04f
        private const val TIP_MIN_SCALE_STEPPED = 0.60f
        private const val TIP_LAST_STEP = 0.96f
        private const val TIP_MIN_SCALE = 0.30f

        /** Global tip scales tried in order: 100%, 96%, … 60%. */
        private val TIP_SCALES: List<Float> = buildList {
            var i = 0
            while (1f - i * TIP_STEP >= TIP_MIN_SCALE_STEPPED - EPS) {
                add(1f - i * TIP_STEP)
                i++
            }
        }

        private const val MIN_SCALE = 0.5f
        private const val MAX_SCALE = 2.0f
        private const val CACHE_SIZE = 6

        // Colours
        private val POS_COLOR = Color.rgb(0x8A, 0x8A, 0x8A)
        private val DEFINITION_COLOR = Color.rgb(0xCF, 0xCF, 0xCF)
        private val EXAMPLE_COLOR = Color.rgb(0x9A, 0x9A, 0x9A)
        private val EMPTY_MESSAGE_COLOR = Color.rgb(0x8A, 0x8A, 0x8A)
        private val DIVIDER_COLOR = Color.argb(46, 0xFF, 0xFF, 0xFF) // white @ 18%

        // Tip colours: white at 60% (label), 100% (title), 85% (body), 55% (example), 20% (rule)
        private val TIP_LABEL_COLOR = Color.argb(153, 0xFF, 0xFF, 0xFF)
        private val TIP_BODY_COLOR = Color.argb(217, 0xFF, 0xFF, 0xFF)
        private val TIP_EXAMPLE_COLOR = Color.argb(140, 0xFF, 0xFF, 0xFF)
        private val TIP_RULE_COLOR = Color.argb(51, 0xFF, 0xFF, 0xFF)

        // Glyph samples for optical ascender / descender lines
        private const val SAMPLE_LOWER = "Hdlbkfth"
        private const val SAMPLE_CAPS = "HEXT"
        private const val SAMPLE_DESCENDERS = "gjpqyf"

        internal const val EMPTY_TITLE = "vocab wall"
        internal const val EMPTY_MESSAGE = "Open the app to connect your word list."

        private const val ZWSP = '\u200B'
        private const val ELLIPSIS = "\u2026"
        private val TRAILING_PUNCTUATION = charArrayOf(',', ';', ':', '.', '-', '\u2013', '\u2014')

        /** Hyphens after which the headword may break. U+2011 (non-breaking hyphen) is excluded on purpose. */
        private val BREAKING_HYPHENS = charArrayOf('-', '\u2010')

        private val WHITESPACE = Regex("\\s+")
        private val AFTER_HYPHEN = Regex("(?<=[-\u2010])")

        /**
         * StaticLayout with hyphenation off does not reliably treat '-' as a break opportunity and
         * may break mid-word instead. A zero-width space after each hyphen makes the break legal
         * exactly there; it has no advance and draws nothing.
         */
        internal fun withBreakHints(text: String): String {
            val sb = StringBuilder(text.length + 4)
            for (c in text) {
                sb.append(c)
                if (c in BREAKING_HYPHENS) sb.append(ZWSP)
            }
            return sb.toString()
        }

        internal fun stripBreakHints(text: String): String = text.replace(ZWSP.toString(), "")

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
