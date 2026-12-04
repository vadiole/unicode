package vadiole.unicode.ui.keyboard

import android.os.SystemClock
import android.view.ViewConfiguration
import vadiole.unicode.R
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.dp
import kotlin.math.abs

internal class SpaceCursor(
    private val key: KeyView,
    private val roll: KeyRoll,
    private val mover: Mover,
) : KeyView.DragTracker {
    fun interface Mover {
        fun move(steps: Int): Int
    }

    private val startDistance = START_DISTANCE.dp(key.context).toFloat()
    private val stepDistance = STEP_DISTANCE.dp(key.context).toFloat()
    private val color = key.context.getColor(R.color.windowTextSecondary)
    private val spaceLabel = key.label
    private val labelSpring = SpringAnimator(LABEL_STIFFNESS, minVisibleChange = LABEL_MIN_CHANGE, value = 1f, onUpdate = { key.setMorph(it) })
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var isAfterCommit = false
    private var anchorX = 0f
    private var isActive = false

    override val holdDelay: Long
        get() = KeyTiming.spaceHold(KeyVariants.spaceHold, ViewConfiguration.getLongPressTimeout())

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
        val steps = CursorMath.steps(x - anchorX, stepDistance)
        if (steps == 0) return true
        anchorX += steps * stepDistance
        if (mover.move(steps) != 0) KeyFeedback.tick(key)
        return true
    }

    override fun onEnd() {
        if (!isActive) return
        isActive = false
        crossfade(TAG_SPACE, spaceLabel)
    }

    private fun enter(anchor: Float) {
        if (isActive) return
        isActive = true
        anchorX = anchor
        key.startDrag()
        crossfade(TAG_CURSOR, CURSOR_LABEL)
    }

    private fun crossfade(tag: Int, text: String?) {
        key.crossfadeTo(tag, text, color, null)
        labelSpring.cancel()
        labelSpring.value = 0f
        labelSpring.animateTo(1f)
    }

    private companion object {
        const val START_DISTANCE = 12
        const val STEP_DISTANCE = 10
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

    fun steps(distance: Float, step: Float): Int = (distance / step).toInt().coerceIn(-MAX_STEPS, MAX_STEPS)

    fun allows(forward: Boolean, after: CharSequence?, start: Int, end: Int, pending: Int): Boolean {
        val collapses = start >= 0 && start != end && pending == 0
        if (forward) return after == null || after.isNotEmpty() || collapses
        if (start < 0 || collapses) return true
        val position = if (start != end) start - pending + 1 else start - pending
        return position > 0
    }

    fun isRtl(after: CharSequence?, current: Boolean): Boolean {
        if (after.isNullOrEmpty()) return current
        return when (Character.getDirectionality(after[0])) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> true
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> false
            else -> current
        }
    }
}
