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
    private val seam = 1.dp(context)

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
            if (holds > 0) return
            if (linger && isRevealed) revealTable()
            val wait = if (linger) LINGER else MIN_DURATION - (SystemClock.uptimeMillis() - start)
            if (wait > 0L) postDelayed(restoreRunnable, wait) else restore()
        }
    }

    fun lingerIfShown() {
        if (!isRevealed || holds > 0) return
        removeCallbacks(restoreRunnable)
        postDelayed(restoreRunnable, LINGER)
    }

    private fun revealTable() {
        val path = Path()
        val run = Rect()
        val bounds = Rect()
        val radius = groupRadius(context).toFloat()
        for (cell in keptCells()) {
            bounds.set(0, 0, cell.width, cell.height - if (cell is SliderCell) cell.touchBelow else 0)
            offsetDescendantRectToMyCoords(cell, bounds)
            if (!run.isEmpty && bounds.top > run.bottom + seam) {
                path.addSquircle(RectF(run), radius)
                run.setEmpty()
            }
            run.union(bounds)
        }
        if (!run.isEmpty) path.addSquircle(RectF(run), radius)
        reveal(path)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(restoreRunnable)
        super.onDetachedFromWindow()
    }

    private companion object {
        const val LINGER = 700L
        const val MIN_DURATION = 300L
    }
}
