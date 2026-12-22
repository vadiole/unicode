package vadiole.unicode.ui.table

import kotlin.math.ln

class ZoomLadder(isLandscape: Boolean) {
    val steps: IntArray = if (isLandscape) intArrayOf(8, 12, 16, 20, 24, 32, 40, 48, 64) else intArrayOf(4, 6, 8, 10, 12, 16, 20, 24, 32)
    val logSteps = FloatArray(steps.size) { ln(steps[it].toFloat()) }
    val thresholds = FloatArray(steps.lastIndex) { ln((steps[it] + steps[it + 1]) / 2f) }
    val zoomInThresholds = FloatArray(steps.lastIndex) { ln(steps[it] * ZOOM_IN_SWAP) }
    val zoomOutThresholds = FloatArray(steps.lastIndex) { ln(steps[it] * ZOOM_OUT_SWAP) }
    val defaultIndex = 2
    val defaultColumns = steps[defaultIndex]
    val maxColumns = steps.last()
    val lastIndex = steps.lastIndex

    fun index(step: Int) = (defaultIndex + step).coerceIn(0, lastIndex)

    fun step(index: Int) = index - defaultIndex

    fun indexOf(columns: Int) = steps.indexOf(columns)

    fun next(index: Int, direction: Int) = if (direction == 0) defaultIndex else (index + direction).coerceIn(0, lastIndex)

    private companion object {
        const val ZOOM_IN_SWAP = 1.05f
        const val ZOOM_OUT_SWAP = 1.1f
    }
}
