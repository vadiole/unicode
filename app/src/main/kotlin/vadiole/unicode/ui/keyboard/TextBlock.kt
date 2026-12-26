package vadiole.unicode.ui.keyboard

import android.text.Layout

internal fun Layout.blockLeft(): Float {
    var left = width.toFloat()
    for (line in 0 until lineCount) left = minOf(left, getLineLeft(line))
    return left
}
