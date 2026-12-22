package vadiole.unicode.ui.table

import android.animation.Animator
import android.animation.ValueAnimator
import android.view.animation.LinearInterpolator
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
    private var isRising = false
    private var from = 1f
    private var shown = -1
    private var alpha = 1f

    val isIdle: Boolean
        get() = !isRising

    fun reset(index: Int) {
        stop()
        show(index, 1f)
    }

    fun start(index: Int) {
        if (!animatorsEnabled) {
            stop()
            cut(index, 1f)
            return
        }
        val start = if (isRising) maxOf(alpha, RISE_ALPHA) else RISE_ALPHA
        cut(index, start)
        rise(start)
    }

    fun end() {
        stop()
        show(shown, 1f)
    }

    private fun cut(index: Int, alpha: Float) {
        show(index, alpha)
        listener.onCut()
    }

    private fun show(index: Int, alpha: Float) {
        shown = index
        this.alpha = alpha
        overlay.setShown(index, alpha)
    }

    private fun rise(start: Float) {
        stop()
        isRising = true
        from = start
        animator.duration = (RISE_MS * (1f - start) / (1f - RISE_ALPHA)).toLong().coerceAtLeast(1L)
        animator.start()
    }

    private fun stop() {
        isRising = false
        if (animator.isStarted) animator.cancel()
    }

    override fun onAnimationUpdate(animation: ValueAnimator) {
        if (!isRising) return
        alpha = from + (1f - from) * strongEaseOut.getInterpolation(animation.animatedFraction)
        overlay.setShown(shown, alpha)
    }

    override fun onAnimationEnd(animation: Animator) {
        if (!isRising) return
        isRising = false
        show(shown, 1f)
        listener.onIdle()
    }

    override fun onAnimationStart(animation: Animator) = Unit

    override fun onAnimationCancel(animation: Animator) = Unit

    override fun onAnimationRepeat(animation: Animator) = Unit

    private companion object {
        const val RISE_ALPHA = 0.35f
        const val RISE_MS = 120L
    }
}
