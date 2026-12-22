package vadiole.unicode.ui.common

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import androidx.annotation.ColorInt
import androidx.annotation.RequiresApi
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos

@RequiresApi(33)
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
        start.draw(canvas, width, height)
        end.draw(canvas, width, height)
    }
}

@RequiresApi(33)
class EdgeBand internal constructor(private val horizontal: Boolean, private val content: RenderNode) {
    private val clip = RenderNode("edgeClip").apply { setClipToBounds(true) }
    private val blur = RenderNode("edgeBlur")
    private val shift = RenderNode("edgeShift")
    private val surfacePaint = Paint()
    private var position = 0f
    private var reach = 0f
    private var cross = 0
    private var sigma = 0f
    private var isRecorded = false
    private var isDarkSurface = false
    var strength = 0f

    val isShown: Boolean
        get() = strength > 0f && sigma >= MIN_SIGMA && reach != 0f && cross > 0

    fun setColor(@ColorInt color: Int) {
        if (surfacePaint.color == color) return
        surfacePaint.color = color
        isDarkSurface = Color.luminance(color) < 0.5f
        isRecorded = false
    }

    fun set(edge: Float, reach: Float, cross: Int, sigma: Float) {
        position = if (reach < 0f) edge + reach else edge
        if (reach == this.reach && cross == this.cross && sigma == this.sigma) return
        this.reach = reach
        this.cross = cross
        this.sigma = sigma
        isRecorded = false
    }

    internal fun draw(canvas: Canvas, contentWidth: Int, contentHeight: Int) {
        if (!isShown) return
        shift.setPosition(0, 0, contentWidth, contentHeight)
        if (!isRecorded || !clip.hasDisplayList() || !blur.hasDisplayList() || !shift.hasDisplayList()) record()
        if (horizontal) {
            clip.translationX = position
            shift.translationX = -position
        } else {
            clip.translationY = position
            shift.translationY = -position
        }
        blur.alpha = strength
        canvas.drawRenderNode(clip)
    }

    private fun record() {
        isRecorded = true
        val length = abs(reach)
        val size = ceil(length).toInt()
        val width = if (horizontal) size else cross
        val height = if (horizontal) cross else size
        clip.setPosition(0, 0, width, height)
        blur.setPosition(0, 0, width, height)
        blur.setRenderEffect(if (reach > 0f) effect(width, height, length, 0f) else effect(width, height, 0f, length))
        shift.beginRecording().drawRenderNode(content)
        shift.endRecording()
        val canvas = blur.beginRecording(width, height)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), surfacePaint)
        canvas.drawRenderNode(shift)
        blur.endRecording()
        clip.beginRecording(width, height).drawRenderNode(blur)
        clip.endRecording()
    }

    private fun effect(width: Int, height: Int, sharpAt: Float, finalAt: Float): RenderEffect {
        val shader = ProgressiveShader.shader
        shader.setFloatUniform("crop", 0f, 0f, width.toFloat(), height.toFloat())
        shader.setFloatUniform("ramp", sharpAt, finalAt)
        shader.setFloatUniform("axis", if (horizontal) 1f else 0f, if (horizontal) 0f else 1f)
        shader.setFloatUniform("finalSigma", minOf(sigma, MAX_SIGMA))
        shader.setFloatUniform("linearLight", if (isDarkSurface) 1f else 0f)
        shader.setFloatUniform("direction", 1f, 0f)
        val across = RenderEffect.createRuntimeShaderEffect(shader, "content")
        shader.setFloatUniform("direction", 0f, 1f)
        val along = RenderEffect.createRuntimeShaderEffect(shader, "content")
        return RenderEffect.createChainEffect(across, along)
    }

    private companion object {
        const val MIN_SIGMA = 0.5f
        const val MAX_SIGMA = 96f
    }
}

fun blurEase(t: Float): Float = 0.5f - 0.5f * cos(PI.toFloat() * t.coerceIn(0f, 1f))

@RequiresApi(33)
private object ProgressiveShader {
    val shader = RuntimeShader(PROGRESSIVE_BLUR)
}

// Separable variable-sigma Gaussian after Haze: https://github.com/chrisbanes/haze (ProgressiveBlurRenderEffect.kt); sigma rises on cubic-bezier(.37, 0, .63, 1), which is 0.5 - 0.5 cos(pi t): https://www.jhey.dev/prototypes/2026/progressive-blur-cards/
private const val PROGRESSIVE_BLUR = """
uniform shader content;
uniform float4 crop;
uniform float2 ramp;
uniform float2 axis;
uniform float2 direction;
uniform float finalSigma;
uniform float linearLight;

const float maxTaps = 48.0;

float4 sample(float2 coord) {
    float4 color = content.eval(clamp(coord, crop.xy + 0.5, crop.zw - 0.5));
    return float4(mix(color.rgb, color.rgb * color.rgb, linearLight), color.a);
}

float sigmaAt(float2 coord) {
    float t = clamp((dot(coord, axis) - ramp.x) / (ramp.y - ramp.x), 0.0, 1.0);
    return finalSigma * (0.5 - 0.5 * cos(3.14159265 * t));
}

float tapWeight(float2 coord, float x) {
    float s = max(sigmaAt(coord), 0.5);
    return exp(-0.5 * x * x / (s * s)) / s;
}

half4 main(float2 coord) {
    float sigma = sigmaAt(coord);
    float span = 2.0 * finalSigma;
    float widest = max(sigma, max(sigmaAt(coord - direction * span), sigmaAt(coord + direction * span)));
    if (widest < 0.05) return content.eval(coord);
    float4 source = sample(coord);
    float reach = ceil(2.0 * max(widest, 0.5));
    float taps = min(ceil(reach * 0.5), maxTaps);
    float stride = reach / taps;
    float centerWeight = 1.0 / max(sigma, 0.5);
    float4 result = source * centerWeight;
    float weightSum = centerWeight;
    for (float i = 1.0; i <= maxTaps; i += 1.0) {
        if (i > taps) break;
        float x = (i - 1.0) * stride + 0.5 * (stride + 1.0);
        float2 offset = direction * x;
        float before = stride * tapWeight(coord - offset, x);
        float after = stride * tapWeight(coord + offset, x);
        result += before * sample(coord - offset) + after * sample(coord + offset);
        weightSum += before + after;
    }
    float4 blurred = mix(source, result / weightSum, min(widest * 2.0, 1.0));
    return half4(mix(blurred.rgb, sqrt(blurred.rgb), linearLight), blurred.a);
}
"""
