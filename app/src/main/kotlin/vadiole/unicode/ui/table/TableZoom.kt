package vadiole.unicode.ui.table

import android.view.View
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.floor
import kotlin.math.roundToInt

class TableZoom(
    private val list: TableView,
    private val ladder: ZoomLadder,
    private val host: Host,
) {
    interface Host {
        val columns: Int
        val totalChars: Int
        fun canZoom(): Boolean
        fun commitColumns(columns: Int, anchorRow: Int, rowTopOffset: Int)
        fun onZoomFinished(columns: Int, announce: Boolean)
    }

    private var state = IDLE
    private var anchorIndex = 0
    private var anchorV = 0f
    private var anchorY = 0f
    private var announcePending = false
    private val revealFallback = Runnable { if (state == REVEAL_PENDING) reveal() }

    val canStepIn: Boolean
        get() = ladder.indexOf(host.columns) > 0

    val canStepOut: Boolean
        get() = ladder.indexOf(host.columns) < ladder.lastIndex

    fun stepAtCenter(direction: Int, announce: Boolean) {
        val x = list.paddingLeft + rowWidth() / 2f
        val y = list.paddingTop + (list.height - list.paddingTop - list.paddingBottom) / 2f
        step(direction, x, y, announce)
    }

    fun step(direction: Int, x: Float, y: Float, announce: Boolean) {
        if (!host.canZoom()) return
        val current = ladder.indexOf(host.columns)
        if (current < 0) return
        val target = if (direction == 0) ladder.defaultIndex else (current + direction).coerceIn(0, ladder.lastIndex)
        if (target == current) return
        if (state != REVEAL_PENDING) {
            list.stopScroll()
            if (!pickAnchor(x, y)) return
            anchorY = y
        }
        val columns = ladder.steps[target]
        val rowTop = (anchorY - anchorV * (rowWidth() / columns)).roundToInt()
        host.commitColumns(columns, anchorIndex / columns, rowTop - list.paddingTop)
        announcePending = announcePending || announce
        if (state != REVEAL_PENDING) {
            state = REVEAL_PENDING
            list.revealPending = true
            list.postOnAnimation(revealFallback)
        }
    }

    fun reveal() {
        list.revealPending = false
        list.removeCallbacks(revealFallback)
        state = IDLE
        val announce = announcePending
        announcePending = false
        host.onZoomFinished(host.columns, announce)
    }

    private fun pickAnchor(x: Float, y: Float): Boolean {
        val child = list.findChildViewUnder(x, y)?.takeIf { list.getChildAdapterPosition(it) != RecyclerView.NO_POSITION }
            ?: nearestChild(y)
            ?: return false
        val row = list.getChildAdapterPosition(child)
        val columns = host.columns
        val cell = rowWidth().toFloat() / columns
        val column = floor((x - list.paddingLeft) / cell).toInt().coerceIn(0, columns - 1)
        anchorIndex = (row * columns + column).coerceAtMost(host.totalChars - 1)
        anchorV = if (child.height > 0) ((y - child.top) / child.height).coerceIn(0f, 1f) else 0f
        return true
    }

    private fun nearestChild(y: Float): View? {
        var nearest: View? = null
        var nearestDistance = Float.MAX_VALUE
        for (index in 0 until list.childCount) {
            val child = list.getChildAt(index)
            if (list.getChildAdapterPosition(child) == RecyclerView.NO_POSITION) continue
            val distance = when {
                y < child.top -> child.top - y
                y > child.bottom -> y - child.bottom
                else -> 0f
            }
            if (distance < nearestDistance) {
                nearestDistance = distance
                nearest = child
            }
        }
        return nearest
    }

    private fun rowWidth() = list.width - list.paddingLeft - list.paddingRight

    private companion object {
        const val IDLE = 0
        const val REVEAL_PENDING = 1
    }
}
