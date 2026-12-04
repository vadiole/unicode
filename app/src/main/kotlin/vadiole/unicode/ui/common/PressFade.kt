package vadiole.unicode.ui.common

import android.animation.ValueAnimator
import android.view.View
import android.view.animation.LinearInterpolator

class PressFade(private val host: View, duration: Long) : ValueAnimator.AnimatorUpdateListener {
    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        this.duration = duration
        interpolator = LinearInterpolator()
        addUpdateListener(this@PressFade)
    }
    var alpha = 0f
        private set

    fun start() {
        animator.cancel()
        alpha = 1f
        animator.start()
        host.invalidate()
    }

    fun stop() {
        if (alpha == 0f && !animator.isRunning) return
        animator.cancel()
        alpha = 0f
        host.invalidate()
    }

    override fun onAnimationUpdate(animation: ValueAnimator) {
        alpha = 1f - animation.animatedFraction
        host.invalidate()
    }
}
