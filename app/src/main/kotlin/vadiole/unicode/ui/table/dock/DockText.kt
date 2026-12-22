package vadiole.unicode.ui.table.dock

import android.graphics.Canvas
import android.text.TextPaint
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil

internal class DockText(private val paint: TextPaint) {
    var value = ""
        private set
    val width: Float
        get() = ceil(offsets[count])

    private var ends = IntArray(8)
    private var offsets = FloatArray(9)
    private var count = 0
    private var isBidi = false
    private val clusters by lazy(LazyThreadSafetyMode.NONE) { BreakIterator.getCharacterInstance(Locale.ROOT) }

    fun set(text: String) {
        val limit = minOf(value.length, text.length)
        var common = 0
        while (common < limit && value[common] == text[common]) common++
        if (common == value.length && common == text.length) return
        val wasBidi = isBidi
        isBidi = needsBidi(text, if (wasBidi) 0 else (common - 1).coerceAtLeast(0))
        value = text
        if (wasBidi || isBidi) count = 0
        while (count > 0 && ends[count - 1] >= common) count--
        var start = startOf(count)
        while (start < text.length) {
            val end = if (isBidi) text.length else segmentEnd(start)
            append(end, advance(start, end))
            start = end
        }
    }

    fun prefixWidth(end: Int): Float {
        if (end <= 0) return 0f
        var index = 0
        while (ends[index] < end) index++
        if (ends[index] == end) return ceil(offsets[index + 1])
        return ceil(offsets[index] + advance(startOf(index), end))
    }

    fun draw(canvas: Canvas, start: Int, end: Int, x: Float, startX: Float, baseline: Float, left: Float, right: Float) {
        for (index in 0 until count) {
            if (ends[index] <= start) continue
            val from = maxOf(startOf(index), start)
            if (from >= end) return
            val segmentX = if (from == start) startX else x + offsets[index]
            if (segmentX > right) return
            if (x + offsets[index + 1] < left) continue
            canvas.drawText(value, from, minOf(ends[index], end), segmentX, baseline, paint)
        }
    }

    private fun startOf(index: Int): Int = if (index == 0) 0 else ends[index - 1]

    private fun append(end: Int, advance: Float) {
        if (count == ends.size) {
            ends = ends.copyOf(count * 2)
            offsets = offsets.copyOf(count * 2 + 1)
        }
        ends[count] = end
        offsets[count + 1] = offsets[count] + advance
        count++
    }

    private fun segmentEnd(start: Int): Int {
        if (value.length - start <= MAX_SEGMENT) return value.length
        clusters.setText(value.substring(start, minOf(start + MAX_SEGMENT + 2, value.length)))
        val last = clusters.preceding(MAX_SEGMENT + 1)
        var cut = last
        while (cut > 0) {
            if (isCleanCut(start, start + cut)) return start + cut
            cut = clusters.previous()
        }
        if (last > 0) return start + last
        val end = start + MAX_SEGMENT
        return if (value[end - 1].isHighSurrogate() && value[end].isLowSurrogate()) end - 1 else end
    }

    private fun isCleanCut(start: Int, cut: Int): Boolean {
        val from = maxOf(start, cut - CUT_CONTEXT)
        val to = minOf(value.length, cut + CUT_CONTEXT)
        return abs(advance(from, cut) + advance(cut, to) - advance(from, to)) < CUT_TOLERANCE
    }

    private fun advance(start: Int, end: Int): Float {
        if (isBidi) return paint.measureText(value, start, end)
        return paint.getRunAdvance(value, start, end, start, end, false, end)
    }

    private fun needsBidi(text: String, from: Int): Boolean {
        var index = from
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            when (Character.getDirectionality(codePoint)) {
                Character.DIRECTIONALITY_RIGHT_TO_LEFT,
                Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC,
                Character.DIRECTIONALITY_ARABIC_NUMBER,
                Character.DIRECTIONALITY_RIGHT_TO_LEFT_EMBEDDING,
                Character.DIRECTIONALITY_RIGHT_TO_LEFT_OVERRIDE,
                RIGHT_TO_LEFT_ISOLATE -> return true
            }
            index += Character.charCount(codePoint)
        }
        return false
    }

    private companion object {
        const val MAX_SEGMENT = 96
        const val CUT_CONTEXT = 16
        const val CUT_TOLERANCE = 0.01f
        const val RIGHT_TO_LEFT_ISOLATE: Byte = 20
    }
}
