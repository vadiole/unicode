package vadiole.unicode.ui.keyboard

import android.content.Context
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import androidx.annotation.ColorInt
import androidx.annotation.RequiresApi
import vadiole.unicode.R
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.hairline
import kotlin.math.roundToInt

internal interface HeaderBackdrop {
    fun setColor(@ColorInt surface: Int)
    fun setPlates(opaqueEnd: Float, leadingEnd: Float, trailingStart: Float)
    fun draw(canvas: Canvas, width: Int, height: Int, frost: Float, drawChildren: (Canvas) -> Unit)
    fun release()
}

@RequiresApi(31)
internal class FrostedHeader(context: Context, private val bandHeight: Int) : HeaderBackdrop {
    private val blurRadius = minOf(FROST_RADIUS.dp(context).toFloat(), MAX_BLUR_PX)
    private val feather = PLATE_FEATHER.dp(context).toFloat()
    private val dividerHeight = hairline(context).toFloat()
    private val gridNode = RenderNode("frostedGrid")
    private val blurNode = RenderNode("frostedBlur")
    private var blurWidth = 0
    private val surfacePaint = Paint()
    private val dividerPaint = Paint().apply { color = context.getColor(R.color.windowDivider) }
    private val dividerAlpha = dividerPaint.alpha
    private val platePaint = Paint()
    private val leadingFeatherPaint = Paint()
    private val trailingFeatherPaint = Paint()
    private val leadingRamp = LinearGradient(0f, 0f, 1f, 0f, OPAQUE, CLEAR, Shader.TileMode.CLAMP)
    private val trailingRamp = LinearGradient(0f, 0f, 1f, 0f, CLEAR, OPAQUE, Shader.TileMode.CLAMP)
    private var surface = 0
    private var opaqueEnd = Float.NaN
    private var leadingEnd = 0f
    private var trailingStart = 0f
    private var platesValid = false

    override fun setColor(surface: Int) {
        if (this.surface == surface) return
        this.surface = surface
        surfacePaint.color = surface
        platesValid = false
    }

    override fun setPlates(opaqueEnd: Float, leadingEnd: Float, trailingStart: Float) {
        this.leadingEnd = leadingEnd
        this.trailingStart = trailingStart
        if (opaqueEnd == this.opaqueEnd) return
        this.opaqueEnd = opaqueEnd
        platesValid = false
    }

    override fun draw(canvas: Canvas, width: Int, height: Int, frost: Float, drawChildren: (Canvas) -> Unit) {
        gridNode.setPosition(0, 0, width, height)
        drawChildren(gridNode.beginRecording(width, height))
        gridNode.endRecording()
        canvas.drawRenderNode(gridNode)
        if (blurWidth != width) recordBlur(width)
        if (!platesValid) buildPlates()

        val band = bandHeight.toFloat()
        val right = width.toFloat()
        val save = canvas.save()
        canvas.clipRect(0f, 0f, right, band)
        surfacePaint.alpha = 255
        canvas.drawRect(0f, 0f, right, band, surfacePaint)
        blurNode.alpha = frost
        canvas.drawRenderNode(blurNode)
        surfacePaint.alpha = (FROST_TINT * frost * 255f).roundToInt()
        canvas.drawRect(0f, 0f, right, band, surfacePaint)
        val plateAlpha = (frost * 255f).roundToInt()
        platePaint.alpha = plateAlpha
        val hasTrailing = trailingStart < right
        if (hasTrailing && platesMerge(leadingEnd, trailingStart, feather)) {
            canvas.drawRect(0f, 0f, right, band, platePaint)
        } else {
            canvas.drawRect(0f, 0f, leadingEnd, band, platePaint)
            drawFeather(canvas, leadingEnd, band, leadingFeatherPaint, plateAlpha)
            if (hasTrailing) {
                canvas.drawRect(trailingStart, 0f, right, band, platePaint)
                drawFeather(canvas, trailingStart - feather, band, trailingFeatherPaint, plateAlpha)
            }
        }
        canvas.restoreToCount(save)

        dividerPaint.alpha = (dividerAlpha * frost).roundToInt()
        canvas.drawRect(0f, band - dividerHeight / 2f, right, band + dividerHeight / 2f, dividerPaint)
    }

    private fun recordBlur(width: Int) {
        blurWidth = width
        blurNode.setPosition(0, 0, width, bandHeight)
        blurNode.setRenderEffect(RenderEffect.createBlurEffect(blurRadius, blurRadius, Shader.TileMode.DECAL))
        blurNode.beginRecording().drawRenderNode(gridNode)
        blurNode.endRecording()
    }

    private fun drawFeather(canvas: Canvas, left: Float, band: Float, paint: Paint, alpha: Int) {
        paint.alpha = alpha
        val save = canvas.save()
        canvas.translate(left, 0f)
        canvas.scale(feather, 1f)
        canvas.drawRect(0f, 0f, 1f, band, paint)
        canvas.restoreToCount(save)
    }

    private fun buildPlates() {
        platesValid = true
        val band = bandHeight.toFloat()
        val rgb = surface and 0xFFFFFF
        val colors = IntArray(PROFILE_ALPHAS.size) { rgb or ((PROFILE_ALPHAS[it] * 255f).roundToInt() shl 24) }
        val vertical = LinearGradient(0f, 0f, 0f, band, colors, bandProfile(opaqueEnd, band), Shader.TileMode.CLAMP)
        platePaint.shader = vertical
        leadingFeatherPaint.shader = ComposeShader(vertical, leadingRamp, BlendMode.DST_IN)
        trailingFeatherPaint.shader = ComposeShader(vertical, trailingRamp, BlendMode.DST_IN)
    }

    override fun release() {
        gridNode.discardDisplayList()
        blurNode.discardDisplayList()
        blurWidth = 0
    }

    private companion object {
        const val FROST_RADIUS = 8
        const val MAX_BLUR_PX = 60f
        const val FROST_TINT = 0.55f
        const val PLATE_FEATHER = 24
        const val OPAQUE = 0xFF000000.toInt()
        const val CLEAR = 0
    }
}

internal val PROFILE_ALPHAS = floatArrayOf(1f) + GridFade.RAMP_ALPHAS

internal fun bandProfile(opaqueEnd: Float, band: Float): FloatArray {
    val end = if (band <= 0f) 1f else (opaqueEnd / band).coerceIn(0f, 1f)
    val stops = GridFade.RAMP_STOPS
    return FloatArray(stops.size + 1) { if (it == 0) 0f else end + stops[it - 1] * (1f - end) }
}

internal fun platesMerge(leadingEnd: Float, trailingStart: Float, feather: Float): Boolean = leadingEnd + feather > trailingStart - feather
