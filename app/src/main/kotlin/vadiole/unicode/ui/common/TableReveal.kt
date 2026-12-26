package vadiole.unicode.ui.common

import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.view.View

class TableReveal(
    context: Context,
    private val delegate: Delegate,
    private val keptCells: () -> List<View>,
) : PathRevealLayout(context) {
    interface Delegate {
        fun onTableRevealStarted(onCancel: () -> Unit)
        fun onTableRevealEnded()
    }

    private var isRevealed = false
    private var holds = 0
    private var start = 0L
    private val restoreRunnable = Runnable { restore() }
    private var pending: (() -> Unit)? = null
    private val applyRunnable = Runnable {
        applyPending()
        if (holds == 0) postDelayed(restoreRunnable, LINGER)
    }

    init {
        onRevealChanged = { revealed ->
            isRevealed = revealed
            if (revealed) delegate.onTableRevealStarted(::reset) else delegate.onTableRevealEnded()
        }
    }

    fun hold(active: Boolean, linger: Boolean = false) {
        removeCallbacks(restoreRunnable)
        if (active) {
            holds++
            if (!isRevealed) start = SystemClock.uptimeMillis()
            revealTable()
        } else {
            holds = maxOf(0, holds - 1)
            if (holds > 0 || pending != null) return
            val wait = if (linger) LINGER else MIN_DURATION - (SystemClock.uptimeMillis() - start)
            if (wait > 0L) postDelayed(restoreRunnable, wait) else restore()
        }
    }

    fun flash(change: () -> Unit) {
        applyPending()
        if (isRevealed) {
            revealTable()
            change()
            lingerIfShown()
            return
        }
        removeCallbacks(restoreRunnable)
        start = SystemClock.uptimeMillis()
        pending = change
        revealTable()
        postDelayed(applyRunnable, CHANGE_DELAY)
    }

    private fun applyPending() {
        removeCallbacks(applyRunnable)
        val change = pending ?: return
        pending = null
        change()
    }

    fun lingerIfShown() {
        if (!isRevealed || holds > 0) return
        removeCallbacks(restoreRunnable)
        postDelayed(restoreRunnable, LINGER)
    }

    private fun revealTable() {
        val kept = Rect()
        for (cell in keptCells()) {
            val bounds = Rect(0, 0, cell.width, cell.height - if (cell is SliderCell) cell.touchBelow else 0)
            offsetDescendantRectToMyCoords(cell, bounds)
            kept.union(bounds)
        }
        reveal(Path().apply { addSquircle(RectF(kept), groupRadius(context).toFloat()) })
    }

    override fun onDetachedFromWindow() {
        applyPending()
        removeCallbacks(restoreRunnable)
        super.onDetachedFromWindow()
    }

    private companion object {
        const val LINGER = 700L
        const val CHANGE_DELAY = 300L
        const val MIN_DURATION = 300L
    }
}
