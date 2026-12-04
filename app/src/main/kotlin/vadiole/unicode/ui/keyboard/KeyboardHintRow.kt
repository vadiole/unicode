package vadiole.unicode.ui.keyboard

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import vadiole.unicode.R
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.wrapContent

class KeyboardHintRow(context: Context, private val spanCount: Int) : TextView(context) {
    private val iconSize = ICON_SIZE.dp(context)
    private val verticalPadding = VERTICAL_PADDING.dp(context)
    private var cellWidth = -1

    init {
        layoutParams = RecyclerView.LayoutParams(matchParent, wrapContent)
        setTextColor(context.getColor(R.color.windowTextSecondary))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SECONDARY)
        typeface = fontRegular
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        includeFontPadding = false
        val star = context.getDrawable(R.drawable.ic_star)!!.mutate().apply {
            setTint(context.getColor(R.color.windowTextSecondary))
            setBounds(0, 0, iconSize, iconSize)
        }
        setCompoundDrawablesRelative(star, null, null, null)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val cell = MeasureSpec.getSize(widthMeasureSpec) / spanCount
        if (cell != cellWidth) {
            cellWidth = cell
            val start = maxOf(0, (cell - iconSize) / 2)
            setPaddingRelative(start, verticalPadding, start, verticalPadding)
            compoundDrawablePadding = maxOf(0, cell - start - iconSize)
            minHeight = cell
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private companion object {
        const val ICON_SIZE = 24
        const val VERTICAL_PADDING = 4
    }
}
