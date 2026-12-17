package vadiole.unicode.ui.common

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.ColorInt
import androidx.annotation.RequiresApi
import kotlin.math.ceil
import kotlin.math.floor

@RequiresApi(31)
class EdgeBlur(horizontal: Boolean = false) {
    private val content = RenderNode("edgeContent")
    val start = EdgeBand(horizontal, content)
    val end = EdgeBand(horizontal, content)

    fun setColor(@ColorInt color: Int) {
        start.setColor(color)
        end.setColor(color)
    }

    fun draw(canvas: Canvas, width: Int, height: Int, drawContent: (Canvas) -> Unit) {
        if (!canvas.isHardwareAccelerated || (!start.isShown && !end.isShown)) {
            drawContent(canvas)
            return
        }
        content.setPosition(0, 0, width, height)
        drawContent(content.beginRecording(width, height))
        content.endRecording()
        canvas.drawRenderNode(content)
        start.draw(canvas)
        end.draw(canvas)
    }
}

@RequiresApi(31)
class EdgeBand internal constructor(private val horizontal: Boolean, private val content: RenderNode) {
    private val clip = RenderNode("edgeClip").apply { setClipToBounds(true) }
    private val blur = RenderNode("edgeBlur")
    private val surfacePaint = Paint()
    private var outer = 0f
    private var edge = 0f
    private var inner = 0f
    private var cross = 0
    private var radius = 0f
    private var isRecorded = false
    var strength = 0f

    val isShown: Boolean
        get() = strength > 0f && radius >= MIN_RADIUS && outer != inner && cross > 0

    fun setColor(@ColorInt color: Int) {
        if (surfacePaint.color == color) return
        surfacePaint.color = color
        isRecorded = false
    }

    fun set(outer: Float, edge: Float, inner: Float, cross: Int, radius: Float) {
        if (outer == this.outer && edge == this.edge && inner == this.inner && cross == this.cross && radius == this.radius) return
        this.outer = outer
        this.edge = edge
        this.inner = inner
        this.cross = cross
        this.radius = radius
        isRecorded = false
    }

    internal fun draw(canvas: Canvas) {
        if (!isShown) return
        if (!isRecorded) record()
        blur.alpha = strength
        canvas.drawRenderNode(clip)
    }

    private fun record() {
        isRecorded = true
        val from = floor(minOf(outer, inner)).toInt()
        val to = ceil(maxOf(outer, inner)).toInt()
        val left = if (horizontal) from else 0
        val top = if (horizontal) 0 else from
        val width = if (horizontal) to - from else cross
        val height = if (horizontal) cross else to - from
        clip.setPosition(left, top, left + width, top + height)
        blur.setPosition(0, 0, width, height)
        blur.setRenderEffect(effect(width, height, inner - from, edge - from))
        val canvas = blur.beginRecording(width, height)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), surfacePaint)
        canvas.translate(-left.toFloat(), -top.toFloat())
        canvas.drawRenderNode(content)
        blur.endRecording()
        clip.beginRecording(width, height).drawRenderNode(blur)
        clip.endRecording()
    }

    private fun effect(width: Int, height: Int, rampStart: Float, rampEnd: Float): RenderEffect {
        if (Build.VERSION.SDK_INT >= 33) return progressiveEffect(width, height, rampStart, rampEnd)
        val sigmaRadius = radius * PLATFORM_RADIUS_SCALE
        val blurred = RenderEffect.createBlurEffect(sigmaRadius, sigmaRadius, Shader.TileMode.CLAMP)
        val x1 = if (horizontal) rampStart else 0f
        val y1 = if (horizontal) 0f else rampStart
        val x2 = if (horizontal) rampEnd else 0f
        val y2 = if (horizontal) 0f else rampEnd
        val mask = LinearGradient(x1, y1, x2, y2, MASK_COLORS, MASK_STOPS, Shader.TileMode.CLAMP)
        return RenderEffect.createBlendModeEffect(blurred, RenderEffect.createShaderEffect(mask), BlendMode.DST_IN)
    }

    @RequiresApi(33)
    private fun progressiveEffect(width: Int, height: Int, rampStart: Float, rampEnd: Float): RenderEffect {
        val shader = ProgressiveShader.shader
        shader.setFloatUniform("crop", 0f, 0f, width.toFloat(), height.toFloat())
        shader.setFloatUniform("ramp", rampStart, rampEnd)
        shader.setFloatUniform("axis", if (horizontal) 1f else 0f, if (horizontal) 0f else 1f)
        shader.setFloatUniform("blurRadius", minOf(radius, MAX_RADIUS))
        shader.setFloatUniform("direction", 1f, 0f)
        val across = RenderEffect.createRuntimeShaderEffect(shader, "content")
        shader.setFloatUniform("direction", 0f, 1f)
        val along = RenderEffect.createRuntimeShaderEffect(shader, "content")
        return RenderEffect.createChainEffect(along, across)
    }

    private companion object {
        const val MIN_RADIUS = 1f
        const val MAX_RADIUS = 60f
        const val PLATFORM_RADIUS_SCALE = 0.75f
        val MASK_STOPS = floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f)
        val MASK_COLORS = IntArray(MASK_STOPS.size) { (easeIn(MASK_STOPS[it]) * 255f).toInt() shl 24 }    }
}

internal fun easeIn(t: Float): Float = t * t

@RequiresApi(33)
private object ProgressiveShader {
    val shader = RuntimeShader(PROGRESSIVE_BLUR)
}

// Separable variable-radius Gaussian adapted from Haze: https://github.com/chrisbanes/haze (ProgressiveBlurRenderEffect.kt)
private const val PROGRESSIVE_BLUR = """
uniform shader content;
uniform float4 crop;
uniform float2 ramp;
uniform float2 axis;
uniform float2 direction;
uniform float blurRadius;

const float maxTaps = 64.0;

float4 sample(float2 coord) {
    return content.eval(clamp(coord, crop.xy + 0.5, crop.zw - 0.5));
}

half4 main(float2 coord) {
    float t = clamp((dot(coord, axis) - ramp.x) / (ramp.y - ramp.x), 0.0, 1.0);
    float radius = blurRadius * t * t;
    float r = floor(radius + 0.5);
    float4 result = sample(coord);
    if (r < 1.0) return half4(result);
    float sigma = max(radius / 2.0, 1.0);
    float a = exp(-0.5 / (sigma * sigma));
    float a2 = a * a;
    float g = a;
    float q = a2 * a;
    float weightSum = 1.0;
    for (float i = 1.0; i < maxTaps; i += 2.0) {
        if (i >= r) break;
        float low = g;
        g *= q;
        q *= a2;
        float high = g;
        g *= q;
        q *= a2;
        float weight = low + high;
        float2 offset = direction * (i + high / weight);
        result += weight * (sample(coord - offset) + sample(coord + offset));
        weightSum += 2.0 * weight;
    }
    if (mod(r, 2.0) == 1.0) {
        float2 offset = direction * r;
        result += g * (sample(coord - offset) + sample(coord + offset));
        weightSum += 2.0 * g;
    }
    return half4(result / weightSum);
}
"""
