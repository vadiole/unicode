package vadiole.unicode.ui.table

import android.view.Choreographer

class FrameBudget(private val nanos: Long) : Choreographer.FrameCallback {
    private var spent = 0L
    private var isResetPosted = false
    val isSpent: Boolean
        get() = spent >= nanos

    fun spend(startedAt: Long) {
        spent += System.nanoTime() - startedAt
        if (isResetPosted) return
        isResetPosted = true
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        isResetPosted = false
        spent = 0L
    }
}
