package vadiole.unicode.ui.common

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import androidx.annotation.ColorInt
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.roundToInt

class ScrollEdge(private val stops: FloatArray, private val alphas: FloatArray, private val horizontal: Boolean = false) {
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
        val end = if (horizontal) 1f else 0f
        rampPaint.shader = LinearGradient(0f, 0f, end, 1f - end, colors, stops, Shader.TileMode.CLAMP)
    }

    fun drawSolid(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, alpha: Float) {
        if (bottom <= top || alpha <= 0f) return
        solidPaint.alpha = (alpha * 255f).roundToInt()
        canvas.drawRect(left, top, right, bottom, solidPaint)
    }

    fun drawRamp(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, alpha: Float) {
        if (bottom <= top || right <= left || alpha <= 0f) return
        rampPaint.alpha = (alpha * 255f).roundToInt()
        val save = canvas.save()
        if (horizontal) {
            canvas.translate(left, 0f)
            canvas.scale(right - left, 1f)
            canvas.drawRect(0f, top, 1f, bottom, rampPaint)
        } else {
            canvas.translate(0f, top)
            canvas.scale(1f, bottom - top)
            canvas.drawRect(left, 0f, right, 1f, rampPaint)
        }
        canvas.restoreToCount(save)
    }
}

class ScrollEdgeDecoration(private val ramp: Float, private val blurSigma: Float) : RecyclerView.ItemDecoration() {
    private val startEdge = ScrollEdge(EDGE_STOPS, EDGE_ALPHAS, horizontal = true)
    private val endEdge = ScrollEdge(mirroredStops(EDGE_STOPS), EDGE_ALPHAS.reversedArray(), horizontal = true)
    private val blur = if (Build.VERSION.SDK_INT >= 33) EdgeBlur(horizontal = true) else null

    fun setColor(@ColorInt color: Int) {
        startEdge.setColor(color)
        endEdge.setColor(color)
        if (Build.VERSION.SDK_INT >= 33) blur?.setColor(color)
    }

    fun drawChildren(canvas: Canvas, parent: RecyclerView, drawChildren: (Canvas) -> Unit) {
        val blur = blur
        if (blur == null || Build.VERSION.SDK_INT < 33 || parent.childCount == 0) {
            drawChildren(canvas)
            return
        }
        blur.start.set(0f, ramp * BLUR_REACH, parent.height, blurSigma)
        blur.start.strength = startAlpha(parent)
        blur.end.set(parent.width.toFloat(), -ramp * BLUR_REACH, parent.height, blurSigma)
        blur.end.strength = endAlpha(parent)
        blur.draw(canvas, parent.width, parent.height, drawChildren)
    }

    override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        if (parent.childCount == 0) return
        val width = parent.width.toFloat()
        val height = parent.height.toFloat()
        startEdge.drawRamp(canvas, 0f, 0f, ramp, height, startAlpha(parent))
        endEdge.drawRamp(canvas, width - ramp, 0f, width, height, endAlpha(parent))
    }

    private fun startAlpha(parent: RecyclerView): Float {
        val first = parent.layoutManager?.findViewByPosition(0) ?: return 1f
        return underlapAlpha(parent.paddingLeft.toFloat(), first.left + first.translationX, ramp)
    }

    private fun endAlpha(parent: RecyclerView): Float {
        val last = parent.adapter?.let { parent.layoutManager?.findViewByPosition(it.itemCount - 1) } ?: return 1f
        return underlapAlpha(last.right + last.translationX, parent.width.toFloat(), ramp)
    }

    private companion object {
        const val BLUR_REACH = 2f
        val EDGE_STOPS = floatArrayOf(0f, 0.4f, 0.75f, 1f)
        val EDGE_ALPHAS = floatArrayOf(1f, 0.45f, 0.15f, 0f)
    }
}

fun straddleAlpha(childTop: Float, childBottom: Float, edge: Float, ramp: Float): Float {
    if (childTop >= edge || childBottom <= edge || ramp <= 0f) return 0f
    val cut = childBottom - edge
    return (minOf(cut, childBottom - childTop - cut) / ramp).coerceIn(0f, 1f)
}

fun underlapAlpha(edge: Float, childStart: Float, ramp: Float): Float =
    if (ramp <= 0f) 0f else ((edge - childStart) / ramp).coerceIn(0f, 1f)

fun mirroredStops(stops: FloatArray): FloatArray = FloatArray(stops.size) { 1f - stops[stops.lastIndex - it] }
