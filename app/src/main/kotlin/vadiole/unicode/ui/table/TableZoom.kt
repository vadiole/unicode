package vadiole.unicode.ui.table

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.animatorsEnabled

class TableZoom(
    private val list: TableView,
    private val overlay: ZoomOverlay,
    private val ladder: ZoomLadder,
    private val host: Host,
) {
    interface Host {
        val columns: Int
        val totalChars: Int
        val characterScale: Float
        val enlargeSmallChars: Boolean
        fun canZoom(): Boolean
        fun commitColumns(columns: Int, anchorRow: Int, rowTopOffset: Int)
        fun onZoomFinished(columns: Int, announce: Boolean)
    }

    private var state = IDLE
    private var swallowUntilUp = false
    private var isTouchDown = false
    private var anchorIndex = 0
    private var anchorU = 0f
    private var anchorV = 0f
    private var anchorY = 0f
    private var q = 0f
    private var target = 0
    private var pairIndex = 0
    private var isDirectPair = false
    private var pairLo = 0
    private var pairHi = 0
    private var lastDirection = 0
    private var announcePending = false
    private val spring = SpringAnimator(SETTLE_STIFFNESS, 1f, SETTLE_MIN_CHANGE, onUpdate = ::onSpringUpdate, onEnd = ::onSpringEnd)
    private val revealFallback = Runnable { if (state == REVEAL_PENDING) reveal() }

    val canStepIn: Boolean
        get() = ladder.indexOf(host.columns) > 0

    val canStepOut: Boolean
        get() = ladder.indexOf(host.columns) < ladder.lastIndex

    fun onTouchEvent(ev: MotionEvent): Boolean {
        val action = ev.actionMasked
        val isEnd = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
        if (action == MotionEvent.ACTION_DOWN) isTouchDown = true
        if (isEnd) isTouchDown = false
        if (swallowUntilUp) {
            if (isEnd) swallowUntilUp = false
            return true
        }
        if (state == SETTLING || state == REVEAL_PENDING) {
            if (!isEnd) swallowUntilUp = true
            return true
        }
        return false
    }

    fun stepAtCenter(direction: Int, announce: Boolean) {
        val x = list.paddingLeft + rowWidth() / 2f
        val y = list.paddingTop + (list.height - list.paddingTop - list.paddingBottom) / 2f
        step(direction, x, y, announce)
    }

    fun step(direction: Int, x: Float, y: Float, announce: Boolean) {
        if (state == SETTLING) {
            val next = if (direction == 0) ladder.defaultIndex else (target + direction).coerceIn(0, ladder.lastIndex)
            if (next == target) return
            announcePending = announcePending || announce
            retarget(next)
            return
        }
        if (!host.canZoom()) return
        val current = ladder.indexOf(host.columns)
        if (current < 0) return
        val next = if (direction == 0) ladder.defaultIndex else (current + direction).coerceIn(0, ladder.lastIndex)
        if (next == current) return
        val started = if (state == REVEAL_PENDING || !animatorsEnabled) stepInstantly(next, x, y) else startSettle(current, next, x, y)
        if (started) announcePending = announcePending || announce
    }

    private fun stepInstantly(next: Int, x: Float, y: Float): Boolean {
        if (state != REVEAL_PENDING) {
            list.stopScroll()
            if (!pickAnchor(x, y)) return false
            anchorY = y
        }
        val columns = ladder.steps[next]
        val rowTop = (anchorY - anchorV * (rowWidth() / columns)).roundToInt()
        host.commitColumns(columns, anchorIndex / columns, rowTop - list.paddingTop)
        awaitReveal()
        return true
    }

    private fun startSettle(current: Int, next: Int, x: Float, y: Float): Boolean {
        list.stopScroll()
        if (!pickAnchor(x, y)) return false
        val other = current - (next - current)
        isDirectPair = abs(next - current) > 1
        val second = if (isDirectPair || other !in 0..ladder.lastIndex) -1 else other
        if (!overlay.beginPrepare(current, next, second, anchorIndex, anchorU, anchorV, y)) return false
        cancelTouches()
        anchorY = y
        target = next
        q = ladder.logSteps[current]
        lastDirection = if (next > current) 1 else -1
        if (isDirectPair) {
            pairLo = minOf(current, next)
            pairHi = maxOf(current, next)
        } else {
            pairIndex = (if (next > current) current else current - 1).coerceIn(0, ladder.lastIndex - 1)
        }
        overlay.bindVisible(current, q, anchorY)
        overlay.bindVisible(next, q, anchorY)
        overlay.bindVisible(next, ladder.logSteps[next], anchorY)
        list.isZoomArmed = true
        list.suppressLayout(true)
        list.alpha = 0f
        state = SETTLING
        render()
        spring.value = q
        spring.velocity = 0f
        spring.animateTo(ladder.logSteps[next])
        return true
    }

    private fun retarget(next: Int) {
        target = next
        val sigma = sigma(q)
        if (isDirectPair && next != pairLo && next != pairHi) {
            val t = (q - ladder.logSteps[pairLo]) / (ladder.logSteps[pairHi] - ladder.logSteps[pairLo])
            val dominant = if (t < 0.5f) pairLo else pairHi
            pairLo = minOf(dominant, next)
            pairHi = maxOf(dominant, next)
        }
        lastDirection = if (ladder.logSteps[next] > q) 1 else -1
        overlay.ensureSlot(next, sigma)
        overlay.bindVisible(next, q, anchorY)
        overlay.bindVisible(next, ladder.logSteps[next], anchorY)
        render()
        spring.animateTo(ladder.logSteps[next])
    }

    private fun render() {
        val sigma = sigma(q)
        val lo: Int
        val hi: Int
        val t: Float
        if (isDirectPair) {
            lo = pairLo
            hi = pairHi
            t = (q - ladder.logSteps[lo]) / (ladder.logSteps[hi] - ladder.logSteps[lo])
        } else {
            if (sigma < pairIndex - PAIR_HYSTERESIS || sigma > pairIndex + 1 + PAIR_HYSTERESIS) {
                pairIndex = floor(sigma).toInt().coerceIn(0, ladder.lastIndex - 1)
            }
            lo = pairIndex
            hi = pairIndex + 1
            t = sigma - pairIndex
        }
        val third = when {
            isDirectPair -> -1
            state == SETTLING && target != lo && target != hi -> target
            lastDirection > 0 && hi < ladder.lastIndex -> hi + 1
            lastDirection < 0 && lo > 0 -> lo - 1
            else -> -1
        }
        overlay.render(q, lo, hi, third, sigma, dissolve(t.coerceIn(0f, 1f)), anchorY)
    }

    private fun sigma(q: Float): Float {
        val steps = ladder.logSteps
        val last = steps.size - 1
        var index = 0
        while (index < last - 1 && q > steps[index + 1]) index++
        return index + (q - steps[index]) / (steps[index + 1] - steps[index])
    }

    private fun onSpringUpdate(value: Float) {
        if (state != SETTLING) return
        q = value
        render()
    }

    private fun onSpringEnd(canceled: Boolean) {
        if (!canceled && state == SETTLING) commit(target)
    }

    private fun commit(index: Int) {
        q = ladder.logSteps[index]
        render()
        val columns = ladder.steps[index]
        val rowTop = overlay.anchorRowTop(columns)
        host.commitColumns(columns, anchorIndex / columns, rowTop - list.paddingTop)
        awaitReveal()
    }

    private fun awaitReveal() {
        if (state == REVEAL_PENDING) return
        state = REVEAL_PENDING
        list.revealPending = true
        list.postOnAnimation(revealFallback)
    }

    fun finishNow(forceReveal: Boolean = false) {
        if (state == SETTLING) {
            spring.cancel()
            commit(target)
        }
        if (forceReveal && state == REVEAL_PENDING) reveal()
    }

    fun reveal() {
        list.revealPending = false
        list.removeCallbacks(revealFallback)
        if (list.alpha != 1f) list.alpha = 1f
        overlay.hideAll()
        EmojiGlyphs.unpinAll()
        state = IDLE
        list.onZoomFinished()
        val announce = announcePending
        announcePending = false
        host.onZoomFinished(host.columns, announce)
    }

    private fun cancelTouches() {
        for (index in 0 until list.childCount) (list.getChildAt(index) as CharRow).cancelPress()
        if (!isTouchDown) return
        val now = SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        list.dispatchToList(cancel)
        cancel.recycle()
        swallowUntilUp = true
    }

    private fun pickAnchor(x: Float, y: Float): Boolean {
        val child = list.findChildViewUnder(x, y)?.takeIf { list.getChildAdapterPosition(it) != RecyclerView.NO_POSITION }
            ?: nearestChild(y)
            ?: return false
        val row = list.getChildAdapterPosition(child)
        val columns = host.columns
        val cell = rowWidth().toFloat() / columns
        val position = (x - list.paddingLeft) / cell
        val column = floor(position).toInt().coerceIn(0, columns - 1)
        anchorIndex = (row * columns + column).coerceAtMost(host.totalChars - 1)
        anchorU = (position - column).coerceIn(0f, MAX_U)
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
        const val SETTLING = 1
        const val REVEAL_PENDING = 2
        const val SETTLE_STIFFNESS = 700f
        const val SETTLE_MIN_CHANGE = 0.0004f
        const val PAIR_HYSTERESIS = 0.1f
        const val MAX_U = 0.999f

        fun dissolve(t: Float): Float {
            val x = ((t - DISSOLVE_START) / (DISSOLVE_END - DISSOLVE_START)).coerceIn(0f, 1f)
            return x * x * (3f - 2f * x)
        }

        const val DISSOLVE_START = 0.15f
        const val DISSOLVE_END = 0.85f
    }
}
