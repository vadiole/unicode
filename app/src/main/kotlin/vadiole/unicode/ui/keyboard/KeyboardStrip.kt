package vadiole.unicode.ui.keyboard

import android.content.Context
import android.view.View
import vadiole.unicode.ui.common.CollectionView

open class KeyboardStrip(context: Context) : CollectionView(context) {
    private val gestures = EdgeGestureExclusion(this)

    override fun shouldDelayChildPressedState() = false

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        gestures.update()
    }

    override fun addChildrenForAccessibility(outChildren: ArrayList<View>) {
        val start = outChildren.size
        super.addChildrenForAccessibility(outChildren)
        outChildren.subList(start, outChildren.size).sortBy { getChildAdapterPosition(it) }
    }
}
