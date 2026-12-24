package vadiole.unicode.ui.table

import android.graphics.Paint
import vadiole.unicode.data.Block
import vadiole.unicode.data.lowerBound
import vadiole.unicode.ui.common.fontRegular

class BlockTitles(val starts: IntArray, val ends: IntArray, val names: Array<String>, val widthsEm: FloatArray, val isLocalized: Boolean = false) {
    val size: Int
        get() = starts.size

    fun lastStartedAt(codePoint: Int): Int = starts.lowerBound(codePoint + 1) - 1

    companion object {
        private const val EM_MEASURE_SIZE = 100f
        val EMPTY = BlockTitles(IntArray(0), IntArray(0), emptyArray(), FloatArray(0))

        private fun titlePaint() = Paint().apply {
            typeface = fontRegular
            textSize = EM_MEASURE_SIZE
        }

        fun localized(name: String) = BlockTitles(
            starts = intArrayOf(0),
            ends = intArrayOf(Int.MAX_VALUE),
            names = arrayOf(name),
            widthsEm = floatArrayOf(titlePaint().measureText(name) / EM_MEASURE_SIZE),
            isLocalized = true,
        )

        fun measure(blocks: Array<Block>): BlockTitles {
            val paint = titlePaint()
            return BlockTitles(
                starts = IntArray(blocks.size) { blocks[it].start },
                ends = IntArray(blocks.size) { blocks[it].end },
                names = Array(blocks.size) { blocks[it].name },
                widthsEm = FloatArray(blocks.size) { paint.measureText(blocks[it].name) / EM_MEASURE_SIZE },
            )
        }
    }
}
