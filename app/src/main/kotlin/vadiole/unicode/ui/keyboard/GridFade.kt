package vadiole.unicode.ui.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import androidx.annotation.ColorInt
import androidx.recyclerview.widget.RecyclerView
import vadiole.unicode.ui.common.ScrollEdge
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.straddleAlpha
import kotlin.math.ceil

internal class GridFade(context: Context, private val bandHeight: Int) {
    private val top = ScrollEdge(TOP_STOPS, TOP_ALPHAS)
    private val bottom = ScrollEdge(BOTTOM_STOPS, BOTTOM_ALPHAS)
    private val minOpaque = MIN_OPAQUE.dp(context).toFloat()
    private val maxOpaque = (bandHeight - HEADER_GAP.dp(context)).toFloat()
    private val bottomRamp = BOTTOM_RAMP.dp(context).toFloat()
    private val topRamp = TOP_RAMP.dp(context).toFloat()
    private val debugPaint = Paint().apply { color = DEBUG_COLOR }

    var opaqueEnd = maxOpaque
        private set

    fun setColor(@ColorInt color: Int) {
        top.setColor(color)
        bottom.setColor(color)
    }

    fun setContentBottom(contentBottom: Float): Boolean {
        val end = opaqueEnd(contentBottom, minOpaque, maxOpaque)
        if (end == opaqueEnd) return false
        opaqueEnd = end
        return true
    }

    fun draw(canvas: Canvas, width: Float, list: RecyclerView, bottomEdge: Float) {
        val alpha = list.alpha
        if (list.visibility != View.VISIBLE || alpha <= 0f || list.childCount == 0) return
        val first = list.getChildAt(0)
        if (first.top + first.translationY < list.paddingTop) {
            top.drawSolid(canvas, 0f, 0f, width, opaqueEnd, alpha)
            top.drawRamp(canvas, 0f, opaqueEnd, width, opaqueEnd + topRamp, alpha)
        }
        val shift = list.top + list.translationY
        bottom.drawRamp(canvas, 0f, shift + bottomEdge - bottomRamp, width, shift + bottomEdge, bottomCover(list, bottomEdge))
    }

    fun bottomCover(list: RecyclerView, bottomEdge: Float): Float {
        if (list.visibility != View.VISIBLE || list.alpha <= 0f) return 0f
        for (index in list.childCount - 1 downTo 0) {
            val child = list.getChildAt(index)
            val childTop = child.top + child.translationY
            if (childTop >= bottomEdge) continue
            return straddleAlpha(childTop, child.bottom + child.translationY, bottomEdge, bottomRamp) * list.alpha
        }
        return 0f
    }

    fun drawDebug(canvas: Canvas, width: Float) {
        canvas.drawRect(0f, opaqueEnd - 1f, width, opaqueEnd + 1f, debugPaint)
        canvas.drawRect(0f, bandHeight - 1f, width, bandHeight + 1f, debugPaint)
    }

    companion object {
        const val MIN_OPAQUE = 28
        const val HEADER_GAP = 4
        const val BOTTOM_RAMP = 6
        const val TOP_RAMP = 10
        private const val DEBUG_COLOR = 0x80FF0080.toInt()
        val TOP_STOPS = floatArrayOf(0f, 0.5f, 1f)
        val TOP_ALPHAS = floatArrayOf(1f, 0.35f, 0f)
        val BOTTOM_STOPS = floatArrayOf(0f, 0.4f, 0.75f, 1f)
        val BOTTOM_ALPHAS = floatArrayOf(0f, 0.15f, 0.5f, 1f)

        fun opaqueEnd(contentBottom: Float, min: Float, max: Float): Float = ceil(contentBottom).coerceIn(min, maxOf(min, max))
    }
}
