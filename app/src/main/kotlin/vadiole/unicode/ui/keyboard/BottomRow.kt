package vadiole.unicode.ui.keyboard

import android.content.Context
import vadiole.unicode.ui.common.dp

object BottomRow {
    const val KEY = 46
    const val SQUARE = 52
    const val HALF = 3
    const val EDGE = 8
    const val GRID_TOP = 6
    const val PANEL_TOP = 3

    fun height(context: Context, top: Int): Int = KEY.dp(context) + top.dp(context) + EDGE.dp(context)
}
