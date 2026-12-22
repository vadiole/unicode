package vadiole.unicode.ui.table

import android.animation.Animator
import android.animation.ValueAnimator
import android.view.animation.LinearInterpolator
import kotlin.math.abs
import vadiole.unicode.ui.common.animatorsEnabled
import vadiole.unicode.ui.common.strongEaseOut

class ZoomSwap(private val overlay: ZoomOverlay, private val listener: Listener) : ValueAnimator.AnimatorUpdateListener, Animator.AnimatorListener {
    interface Listener {
        fun onCut()
        fun onIdle()
    }

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        interpolator = LinearInterpolator()
        addUpdateListener(this@ZoomSwap)
        addListener(this@ZoomSwap)
    }
    private var wide = -1
    private var isFadingIn = false
    private var from = 1f
    private var to = 1f
    private var side = 1f

    val isIdle: Boolean
        get() = wide < 0 || !isFadingIn

    val fadingOut: Int
        get() = if (isFadingIn) -1 else wide

    fun reset(index: Int) {
        end()
        overlay.setShown(index)
    }

    fun cut(index: Int) {
        reset(index)
        listener.onCut()
    }

    fun start(index: Int, wide: Int, leftColumns: Int, rightColumns: Int) {
        if (!animatorsEnabled) {
            cut(index)
            return
        }
        val fadeIn = index == wide
        val start = if (wide == this.wide) side else if (fadeIn) 0f else 1f
        end()
        this.wide = wide
        isFadingIn = fadeIn
        from = start
        to = if (fadeIn) 1f else 0f
        side = start
        overlay.setShown(index)
        overlay.setSides(wide, leftColumns, rightColumns, fadeIn, start)
        listener.onCut()
        animator.duration = ((if (fadeIn) FADE_IN_MS else FADE_OUT_MS) * abs(to - from)).toLong().coerceAtLeast(1L)
        animator.start()
    }

    fun end() {
        if (wide < 0) return
        wide = -1
        side = 1f
        overlay.clearSides()
        if (animator.isStarted) animator.cancel()
    }

    override fun onAnimationUpdate(animation: ValueAnimator) {
        if (wide < 0) return
        side = from + (to - from) * strongEaseOut.getInterpolation(animation.animatedFraction)
        overlay.setSideAlpha(side)
    }

    override fun onAnimationEnd(animation: Animator) {
        if (wide < 0) return
        val wasFadingIn = isFadingIn
        end()
        if (wasFadingIn) listener.onIdle()
    }

    override fun onAnimationStart(animation: Animator) = Unit

    override fun onAnimationCancel(animation: Animator) = Unit

    override fun onAnimationRepeat(animation: Animator) = Unit

    private companion object {
        const val FADE_IN_MS = 150L
        const val FADE_OUT_MS = 100L
    }
}
