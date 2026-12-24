package vadiole.unicode.ui.table.dock

import android.graphics.Canvas
import android.text.TextPaint
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import vadiole.unicode.data.font.CharFace

internal class DockText(private val paint: TextPaint) {
    var value = ""
        private set
    val width: Float
        get() = ceil(offsets[count])

    private var faceFor: ((String) -> CharFace)? = null
    private var faces = Array(8) { CharFace.System }
    private var ends = IntArray(8)
    private var offsets = FloatArray(9)
    private var count = 0
    private var isBidi = false
    private val clusters by lazy(LazyThreadSafetyMode.NONE) { BreakIterator.getCharacterInstance(Locale.ROOT) }

    fun setFaces(faceFor: ((String) -> CharFace)?) {
        this.faceFor = faceFor
        val text = value
        value = ""
        count = 0
        isBidi = false
        set(text)
    }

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
            val face = if (isBidi) bidiFace() else faceAt(start)
            paint.typeface = face.typeface
            val end = when {
                isBidi -> text.length
                faceFor == null -> segmentEnd(start)
                else -> minOf(faceEnd(start, face), segmentEnd(start))
            }
            append(end, if (face === CharFace.Missing) paint.measureText(CharFace.MISSING_TEXT) else advance(start, end), face)
            start = end
        }
        paint.typeface = null
    }

    private fun bidiFace(): CharFace {
        val faceFor = faceFor ?: return CharFace.System
        var index = 0
        while (index < value.length) {
            val codePoint = value.codePointAt(index)
            val end = index + Character.charCount(codePoint)
            when (Character.getDirectionality(codePoint)) {
                Character.DIRECTIONALITY_RIGHT_TO_LEFT,
                Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return faceFor(value.substring(index, end)).takeIf { it !== CharFace.Missing } ?: CharFace.System
            }
            index = end
        }
        return CharFace.System
    }

    private fun faceAt(start: Int): CharFace {
        val faceFor = faceFor ?: return CharFace.System
        val end = windowEnd(start)
        clusters.setText(value.substring(start, end))
        val first = clusters.following(0)
        return faceFor(value.substring(start, if (first > 0) start + first else end))
    }

    private fun faceEnd(start: Int, face: CharFace): Int {
        val faceFor = faceFor ?: return value.length
        val window = value.substring(start, windowEnd(start))
        clusters.setText(window)
        var from = clusters.following(0)
        if (from <= 0) return start + window.length
        while (from < window.length && face !== CharFace.Missing) {
            val to = clusters.next().let { if (it == BreakIterator.DONE) window.length else it }
            if (faceFor(window.substring(from, to)) !== face) break
            from = to
        }
        return start + from
    }

    private fun windowEnd(start: Int) = minOf(start + MAX_SEGMENT + 2, value.length)

    fun prefixWidth(end: Int): Float {
        if (end <= 0) return 0f
        var index = 0
        while (ends[index] < end) index++
        if (ends[index] == end) return ceil(offsets[index + 1])
        paint.typeface = faces[index].typeface
        val advance = advance(startOf(index), end)
        paint.typeface = null
        return ceil(offsets[index] + advance)
    }

    fun draw(canvas: Canvas, start: Int, end: Int, x: Float, startX: Float, baseline: Float, left: Float, right: Float) {
        for (index in 0 until count) {
            if (ends[index] <= start) continue
            val from = maxOf(startOf(index), start)
            if (from >= end) break
            val segmentX = if (from == start) startX else x + offsets[index]
            if (segmentX > right) break
            if (x + offsets[index + 1] < left) continue
            val face = faces[index]
            paint.typeface = face.typeface
            if (face === CharFace.Missing) {
                canvas.drawText(CharFace.MISSING_TEXT, segmentX, baseline, paint)
            } else {
                canvas.drawText(value, from, minOf(ends[index], end), segmentX, baseline, paint)
            }
        }
        paint.typeface = null
    }

    private fun startOf(index: Int): Int = if (index == 0) 0 else ends[index - 1]

    private fun append(end: Int, advance: Float, face: CharFace) {
        if (count == ends.size) {
            ends = ends.copyOf(count * 2)
            offsets = offsets.copyOf(count * 2 + 1)
            faces = Array(count * 2) { if (it < count) faces[it] else CharFace.System }
        }
        ends[count] = end
        faces[count] = face
        offsets[count + 1] = offsets[count] + advance
        count++
    }

    private fun segmentEnd(start: Int): Int {
        if (value.length - start <= MAX_SEGMENT) return value.length
        clusters.setText(value.substring(start, windowEnd(start)))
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
