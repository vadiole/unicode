package vadiole.unicode.ui.common

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.ColorInt
import androidx.annotation.RequiresApi
import kotlin.math.abs
import kotlin.math.ceil

@RequiresApi(31)
class EdgeBlur(horizontal: Boolean = false, progressive: Boolean = true) {
    private val content = RenderNode("edgeContent")
    val start = EdgeBand(horizontal, progressive, content)
    val end = EdgeBand(horizontal, progressive, content)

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

@RequiresApi(31)
class EdgeBand internal constructor(
    private val horizontal: Boolean,
    private val progressive: Boolean,
    private val content: RenderNode,
) {
    private val clip = RenderNode("edgeClip").apply { setClipToBounds(true) }
    private val blur = RenderNode("edgeBlur")
    private val shift = RenderNode("edgeShift")
    private val surfacePaint = Paint()
    private var position = 0f
    private var reach = 0f
    private var ramp = 0f
    private var cross = 0
    private var radius = 0f
    private var isRecorded = false
    private var isDarkSurface = false
    var strength = 0f

    val isShown: Boolean
        get() = strength > 0f && radius >= MIN_RADIUS && reach != 0f && cross > 0

    fun setColor(@ColorInt color: Int) {
        if (surfacePaint.color == color) return
        surfacePaint.color = color
        isDarkSurface = Color.luminance(color) < 0.5f
        isRecorded = false
    }

    fun set(edge: Float, reach: Float, cross: Int, radius: Float, ramp: Float = abs(reach)) {
        position = if (reach < 0f) edge + reach else edge
        if (reach == this.reach && ramp == this.ramp && cross == this.cross && radius == this.radius) return
        this.reach = reach
        this.ramp = ramp
        this.cross = cross
        this.radius = radius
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
        blur.setRenderEffect(if (reach > 0f) effect(width, height, length, length - ramp) else effect(width, height, 0f, ramp))
        shift.beginRecording().drawRenderNode(content)
        shift.endRecording()
        val canvas = blur.beginRecording(width, height)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), surfacePaint)
        canvas.drawRenderNode(shift)
        blur.endRecording()
        clip.beginRecording(width, height).drawRenderNode(blur)
        clip.endRecording()
    }

    private fun effect(width: Int, height: Int, rampStart: Float, rampEnd: Float): RenderEffect {
        if (progressive && Build.VERSION.SDK_INT >= 33) return progressiveEffect(width, height, rampStart, rampEnd)
        val platformRadius = if (progressive) radius * PLATFORM_RADIUS_SCALE else radius
        val blurred = RenderEffect.createBlurEffect(platformRadius, platformRadius, Shader.TileMode.CLAMP)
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
        shader.setFloatUniform("linearLight", if (isDarkSurface) 1f else 0f)
        shader.setFloatUniform("direction", 1f, 0f)
        val across = RenderEffect.createRuntimeShaderEffect(shader, "content")
        shader.setFloatUniform("direction", 0f, 1f)
        val along = RenderEffect.createRuntimeShaderEffect(shader, "content")
        return RenderEffect.createChainEffect(along, across)
    }

    private companion object {
        const val MIN_RADIUS = 1f
        const val MAX_RADIUS = 60f
        const val PLATFORM_RADIUS_SCALE = 0.65f
        val MASK_STOPS = floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f)
        val MASK_COLORS = IntArray(MASK_STOPS.size) { (easeIn(MASK_STOPS[it]) * 255f).toInt() shl 24 }
    }
}

internal fun easeIn(t: Float): Float = t * t

fun blurRadius(sigma: Float): Float = maxOf(0f, (sigma - SKIA_SIGMA_OFFSET) / SKIA_SIGMA_SCALE)

// HWUI turns a RenderEffect blur radius into a Gaussian sigma as 0.57735 * radius + 0.5: https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/libs/hwui/utils/Blur.cpp
private const val SKIA_SIGMA_SCALE = 0.57735f
private const val SKIA_SIGMA_OFFSET = 0.5f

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
uniform float linearLight;

const float maxTaps = 64.0;

float4 sample(float2 coord) {
    float4 color = content.eval(clamp(coord, crop.xy + 0.5, crop.zw - 0.5));
    return float4(mix(color.rgb, color.rgb * color.rgb, linearLight), color.a);
}

half4 main(float2 coord) {
    float t = clamp((dot(coord, axis) - ramp.x) / (ramp.y - ramp.x), 0.0, 1.0);
    float sigma = blurRadius * 0.5 * t * t;
    if (sigma < 0.01) return content.eval(coord);
    float4 source = sample(coord);
    float s = max(sigma, 0.5);
    float r = ceil(2.0 * s);
    float a = exp(-0.5 / (s * s));
    float a2 = a * a;
    float g = a;
    float q = a2 * a;
    float4 result = source;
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
    float4 blurred = mix(source, result / weightSum, min(sigma * 2.0, 1.0));
    return half4(mix(blurred.rgb, sqrt(blurred.rgb), linearLight), blurred.a);
}
"""
