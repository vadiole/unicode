package vadiole.unicode.ui.keyboard

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt

class KeyboardRows(val auto: Int, val max: Int, val rowHeight: Int) {
    val min: Int get() = MIN_ROWS
    val canResize: Boolean get() = max > min

    fun rows(stored: Int): Int = if (stored == AUTO) auto else stored.coerceIn(min, max)

    fun stored(rows: Int): Int = if (rows == auto) AUTO else rows

    fun soften(raw: Float): Float = when {
        raw > max -> max + rubberBand(raw - max)
        raw < min -> min + rubberBand(raw - min)
        else -> raw
    }

    fun snapTarget(liveRows: Float, current: Int): Int {
        val up = ceil(liveRows + 0.5f - SNAP_HYSTERESIS).toInt() - 1
        val down = floor(liveRows - 0.5f + SNAP_HYSTERESIS).toInt() + 1
        val target = when {
            up > current -> up
            down < current -> down
            else -> current
        }
        return target.coerceIn(min, max)
    }

    fun inflate(rows: Float): Float = (max + 0.5f - rows) * rowHeight

    fun stretchedHeight(): Int = inflate(0f).roundToInt()

    fun clipBottom(liveRows: Float): Int = (liveRows * rowHeight).roundToInt()

    fun touchLift(liveRows: Float, committedRows: Int): Float =
        inflate(committedRows.toFloat()) - inflate(maxOf(liveRows, committedRows.toFloat()))

    fun revealHeight(tableGroupHeight: Int, liveRows: Float): Int = tableGroupHeight - inflate(liveRows).roundToInt()

    fun insetOffset(stageHeight: Int, tableGroupHeight: Int, committedRows: Int): Int =
        stageHeight - tableGroupHeight + inflate(committedRows.toFloat()).roundToInt()

    companion object {
        const val AUTO = 0
        const val MIN_ROWS = 2
        const val MAX_ROWS = 8
        const val DEFAULT_SHARE = 0.40f
        const val DEFAULT_CAP = 6
        const val MAX_SHARE = 0.55f
        const val SNAP_HYSTERESIS = 0.1f

        fun of(screenHeight: Int, chrome: Int, rowHeight: Int, panelHeight: Int = 0): KeyboardRows {
            if (rowHeight <= 0) return KeyboardRows(MIN_ROWS, MIN_ROWS, rowHeight)
            val auto = fit(screenHeight, chrome, rowHeight, DEFAULT_SHARE).coerceIn(MIN_ROWS, DEFAULT_CAP)
            val max = fit(screenHeight, chrome, rowHeight, MAX_SHARE).coerceIn(auto, MAX_ROWS)
            val panelRows = ceil((panelHeight - chrome).toFloat() / rowHeight).toInt()
            return KeyboardRows(maxOf(auto, panelRows).coerceAtMost(max), max, rowHeight)
        }

        fun rowHeight(width: Int, horizontalPadding: Int, spanCount: Int): Int = (width - horizontalPadding) / spanCount

        fun rowHeightOrEstimate(measured: Int, estimated: Int): Int = if (measured > 0) measured else estimated

        fun maxRecentRows(rows: Int): Int = if (rows <= 3) 1 else 2

        fun settleVelocity(liveRows: Float, target: Float, velocity: Float, stiffness: Float): Float {
            val distance = target - liveRows
            if (distance * velocity <= 0f) return 0f
            return sign(velocity) * min(abs(velocity), sqrt(stiffness) * abs(distance))
        }

        fun rubberBand(over: Float): Float = 0.5f * (1f - 1f / (1f + 2f * abs(over))) * sign(over)

        private fun fit(screenHeight: Int, chrome: Int, rowHeight: Int, share: Float): Int =
            floor((screenHeight * share - chrome) / rowHeight).toInt()
    }
}
