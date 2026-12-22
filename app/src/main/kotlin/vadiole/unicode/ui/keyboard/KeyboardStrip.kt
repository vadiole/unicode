package vadiole.unicode.ui.keyboard

import android.content.Context
import android.graphics.Canvas
import android.view.View
import androidx.annotation.ColorInt
import vadiole.unicode.ui.common.CollectionView
import vadiole.unicode.ui.common.ScrollEdgeDecoration
import vadiole.unicode.ui.common.dp

open class KeyboardStrip(context: Context) : CollectionView(context) {
    private val edge = ScrollEdgeDecoration(
        horizontal = true,
        startRamp = EDGE.dp(context).toFloat(),
        endRamp = EDGE.dp(context).toFloat(),
        blurSigma = KeyboardSurfaces.EDGE_BLUR_SIGMA.dp(context).toFloat(),
    )
    private val gestures = EdgeGestureExclusion(this)
    private val drawChildren: (Canvas) -> Unit = { super.dispatchDraw(it) }

    init {
        addItemDecoration(edge)
    }

    fun setEdgeColor(@ColorInt color: Int) {
        edge.setColor(color)
        invalidate()
    }

    override fun shouldDelayChildPressedState() = false

    override fun dispatchDraw(canvas: Canvas) = edge.drawChildren(canvas, this, drawChildren)

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        gestures.update()
    }

    override fun addChildrenForAccessibility(outChildren: ArrayList<View>) {
        val start = outChildren.size
        super.addChildrenForAccessibility(outChildren)
        outChildren.subList(start, outChildren.size).sortBy { getChildAdapterPosition(it) }
    }

    private companion object {
        const val EDGE = 16
    }
}
