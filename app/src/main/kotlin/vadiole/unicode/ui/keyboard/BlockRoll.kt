package vadiole.unicode.ui.keyboard

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign

class BlockRoll {
    var count = 0
        private set
    var index = 0
        private set
    var position = 0f
        private set
    var excess = 0f
        private set
    var committedThisGesture = false
        private set

    private val last: Int get() = maxOf(count - 1, 0)

    val distance: Float get() = abs(position - index)
    val drawPosition: Float get() = position + rubberBand(excess)

    fun start(count: Int, startIndex: Int) = start(count, startIndex, startIndex.coerceIn(0, maxOf(count - 1, 0)).toFloat())

    fun start(count: Int, startIndex: Int, shown: Float) {
        this.count = count
        index = startIndex.coerceIn(0, last)
        position = shown.coerceIn(0f, last.toFloat())
        excess = unRubberBand(shown - position)
        committedThisGesture = false
    }

    fun drag(deltaSteps: Float): Boolean {
        var delta = deltaSteps
        if (delta * excess < 0f) {
            val paid = min(abs(delta), abs(excess)) * sign(excess)
            excess -= paid
            delta += paid
        }
        val moved = position + delta
        position = moved.coerceIn(0f, last.toFloat())
        excess = (excess + moved - position).coerceIn(-MAX_EXCESS, MAX_EXCESS)
        if (distance < COMMIT_AT - EPSILON) return false
        index = position.roundToInt()
        committedThisGesture = true
        return true
    }

    fun isTap(): Boolean = !committedThisGesture && distance + abs(excess) < FADE_START

    fun releaseVelocity(velocity: Float): Float =
        KeyboardRows.settleVelocity(drawPosition, index.toFloat(), velocity, SETTLE_STIFFNESS)

    fun land() {
        position = index.toFloat()
        excess = 0f
    }

    companion object {
        const val STEPS = 0
        const val SPEEDS_UP = 1
        const val OFF = 2

        const val FADE_START = 0.5f
        const val COMMIT_AT = 0.6f
        const val MAX_EXCESS = 0.5f
        private const val RUBBER_BAND = 0.5f

        const val SETTLE_STIFFNESS = 900f

        private const val SLOW_DP_PER_MS = 0.3f
        private const val FAST_DP_PER_MS = 2f
        private const val FAST_STEP_SHARE = 0.25f
        private const val SMOOTHING_MS = 50f

        private const val EPSILON = 1e-4f

        fun stepDp(variant: Int): Int = when (variant) {
            1 -> 24
            2 -> 44
            else -> 32
        }

        fun steps(dx: Float, stepWidth: Float): Float = -dx / stepWidth

        fun rubberBand(excess: Float): Float {
            val e = abs(excess)
            return sign(excess) * RUBBER_BAND * e / (RUBBER_BAND + e)
        }

        fun unRubberBand(shown: Float): Float {
            val o = abs(shown)
            if (o >= RUBBER_BAND) return sign(shown) * MAX_EXCESS
            return sign(shown) * min(RUBBER_BAND * o / (RUBBER_BAND - o), MAX_EXCESS)
        }

        fun unitAlpha(distance: Float, committed: Boolean): Float {
            val shown = smoothstep(FADE_START, COMMIT_AT, distance)
            return if (committed) 1f - shown else shown
        }

        fun neighbourOf(position: Float, index: Int, count: Int): Int {
            val offset = position - index
            if (abs(offset) < FADE_START) return -1
            val neighbour = index + sign(offset).toInt()
            return if (neighbour in 0 until count) neighbour else -1
        }

        fun stepWidth(speedDpPerMs: Float, baseDp: Float): Float {
            val fast = ((abs(speedDpPerMs) - SLOW_DP_PER_MS) / (FAST_DP_PER_MS - SLOW_DP_PER_MS)).coerceIn(0f, 1f)
            return baseDp * (1f - fast * (1f - FAST_STEP_SHARE))
        }

        fun smooth(current: Float, target: Float, dtMs: Float): Float =
            current + (target - current) * (1f - exp(-dtMs / SMOOTHING_MS))

        fun shouldTick(travelSinceTickDp: Float, baseDp: Float, firstCommit: Boolean): Boolean =
            firstCommit || travelSinceTickDp >= baseDp

        fun leadingSections(topRows: Int, favoriteRows: Int): Int = if (topRows > favoriteRows) 2 else 1

        fun shiftedSection(section: Int, oldLeading: Int, newLeading: Int): Int =
            if (section < oldLeading) section else section + newLeading - oldLeading

        fun rowOf(section: Int, leading: Int, favoriteRows: Int, topRows: Int, blockStart: Int, spanCount: Int): Int = when {
            section <= 0 -> 0
            section < leading -> favoriteRows
            else -> topRows + blockStart / spanCount
        }

        fun landingColumn(blockStart: Int, blockEnd: Int, spanCount: Int): Int {
            val column = blockStart % spanCount
            return if (column != 0 && blockEnd - blockStart in 1 until spanCount) column else -1
        }

        private fun smoothstep(from: Float, to: Float, x: Float): Float {
            val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
    }
}
