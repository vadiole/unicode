package vadiole.unicode.ui.common

import android.graphics.Path
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.pow

/**
 * [Source](https://github.com/vadiole/squircle/blob/master/SquircleDrawable.kt)
 */
fun Path.addSquircle(rect: RectF, radius: Float, smoothing: Float = 0.6f) {
    addSquircle(rect.left, rect.top, rect.right, rect.bottom, radius, radius, radius, radius, smoothing)
}

fun Path.addSquircle(rect: RectF, radii: FloatArray, smoothing: Float = 0.6f) {
    require(radii.size == 4 || radii.size == 8) { "radii must have 4 or 8 values" }
    val step = radii.size / 4
    addSquircle(rect.left, rect.top, rect.right, rect.bottom, radii[0], radii[step], radii[2 * step], radii[3 * step], smoothing)
}

private fun Path.addSquircle(
    left: Float, top: Float, right: Float, bottom: Float,
    topLeft: Float, topRight: Float, bottomRight: Float, bottomLeft: Float,
    smoothing: Float,
) {
    require(smoothing in 0f..1f) { "smoothing must be from 0 to 1" }
    val width = right - left
    val height = bottom - top
    if (width <= 0f || height <= 0f) return
    val tl = topLeft.coerceIn(0f, MAX_RADIUS)
    val tr = topRight.coerceIn(0f, MAX_RADIUS)
    val br = bottomRight.coerceIn(0f, MAX_RADIUS)
    val bl = bottomLeft.coerceIn(0f, MAX_RADIUS)
    val scale = minOf(minOf(1f, fit(width, tl + tr), fit(height, tr + br)), fit(width, br + bl), fit(height, bl + tl))
    val r0 = tl * scale
    val r1 = tr * scale
    val r2 = br * scale
    val r3 = bl * scale
    corner(0, left, top, r0, share(height, r0, r3), share(width, r0, r1), smoothing)
    corner(1, right, top, r1, share(width, r1, r0), share(height, r1, r2), smoothing)
    corner(2, right, bottom, r2, share(height, r2, r1), share(width, r2, r3), smoothing)
    corner(3, left, bottom, r3, share(width, r3, r2), share(height, r3, r0), smoothing)
    close()
}

private val MAX_RADIUS = 2f.pow(125)
private val IN_X = floatArrayOf(0f, 1f, 0f, -1f)
private val IN_Y = floatArrayOf(-1f, 0f, 1f, 0f)

private fun Path.corner(index: Int, cornerX: Float, cornerY: Float, radius: Float, startBudget: Float, endBudget: Float, smoothing: Float) {
    val ix = IN_X[index]
    val iy = IN_Y[index]
    val r = minOf(radius, startBudget, endBudget)
    if (r <= 0f) return if (index == 0) moveTo(cornerX, cornerY) else lineTo(cornerX, cornerY)
    val s1 = min(smoothing, startBudget / r - 1f)
    val s2 = min(smoothing, endBudget / r - 1f)
    val t1 = tanEighthPi(s1)
    val t2 = if (s2 == s1) t1 else tanEighthPi(s2)
    val sin = 2f * t1 / (1f + t1 * t1)
    val b1 = r * (s1 + t1)
    val a1 = b1 * (2f / 3f)
    val c = r * (s1 + sin)
    val d = r * t1 * sin
    val b2 = r * (s2 + t2)
    val a2 = b2 * (2f / 3f)
    val startX = cornerX - (r + r * s1) * ix
    val startY = cornerY - (r + r * s1) * iy
    val endX = cornerX - (r + r * s2) * iy
    val endY = cornerY + (r + r * s2) * ix
    if (index == 0) moveTo(startX, startY) else lineTo(startX, startY)
    if (s1 > 0f) cubicTo(startX + a1 * ix, startY + a1 * iy, startX + b1 * ix, startY + b1 * iy, startX + c * ix - d * iy, startY + c * iy + d * ix)
    if (s1 + s2 < 2f) {
        val centerX = cornerX - r * ix - r * iy
        val centerY = cornerY - r * iy + r * ix
        arcTo(centerX - r, centerY - r, centerX + r, centerY + r, 180f + 90f * index + 45f * s1, 90f - 45f * (s1 + s2), false)
    }
    if (s2 > 0f) cubicTo(endX + b2 * iy, endY - b2 * ix, endX + a2 * iy, endY - a2 * ix, endX, endY)
}

// faster tan(s * PI / 8): Taylor series up to x^9, https://en.wikipedia.org/wiki/Taylor_series#Trigonometric_functions
private fun tanEighthPi(s: Float): Float {
    val x = (PI / 8).toFloat() * s
    val x2 = x * x
    return x * (1f + x2 * (1f / 3f + x2 * (2f / 15f + x2 * (17f / 315f + x2 * (62f / 2835f)))))
}

private fun fit(side: Float, sum: Float) = if (sum > 0f) side / sum else 1f

private fun share(side: Float, radius: Float, other: Float) = if (radius > 0f) side * radius / (radius + other) else 0f
