package vadiole.unicode.ui.table

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.SparseIntArray
import android.view.View
import java.util.WeakHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.font.CharFace

class EmojiAtlas private constructor(
    private val bitmap: Bitmap,
    private val slots: SparseIntArray,
    private val sources: IntArray,
    private val boxes: FloatArray,
) {
    private val source = Rect()
    private val target = RectF()

    fun draw(canvas: Canvas, codePoint: Int, centerX: Float, baselineY: Float, size: Float, paint: Paint): Boolean {
        val slot = slots.get(codePoint, -1)
        if (slot < 0) return false
        val offset = slot * 4
        source.set(sources[offset], sources[offset + 1], sources[offset + 2], sources[offset + 3])
        target.set(
            centerX + boxes[offset] * size,
            baselineY + boxes[offset + 1] * size,
            centerX + boxes[offset + 2] * size,
            baselineY + boxes[offset + 3] * size,
        )
        canvas.drawBitmap(bitmap, source, target, paint)
        return true
    }

    companion object {
        private const val WIDTH = 1024
        private const val MAX_HEIGHT = 4096
        private const val PADDING = 1
        private const val SOFTEN = 1
        private val KERNEL = intArrayOf(1, 2, 1)
        private val atlases = WeakHashMap<CharFace, EmojiAtlas?>()
        private val building = HashSet<CharFace>()
        private val waiting = LinkedHashSet<View>()
        private val mainHandler = Handler(Looper.getMainLooper())
        private val executor = ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue()) { task -> Thread(task, "emoji-atlas") }

        fun of(face: CharFace, textSize: Float): EmojiAtlas? {
            atlases[face]?.let { return it }
            if (!atlases.containsKey(face)) {
                atlases[face] = null
                building.add(face)
                executor.execute {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                    val atlas = try {
                        build(face, textSize)
                    } catch (e: OutOfMemoryError) {
                        null
                    }
                    mainHandler.post {
                        if (building.remove(face)) atlases[face] = atlas
                        for (view in waiting) view.invalidate()
                        waiting.clear()
                    }
                }
            }
            return null
        }

        fun redrawWhenReady(view: View, face: CharFace) {
            if (face in building) waiting.add(view)
        }

        fun forget(view: View) {
            waiting.remove(view)
        }

        fun clear() {
            atlases.clear()
            building.clear()
        }

        private fun build(face: CharFace, textSize: Float): EmojiAtlas? {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                typeface = face.typeface
                this.textSize = textSize
            }
            val ruler = InkRuler()
            val cell = EmojiGlyphs.cellSize(textSize)
            val frame = cell + SOFTEN * 2
            val scratch = Bitmap.createBitmap(frame, frame, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(scratch)
            val pixels = IntArray(frame * frame)
            val planes = IntArray(frame * frame * 8)
            val bounds = Rect()
            val coverage = face.coverage
            val crops = ArrayList<IntArray>()
            var codePoints = IntArray(0)
            var count = 0
            var sources = IntArray(0)
            var boxes = FloatArray(0)
            var x = 0
            var y = 0
            var shelf = 0
            fun visit(codePoint: Int) {
                if (coverage != null && !coverage.contains(codePoint)) return
                val char = CodePoint(codePoint).char
                paint.getTextBounds(char, 0, char.length, bounds)
                if (bounds.isEmpty || bounds.width() > cell || bounds.height() > cell) return
                scratch.eraseColor(Color.TRANSPARENT)
                val left = SOFTEN + (cell - bounds.width()) / 2 - bounds.left
                val top = SOFTEN + (cell - bounds.height()) / 2 - bounds.top
                canvas.drawText(char, left.toFloat(), top.toFloat(), paint)
                if (!EmojiGlyphs.hasColor(scratch, 0, frame, pixels)) return
                val width = bounds.width() + SOFTEN * 2
                val height = bounds.height() + SOFTEN * 2
                if (x + width + PADDING * 2 > WIDTH) {
                    x = 0
                    y += shelf + PADDING * 2
                    shelf = 0
                }
                if (y + height + PADDING * 2 > MAX_HEIGHT) return
                val crop = IntArray(width * height)
                scratch.getPixels(crop, 0, width, left + bounds.left - SOFTEN, top + bounds.top - SOFTEN, width, height)
                soften(crop, width, height, planes)
                val slot = count++
                if (codePoints.size == slot) {
                    codePoints = codePoints.copyOf(maxOf(256, slot * 2))
                    sources = sources.copyOf(codePoints.size * 4)
                    boxes = boxes.copyOf(codePoints.size * 4)
                }
                codePoints[slot] = codePoint
                val offset = slot * 4
                sources[offset] = x + PADDING
                sources[offset + 1] = y + PADDING
                sources[offset + 2] = x + PADDING + width
                sources[offset + 3] = y + PADDING + height
                ruler.measure(face, CodePoint(codePoint), boxes, offset)
                val margin = SOFTEN / textSize
                boxes[offset] -= margin
                boxes[offset + 1] -= margin
                boxes[offset + 2] += margin
                boxes[offset + 3] += margin
                crops.add(crop)
                x += width + PADDING * 2
                shelf = maxOf(shelf, height)
            }
            for (codePoint in 0x1F000..0x1FAFF) visit(codePoint)
            for (codePoint in 0x2190..0x2BFF) visit(codePoint)
            scratch.recycle()
            if (count == 0) return null
            val atlas = Bitmap.createBitmap(WIDTH, y + shelf + PADDING * 2, Bitmap.Config.ARGB_8888)
            val slots = SparseIntArray(count)
            for (slot in 0 until count) {
                val offset = slot * 4
                val width = sources[offset + 2] - sources[offset]
                atlas.setPixels(crops[slot], 0, width, sources[offset], sources[offset + 1], width, sources[offset + 3] - sources[offset + 1])
                slots.put(codePoints[slot], slot)
            }
            val shared = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) atlas.copy(Bitmap.Config.HARDWARE, false) ?: atlas else atlas
            if (shared !== atlas) atlas.recycle()
            return EmojiAtlas(shared, slots, sources, boxes)
        }

        private fun soften(pixels: IntArray, width: Int, height: Int, planes: IntArray) {
            val size = width * height
            for (index in 0 until size) {
                val pixel = pixels[index]
                val alpha = pixel ushr 24
                planes[index] = alpha
                planes[size + index] = (pixel shr 16 and 0xFF) * alpha
                planes[size * 2 + index] = (pixel shr 8 and 0xFF) * alpha
                planes[size * 3 + index] = (pixel and 0xFF) * alpha
            }
            for (channel in 0 until 4) {
                val from = size * channel
                val to = size * (channel + 4)
                for (row in 0 until height) {
                    for (column in 0 until width) {
                        var sum = 0
                        for (tap in -SOFTEN..SOFTEN) {
                            val x = column + tap
                            if (x in 0 until width) sum += planes[from + row * width + x] * KERNEL[tap + SOFTEN]
                        }
                        planes[to + row * width + column] = sum
                    }
                }
                for (row in 0 until height) {
                    for (column in 0 until width) {
                        var sum = 0L
                        for (tap in -SOFTEN..SOFTEN) {
                            val y = row + tap
                            if (y in 0 until height) sum += planes[to + y * width + column].toLong() * KERNEL[tap + SOFTEN]
                        }
                        planes[from + row * width + column] = (sum / 16).toInt()
                    }
                }
            }
            for (index in 0 until size) {
                val alpha = planes[index]
                pixels[index] = if (alpha == 0) {
                    0
                } else {
                    alpha shl 24 or
                        ((planes[size + index] / alpha).coerceAtMost(255) shl 16) or
                        ((planes[size * 2 + index] / alpha).coerceAtMost(255) shl 8) or
                        (planes[size * 3 + index] / alpha).coerceAtMost(255)
                }
            }
        }
    }
}
