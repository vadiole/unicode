package vadiole.unicode.ui.table

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.abs
import vadiole.unicode.ui.common.dp

class DebugReadout(context: Context) {
    val rect = RectF()
    val margin = 8f.dp(context)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textSize = 12f.dp(context)
        typeface = Typeface.MONOSPACE
    }
    private val background = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC000000.toInt() }
    private val padding = 6f.dp(context)
    private val radius = 6f.dp(context)

    fun draw(canvas: Canvas, text: CharSequence, lineEnds: IntArray, left: Float, top: Float) {
        var width = 0f
        var start = 0
        for (end in lineEnds) {
            width = maxOf(width, textPaint.measureText(text, start, end))
            start = end
        }
        val lineHeight = textPaint.fontSpacing
        rect.set(left, top, left + width + padding * 2, top + lineHeight * lineEnds.size + padding * 2)
        canvas.drawRoundRect(rect, radius, radius, background)
        start = 0
        var baseline = top + padding - textPaint.ascent()
        for (end in lineEnds) {
            canvas.drawText(text, start, end, left + padding, baseline, textPaint)
            baseline += lineHeight
            start = end
        }
    }
}

fun StringBuilder.appendFixed(value: Float, digits: Int): StringBuilder {
    var scale = 1
    repeat(digits) { scale *= 10 }
    val scaled = (abs(value) * scale + 0.5f).toInt()
    if (value < 0f && scaled != 0) append('-')
    append(scaled / scale)
    if (digits == 0) return this
    append('.')
    var divisor = scale / 10
    while (divisor > 0) {
        append(scaled / divisor % 10)
        divisor /= 10
    }
    return this
}
