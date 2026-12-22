package vadiole.unicode.ui.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.annotation.ColorInt
import vadiole.unicode.ui.common.ScrollEdge
import vadiole.unicode.ui.common.blurEase
import vadiole.unicode.ui.common.dp
import kotlin.math.ceil

internal class GlassBands(context: Context, private val headerHeight: Int) {
    private val topOuter = ScrollEdge(RAMP_STOPS, OUTER_FALLING)
    private val topInner = ScrollEdge(RAMP_STOPS, FALLING)
    private val bottomInner = ScrollEdge(RAMP_STOPS, RISING)
    private val bottomOuter = ScrollEdge(RAMP_STOPS, OUTER_RISING)
    private val topTint = ScrollEdge(EASE_STOPS, EASE_FALLING)
    private val bottomTint = ScrollEdge(EASE_STOPS, EASE_RISING)
    private val minOpaque = MIN_OPAQUE.dp(context).toFloat()
    private val maxOpaque = (headerHeight - HEADER_GAP.dp(context)).toFloat()
    private val outerFade = OUTER_FADE.dp(context).toFloat()
    val innerRamp = INNER_RAMP.dp(context).toFloat()
    val topEnd = headerHeight + innerRamp
    private val debugPaint = Paint().apply { color = DEBUG_COLOR }
    private var glass = 0f
    private var flat = 0f

    var opaqueEnd = maxOpaque
        private set

    var headerSolidity = 0f

    fun setColors(@ColorInt surface: Int, @ColorInt glass: Int, @ColorInt flat: Int) {
        for (edge in arrayOf(topOuter, topInner, bottomInner, bottomOuter, topTint, bottomTint)) edge.setColor(surface)
        this.glass = Color.alpha(glass) / 255f
        this.flat = Color.alpha(flat) / 255f
    }

    fun setContentBottom(contentBottom: Float): Boolean {
        val end = opaqueEnd(contentBottom, minOpaque, maxOpaque)
        if (end == opaqueEnd) return false
        opaqueEnd = end
        return true
    }

    fun draw(canvas: Canvas, width: Float, edge: Float, bottom: Float, isBlurred: Boolean) {
        if (isBlurred) drawOverBlur(canvas, width, edge, bottom) else drawFlat(canvas, width, edge, bottom)
        topOuter.drawRamp(canvas, 0f, 0f, width, outerFade, 1f)
        bottomOuter.drawRamp(canvas, 0f, bottom - outerFade, width, bottom, 1f)
    }

    private fun drawOverBlur(canvas: Canvas, width: Float, edge: Float, bottom: Float) {
        val top = headerHeight.toFloat()
        topInner.drawSolid(canvas, 0f, 0f, width, top, headerSolidity)
        topTint.drawRamp(canvas, 0f, 0f, width, top, glass * (1f - headerSolidity))
        bottomTint.drawRamp(canvas, 0f, edge, width, bottom, glass)
    }

    private fun drawFlat(canvas: Canvas, width: Float, edge: Float, bottom: Float) {
        val header = headerLevel(flat, headerSolidity)
        topInner.drawSolid(canvas, 0f, 0f, width, opaqueEnd, header)
        topInner.drawRamp(canvas, 0f, opaqueEnd, width, topEnd, header)
        bottomInner.drawRamp(canvas, 0f, edge - innerRamp, width, edge + innerRamp, flat)
        bottomInner.drawSolid(canvas, 0f, edge + innerRamp, width, bottom, flat)
    }

    fun drawDebug(canvas: Canvas, width: Float, edge: Float) {
        for (y in floatArrayOf(opaqueEnd, headerHeight.toFloat(), edge)) canvas.drawRect(0f, y - 1f, width, y + 1f, debugPaint)
    }

    companion object {
        const val MIN_OPAQUE = 28
        const val HEADER_GAP = 4
        const val OUTER_FADE = 8
        const val INNER_RAMP = 6
        private const val DEBUG_COLOR = 0x80FF0080.toInt()
        val RAMP_STOPS = floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f)
        val RISING = FloatArray(RAMP_STOPS.size) { RAMP_STOPS[it] * RAMP_STOPS[it] }
        val FALLING = FloatArray(RAMP_STOPS.size) { (1f - RAMP_STOPS[it]) * (1f - RAMP_STOPS[it]) }
        val OUTER_RISING = FloatArray(RAMP_STOPS.size) { 1f - FALLING[it] }
        val OUTER_FALLING = FloatArray(RAMP_STOPS.size) { 1f - RISING[it] }
        val EASE_STOPS = FloatArray(9) { it / 8f }
        val EASE_RISING = FloatArray(EASE_STOPS.size) { blurEase(EASE_STOPS[it]) }
        val EASE_FALLING = EASE_RISING.reversedArray()

        fun opaqueEnd(contentBottom: Float, min: Float, max: Float): Float = ceil(contentBottom).coerceIn(min, maxOf(min, max))

        fun headerLevel(glass: Float, solidity: Float): Float = glass + (1f - glass) * solidity.coerceIn(0f, 1f)
    }
}
