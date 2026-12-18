package vadiole.unicode.ui.keyboard

import android.content.Context
import vadiole.unicode.ui.common.dp

object BottomRow {
    const val KEY = 46
    const val SQUARE = 52
    const val MODE = 44
    const val HALF = 3
    const val EDGE = 8
    const val GRID_TOP = 6
    const val PANEL_TOP = 3
    const val CORNER = KEY + GRID_TOP

    fun height(context: Context, top: Int): Int = KEY.dp(context) + top.dp(context) + EDGE.dp(context)

    fun cornerWidth(width: Int, padding: Int, spanCount: Int): Int = width - padding - (width - 2 * padding) * (spanCount - 1) / spanCount
}
