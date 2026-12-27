package vadiole.unicode.ui.table

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import kotlin.math.ceil
import vadiole.unicode.data.font.CharFace

class EmojiPainter {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val canvas = Canvas()
    private val bounds = Rect()

    fun begin(strip: Bitmap, textSize: Float) {
        strip.eraseColor(Color.TRANSPARENT)
        canvas.setBitmap(strip)
        paint.textSize = textSize
    }

    fun draw(strip: Bitmap, face: CharFace, char: String, index: Int, ink: IntArray): Boolean {
        val cell = strip.height
        paint.typeface = face.typeface
        val offset = index * 4
        paint.getTextBounds(char, 0, char.length, bounds)
        if (bounds.isEmpty || bounds.width() > cell || bounds.height() > cell) {
            ink.fill(0, offset, offset + 4)
            return false
        }
        val x = cell * index + (cell - bounds.width()) / 2 - bounds.left
        val y = (cell - bounds.height()) / 2 - bounds.top
        canvas.drawText(char, x.toFloat(), y.toFloat(), paint)
        ink[offset] = x + bounds.left
        ink[offset + 1] = y + bounds.top
        ink[offset + 2] = x + bounds.right
        ink[offset + 3] = y + bounds.bottom
        return true
    }

    fun end() = canvas.setBitmap(null)
}

object EmojiGlyphs {
    private const val CELL_RATIO = 1.4f
    private const val MAX_FREE = 16
    private const val MAX_PINNED = 128
    private const val BUDGET_NANOS = 3_000_000L
    val budget = FrameBudget(BUDGET_NANOS)
    val painter = EmojiPainter()
    private var pixels = IntArray(0)
    private val free = arrayOfNulls<Bitmap>(MAX_FREE)
    private var freeCount = 0
    private val pinned = arrayOfNulls<Bitmap>(MAX_PINNED)
    private val pinnedReleased = BooleanArray(MAX_PINNED)
    private var pinnedCount = 0
    private var reuseHolds = 0

    fun holdReuse() {
        reuseHolds++
    }

    fun resumeReuse() {
        if (reuseHolds > 0) reuseHolds--
    }

    fun obtainStrip(width: Int, height: Int): Bitmap {
        val reusable = if (reuseHolds > 0) 0 else freeCount
        for (index in reusable - 1 downTo 0) {
            val strip = free[index]!!
            if (strip.width != width || strip.height != height) continue
            System.arraycopy(free, index + 1, free, index, freeCount - index - 1)
            free[--freeCount] = null
            return strip
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    }

    fun releaseStrip(strip: Bitmap, reusable: Boolean) {
        for (index in 0 until pinnedCount) {
            if (pinned[index] === strip) {
                pinnedReleased[index] = reusable
                return
            }
        }
        if (reusable) recycleStrip(strip)
    }

    private fun recycleStrip(strip: Bitmap) {
        if (freeCount == MAX_FREE) {
            System.arraycopy(free, 1, free, 0, MAX_FREE - 1)
            freeCount--
        }
        free[freeCount++] = strip
    }

    fun clearFree() {
        free.fill(null)
        freeCount = 0
    }

    fun pin(strip: Bitmap): Boolean {
        for (index in 0 until pinnedCount) if (pinned[index] === strip) return true
        if (pinnedCount == MAX_PINNED) return false
        pinned[pinnedCount] = strip
        pinnedReleased[pinnedCount++] = false
        return true
    }

    fun unpinAll() {
        for (index in 0 until pinnedCount) {
            if (pinnedReleased[index]) recycleStrip(pinned[index]!!)
            pinned[index] = null
            pinnedReleased[index] = false
        }
        pinnedCount = 0
    }

    fun isCandidate(codePoint: Int) = codePoint in 0x1F000..0x1FAFF || codePoint in 0x2190..0x2BFF

    fun mayBeColored(face: CharFace, codePoint: Int): Boolean = isCandidate(codePoint) && face.colored.get(codePoint, true)

    fun cellSize(textSize: Float) = ceil(textSize * CELL_RATIO).toInt() + 2

    fun draw(strip: Bitmap, face: CharFace, codePoint: Int, char: String, index: Int, ink: IntArray): Boolean {
        if (!painter.draw(strip, face, char, index, ink)) return false
        val colored = face.colored
        val known = colored.indexOfKey(codePoint)
        if (known >= 0) return true
        val cell = strip.height
        if (pixels.size < cell * cell) pixels = IntArray(cell * cell)
        val isColored = hasColor(strip, cell * index, cell, pixels)
        colored.put(codePoint, isColored)
        return isColored
    }

    fun resolveColored(face: CharFace, codePoint: Int, measured: Boolean): Boolean {
        val colored = face.colored
        val known = colored.indexOfKey(codePoint)
        if (known >= 0) return colored.valueAt(known)
        colored.put(codePoint, measured)
        return measured
    }

    fun hasColor(strip: Bitmap, left: Int, cell: Int, pixels: IntArray): Boolean {
        strip.getPixels(pixels, 0, cell, left, 0, cell, cell)
        for (index in 0 until cell * cell) {
            val pixel = pixels[index]
            val green = pixel shr 8 and 0xFF
            if ((pixel shr 16 and 0xFF) != green || (pixel and 0xFF) != green) return true
        }
        return false
    }
}

class EmojiSharpener {
    private val thread = HandlerThread("emoji", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
    private val handler = Handler(thread.looper)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val painter = EmojiPainter()
    private var pixels = IntArray(0)
    private var released = false

    fun render(chars: Array<String?>, faces: Array<CharFace>, count: Int, textSize: Float, onReady: (Bitmap, IntArray, BooleanArray) -> Unit) {
        handler.post {
            val cell = EmojiGlyphs.cellSize(textSize)
            val strip = Bitmap.createBitmap(cell * count, cell, Bitmap.Config.ARGB_8888)
            val ink = IntArray(count * 4)
            val colored = BooleanArray(count)
            if (pixels.size < cell * cell) pixels = IntArray(cell * cell)
            painter.begin(strip, textSize)
            for (index in 0 until count) {
                val char = chars[index] ?: continue
                if (painter.draw(strip, faces[index], char, index, ink)) colored[index] = EmojiGlyphs.hasColor(strip, cell * index, cell, pixels)
            }
            painter.end()
            mainHandler.post { if (!released) onReady(strip, ink, colored) }
        }
    }

    fun release() {
        released = true
        mainHandler.removeCallbacksAndMessages(null)
        thread.quitSafely()
    }
}
