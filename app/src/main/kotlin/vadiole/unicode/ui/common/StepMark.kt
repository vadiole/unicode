package vadiole.unicode.ui.common

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.animation.DecelerateInterpolator
import androidx.core.graphics.ColorUtils
import vadiole.unicode.R

class StepMark(context: Context, private val digit: String?, private val size: Int = 24.dp(context)) : Drawable() {
    enum class State { Locked, Current, Done }

    private val ringWidth = 1.5f.dp(context)
    private val ringColor = context.getColor(R.color.windowTextSecondary)
    private val fillColor = context.getColor(R.color.primaryControl)
    private val onFillColor = context.getColor(R.color.layer1)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ringWidth
        color = ringColor
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
    private val digitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = fontSemibold
        textSize = DIGIT_SIZE * size / BOX
        textAlign = Paint.Align.CENTER
    }
    private val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = CHECK_WIDTH * size / BOX
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = onFillColor
    }
    private val checkPath = Path()
    private val checkSegment = Path()
    private val checkMeasure = PathMeasure()
    private var checkLength = 0f
    private var layerAlpha = 255
    private var fillAnimator: ValueAnimator? = null
    private var checkSpring: SpringAnimator? = null
    private var scaleSpring: SpringAnimator? = null

    var onFillUpdate: ((Float) -> Unit)? = null

    private var state = State.Locked

    var fill = 0f
        private set(value) {
            if (field == value) return
            field = value
            onFillUpdate?.invoke(value)
            invalidateSelf()
        }

    private var check = 0f
        set(value) {
            if (field == value) return
            field = value
            invalidateSelf()
        }

    private var scale = 1f
        set(value) {
            if (field == value) return
            field = value
            invalidateSelf()
        }

    fun setState(state: State, animate: Boolean) {
        val previous = this.state
        this.state = state
        val fillTarget = if (state == State.Locked) 0f else 1f
        val checkTarget = if (state == State.Done) 1f else 0f
        if (!animate || !animatorsEnabled) {
            stop()
            fill = fillTarget
            check = checkTarget
            return
        }
        if (fill != fillTarget) animateFill(fillTarget)
        if (check != checkTarget || checkSpring?.isRunning == true) animateCheck(checkTarget)
        if (state == State.Done && previous != State.Done) pop()
    }

    private fun animateFill(target: Float) {
        fillAnimator?.cancel()
        fillAnimator = ValueAnimator.ofFloat(fill, target).apply {
            duration = FILL_DURATION
            interpolator = DecelerateInterpolator()
            addUpdateListener { fill = it.animatedValue as Float }
            start()
        }
    }

    private fun animateCheck(target: Float) {
        val spring = checkSpring ?: SpringAnimator(CHECK_STIFFNESS, minVisibleChange = SwapIcon.MIN_VISIBLE_CHANGE, onUpdate = { check = it })
            .also { checkSpring = it }
        spring.min = 0f
        spring.max = 1f
        if (!spring.isRunning) spring.value = check
        spring.animateTo(target)
    }

    private fun pop() {
        val spring = scaleSpring ?: SpringAnimator(
            SwapIcon.POP_STIFFNESS, SwapIcon.POP_DAMPING, minVisibleChange = SwapIcon.MIN_VISIBLE_CHANGE, onUpdate = { scale = it },
        ).also { scaleSpring = it }
        SwapIcon.impulse(spring, scale, SwapIcon.POP_VELOCITY, 1f)
    }

    fun stop() {
        fillAnimator?.cancel()
        fillAnimator = null
        checkSpring?.cancel()
        scaleSpring?.cancel()
        scale = 1f
    }

    override fun onBoundsChange(bounds: Rect) {
        val unit = bounds.width() / BOX
        checkPath.rewind()
        checkPath.moveTo(bounds.left + 7f * unit, bounds.top + 12.5f * unit)
        checkPath.lineTo(bounds.left + 10.5f * unit, bounds.top + 16f * unit)
        checkPath.lineTo(bounds.left + 17f * unit, bounds.top + 8.5f * unit)
        checkMeasure.setPath(checkPath, false)
        checkLength = checkMeasure.length
    }

    override fun draw(canvas: Canvas) {
        if (layerAlpha == 0) return
        val bounds = bounds
        val cx = bounds.exactCenterX()
        val cy = bounds.exactCenterY()
        val radius = bounds.width() / 2f
        val count = canvas.save()
        if (scale != 1f) canvas.scale(scale, scale, cx, cy)
        if (fill < 1f) {
            ringPaint.alpha = layerAlpha
            canvas.drawCircle(cx, cy, radius - ringWidth / 2f, ringPaint)
        }
        if (fill > 0f) {
            fillPaint.alpha = (layerAlpha * fill).toInt()
            canvas.drawCircle(cx, cy, radius, fillPaint)
        }
        val digitAlpha = 1f - (check * 2f).coerceAtMost(1f)
        if (digit != null && digitAlpha > 0f) {
            digitPaint.color = ColorUtils.blendARGB(ringColor, onFillColor, fill)
            digitPaint.alpha = (layerAlpha * digitAlpha).toInt()
            canvas.drawText(digit, cx, cy - (digitPaint.descent() + digitPaint.ascent()) / 2f, digitPaint)
        }
        if (check > 0f) {
            checkSegment.rewind()
            checkMeasure.getSegment(0f, checkLength * check, checkSegment, true)
            checkPaint.alpha = layerAlpha
            canvas.drawPath(checkSegment, checkPaint)
        }
        canvas.restoreToCount(count)
    }

    override fun getIntrinsicWidth(): Int = size

    override fun getIntrinsicHeight(): Int = size

    override fun setAlpha(alpha: Int) {
        if (layerAlpha == alpha) return
        layerAlpha = alpha
        invalidateSelf()
    }

    override fun getAlpha(): Int = layerAlpha

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val BOX = 24f
        const val DIGIT_SIZE = 13f
        const val CHECK_WIDTH = 2f
        const val FILL_DURATION = 200L
        const val CHECK_STIFFNESS = 500f
    }
}
