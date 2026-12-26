package vadiole.unicode.ui.common

import android.graphics.Canvas
import android.graphics.Rect
import androidx.recyclerview.widget.RecyclerView
import android.graphics.Paint
import vadiole.unicode.R

class CollectionItemDecoration(
    private val startPadding: Float = 0f,
) : RecyclerView.ItemDecoration() {
    private val bounds = Rect()
    private var dividerPaint: Paint? = null
    override fun onDraw(c: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        val dividerPaint = dividerPaint ?: Paint().apply {
            strokeWidth = 1f
            color = parent.context.getColor(R.color.windowDivider)
        }.also { dividerPaint = it }
        val isRtl = parent.isRtl
        val left = parent.paddingLeft + if (isRtl) 0f else startPadding
        val right = parent.width - parent.paddingRight - if (isRtl) startPadding else 0f
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i)
            if (parent.getChildAdapterPosition(child) == state.itemCount - 1) continue
            parent.getDecoratedBoundsWithMargins(child, bounds)
            val yCoord: Float = bounds.bottom + child.translationY
            c.drawLine(left, yCoord, right, yCoord, dividerPaint)
        }
    }
}