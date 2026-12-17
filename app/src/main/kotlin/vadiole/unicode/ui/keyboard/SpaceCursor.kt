package vadiole.unicode.ui.keyboard

import android.os.SystemClock
import android.view.ViewConfiguration
import vadiole.unicode.R
import vadiole.unicode.ui.common.SpringAnimator
import kotlin.math.abs

internal class SpaceCursor(
    private val key: KeyView,
    private val roll: KeyRoll,
    private val onEnter: () -> Unit,
    private val mover: Mover,
) : KeyView.DragTracker {
    fun interface Mover {
        fun move(steps: Int): Int
    }

    private val density = key.resources.displayMetrics.density
    private val startDistance = START_DISTANCE * density
    private val stepDistance = STEP_DISTANCE * density
    private val color = key.context.getColor(R.color.windowTextSecondary)
    private val spaceLabel = key.label
    private val labelSpring = SpringAnimator(LABEL_STIFFNESS, minVisibleChange = LABEL_MIN_CHANGE, value = 1f, onUpdate = { key.setMorph(it) })
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var isAfterCommit = false
    private var anchorX = 0f
    private var lastX = 0f
    private var isActive = false
    private val retry = Runnable { if (isActive) step(lastX) }

    override val holdDelay: Long
        get() = KeyTiming.spaceHold(ViewConfiguration.getLongPressTimeout())

    override fun onDown(x: Float, y: Float) {
        downX = x
        downY = y
        downTime = SystemClock.uptimeMillis()
        isAfterCommit = downTime - roll.lastCommit < FAST_TYPING
        isActive = false
    }

    override fun onHold() {
        enter(key.touchX)
        KeyFeedback.hold(key)
    }

    override fun onMove(x: Float, y: Float): Boolean {
        if (!isActive) {
            val dx = x - downX
            if (abs(dx) < startDistance || abs(dx) <= abs(y - downY)) return false
            if (isAfterCommit && SystemClock.uptimeMillis() - downTime < FAST_TYPING_WINDOW) return false
            enter(if (dx > 0f) x - stepDistance else x + stepDistance)
        }
        step(x)
        return true
    }

    private fun step(x: Float) {
        lastX = x
        key.removeCallbacks(retry)
        val steps = CursorMath.steps(x - anchorX, stepDistance)
        if (steps == 0) return
        val result = mover.move(steps)
        val sent = CursorMath.sent(result)
        val consumed = if (CursorMath.hitEdge(result)) steps else if (steps > 0) sent else -sent
        anchorX = CursorMath.anchor(anchorX + consumed * stepDistance, x, stepDistance)
        if (sent != 0) KeyFeedback.tick(key)
        if (consumed != steps) key.postOnAnimation(retry)
    }

    override fun onEnd() {
        key.removeCallbacks(retry)
        if (!isActive) return
        isActive = false
        crossfade(TAG_SPACE, spaceLabel)
    }

    private fun enter(anchor: Float) {
        if (isActive) return
        isActive = true
        anchorX = anchor
        key.startDrag()
        onEnter()
        crossfade(TAG_CURSOR, CURSOR_LABEL)
    }

    private fun crossfade(tag: Int, text: String?) {
        key.crossfadeTo(tag, text, color, null)
        labelSpring.cancel()
        labelSpring.value = 0f
        labelSpring.animateTo(1f)
    }

    private companion object {
        const val START_DISTANCE = 20
        const val STEP_DISTANCE = 14
        const val FAST_TYPING = 300L
        const val FAST_TYPING_WINDOW = 200L
        const val LABEL_STIFFNESS = 1500f
        const val LABEL_MIN_CHANGE = 0.004f
        const val TAG_SPACE = 0
        const val TAG_CURSOR = 1
        const val CURSOR_LABEL = "‹ ›"
    }
}

internal object CursorMath {
    const val MAX_STEPS = 4
    private const val EDGE = 1 shl 8

    fun steps(distance: Float, step: Float): Int = (distance / step).toInt().coerceIn(-MAX_STEPS, MAX_STEPS)

    fun anchor(anchor: Float, x: Float, step: Float): Float = anchor.coerceIn(x - MAX_STEPS * step, x + MAX_STEPS * step)

    fun edge(sent: Int): Int = sent or EDGE

    fun sent(result: Int): Int = result and (EDGE - 1)

    fun hitEdge(result: Int): Boolean = result and EDGE != 0

    fun allows(forward: Boolean, after: CharSequence?, start: Int, end: Int): Boolean {
        val collapses = start >= 0 && start != end
        if (forward) return after == null || after.isNotEmpty() || collapses
        return start != 0 || end != 0
    }

    fun isAtEnd(after: CharSequence?, start: Int, end: Int): Boolean = after != null && after.isEmpty() && start >= 0 && start == end

    fun isRtl(after: CharSequence?, current: Boolean): Boolean {
        if (after.isNullOrEmpty()) return current
        val codePoint = Character.codePointAt(after, 0)
        if (codePoint in Character.MIN_SURROGATE.code..Character.MAX_SURROGATE.code) return current
        return strongRtl(codePoint) ?: current
    }

    fun endsRtl(text: CharSequence): Boolean? {
        var index = text.length
        while (index > 0) {
            val codePoint = Character.codePointBefore(text, index)
            index -= Character.charCount(codePoint)
            strongRtl(codePoint)?.let { return it }
        }
        return null
    }

    private fun strongRtl(codePoint: Int): Boolean? = when (Character.getDirectionality(codePoint)) {
        Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> true
        Character.DIRECTIONALITY_LEFT_TO_RIGHT -> false
        else -> null
    }
}

internal class CursorGate(private val settle: Long, private val lateAnswer: Long = settle * 4) {
    private var fromStart = -1
    private var fromEnd = -1
    private var sentAt = 0L
    private var isAwaiting = false
    private var sentRight = false
    private var sentFromEnd = false
    private var isStalledFromEnd = false
    private var arrival = 0
    private var endForward = 0
    private var typedForward = 0

    fun reset() {
        isAwaiting = false
        isStalledFromEnd = false
        arrival = 0
        endForward = 0
        typedForward = 0
    }

    fun onTyped(rtl: Boolean) {
        typedForward = if (rtl) -1 else 1
    }

    fun onDeleted() {
        isStalledFromEnd = false
    }

    fun onSelection(start: Int, end: Int, now: Long) {
        if (start == fromStart && end == fromEnd) return
        if (isStalledFromEnd && start == end && start < fromStart && now - sentAt <= lateAnswer) endForward = if (sentRight) -1 else 1
        isStalledFromEnd = false
        arrival = when {
            !isAwaiting -> 0
            sentFromEnd -> {
                endForward = if (sentRight) -1 else 1
                0
            }
            else -> if (sentRight) 1 else -1
        }
        isAwaiting = false
    }

    fun stalled(now: Long): Boolean {
        if (!isAwaiting || now - sentAt <= settle) return false
        isAwaiting = false
        arrival = 0
        if (!sentFromEnd) return false
        endForward = if (sentRight) 1 else -1
        isStalledFromEnd = true
        return true
    }

    fun canSend(now: Long): Boolean = !isAwaiting || now - sentAt > settle

    fun allows(right: Boolean, after: CharSequence?, start: Int, end: Int, isRtl: Boolean): Boolean {
        if (!CursorMath.isAtEnd(after, start, end)) return CursorMath.allows(right != isRtl, after, start, end)
        if (start == 0) return false
        if (endForward == 0) endForward = arrival
        val forward = if (endForward != 0) endForward else typedForward
        return forward == 0 || right != (forward > 0)
    }

    fun onSent(right: Boolean, after: CharSequence?, start: Int, end: Int, now: Long) {
        sentAt = now
        fromStart = start
        fromEnd = end
        sentRight = right
        sentFromEnd = CursorMath.isAtEnd(after, start, end)
        isStalledFromEnd = false
        isAwaiting = start >= 0
    }
}
