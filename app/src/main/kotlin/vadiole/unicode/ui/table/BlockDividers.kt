package vadiole.unicode.ui.table

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.roundToInt
import vadiole.unicode.R
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.hairline
import vadiole.unicode.ui.common.isLanguageRtl
import vadiole.unicode.ui.common.sp

class BlockDividers(context: Context) {
    var isEnabled = true
    private val thickness = hairline(context).toFloat()
    private val inset = TITLE_INSET.dp(context)
    private val rowInset = if (context.isLanguageRtl) inset else 0f
    private val maxTitleSize = MAX_TITLE_SIZE.sp(context)
    private val minTitleSize = MIN_TITLE_SIZE.dp(context)
    private val linePaint = Paint().apply { color = context.getColor(R.color.floatingBorder) }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = fontRegular
        color = context.getColor(R.color.windowTextSecondary)
        isSubpixelText = true
    }
    private val capHeightEm = Rect().let { bounds ->
        titlePaint.textSize = EM_MEASURE_SIZE
        titlePaint.getTextBounds("H", 0, 1, bounds)
        bounds.height() / EM_MEASURE_SIZE
    }

    fun draw(canvas: Canvas, edges: BlockEdges, chars: IntArray, width: Int, height: Int, columns: Int) {
        if (edges.isEmpty) return
        val lastStart = edges.lastStart
        val nextStart = edges.nextStart
        val lineTop = height - thickness
        if (nextStart != BlockEdges.NONE && nextStart <= lastStart) {
            canvas.drawRect(0f, lineTop, width.toFloat(), height.toFloat(), linePaint)
        } else {
            if (lastStart > 0) canvas.drawRect(0f, lineTop, edge(lastStart, width, columns) + thickness, height.toFloat(), linePaint)
            if (nextStart != BlockEdges.NONE) canvas.drawRect(edge(nextStart, width, columns), lineTop, width.toFloat(), height.toFloat(), linePaint)
        }
        val titleSize = minOf(maxTitleSize, MAX_TITLE_FILL * height)
        val carriedStart = edges.carriedStart
        if (carriedStart > 0) {
            drawTitle(canvas, edges.titles, edges.carriedBlock, carriedStart, columns, edges.carriedReach, true, titleSize, width, columns)
        }
        var mask = edges.startMask
        while (mask != 0L) {
            val start = java.lang.Long.numberOfTrailingZeros(mask)
            mask = mask and mask - 1
            if (start > 0) {
                val left = edge(start, width, columns)
                canvas.drawRect(left, 0f, left + thickness, lineTop, linePaint)
            }
            val block = edges.titles.lastStartedAt(chars[start])
            val end = if (mask == 0L) columns else java.lang.Long.numberOfTrailingZeros(mask)
            drawTitle(canvas, edges.titles, block, start, end, if (mask == 0L) edges.nextReach else 0, false, titleSize, width, columns)
        }
    }

    private fun drawTitle(
        canvas: Canvas,
        titles: BlockTitles,
        block: Int,
        start: Int,
        end: Int,
        reach: Int,
        isNextRow: Boolean,
        maxSize: Float,
        width: Int,
        columns: Int,
    ) {
        if (maxSize < minTitleSize) return
        val left = if (start > 0) edge(start, width, columns) + inset else rowInset
        val upperSpace = edge(end, width, columns) - inset - left
        val lowerSpace = if (start > 0) edge(reach, width, columns) - inset - rowInset else 0f
        val widthEm = titles.widthsEm[block]
        val isLower = widthEm * maxSize > upperSpace && lowerSpace > upperSpace
        if (isLower != isNextRow) return
        val size = minOf(maxSize, (if (isLower) lowerSpace else upperSpace) / widthEm)
        if (size < minTitleSize) return
        titlePaint.textSize = size
        canvas.drawText(titles.names[block], if (isLower) rowInset else left, (TITLE_GAP_EM + capHeightEm) * size, titlePaint)
    }

    private fun edge(column: Int, width: Int, columns: Int) = (column * width / columns.toFloat()).roundToInt().toFloat()

    private companion object {
        const val TITLE_INSET = 4f
        const val MAX_TITLE_SIZE = 9f
        const val MIN_TITLE_SIZE = 5.5f
        const val MAX_TITLE_FILL = 0.24f
        const val TITLE_GAP_EM = 0.2f
        const val EM_MEASURE_SIZE = 100f
    }
}
