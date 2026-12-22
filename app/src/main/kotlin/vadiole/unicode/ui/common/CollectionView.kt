package vadiole.unicode.ui.common

import android.content.Context
import android.os.Build
import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs

open class CollectionView(context: Context) : RecyclerView(context) {

    var isScrollEnabled = true
    var keepsRowsUnderPadding = false
    var underlapBottom = 0

    init {
        overScrollMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            OVER_SCROLL_ALWAYS
        } else {
            OVER_SCROLL_NEVER
        }
        clipToPadding = false
        clipChildren = false
        itemAnimator = null
        super.setHasFixedSize(true)
    }

    abstract class Adapter : RecyclerView.Adapter<Cell>()

    class Cell(cell: View) : ViewHolder(cell)

    override fun canScrollVertically(direction: Int): Boolean {
        return isScrollEnabled && super.canScrollVertically(direction)
    }

    override fun canScrollHorizontally(direction: Int): Boolean {
        return isScrollEnabled && super.canScrollHorizontally(direction)
    }

    override fun scrollBy(x: Int, y: Int) {
        // Xiaomi scroll-to-top passes the whole distance at once and binding every row in between is an ANR: https://play.google.com/console/developers/4763171503902347202/app/4974791172247945696/vitals/crashes/9006a8236fed534a07b98b451460c48c/details
        if (abs(y.toLong()) <= height.toLong() * MAX_SCROLL_VIEWPORTS || !jumpBy(y)) super.scrollBy(x, y)
    }

    private fun jumpBy(dy: Int): Boolean {
        val layoutManager = layoutManager as? LinearLayoutManager ?: return false
        val itemCount = adapter?.itemCount ?: 0
        val range = computeVerticalScrollRange()
        if (itemCount == 0 || range <= 0 || isLayoutSuppressed) return false
        stopScroll()
        val target = computeVerticalScrollOffset() + dy.toLong()
        val rowHeight = range.toFloat() / itemCount
        when {
            target <= 0 -> layoutManager.scrollToPositionWithOffset(0, 0)
            target >= range - computeVerticalScrollExtent() -> layoutManager.scrollToPositionWithOffset(itemCount - 1, 0)
            else -> {
                val position = (target / rowHeight).toInt().coerceAtMost(itemCount - 1)
                layoutManager.scrollToPositionWithOffset(position, (position * rowHeight - target).toInt())
            }
        }
        return true
    }

    override fun addChildrenForAccessibility(outChildren: ArrayList<View>) {
        val start = outChildren.size
        super.addChildrenForAccessibility(outChildren)
        if (keepsRowsUnderPadding) outChildren.subList(start, outChildren.size).removeAll { isUnderPadding(it) }
    }

    private fun isUnderPadding(view: View): Boolean {
        var child = view
        while (child.parent !== this) child = child.parent as? View ?: return false
        val center = child.top + child.translationY + child.height / 2f
        return center < paddingTop || center > height - underlapBottom
    }

    private companion object {
        const val MAX_SCROLL_VIEWPORTS = 3
    }
}
