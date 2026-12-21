package vadiole.unicode.ui.table

import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.view.View
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.SwapIcon
import vadiole.unicode.ui.common.dp

class FavoriteLandingView(context: Context, private val dimFraction: () -> Float) : View(context) {
    private val iconHalf = 12.dp(context)
    private val location = IntArray(2)
    var icon: Drawable? = null
        set(value) {
            field = value
            value?.setBounds(-iconHalf, -iconHalf, iconHalf, iconHalf)
        }
    private var centerX = 0f
    private var centerY = 0f
    private var scale = 1f
    private var restCrossings = 0
    private val scaleSpring = SpringAnimator(
        SwapIcon.POP_STIFFNESS,
        SwapIcon.POP_DAMPING,
        minVisibleChange = SwapIcon.MIN_VISIBLE_CHANGE,
        value = 1f,
        onUpdate = {
            if ((scale - 1f) * (it - 1f) < 0f && ++restCrossings == LANDED_CROSSINGS) fade()
            scale = it
            invalidate()
        },
        onEnd = { canceled -> if (!canceled && restCrossings < LANDED_CROSSINGS) fade() },
    )
    private val alphaSpring = SpringAnimator(
        LIGHT_STIFFNESS,
        minVisibleChange = LIGHT_MIN_VISIBLE_CHANGE,
        onUpdate = { invalidate() },
    )

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun pop(windowX: Int, windowY: Int) {
        getLocationInWindow(location)
        centerX = (windowX - location[0]).toFloat()
        centerY = (windowY - location[1]).toFloat()
        alphaSpring.animateTo(1f)
        restCrossings = 0
        SwapIcon.impulse(scaleSpring, scale, SwapIcon.POP_VELOCITY, 1f)
    }

    fun fade() {
        if (!alphaSpring.isRunning && alphaSpring.value == 0f) return
        alphaSpring.animateTo(0f)
    }

    fun cancel() {
        scaleSpring.cancel()
        alphaSpring.cancel()
        scale = 1f
        alphaSpring.value = 0f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val icon = icon ?: return
        val alpha = (255 * alphaSpring.value * dimFraction()).toInt().coerceIn(0, 255)
        if (alpha == 0) return
        icon.alpha = alpha
        val count = canvas.save()
        canvas.translate(centerX, centerY)
        canvas.scale(scale, scale)
        icon.draw(canvas)
        canvas.restoreToCount(count)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cancel()
    }

    private companion object {
        const val LIGHT_STIFFNESS = 1500f
        const val LIGHT_MIN_VISIBLE_CHANGE = 0.004f
        const val LANDED_CROSSINGS = 2
    }
}
