package vadiole.unicode.ui.common

import android.graphics.Rect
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
    marginBottom: Int = 0
): FrameLayout.LayoutParams {
    val margins = Rect(marginLeft, marginTop, marginRight, marginBottom)
    return frameParams(width, height, gravity, margins)
}

fun frameParams(
    width: Int,
    height: Int,
    gravity: Int = UNSPECIFIED_GRAVITY,
    margins: Rect = Rect()
): FrameLayout.LayoutParams {
    val layoutParams = FrameLayout.LayoutParams(width, height, gravity)
    layoutParams.setMargins(margins.left, margins.top, margins.right, margins.bottom)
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
    marginBottom: Int = 0
): LinearLayout.LayoutParams {
    val margins = Rect(marginLeft, marginTop, marginRight, marginBottom)
    return linearParams(width, height, gravity, weight, margins)
}

fun linearParams(
    width: Int,
    height: Int,
    gravity: Int = Gravity.NO_GRAVITY,
    weight: Float = 0f,
    margins: Rect = Rect()
): LinearLayout.LayoutParams {
    val layoutParams = LinearLayout.LayoutParams(width, height, weight)
    layoutParams.setMargins(margins.left, margins.top, margins.right, margins.bottom)
    layoutParams.gravity = gravity
    return layoutParams
}