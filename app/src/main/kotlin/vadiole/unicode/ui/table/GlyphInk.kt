package vadiole.unicode.ui.table

import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.font.CharFace

object GlyphInk {
    private const val BOX = 4
    private const val PAGE_BITS = CharFace.INK_PAGE_BITS
    private const val PAGE_SIZE = 1 shl PAGE_BITS
    private const val BATCH_SIZE = 256
    private const val BUDGET_NANOS = 4_000_000L
    private val ruler = InkRuler()
    private val budget = FrameBudget(BUDGET_NANOS)
    private val waiting = LinkedHashSet<CharRow>()
    private var isMeasuring = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val measureWaiting = Runnable { measureWaiting() }
    private val batchRuler = InkRuler()
    private val executor = ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue()) { task -> Thread(task, "glyph-ink") }

    fun load(face: CharFace, codePoint: CodePoint, out: FloatArray, offset: Int) {
        if (!isMeasured(face, codePoint)) measure(face, codePoint)
        copy(face, codePoint, out, offset)
    }

    fun loadInBudget(face: CharFace, codePoint: CodePoint, out: FloatArray, offset: Int): Boolean {
        if (!isMeasured(face, codePoint)) {
            if (budget.isSpent) return false
            val startedAt = System.nanoTime()
            measure(face, codePoint)
            budget.spend(startedAt)
        }
        copy(face, codePoint, out, offset)
        return true
    }

    fun isMeasured(face: CharFace, codePoint: CodePoint): Boolean {
        val page = face.ink[codePoint.value shr PAGE_BITS] ?: return false
        return !page[slot(codePoint.value)].isNaN()
    }

    fun measureLater(row: CharRow) {
        if (!waiting.add(row) || isMeasuring) return
        isMeasuring = true
        mainHandler.post(measureWaiting)
    }

    private fun measureWaiting() {
        val rows = ArrayList<CharRow>(waiting.size)
        var codePoints = IntArray(BATCH_SIZE)
        var faces = arrayOfNulls<CharFace>(BATCH_SIZE)
        var count = 0
        val iterator = waiting.iterator()
        while (iterator.hasNext() && count < BATCH_SIZE) {
            val row = iterator.next()
            iterator.remove()
            if (codePoints.size < count + row.cellCount) {
                codePoints = codePoints.copyOf(count + row.cellCount)
                faces = faces.copyOf(count + row.cellCount)
            }
            val missing = row.copyMissingInk(codePoints, faces, count)
            if (missing == 0) {
                row.reloadInk()
                continue
            }
            count += missing
            rows.add(row)
        }
        if (count == 0) {
            isMeasuring = false
            return
        }
        executor.execute {
            val boxes = FloatArray(count * BOX)
            for (index in 0 until count) batchRuler.measure(faces[index]!!, CodePoint(codePoints[index]), boxes, index * BOX)
            mainHandler.post { onMeasured(rows, codePoints, faces, count, boxes) }
        }
    }

    private fun onMeasured(rows: List<CharRow>, codePoints: IntArray, faces: Array<CharFace?>, count: Int, boxes: FloatArray) {
        for (index in 0 until count) {
            val codePoint = codePoints[index]
            System.arraycopy(boxes, index * BOX, pageOf(faces[index]!!, codePoint), slot(codePoint), BOX)
        }
        for (row in rows) row.reloadInk()
        measureWaiting()
    }

    private fun measure(face: CharFace, codePoint: CodePoint) =
        ruler.measure(face, codePoint, pageOf(face, codePoint.value), slot(codePoint.value))

    private fun copy(face: CharFace, codePoint: CodePoint, out: FloatArray, offset: Int) {
        System.arraycopy(pageOf(face, codePoint.value), slot(codePoint.value), out, offset, BOX)
    }

    private fun pageOf(face: CharFace, codePoint: Int): FloatArray {
        val pages = face.ink
        val index = codePoint shr PAGE_BITS
        return pages[index] ?: FloatArray(PAGE_SIZE * BOX) { Float.NaN }.also { pages[index] = it }
    }

    private fun slot(codePoint: Int) = (codePoint and PAGE_SIZE - 1) * BOX
}

private class InkRuler {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = SIZE }
    private val bounds = Rect()

    fun measure(face: CharFace, codePoint: CodePoint, out: FloatArray, offset: Int) {
        val char = codePoint.char
        paint.typeface = face.typeface
        paint.getTextBounds(char, 0, char.length, bounds)
        if (bounds.isEmpty) {
            out.fill(0f, offset, offset + 4)
            return
        }
        val originX = paint.measureText(char) / 2f
        out[offset] = (bounds.left - originX) / SIZE
        out[offset + 1] = bounds.top / SIZE
        out[offset + 2] = (bounds.right - originX) / SIZE
        out[offset + 3] = bounds.bottom / SIZE
    }

    private companion object {
        const val SIZE = 100f
    }
}
