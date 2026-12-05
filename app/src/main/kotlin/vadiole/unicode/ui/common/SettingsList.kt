package vadiole.unicode.ui.common

import android.content.Context
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener
import androidx.core.view.updatePadding
import vadiole.unicode.R

class SettingsList(context: Context) : ScrollView(context) {
    private val maxContentWidth = maxContentWidth(context)
    private var sideInset = 0
    private val content = object : LinearLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = minOf(MeasureSpec.getSize(widthMeasureSpec) - sideInset * 2, maxContentWidth)
            super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightMeasureSpec)
        }
    }.apply {
        orientation = LinearLayout.VERTICAL
    }
    private val bottomPadding = 24.dp(context)
    private val focusedRect = Rect()
    private var imeBottom = 0
    var suppressReveal = false
        set(value) {
            field = value
            if (value) removeCallbacks(revealFocusedRunnable)
        }
    private val revealFocusedRunnable = Runnable {
        val focused = findFocus() ?: return@Runnable
        focusedRect.set(0, 0, focused.width, focused.height)
        offsetDescendantRectToMyCoords(focused, focusedRect)
        val delta = focusedRect.bottom - scrollY - revealBottom
        if (delta > 0) smoothScrollBy(0, delta)
    }

    init {
        isFillViewport = true
        clipToPadding = false
        addView(content, frameParams(matchParent, wrapContent, gravity = Gravity.CENTER_HORIZONTAL))
        setOnApplyWindowInsetsListener(this) { _, insets ->
            sideInset = maxOf(insets.systemBarsAndCutout.left, insets.systemBarsAndCutout.right)
            content.requestLayout()
            content.updatePadding(bottom = bottomPadding + maxOf(insets.navigationBars.bottom, insets.ime.bottom))
            val grew = insets.ime.bottom > imeBottom
            imeBottom = insets.ime.bottom
            if (grew) revealFocused()
            insets
        }
    }

    fun add(view: View, marginTop: Int = 16.dp(context), gravity: Int = Gravity.NO_GRAVITY, width: Int = matchParent, height: Int = wrapContent, marginBottom: Int = 0, index: Int = -1) {
        val margin = 16.dp(context)
        content.addView(view, index, linearParams(width, height, gravity, marginLeft = margin, marginTop = marginTop, marginRight = margin, marginBottom = marginBottom))
    }

    fun indexOf(view: View): Int = content.indexOfChild(view)

    fun remove(view: View) = content.removeView(view)

    fun scrollAnchor(): IntArray {
        if (scrollY > 0) {
            for (i in 0 until content.childCount) {
                val child = content.getChildAt(i)
                if (child.visibility != View.GONE && child.bottom > scrollY) return intArrayOf(i, scrollY - child.top)
            }
        }
        return intArrayOf(-1, 0)
    }

    fun scrollToAnchor(index: Int, offset: Int) {
        var i = index
        var childOffset = offset
        while (i < content.childCount && content.getChildAt(i).visibility == View.GONE) {
            i++
            childOffset = 0
        }
        val child = content.getChildAt(i) ?: return
        scrollTo(0, (child.top + minOf(childOffset, child.height)).coerceIn(0, maxScrollY))
    }

    val maxScrollY: Int
        get() = maxOf(0, content.height - height)

    val isImeShown: Boolean
        get() = imeBottom > 0

    val revealBottom: Int
        get() = height - imeBottom - bottomPadding

    fun stopScroll() = fling(0)

    fun revealFocused() {
        if (imeBottom == 0 || suppressReveal) return
        removeCallbacks(revealFocusedRunnable)
        post(revealFocusedRunnable)
    }

    fun addFootnote(text: String): TextView = makeFootnote(text).also { add(it, marginTop = 8.dp(context)) }

    fun makeHeader(text: String): TextView = makeFootnote(text).apply {
        typeface = fontSemibold
        ViewCompat.setAccessibilityHeading(this, true)
    }

    fun makeFootnote(text: CharSequence): TextView = TextView(context).apply {
        this.text = text
        textSize = TEXT_SECONDARY
        typeface = fontRegular
        includeFontPadding = false
        setTextColor(context.getColor(R.color.windowTextSecondary))
        setPadding(16.dp(context), 0, 16.dp(context), 0)
    }
}
