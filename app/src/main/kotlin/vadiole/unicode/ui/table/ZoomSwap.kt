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
    private var phase = IDLE
    private var pending = -1
    private var from = 1f
    private var to = 1f
    private var isStopping = false
    var shown = -1
        private set
    private var alpha = 1f

    val isIdle: Boolean
        get() = phase == IDLE

    val isFadingOut: Boolean
        get() = phase == OUT

    fun reset(index: Int) {
        stop()
        pending = -1
        show(index, 1f)
    }

    fun start(index: Int, velocity: Float) {
        if (phase == OUT) {
            if (index == shown) {
                pending = -1
                animate(RISE, alpha, riseDuration(DIP_RISE_MS, DIP_ALPHA, alpha))
            } else {
                pending = index
            }
            return
        }
        if (!animatorsEnabled || variant == CUT) {
            stop()
            cut(index, 1f)
            return
        }
        if (variant == DIP && abs(index - shown) == 1 && abs(velocity) < DIP_SKIP_VELOCITY) {
            pending = index
            animate(OUT, alpha, DIP_OUT_MS)
            return
        }
        val floor = if (variant == DIP) DIP_ALPHA else RISE_ALPHA
        val start = if (phase == RISE) maxOf(alpha, floor) else floor
        cut(index, start)
        animate(RISE, start, if (variant == DIP) riseDuration(DIP_RISE_MS, DIP_ALPHA, start) else riseDuration(RISE_MS, RISE_ALPHA, start))
    }

    fun end() {
        val next = if (phase == OUT) pending else -1
        stop()
        pending = -1
        show(if (next >= 0) next else shown, 1f)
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

    private fun animate(phase: Int, start: Float, duration: Long) {
        stop()
        this.phase = phase
        from = start
        to = if (phase == OUT) DIP_ALPHA else 1f
        animator.duration = duration
        animator.start()
    }

    private fun stop() {
        phase = IDLE
        if (!animator.isStarted) return
        isStopping = true
        animator.cancel()
        isStopping = false
    }

    private fun riseDuration(full: Long, floor: Float, start: Float) = (full * (1f - start) / (1f - floor)).toLong().coerceAtLeast(1L)

    override fun onAnimationUpdate(animation: ValueAnimator) {
        if (phase == IDLE) return
        val fraction = animation.animatedFraction
        val eased = if (phase == RISE) strongEaseOut.getInterpolation(fraction) else fraction
        alpha = from + (to - from) * eased
        overlay.setShown(shown, alpha)
    }

    override fun onAnimationEnd(animation: Animator) {
        if (isStopping) return
        when (phase) {
            OUT -> {
                val next = pending
                pending = -1
                if (next >= 0) cut(next, DIP_ALPHA)
                animate(RISE, DIP_ALPHA, DIP_RISE_MS)
            }
            RISE -> {
                phase = IDLE
                show(shown, 1f)
                listener.onIdle()
            }
        }
    }

    override fun onAnimationStart(animation: Animator) = Unit

    override fun onAnimationCancel(animation: Animator) = Unit

    override fun onAnimationRepeat(animation: Animator) = Unit

    companion object {
        var variant = 0
        val NAMES = arrayOf("rise", "cut", "dip", "glide")
        const val CUT = 1
        const val DIP = 2
        const val GLIDE = 3
        private const val IDLE = 0
        private const val OUT = 1
        private const val RISE = 2
        private const val RISE_ALPHA = 0.35f
        private const val RISE_MS = 120L
        private const val DIP_ALPHA = 0.2f
        private const val DIP_OUT_MS = 40L
        private const val DIP_RISE_MS = 110L
        private const val DIP_SKIP_VELOCITY = 1.5f
    }
}
