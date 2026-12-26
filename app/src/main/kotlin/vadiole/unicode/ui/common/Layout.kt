package vadiole.unicode.ui.common

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout

fun exactly(size: Int) = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)

const val matchParent = ViewGroup.LayoutParams.MATCH_PARENT
const val wrapContent = ViewGroup.LayoutParams.WRAP_CONTENT
private const val UNSPECIFIED_GRAVITY = -1

fun frameParams(
    width: Int,
    height: Int,
    gravity: Int = UNSPECIFIED_GRAVITY,
    marginLeft: Int = 0,
    marginTop: Int = 0,
    marginRight: Int = 0,
    marginBottom: Int = 0,
    marginStart: Int = 0,
    marginEnd: Int = 0
): FrameLayout.LayoutParams {
    val layoutParams = FrameLayout.LayoutParams(width, height, gravity)
    layoutParams.setMargins(marginLeft, marginTop, marginRight, marginBottom)
    layoutParams.setRelativeMargins(marginStart, marginEnd)
    return layoutParams
}

fun linearParams(
    width: Int,
    height: Int,
    gravity: Int = Gravity.NO_GRAVITY,
    weight: Float = 0f,
    marginLeft: Int = 0,
    marginTop: Int = 0,
    marginRight: Int = 0,
    marginBottom: Int = 0,
    marginStart: Int = 0,
    marginEnd: Int = 0
): LinearLayout.LayoutParams {
    val layoutParams = LinearLayout.LayoutParams(width, height, weight)
    layoutParams.setMargins(marginLeft, marginTop, marginRight, marginBottom)
    layoutParams.setRelativeMargins(marginStart, marginEnd)
    layoutParams.gravity = gravity
    return layoutParams
}

private fun ViewGroup.MarginLayoutParams.setRelativeMargins(start: Int, end: Int) {
    if (start == 0 && end == 0) return
    marginStart = start
    marginEnd = end
}
