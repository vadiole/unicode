package vadiole.unicode.ui.common

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import vadiole.unicode.R

interface GroupItem {
    fun setCorners(top: Boolean, bottom: Boolean)
}

class SettingsGroup(context: Context, items: List<View>, continuesCard: Boolean = false) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        items.forEachIndexed { index, item ->
            if (index > 0 || continuesCard) {
                addView(View(context).apply {
                    setBackgroundColor(context.getColor(R.color.layer0))
                }, linearParams(matchParent, hairline(context)))
            }
            val top = index == 0 && !continuesCard
            val bottom = index == items.lastIndex
            when (item) {
                is ActionCell -> item.setCorners(top, bottom)
                is ToggleCell -> item.cell.setCorners(top, bottom)
                is SliderCell -> item.setCorners(top, bottom)
                is GroupItem -> item.setCorners(top, bottom)
            }
            addView(item, linearParams(matchParent, wrapContent))
        }
    }

    fun setMiddleItemShown(item: View, shown: Boolean) {
        val visibility = if (shown) VISIBLE else GONE
        item.visibility = visibility
        getChildAt(indexOfChild(item) - 1).visibility = visibility
    }
}
