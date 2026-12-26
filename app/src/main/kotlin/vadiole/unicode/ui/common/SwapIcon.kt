package vadiole.unicode.ui.common

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.drawable.Drawable

internal object SwapIcon {
    private const val IN_START = 0.2f
    private const val LENGTH = 0.5f
    private const val MIN_SCALE = 0.5f
    private const val ROTATION = 90f
    const val PROGRESS_STIFFNESS = 700f
    const val MIN_VISIBLE_CHANGE = 0.002f
    const val POP_STIFFNESS = 700f
    const val POP_DAMPING = 0.5f
    const val POP_VELOCITY = -5.8f
    const val SHAKE_STIFFNESS = 1200f
    const val SHAKE_DAMPING = 0.3f
    const val SHAKE_VELOCITY = 300f

    fun draw(canvas: Canvas, off: Drawable, on: Drawable, progress: Float, pivotX: Float, pivotY: Float, alpha: Int = 255) {
        if (progress <= 0f) {
            off.alpha = alpha
            off.draw(canvas)
            return
        }
        if (progress >= 1f) {
            on.alpha = alpha
            on.draw(canvas)
            return
        }
        drawLayer(canvas, off, (progress / LENGTH).coerceIn(0f, 1f), out = true, pivotX, pivotY, alpha)
        drawLayer(canvas, on, ((progress - IN_START) / LENGTH).coerceIn(0f, 1f), out = false, pivotX, pivotY, alpha)
    }

    fun impulse(spring: SpringAnimator, value: Float, velocity: Float, target: Float) {
        if (!spring.isRunning) spring.value = value
        spring.velocity += velocity
        spring.animateTo(target)
    }

    private fun drawLayer(canvas: Canvas, icon: Drawable, t: Float, out: Boolean, pivotX: Float, pivotY: Float, alpha: Int) {
        val visible = if (out) 1f - t else t
        if (visible <= 0f) return
        val scale = MIN_SCALE + (1f - MIN_SCALE) * visible
        val rotation = if (out) ROTATION * t else -ROTATION * (1f - t)
        val count = canvas.save()
        canvas.rotate(rotation, pivotX, pivotY)
        canvas.scale(scale, scale, pivotX, pivotY)
        icon.alpha = (alpha * visible).toInt()
        icon.draw(canvas)
        canvas.restoreToCount(count)
    }
}

class SwapIconDrawable(context: Context, off: Drawable, on: Drawable) : Drawable() {
    private val off = off.mutate()
    private val on = on.mutate()
    private val size = 24.dp(context)
    private val shakeVelocity = SwapIcon.SHAKE_VELOCITY.dp(context)
    private var layerAlpha = 255
    private var progressSpring: SpringAnimator? = null
    private var scaleSpring: SpringAnimator? = null
    private var offsetSpring: SpringAnimator? = null

    var progress = 0f
        set(value) {
            if (field == value) return
            field = value
            invalidateSelf()
        }

    var scale = 1f
        set(value) {
            if (field == value) return
            field = value
            invalidateSelf()
        }

    var offsetX = 0f
        set(value) {
            if (field == value) return
            field = value
            invalidateSelf()
        }

    fun setColors(off: Int, on: Int) {
        this.off.setTint(off)
        this.on.setTint(on)
        invalidateSelf()
    }

    fun animateProgress(target: Float) {
        val spring = progressSpring ?: SpringAnimator(
            SwapIcon.PROGRESS_STIFFNESS,
            minVisibleChange = SwapIcon.MIN_VISIBLE_CHANGE,
            onUpdate = { progress = it },
        ).also { progressSpring = it }
        if (!spring.isRunning) spring.value = progress
        spring.animateTo(target)
    }

    fun snapProgress(value: Float) {
        progressSpring?.cancel()
        progress = value
    }

    fun pop() {
        val spring = scaleSpring ?: SpringAnimator(
            SwapIcon.POP_STIFFNESS, SwapIcon.POP_DAMPING, minVisibleChange = SwapIcon.MIN_VISIBLE_CHANGE, onUpdate = { scale = it },
        ).also { scaleSpring = it }
        SwapIcon.impulse(spring, scale, SwapIcon.POP_VELOCITY, 1f)
    }

    fun shake() {
        val spring = offsetSpring ?: SpringAnimator(SwapIcon.SHAKE_STIFFNESS, SwapIcon.SHAKE_DAMPING, onUpdate = { offsetX = it })
            .also { offsetSpring = it }
        SwapIcon.impulse(spring, offsetX, shakeVelocity, 0f)
    }

    fun stop() {
        progressSpring?.let { if (it.isRunning) snapProgress(it.target) }
        stopImpulses()
    }

    fun stopImpulses() {
        scaleSpring?.cancel()
        offsetSpring?.cancel()
        scale = 1f
        offsetX = 0f
    }

    override fun onBoundsChange(bounds: Rect) {
        off.bounds = bounds
        on.bounds = bounds
    }

    override fun onLayoutDirectionChanged(layoutDirection: Int): Boolean {
        val isOffChanged = off.setLayoutDirection(layoutDirection)
        val isOnChanged = on.setLayoutDirection(layoutDirection)
        return isOffChanged || isOnChanged
    }

    override fun draw(canvas: Canvas) {
        val pivotX = bounds.exactCenterX()
        val pivotY = bounds.exactCenterY()
        if (scale == 1f && offsetX == 0f) {
            SwapIcon.draw(canvas, off, on, progress, pivotX, pivotY, layerAlpha)
            return
        }
        val count = canvas.save()
        canvas.translate(offsetX, 0f)
        canvas.scale(scale, scale, pivotX, pivotY)
        SwapIcon.draw(canvas, off, on, progress, pivotX, pivotY, layerAlpha)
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

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    override fun setTintList(tint: ColorStateList?) = Unit

    override fun setTintMode(tintMode: PorterDuff.Mode?) = Unit
}
