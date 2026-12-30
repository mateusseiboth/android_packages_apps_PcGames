package org.lineageos.pcgames.hud

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import org.lineageos.pcgames.R
import org.lineageos.pcgames.core.HudFpsColor
import org.lineageos.pcgames.core.HudFrame
import org.lineageos.pcgames.core.HudGraph
import org.lineageos.pcgames.core.HudGraphData
import org.lineageos.pcgames.core.HudLayout
import org.lineageos.pcgames.core.HudLook
import org.lineageos.pcgames.core.HudMetric
import org.lineageos.pcgames.core.HudPiece
import org.lineageos.pcgames.core.HudPieceKind
import org.lineageos.pcgames.core.HudRow
import org.lineageos.pcgames.core.HudSize
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** The overlay's words in the person's language: the measures' labels and the frame time graph's caption. */
class HudWords(val labels: Map<HudMetric, String>, val min: String, val average: String, val max: String, val frameTime: String) {
    companion object {
        private val LABELS = mapOf(
            HudMetric.FPS to R.string.hud_label_fps,
            HudMetric.GPU to R.string.hud_label_gpu,
            HudMetric.CPU to R.string.hud_label_cpu,
            HudMetric.CORES to R.string.hud_label_cores,
            HudMetric.VRAM to R.string.hud_label_vram,
            HudMetric.RAM to R.string.hud_label_ram,
            HudMetric.BATTERY to R.string.hud_label_battery,
            HudMetric.FAN to R.string.hud_label_fan,
            HudMetric.NET to R.string.hud_label_net,
            HudMetric.CLOCK to R.string.hud_label_clock,
        )

        fun of(context: Context) = HudWords(
            LABELS.mapValues { context.getString(it.value) },
            context.getString(R.string.hud_graph_min),
            context.getString(R.string.hud_graph_average),
            context.getString(R.string.hud_graph_max),
            context.getString(R.string.hud_graph_frame_time),
        )
    }
}

/**
 * Draws one overlay frame in its format: the frame rate alone, one line of groups, or the block with its columns, load
 * graphs, per core bars and the frame time graph. Sizes are the mockup's, in dp, times the size setting. Used by the
 * overlay's window and by the settings page's preview ([zoom] shrinks the preview).
 */
class HudView(context: Context) : View(context) {
    private val painters: Map<HudLayout, HudPainter> = mapOf(
        HudLayout.FPS to FpsPainter,
        HudLayout.LINE to LinePainter,
        HudLayout.BLOCK to BlockPainter,
    )
    private var painting = HudPainting.EMPTY

    fun show(frame: HudFrame, words: HudWords, size: HudSize, zoom: Float = 1f) {
        val ink = HudInk(resources.displayMetrics.density * size.scale * zoom, frame)
        val next = frame.rows.takeIf { it.isNotEmpty() }?.let { painters.getValue(frame.format.layout).plan(frame, words, ink) } ?: HudPainting.EMPTY
        val isResized = next.width != painting.width || next.height != painting.height
        painting = next
        if (isResized) requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(painting.width, painting.height)

    override fun onDraw(canvas: Canvas) = painting.draw(canvas)
}

/** One frame laid out: its size in pixels and how to draw it. */
internal class HudPainting(val width: Int, val height: Int, val draw: (Canvas) -> Unit) {
    companion object {
        val EMPTY = HudPainting(0, 0) {}

        fun of(width: Float, height: Float, draw: (Canvas) -> Unit) = HudPainting(Math.ceil(width.toDouble()).toInt(), Math.ceil(height.toDouble()).toInt(), draw)
    }
}

/** How one layout measures and draws a frame. */
internal fun interface HudPainter {
    fun plan(frame: HudFrame, words: HudWords, ink: HudInk): HudPainting
}

/**
 * The look of the modern formats (a dark rounded box, a soft shadow behind the text) or of the classic one (no box
 * corners, outlined text, larger numbers with small units), in dp at 100%.
 */
internal data class HudStyle(
    val font: Float,
    val lineHeight: Float,
    val unitScale: Float,
    val unitAlpha: Int,
    val labelScale: Float,
    val labelSpacing: Float,
    val unitGap: Float,
    val columnGap: Float,
    val padX: Float,
    val padY: Float,
    val corner: Float,
    val shadow: Float,
    val isOutlined: Boolean,
    val fpsScale: Float,
    val captionAlpha: Int,
    val lineStep: Float,
    val lineWidth: Float,
    val fillAlpha: Int,
)

private val STYLES = mapOf(
    false to HudStyle(
        font = 13f, lineHeight = 1.3f, unitScale = 0.78f, unitAlpha = 204, labelScale = 1f, labelSpacing = 0.023f,
        unitGap = 1f, columnGap = 10f, padX = 11f, padY = 8f, corner = 9f, shadow = 2f, isOutlined = false,
        fpsScale = 1.25f, captionAlpha = 191, lineStep = 1.6f, lineWidth = 1.3f, fillAlpha = 46,
    ),
    true to HudStyle(
        font = 14f, lineHeight = 1.25f, unitScale = 0.68f, unitAlpha = 255, labelScale = 0.86f, labelSpacing = 0.043f,
        unitGap = 2f, columnGap = 12f, padX = 6f, padY = 4f, corner = 0f, shadow = 0f, isOutlined = true,
        fpsScale = 1f, captionAlpha = 255, lineStep = 1.4f, lineWidth = 1.6f, fillAlpha = 31,
    ),
)

private const val VALUE_COLOR = 0xFFF2F4F8.toInt()
private const val BOX_RGB = 0x0B0D12
private const val PREFIX_SCALE = 0.72f
private const val PREFIX_ALPHA = 179
private const val PREFIX_GAP = 3f
private const val OUTLINE = 2f
private const val CAPTION_SIZE = 10f
private const val LINE_HEIGHT = 1.3f

/** The paints and measures of one frame: text in its kinds, the label's colors, the box. */
internal class HudInk(private val unit: Float, frame: HudFrame) {
    val style = STYLES.getValue(frame.format.isClassic)
    val look: HudLook = frame.look
    val lineHeight = px(style.font) * style.lineHeight
    val fpsColor = frame.fps?.takeIf { look.isFpsColored }?.let(HudFpsColor::of) ?: VALUE_COLOR
    val label = paint(style.font * style.labelScale, VALUE_COLOR).also { it.letterSpacing = style.labelSpacing }
    val caption = paint(CAPTION_SIZE, withAlpha(VALUE_COLOR, style.captionAlpha))
    private val number = paint(style.font, VALUE_COLOR)
    private val fps = paint(style.font, fpsColor)
    private val bigFps = paint(style.font * style.fpsScale, fpsColor)
    private val units = paint(style.font * style.unitScale, withAlpha(VALUE_COLOR, style.unitAlpha))
    private val prefix = paint(style.font * PREFIX_SCALE, withAlpha(VALUE_COLOR, PREFIX_ALPHA))
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(BOX_RGB, look.opacityPercent * 255 / 100) }
    private val paints: Map<HudPieceKind, Paint> = mapOf(
        HudPieceKind.NUMBER to number,
        HudPieceKind.UNIT to units,
        HudPieceKind.PREFIX to prefix,
        HudPieceKind.FPS to fps,
    )
    private val gapsBefore = mapOf(HudPieceKind.UNIT to style.unitGap)
    private val gapsAfter = mapOf(HudPieceKind.PREFIX to PREFIX_GAP)

    fun px(dp: Float) = dp * unit

    /** A bold text paint of [size] dp, with digits of equal width so the numbers do not shake as they change. */
    fun paint(size: Float, color: Int): Paint {
        val shadow = px(style.shadow)
        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = px(size)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            fontFeatureSettings = "tnum"
            this.color = color
            setShadowLayer(shadow, 0f, 0f, Color.BLACK)
        }
    }

    fun labelPaint(metric: HudMetric): Paint = label.apply { color = look.palette.labelColorOf(metric) }

    fun labelOf(row: HudRow, words: HudWords): String = words.labels[row.metric].orEmpty() + row.number.takeIf { it > 0 }?.toString().orEmpty()

    /** The baseline that centers [paint]'s text in a line of [height] from [top]. */
    fun baseline(top: Float, height: Float, paint: Paint = number): Float {
        val metrics = paint.fontMetrics
        return top + (height - (metrics.descent - metrics.ascent)) / 2f - metrics.ascent
    }

    fun width(pieces: List<HudPiece>, isBigFps: Boolean = false): Float = walk(pieces, 0f, isBigFps) { _, _, _ -> }

    /** Draws [pieces] from [x]; returns where they end. */
    fun drawPieces(canvas: Canvas, pieces: List<HudPiece>, x: Float, baseline: Float, isBigFps: Boolean = false): Float =
        walk(pieces, x, isBigFps) { piece, paint, at -> drawText(canvas, piece.text, at, baseline, paint) }

    /** The text with a soft shadow (in the paint), or with a black outline in the classic format. */
    fun drawText(canvas: Canvas, text: String, x: Float, baseline: Float, paint: Paint) {
        if (style.isOutlined) drawOutline(canvas, text, x, baseline, paint)
        canvas.drawText(text, x, baseline, paint)
    }

    /** The background box; none at 0% opacity. */
    fun drawBox(canvas: Canvas, width: Float, height: Float) {
        if (look.opacityPercent <= 0) return
        canvas.drawRoundRect(0f, 0f, width, height, px(style.corner), px(style.corner), box)
    }

    private fun drawOutline(canvas: Canvas, text: String, x: Float, baseline: Float, paint: Paint) {
        outline.set(paint)
        outline.style = Paint.Style.STROKE
        outline.strokeWidth = px(OUTLINE)
        outline.strokeJoin = Paint.Join.ROUND
        outline.color = Color.BLACK
        outline.clearShadowLayer()
        canvas.drawText(text, x, baseline, outline)
    }

    // A unit sits close after its number, a prefix ("1%", the arrows) a little before it.
    private fun walk(pieces: List<HudPiece>, x: Float, isBigFps: Boolean, onPiece: (HudPiece, Paint, Float) -> Unit): Float {
        var at = x
        pieces.forEach { piece ->
            at += px(gapsBefore[piece.kind] ?: 0f)
            val paint = bigFps.takeIf { isBigFps && piece.kind == HudPieceKind.FPS } ?: paints.getValue(piece.kind)
            onPiece(piece, paint, at)
            at += paint.measureText(piece.text) + px(gapsAfter[piece.kind] ?: 0f)
        }
        return at
    }
}

private fun withAlpha(color: Int, alpha: Int) = (color and 0xFFFFFF) or (alpha.coerceIn(0, 255) shl 24)

private fun formatMillis(value: Double) = String.format(Locale.ROOT, "%.1f", value)

/** The frame rate alone: a large number, the label, and the frame time or the 1% low when they are on. */
private object FpsPainter : HudPainter {
    private const val PAD_X = 8f
    private const val PAD_Y = 3f
    private const val GAP = 4f
    private const val BIG = 17f
    private const val LABEL = 10f
    private const val SMALL = 11f
    private const val SMALL_ALPHA = 191

    override fun plan(frame: HudFrame, words: HudWords, ink: HudInk): HudPainting {
        val cells = frame.rows.first().cells
        val rate = cells.firstOrNull()?.firstOrNull { it.kind == HudPieceKind.FPS }?.text
        val label = ink.paint(LABEL, frame.look.palette.labelColorOf(HudMetric.FPS))
        val headline = rate?.let { listOf(it to ink.paint(BIG, ink.fpsColor), words.labels[HudMetric.FPS].orEmpty() to label) }.orEmpty()
        val small = ink.paint(SMALL, withAlpha(VALUE_COLOR, SMALL_ALPHA))
        val details = cells.drop(1).filter { it.isNotEmpty() }.map { cell -> cell.joinToString(" ") { it.text } to small }
        val items = headline + details
        val gap = ink.px(GAP)
        val width = ink.px(PAD_X) * 2 + items.sumOf { (text, paint) -> paint.measureText(text).toDouble() }.toFloat() + gap * (items.size - 1)
        val big = ink.paint(BIG, ink.fpsColor)
        val lineHeight = big.textSize * LINE_HEIGHT
        val height = lineHeight + ink.px(PAD_Y) * 2
        return HudPainting.of(width, height) { canvas ->
            ink.drawBox(canvas, width, height)
            val baseline = ink.baseline(ink.px(PAD_Y), lineHeight, big)
            items.fold(ink.px(PAD_X)) { x, (text, paint) ->
                ink.drawText(canvas, text, x, baseline, paint)
                x + paint.measureText(text) + gap
            }
        }
    }
}

/** One horizontal line: each measure a group (its label, then its values), groups split by thin lines, the graph at the end. */
private object LinePainter : HudPainter {
    private const val PAD_X = 10f
    private const val PAD_Y = 4f
    private const val LABEL_GAP = 5f
    private const val CELL_GAP = 4f
    private const val GROUP_PAD = 9f
    private const val SEPARATOR = 1f
    private const val GRAPH_WIDTH = 84f
    private const val GRAPH_HEIGHT = 18f
    private const val SEPARATOR_COLOR = 0x2EFFFFFF

    private class Group(val row: HudRow, val label: String, val cells: List<List<HudPiece>>, val width: Float)

    override fun plan(frame: HudFrame, words: HudWords, ink: HudInk): HudPainting {
        val cellGap = ink.px(CELL_GAP)
        val groups = frame.rows.map { row ->
            val label = ink.labelOf(row, words)
            val cells = row.cells.filter { it.isNotEmpty() }
            val cellsWidth = cells.sumOf { ink.width(it).toDouble() }.toFloat() + cellGap * (cells.size - 1).coerceAtLeast(0)
            Group(row, label, cells, ink.label.measureText(label) + ink.px(LABEL_GAP) + cellsWidth)
        }
        val between = ink.px(GROUP_PAD * 2 + SEPARATOR)
        val graphWidth = frame.graph?.let { between + ink.px(GRAPH_WIDTH) } ?: 0f
        val width = ink.px(PAD_X) * 2 + groups.sumOf { it.width.toDouble() }.toFloat() + between * (groups.size - 1) + graphWidth
        val contentHeight = max(ink.lineHeight, frame.graph?.let { ink.px(GRAPH_HEIGHT) } ?: 0f)
        val height = contentHeight + ink.px(PAD_Y) * 2
        val separator = Paint().apply { color = SEPARATOR_COLOR }
        return HudPainting.of(width, height) { canvas ->
            ink.drawBox(canvas, width, height)
            val top = ink.px(PAD_Y)
            val baseline = ink.baseline(top, contentHeight)
            val drawSeparator = { x: Float -> canvas.drawRect(x + ink.px(GROUP_PAD), top, x + ink.px(GROUP_PAD + SEPARATOR), top + contentHeight, separator) }
            val end = groups.foldIndexed(ink.px(PAD_X)) { index, x, group ->
                val start = x + between.takeIf { index > 0 }.orZero()
                if (index > 0) drawSeparator(x)
                ink.drawText(canvas, group.label, start, baseline, ink.labelPaint(group.row.metric))
                group.cells.fold(start + ink.label.measureText(group.label) + ink.px(LABEL_GAP)) { at, cell ->
                    ink.drawPieces(canvas, cell, at, baseline) + cellGap
                }
                start + group.width
            }
            frame.graph?.let { graph ->
                drawSeparator(end)
                val left = end + between
                val graphTop = top + (contentHeight - ink.px(GRAPH_HEIGHT)) / 2f
                HudGraphs.draw(canvas, graph, RectF(left, graphTop, left + ink.px(GRAPH_WIDTH), graphTop + ink.px(GRAPH_HEIGHT)), ink)
            }
        }
    }
}

private fun Float?.orZero() = this ?: 0f

/**
 * The block: a column of labels, four columns of values (right aligned, empty columns take no room), the load graphs
 * of the processor and graphics card, the per core bars across the value columns, and the frame time graph under it
 * all with its caption (min, avg and max below it; the classic format puts "Frametime" and the max above, in a dark strip).
 */
private object BlockPainter : HudPainter {
    private const val COLUMNS = 4
    private const val ROW_GAP = 1f
    private const val CORES_WIDTH = 150f
    private const val CORES_HEIGHT = 12f
    private const val SPARK_WIDTH = 44f
    private const val SPARK_HEIGHT = 13f
    private const val GRAPH_WIDTH = 262f

    private val graphBlocks: Map<Boolean, GraphBlock> = mapOf(false to CaptionBelow, true to CaptionStrip)

    override fun plan(frame: HudFrame, words: HudWords, ink: HudInk): HudPainting {
        val gap = ink.px(ink.style.columnGap)
        val labels = frame.rows.map { ink.labelOf(it, words) }
        val labelWidth = labels.maxOf { ink.label.measureText(it) }
        val columnWidths = (0 until COLUMNS).map { column ->
            frame.rows.maxOf { row -> row.cells.getOrNull(column)?.let { ink.width(it, row.metric == HudMetric.FPS) } ?: 0f }
        }
        val used = columnWidths.filter { it > 0f }
        val hasBars = frame.rows.any { it.bars.isNotEmpty() }
        val valuesWidth = max(used.sum() + gap * (used.size - 1).coerceAtLeast(0), ink.px(CORES_WIDTH).takeIf { hasBars }.orZero())
        val sparkWidth = ink.px(SPARK_WIDTH).takeIf { frame.rows.any { it.loadHistory.isNotEmpty() } }.orZero()
        val gridWidth = labelWidth + gap + valuesWidth + (sparkWidth + gap).takeIf { sparkWidth > 0f }.orZero()
        val graphBlock = graphBlocks.getValue(ink.style.isOutlined)
        val innerWidth = max(gridWidth, ink.px(GRAPH_WIDTH).takeIf { frame.graph != null }.orZero())
        val rowStep = ink.lineHeight + ink.px(ROW_GAP)
        val gridHeight = rowStep * frame.rows.size - ink.px(ROW_GAP)
        val padX = ink.px(ink.style.padX)
        val padY = ink.px(ink.style.padY)
        val width = innerWidth + padX * 2
        val height = gridHeight + (frame.graph?.let { graphBlock.height(ink) }.orZero()) + padY * 2
        return HudPainting.of(width, height) { canvas ->
            ink.drawBox(canvas, width, height)
            val valuesLeft = padX + labelWidth + gap
            frame.rows.forEachIndexed { index, row ->
                val top = padY + rowStep * index
                val baseline = ink.baseline(top, ink.lineHeight)
                ink.drawText(canvas, labels[index], padX, baseline, ink.labelPaint(row.metric))
                drawCells(canvas, row, columnWidths, valuesLeft, baseline, gap, ink)
                val middle = top + ink.lineHeight / 2f
                if (row.bars.isNotEmpty()) {
                    val half = ink.px(CORES_HEIGHT) / 2f
                    HudGraphs.drawCoreBars(canvas, row.bars, RectF(valuesLeft, middle - half, valuesLeft + valuesWidth, middle + half), ink, row.metric)
                }
                if (row.loadHistory.isNotEmpty()) {
                    val left = valuesLeft + valuesWidth + gap
                    val half = ink.px(SPARK_HEIGHT) / 2f
                    HudGraphs.drawSpark(canvas, row.loadHistory, RectF(left, middle - half, left + sparkWidth, middle + half), ink, row.metric)
                }
            }
            frame.graph?.let { graphBlock.draw(canvas, it, padX, padY + gridHeight, innerWidth, words, ink) }
        }
    }

    // Each value right aligned in its column; columns no row uses are skipped.
    private fun drawCells(canvas: Canvas, row: HudRow, widths: List<Float>, left: Float, baseline: Float, gap: Float, ink: HudInk) {
        val isBig = row.metric == HudMetric.FPS
        widths.foldIndexed(left) { column, x, columnWidth ->
            if (columnWidth <= 0f) return@foldIndexed x
            val cell = row.cells.getOrNull(column).orEmpty()
            ink.drawPieces(canvas, cell, x + columnWidth - ink.width(cell, isBig), baseline, isBig)
            x + columnWidth + gap
        }
    }
}

/** The frame time graph under the block, with its caption. */
private interface GraphBlock {
    fun height(ink: HudInk): Float

    fun draw(canvas: Canvas, graph: HudGraphData, left: Float, top: Float, width: Float, words: HudWords, ink: HudInk)
}

/** Modern: the graph, then "min", "avg" and "max" spread under it. */
private object CaptionBelow : GraphBlock {
    private const val MARGIN = 5f
    private const val GRAPH_HEIGHT = 42f
    private const val CAPTION_GAP = 2f

    override fun height(ink: HudInk) = ink.px(MARGIN + GRAPH_HEIGHT + CAPTION_GAP + CAPTION_SIZE * LINE_HEIGHT)

    override fun draw(canvas: Canvas, graph: HudGraphData, left: Float, top: Float, width: Float, words: HudWords, ink: HudInk) {
        val graphTop = top + ink.px(MARGIN)
        val graphBottom = graphTop + ink.px(GRAPH_HEIGHT)
        HudGraphs.draw(canvas, graph, RectF(left, graphTop, left + width, graphBottom), ink)
        val captionTop = graphBottom + ink.px(CAPTION_GAP)
        val baseline = ink.baseline(captionTop, ink.px(CAPTION_SIZE * LINE_HEIGHT), ink.caption)
        val minText = "${words.min} ${formatMillis(graph.minMillis)}"
        val averageText = "${words.average} ${formatMillis(graph.averageMillis)}"
        val maxText = "${words.max} ${formatMillis(graph.maxMillis)} ms"
        ink.drawText(canvas, minText, left, baseline, ink.caption)
        ink.drawText(canvas, averageText, left + (width - ink.caption.measureText(averageText)) / 2f, baseline, ink.caption)
        ink.drawText(canvas, maxText, left + width - ink.caption.measureText(maxText), baseline, ink.caption)
    }
}

/** Classic: a dark strip with "Frametime" and the max above the graph. */
private object CaptionStrip : GraphBlock {
    private const val MARGIN = 6f
    private const val PAD_TOP = 3f
    private const val PAD_SIDE = 4f
    private const val PAD_BOTTOM = 2f
    private const val GRAPH_HEIGHT = 50f
    private const val STRIP_COLOR = 0x59000000

    override fun height(ink: HudInk) = ink.px(MARGIN + PAD_TOP + CAPTION_SIZE * LINE_HEIGHT + GRAPH_HEIGHT + PAD_BOTTOM)

    override fun draw(canvas: Canvas, graph: HudGraphData, left: Float, top: Float, width: Float, words: HudWords, ink: HudInk) {
        val stripTop = top + ink.px(MARGIN)
        canvas.drawRect(left, stripTop, left + width, top + height(ink), Paint().apply { color = STRIP_COLOR })
        val captionTop = stripTop + ink.px(PAD_TOP)
        val captionHeight = ink.px(CAPTION_SIZE * LINE_HEIGHT)
        val baseline = ink.baseline(captionTop, captionHeight, ink.caption)
        val side = ink.px(PAD_SIDE)
        val maxText = "${formatMillis(graph.maxMillis)} ms"
        ink.drawText(canvas, words.frameTime, left + side, baseline, ink.caption)
        ink.drawText(canvas, maxText, left + width - side - ink.caption.measureText(maxText), baseline, ink.caption)
        val graphTop = captionTop + captionHeight
        HudGraphs.draw(canvas, graph, RectF(left + side, graphTop, left + width - side, graphTop + ink.px(GRAPH_HEIGHT)), ink)
    }
}

/**
 * The graphs: frame times on a 0 to 40 ms scale with dotted guides at 16.7 ms (60 FPS) and 33.3 ms (30 FPS), as a line
 * or one bar per frame (red over 33.3 ms), newest on the right; the load graphs (0 to 100%) and the per core bars.
 */
private object HudGraphs {
    private const val TOP_MILLIS = 40.0
    private const val SLOW_MILLIS = 33.3
    private val GUIDES = listOf(16.7, 33.3)
    private const val BAR_STEP = 2.5f
    private const val BAR_GAP = 0.7f
    private const val CORE_GAP = 2f
    private const val SPARK_LINE = 1.2f
    private const val SPARK_FILL_ALPHA = 56
    private const val PERCENT = 100.0
    private const val GUIDE_COLOR = 0x29FFFFFF
    private const val TRACK_COLOR = 0x21FFFFFF
    private const val SLOW_COLOR = 0xFFFF6B6B.toInt()

    private val kinds: Map<HudGraph, (Canvas, List<Double>, RectF, HudInk) -> Unit> = mapOf(
        HudGraph.LINE to ::drawFrameLine,
        HudGraph.HISTOGRAM to ::drawFrameBars,
        HudGraph.NONE to { _, _, _, _ -> },
    )

    fun draw(canvas: Canvas, graph: HudGraphData, rect: RectF, ink: HudInk) {
        drawGuides(canvas, rect, ink)
        kinds.getValue(graph.kind)(canvas, graph.millis, rect, ink)
    }

    fun drawSpark(canvas: Canvas, values: List<Double>, rect: RectF, ink: HudInk, metric: HudMetric) {
        if (values.size < 2) return
        val step = rect.width() / (values.size - 1)
        val points = values.mapIndexed { index, value ->
            rect.left + index * step to rect.bottom - (value.coerceIn(0.0, PERCENT) / PERCENT * (rect.height() - 1f)).toFloat()
        }
        drawArea(canvas, points, rect, ink.look.palette.labelColorOf(metric), ink.px(SPARK_LINE), SPARK_FILL_ALPHA)
    }

    fun drawCoreBars(canvas: Canvas, values: List<Double>, rect: RectF, ink: HudInk, metric: HudMetric) {
        val gap = ink.px(CORE_GAP)
        val barWidth = (rect.width() - gap * (values.size - 1)) / values.size
        val track = Paint().apply { color = TRACK_COLOR }
        val fill = Paint().apply { color = ink.look.palette.labelColorOf(metric) }
        values.forEachIndexed { index, value ->
            val left = rect.left + index * (barWidth + gap)
            canvas.drawRect(left, rect.top, left + barWidth, rect.bottom, track)
            val top = rect.bottom - (value.coerceIn(0.0, PERCENT) / PERCENT * rect.height()).toFloat()
            canvas.drawRect(left, top, left + barWidth, rect.bottom, fill)
        }
    }

    private fun drawGuides(canvas: Canvas, rect: RectF, ink: HudInk) {
        val paint = Paint().apply {
            color = GUIDE_COLOR
            style = Paint.Style.STROKE
            strokeWidth = ink.px(1f)
            pathEffect = DashPathEffect(floatArrayOf(ink.px(2f), ink.px(3f)), 0f)
        }
        GUIDES.forEach { millis ->
            val y = yOf(millis, rect)
            canvas.drawLine(rect.left, y, rect.right, y, paint)
        }
    }

    private fun drawFrameLine(canvas: Canvas, millis: List<Double>, rect: RectF, ink: HudInk) {
        val step = ink.px(ink.style.lineStep)
        val frames = millis.takeLast((rect.width() / step).toInt())
        if (frames.size < 2) return
        val points = frames.mapIndexed { index, value -> rect.right - (frames.size - 1 - index) * step to yOf(value, rect) }
        drawArea(canvas, points, rect, ink.look.palette.graphColor, ink.px(ink.style.lineWidth), ink.style.fillAlpha)
    }

    private fun drawFrameBars(canvas: Canvas, millis: List<Double>, rect: RectF, ink: HudInk) {
        val step = ink.px(BAR_STEP)
        val frames = millis.takeLast((rect.width() / step).toInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        frames.forEachIndexed { index, value ->
            val left = rect.right - (frames.size - index) * step
            paint.color = SLOW_COLOR.takeIf { value > SLOW_MILLIS } ?: ink.look.palette.graphColor
            canvas.drawRect(left, yOf(value, rect), left + step - ink.px(BAR_GAP), rect.bottom, paint)
        }
    }

    // A line through the points, and the area under it in the same color, lighter.
    private fun drawArea(canvas: Canvas, points: List<Pair<Float, Float>>, rect: RectF, color: Int, lineWidth: Float, fillAlpha: Int) {
        val path = Path().apply {
            moveTo(points.first().first, points.first().second)
            points.drop(1).forEach { (x, y) -> lineTo(x, y) }
        }
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = lineWidth
            strokeJoin = Paint.Join.ROUND
        })
        path.lineTo(points.last().first, rect.bottom)
        path.lineTo(points.first().first, rect.bottom)
        path.close()
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = withAlpha(color, fillAlpha) })
    }

    private fun yOf(millis: Double, rect: RectF): Float = rect.bottom - min(rect.height() - 1f, (millis / TOP_MILLIS * rect.height()).toFloat())
}
