package vadiole.unicode.ui.settings

import android.content.Context
import android.widget.FrameLayout
import kotlin.math.roundToInt

class FoldBox(context: Context, topPadding: Int) : FrameLayout(context) {
    var fraction = 1f
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    init {
        setPadding(0, topPadding, 0, 0)
    }

    fun setOpen(open: Boolean) {
        fraction = if (open) 1f else 0f
        visibility = if (open) VISIBLE else GONE
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (fraction >= 1f) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        setMeasuredDimension(measuredWidth, (measuredHeight * fraction).roundToInt())
    }
}
