package vadiole.unicode.ui.keyboard

import android.content.Context
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import vadiole.unicode.R
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.cancelTouches
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.linearParams

internal class ModeKeys(context: Context, private val onTap: (Panel) -> Unit) : LinearLayout(context) {
    private val half = BottomRow.HALF.dp(context)
    private val edge = BottomRow.EDGE.dp(context)
    private val searchWidth = edge + BottomRow.MODE.dp(context) + half
    private val stylesWidth = half * 2 + BottomRow.MODE.dp(context)
    private val searchKey = modeKey(Panel.SEARCH, R.drawable.ic_search, R.string.search_title, Rect(edge, BottomRow.PANEL_TOP.dp(context), half, edge))
    private val stylesKey = modeKey(Panel.STYLES, R.drawable.ic_letter_styles, R.string.keyboard_styles, Rect(half, BottomRow.PANEL_TOP.dp(context), half, edge))
    private val searchSpring = selectionSpring(searchKey)
    private val stylesSpring = selectionSpring(stylesKey)
    private var traversalTarget: View? = null
    private val spacers = ArrayList<View>(3)

    var isInteractive = true
        set(value) {
            if (field && !value) cancelTouches()
            field = value
        }

    val clusterWidth: Int
        get() = searchWidth + if (isStylesAvailable) stylesWidth else 0

    var isStylesAvailable: Boolean
        get() = stylesKey.visibility == VISIBLE
        set(value) {
            if (value == isStylesAvailable) return
            stylesKey.visibility = if (value) VISIBLE else GONE
            traversalTarget?.let { traverseBefore(it) }
            for (spacer in spacers) spacer.requestLayout()
        }

    init {
        orientation = HORIZONTAL
        val height = BottomRow.height(context, BottomRow.PANEL_TOP)
        addView(searchKey, linearParams(searchWidth, height))
        addView(stylesKey, linearParams(stylesWidth, height))
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        (isInteractive || event.actionMasked == MotionEvent.ACTION_CANCEL) && super.dispatchTouchEvent(event)

    fun spacer(): View = object : View(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
            setMeasuredDimension(clusterWidth, getDefaultSize(suggestedMinimumHeight, heightMeasureSpec))
    }.also { spacers += it }

    fun select(panel: Panel?, animate: Boolean) {
        select(searchKey, searchSpring, panel == Panel.SEARCH, animate)
        select(stylesKey, stylesSpring, panel == Panel.STYLES, animate)
    }

    fun traverseBefore(view: View) {
        traversalTarget = view
        stylesKey.accessibilityTraversalBefore = view.id
        searchKey.accessibilityTraversalBefore = if (isStylesAvailable) stylesKey.id else view.id
    }

    private fun select(key: KeyView, spring: SpringAnimator, selected: Boolean, animate: Boolean) {
        if (animate && key.isChecked != selected) key.keepPressLook(selected)
        key.isChecked = selected
        val target = if (selected) 1f else 0f
        if (animate) spring.animateTo(target) else spring.snapTo(target)
    }

    private fun modeKey(panel: Panel, @DrawableRes icon: Int, @StringRes description: Int, insets: Rect) = KeyView(
        context,
        icon = context.getDrawable(icon),
        insets = insets,
        flushable = false,
        onPress = { onTap(panel) },
    ).apply {
        id = generateViewId()
        isToggle = true
        contentDescription = context.getString(description)
    }

    private fun selectionSpring(key: KeyView) = SpringAnimator(
        KeyboardView.SLOT_IN_STIFFNESS,
        minVisibleChange = SELECTION_MIN_CHANGE,
        onUpdate = { key.selection = it },
    )

    private companion object {
        const val SELECTION_MIN_CHANGE = 0.004f
    }
}
