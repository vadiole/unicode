package vadiole.unicode.ui.table

import kotlin.math.ln

class ZoomLadder(isLandscape: Boolean) {
    val steps: IntArray = if (isLandscape) intArrayOf(8, 10, 12, 16, 20, 24, 32) else intArrayOf(4, 5, 6, 8, 10, 12, 16)
    val logSteps = FloatArray(steps.size) { ln(steps[it].toFloat()) }
    val defaultIndex = 3
    val defaultColumns = steps[defaultIndex]
    val maxColumns = steps.last()
    val lastIndex = steps.lastIndex

    fun index(step: Int) = (defaultIndex + step).coerceIn(0, lastIndex)

    fun step(index: Int) = index - defaultIndex

    fun indexOf(columns: Int) = steps.indexOf(columns)

    fun next(index: Int, direction: Int) = if (direction == 0) defaultIndex else (index + direction).coerceIn(0, lastIndex)
}
