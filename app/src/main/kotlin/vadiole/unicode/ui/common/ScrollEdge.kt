package vadiole.unicode.ui.common

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import android.view.View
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

class ScrollEdgeDecoration(
    private val horizontal: Boolean,
    private val startRamp: Float,
    private val endRamp: Float,
    private val blurRadius: Float = 0f,
) : RecyclerView.ItemDecoration() {
    private val startEdge = ScrollEdge(EDGE_STOPS, EDGE_ALPHAS, horizontal)
    private val endEdge = ScrollEdge(mirroredStops(EDGE_STOPS), EDGE_ALPHAS.reversedArray(), horizontal)
    private val blur = if (blurRadius > 0f && Build.VERSION.SDK_INT >= 31) EdgeBlur(horizontal) else null

    fun setColor(@ColorInt color: Int) {
        startEdge.setColor(color)
        endEdge.setColor(color)
        if (Build.VERSION.SDK_INT >= 31) blur?.setColor(color)
    }

    fun drawChildren(canvas: Canvas, parent: RecyclerView, drawChildren: (Canvas) -> Unit) {
        val blur = blur
        if (blur == null || Build.VERSION.SDK_INT < 31 || parent.childCount == 0) {
            drawChildren(canvas)
            return
        }
        val cross = if (horizontal) parent.height else parent.width
        val clipStart = clipStart(parent)
        val clipEnd = clipEnd(parent)
        blur.start.set(clipStart, clipStart, clipStart + startRamp * BLUR_REACH, cross, blurRadius)
        blur.start.strength = startAlpha(parent)
        blur.end.set(clipEnd, clipEnd, clipEnd - endRamp * BLUR_REACH, cross, blurRadius)
        blur.end.strength = endAlpha(parent, clipEnd)
        blur.draw(canvas, parent.width, parent.height, drawChildren)
    }

    override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        if (parent.childCount == 0) return
        val clipStart = clipStart(parent)
        val clipEnd = clipEnd(parent)
        draw(canvas, parent, startEdge, clipStart, clipStart + startRamp, startAlpha(parent))
        draw(canvas, parent, endEdge, clipEnd - endRamp, clipEnd, endAlpha(parent, clipEnd))
    }

    private fun clipStart(parent: RecyclerView): Float =
        if (parent.clipToPadding) (if (horizontal) parent.paddingLeft else parent.paddingTop).toFloat() else 0f

    private fun clipEnd(parent: RecyclerView): Float {
        val size = if (horizontal) parent.width else parent.height
        val padEnd = if (horizontal) parent.paddingRight else parent.paddingBottom
        return (size - if (parent.clipToPadding) padEnd else 0).toFloat()
    }

    private fun startAlpha(parent: RecyclerView): Float {
        val padStart = (if (horizontal) parent.paddingLeft else parent.paddingTop).toFloat()
        val first = parent.layoutManager?.findViewByPosition(0)
        return if (first == null) 1f else underlapAlpha(padStart, axisStart(first), startRamp)
    }

    private fun endAlpha(parent: RecyclerView, clipEnd: Float): Float {
        if (horizontal) {
            val last = parent.adapter?.let { parent.layoutManager?.findViewByPosition(it.itemCount - 1) }
            return if (last == null) 1f else underlapAlpha(axisEnd(last), clipEnd, endRamp)
        }
        var alpha = 0f
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i)
            alpha = maxOf(alpha, straddleAlpha(axisStart(child), axisEnd(child), clipEnd, endRamp))
        }
        return alpha
    }

    private fun draw(canvas: Canvas, parent: RecyclerView, edge: ScrollEdge, from: Float, to: Float, alpha: Float) {
        if (horizontal) {
            edge.drawRamp(canvas, from, 0f, to, parent.height.toFloat(), alpha)
        } else {
            edge.drawRamp(canvas, 0f, from, parent.width.toFloat(), to, alpha)
        }
    }

    private fun axisStart(child: View): Float = if (horizontal) child.left + child.translationX else child.top + child.translationY

    private fun axisEnd(child: View): Float = if (horizontal) child.right + child.translationX else child.bottom + child.translationY

    private companion object {
        const val BLUR_REACH = 2f
        val EDGE_STOPS = floatArrayOf(0f, 0.4f, 0.75f, 1f)
        val EDGE_ALPHAS = floatArrayOf(1f, 0.8f, 0.5f, 0f)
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
