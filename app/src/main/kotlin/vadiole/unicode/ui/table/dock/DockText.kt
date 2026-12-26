package vadiole.unicode.ui.table.dock

import android.graphics.Canvas
import android.text.TextPaint
import java.text.Bidi
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import vadiole.unicode.data.font.CharFace

internal class DockText(private val paint: TextPaint, private val isMirrored: Boolean) {
    var value = ""
        private set
    val width: Float
        get() = ceil(offsets[count])

    private var faceFor: ((String) -> CharFace)? = null
    private var faces = Array(8) { CharFace.System }
    private var ends = IntArray(8)
    private var offsets = FloatArray(9)
    private var lefts = FloatArray(8)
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
        isBidi = !isMirrored && needsBidi(text, if (wasBidi) 0 else (common - 1).coerceAtLeast(0))
        value = text
        if (wasBidi || isBidi) count = 0
        while (count > 0 && ends[count - 1] >= common) count--
        var start = startOf(count)
        while (start < text.length) {
            val face = if (isBidi) bidiFace() else faceAt(start)
            paint.typeface = face.typeface
            val end = when {
                isBidi -> text.length
                isMirrored -> minOf(faceEnd(start, face), segmentEnd(start), directionEnd(start))
                faceFor == null -> segmentEnd(start)
                else -> minOf(faceEnd(start, face), segmentEnd(start))
            }
            append(end, if (face === CharFace.Missing) paint.measureText(CharFace.MISSING_TEXT) else advance(start, end), face)
            start = end
        }
        paint.typeface = null
        if (isMirrored && count > 0) arrange()
    }

    private fun arrange() {
        val bidi = Bidi(value, Bidi.DIRECTION_RIGHT_TO_LEFT)
        val levels = ByteArray(count) { bidi.getLevelAt(startOf(it)).toByte() }
        val order = Array(count) { it }
        Bidi.reorderVisually(levels, 0, order, 0, count)
        if (lefts.size < count) lefts = FloatArray(ends.size)
        var left = 0f
        for (index in order) {
            lefts[index] = left
            left += widthOf(index)
        }
    }

    private fun directionEnd(start: Int): Int {
        val end = windowEnd(start)
        val direction = directionAt(start)
        if (direction == NEUTRAL) return clusterEnd(start)
        var index = start
        while (index < end) {
            val next = directionAt(index)
            if (next != direction && next != ATTACHED) return index
            index += Character.charCount(value.codePointAt(index))
        }
        return end
    }

    private fun directionAt(index: Int): Int = when (Character.getDirectionality(value.codePointAt(index))) {
        Character.DIRECTIONALITY_LEFT_TO_RIGHT,
        Character.DIRECTIONALITY_EUROPEAN_NUMBER,
        Character.DIRECTIONALITY_ARABIC_NUMBER -> LEFT_TO_RIGHT

        Character.DIRECTIONALITY_RIGHT_TO_LEFT,
        Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> RIGHT_TO_LEFT

        Character.DIRECTIONALITY_NONSPACING_MARK,
        Character.DIRECTIONALITY_BOUNDARY_NEUTRAL -> ATTACHED

        else -> NEUTRAL
    }

    private fun widthOf(index: Int): Float = offsets[index + 1] - offsets[index]

    fun mirroredX(offset: Float): Float {
        if (count == 0) return 0f
        var index = 0
        while (index < count - 1 && offsets[index + 1] < offset) index++
        val inside = (offset - offsets[index]).coerceIn(0f, widthOf(index))
        return lefts[index] + if (directionAt(startOf(index)) == RIGHT_TO_LEFT) widthOf(index) - inside else inside
    }

    fun drawMirrored(canvas: Canvas, start: Int, end: Int, x: Float, baseline: Float, left: Float, right: Float) {
        for (index in 0 until count) {
            if (ends[index] <= start) continue
            val segmentStart = startOf(index)
            if (segmentStart >= end) break
            val segmentX = x + lefts[index]
            if (segmentX > right || segmentX + widthOf(index) < left) continue
            val face = faces[index]
            paint.typeface = face.typeface
            if (face === CharFace.Missing) {
                canvas.drawText(CharFace.MISSING_TEXT, segmentX, baseline, paint)
                continue
            }
            val from = maxOf(segmentStart, start)
            val to = minOf(ends[index], end)
            val shift = when {
                directionAt(segmentStart) != RIGHT_TO_LEFT -> if (from > segmentStart) advance(segmentStart, from) else 0f
                to < ends[index] -> widthOf(index) - advance(segmentStart, to)
                else -> 0f
            }
            canvas.drawText(value, from, to, segmentX + shift, baseline, paint)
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
        return faceFor(value.substring(start, clusterEnd(start)))
    }

    private fun clusterEnd(start: Int): Int {
        val end = windowEnd(start)
        clusters.setText(value.substring(start, end))
        val first = clusters.following(0)
        return if (first > 0) start + first else end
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
        if (isBidi || (isMirrored && directionAt(start) == RIGHT_TO_LEFT)) return paint.measureText(value, start, end)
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
        const val NEUTRAL = 0
        const val LEFT_TO_RIGHT = 1
        const val RIGHT_TO_LEFT = 2
        const val ATTACHED = 3
    }
}
