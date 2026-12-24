package vadiole.unicode.ui.keyboard

import kotlin.math.abs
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
        const val STEP_DP = 32f

        const val FADE_START = 0.5f
        const val COMMIT_AT = 0.6f
        const val MAX_EXCESS = 0.5f
        private const val RUBBER_BAND = 0.5f

        const val SETTLE_STIFFNESS = 900f

        private const val EPSILON = 1e-4f
        private const val QUARTER_TURN = (Math.PI / 2).toFloat()

        fun steps(dy: Float, stepHeight: Float): Float = -dy / stepHeight

        fun drumAngle(offset: Float, stepHeight: Float, radius: Float): Float =
            (offset * stepHeight / radius).coerceIn(-QUARTER_TURN, QUARTER_TURN)

        fun rubberBand(excess: Float): Float {
            val e = abs(excess)
            return sign(excess) * RUBBER_BAND * e / (RUBBER_BAND + e)
        }

        fun unRubberBand(shown: Float): Float {
            val o = abs(shown)
            if (o >= RUBBER_BAND) return sign(shown) * MAX_EXCESS
            return sign(shown) * min(RUBBER_BAND * o / (RUBBER_BAND - o), MAX_EXCESS)
        }

        fun leadingSections(topRows: Int, favoriteRows: Int, hasFavorites: Boolean): Int =
            (if (hasFavorites) 1 else 0) + (if (topRows > favoriteRows) 1 else 0)

        fun shiftedSection(section: Int, oldLeading: Int, newLeading: Int): Int =
            if (section < oldLeading) section else section + newLeading - oldLeading

        fun rowOf(section: Int, leading: Int, favoriteRows: Int, topRows: Int, blockStart: Int, spanCount: Int): Int = when {
            section >= leading -> topRows + blockStart / spanCount
            section <= 0 -> 0
            else -> favoriteRows
        }

        fun landingColumn(blockStart: Int, blockEnd: Int, spanCount: Int): Int {
            val column = blockStart % spanCount
            return if (column != 0 && blockEnd - blockStart in 1 until spanCount) column else -1
        }
    }
}
