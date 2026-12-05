package vadiole.unicode.ui.common

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.annotation.ColorInt
import kotlin.math.roundToInt

class ScrollEdge(private val stops: FloatArray, private val alphas: FloatArray) {
    private val solidPaint = Paint()
    private val rampPaint = Paint()
    private var color = 0
    private var hasColor = false

    fun setColor(@ColorInt color: Int) {
        if (hasColor && this.color == color) return
        hasColor = true
        this.color = color
        solidPaint.color = color
        val rgb = color and 0xFFFFFF
        val colors = IntArray(alphas.size) { rgb or ((alphas[it] * 255f).roundToInt() shl 24) }
        rampPaint.shader = LinearGradient(0f, 0f, 0f, 1f, colors, stops, Shader.TileMode.CLAMP)
    }

    fun drawSolid(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, alpha: Float) {
        if (bottom <= top || alpha <= 0f) return
        solidPaint.alpha = (alpha * 255f).roundToInt()
        canvas.drawRect(left, top, right, bottom, solidPaint)
    }

    fun drawRamp(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, alpha: Float) {
        if (bottom <= top || alpha <= 0f) return
        rampPaint.alpha = (alpha * 255f).roundToInt()
        val save = canvas.save()
        canvas.translate(0f, top)
        canvas.scale(1f, bottom - top)
        canvas.drawRect(left, 0f, right, 1f, rampPaint)
        canvas.restoreToCount(save)
    }
}

fun straddleAlpha(childTop: Float, childBottom: Float, edge: Float, ramp: Float): Float {
    if (childTop >= edge || childBottom <= edge || ramp <= 0f) return 0f
    val cut = childBottom - edge
    return (minOf(cut, childBottom - childTop - cut) / ramp).coerceIn(0f, 1f)
}
