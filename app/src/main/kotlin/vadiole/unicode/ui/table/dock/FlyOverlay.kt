package vadiole.unicode.ui.table.dock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import vadiole.unicode.R
import vadiole.unicode.data.font.CharFace
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.dp
import kotlin.math.hypot

internal const val FLY_LANDING = 0.98f

internal fun landingFade(progress: Float, fadeOutFrom: Float): Float {
    if (fadeOutFrom >= 1f) return 1f
    return 1f - ((progress - fadeOutFrom) / (FLY_LANDING - fadeOutFrom)).coerceIn(0f, 1f)
}

class FlyOverlay(
    context: Context,
    private val delegate: Delegate,
    private val endGlyphSize: Float,
    private val fadeOutFrom: Float,
    letterSpacing: Float = 0f,
) : View(context) {
    interface Delegate {
        fun getSlotCenter(slotLeft: Float, slotRight: Float, out: FloatArray)
        fun onLanded(end: Int, key: String)
    }

    private val launch = 96f.dp(context)
    private val referenceDistance = 400f.dp(context)
    private val charColor = context.getColor(R.color.windowTextPrimary)
    private val abbreviationColor = context.getColor(R.color.characterAbbreviation)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        this.letterSpacing = letterSpacing
        isSubpixelText = true
    }
    private val active = ArrayList<Flyer>()
    private val pool = ArrayList<Flyer>()
    private val target = FloatArray(2)
    private val tmpLocation = IntArray(2)

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun launch(
        label: String,
        isAbbreviation: Boolean,
        face: CharFace,
        source: View,
        centerX: Float,
        centerY: Float,
        glyphSize: Float,
        slotLeft: Float,
        slotRight: Float,
        end: Int,
        key: String,
    ) {
        getLocationInWindow(tmpLocation)
        val originX = tmpLocation[0]
        val originY = tmpLocation[1]
        source.getLocationInWindow(tmpLocation)
        val flyer = if (pool.isEmpty()) Flyer() else pool.removeAt(pool.lastIndex)
        flyer.label = face.textOf(label)
        flyer.face = face
        flyer.isAbbreviation = isAbbreviation
        flyer.key = key
        flyer.dismissAlpha = 1f
        flyer.dismissing = false
        flyer.startX = tmpLocation[0] - originX + centerX * source.scaleX
        flyer.startY = tmpLocation[1] - originY + centerY * source.scaleY
        flyer.textSize = if (isAbbreviation) glyphSize * 0.5f else glyphSize
        flyer.endScale = endGlyphSize / glyphSize
        flyer.slotLeft = slotLeft
        flyer.slotRight = slotRight
        flyer.end = end
        delegate.getSlotCenter(slotLeft, slotRight, target)
        val x0 = flyer.startX
        val x2 = target[0] - originX
        val away = if (x2 < x0) -launch else launch
        flyer.away = if (isInside(x0, x0 + away, x2, flyer.textSize / 2f)) away else -away
        val distance = hypot(x2 - x0, target[1] - originY - flyer.startY)
        flyer.start(stiffness = (BASE_STIFFNESS * referenceDistance / distance.coerceAtLeast(1f)).coerceIn(MIN_STIFFNESS, MAX_STIFFNESS))
        active.add(flyer)
        invalidate()
    }

    fun dismiss(predicate: (key: String) -> Boolean): Boolean {
        var dismissed = false
        for (i in active.indices.reversed()) {
            val flyer = active[i]
            if (flyer.dismissing || !predicate(flyer.key)) continue
            flyer.dismiss()
            dismissed = true
        }
        return dismissed
    }

    fun cancelAll() {
        for (i in active.indices.reversed()) release(active[i])
        invalidate()
    }

    private fun release(flyer: Flyer) {
        flyer.stop()
        if (active.remove(flyer)) pool.add(flyer)
    }

    override fun onDraw(canvas: Canvas) {
        if (active.isEmpty()) return
        getLocationInWindow(tmpLocation)
        for (i in active.indices) {
            val flyer = active[i]
            delegate.getSlotCenter(flyer.slotLeft, flyer.slotRight, target)
            val p = flyer.progress.value
            val x0 = flyer.startX
            val y0 = flyer.startY
            val x2 = target[0] - tmpLocation[0]
            val y2 = target[1] - tmpLocation[1]
            val x1 = x0 + flyer.away
            val y1 = y0 - launch
            val q = 1f - p
            val x = q * q * x0 + 2f * q * p * x1 + p * p * x2
            val y = q * q * y0 + 2f * q * p * y1 + p * p * y2
            val scale = 1f + (flyer.endScale - 1f) * p.coerceIn(0f, 1f)
            paint.typeface = null
            paint.textSize = flyer.textSize
            paint.color = if (flyer.isAbbreviation) abbreviationColor else charColor
            paint.alpha = (255 * landingFade(p, fadeOutFrom) * flyer.dismissAlpha).toInt()
            if (paint.alpha == 0) continue
            val baseline = -(paint.ascent() + paint.descent()) / 2f
            paint.typeface = flyer.face.typeface
            val count = canvas.save()
            canvas.translate(x, y)
            canvas.scale(scale, scale)
            canvas.drawText(flyer.label, 0f, baseline, paint)
            canvas.restoreToCount(count)
        }
    }

    private fun isInside(x0: Float, x1: Float, x2: Float, halfSize: Float): Boolean {
        val denominator = x0 - 2f * x1 + x2
        val t = if (denominator == 0f) 0f else ((x0 - x1) / denominator).coerceIn(0f, 1f)
        val q = 1f - t
        val extreme = q * q * x0 + 2f * q * t * x1 + t * t * x2
        return extreme - halfSize >= 0f && extreme + halfSize <= width
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cancelAll()
    }

    private inner class Flyer {
        var label = ""
        var face = CharFace.System
        var isAbbreviation = false
        var key = ""
        var startX = 0f
        var startY = 0f
        var textSize = 0f
        var endScale = 1f
        var slotLeft = 0f
        var slotRight = 0f
        var end = 0
        var away = 0f
        var dismissAlpha = 1f
        var dismissing = false
        val progress = SpringAnimator(
            stiffness = BASE_STIFFNESS,
            dampingRatio = 0.85f,
            minVisibleChange = 0.001f,
            onUpdate = { if (it >= FLY_LANDING) land() else invalidate() },
        )
        private val fade = SpringAnimator(
            stiffness = DISMISS_STIFFNESS,
            minVisibleChange = 0.004f,
            onUpdate = {
                dismissAlpha = it
                invalidate()
            },
            onEnd = { canceled ->
                if (!canceled) {
                    release(this)
                    invalidate()
                }
            },
        )

        fun start(stiffness: Float) {
            progress.stiffness = stiffness
            progress.value = 0f
            progress.animateTo(1f)
        }

        fun dismiss() {
            dismissing = true
            progress.cancel()
            fade.value = dismissAlpha
            fade.animateTo(0f)
        }

        fun stop() {
            progress.cancel()
            fade.cancel()
        }

        private fun land() {
            release(this)
            invalidate()
            delegate.onLanded(end, key)
        }
    }

    private companion object {
        const val BASE_STIFFNESS = 140f
        const val MIN_STIFFNESS = 70f
        const val MAX_STIFFNESS = 350f
        const val DISMISS_STIFFNESS = 1500f
    }
}
