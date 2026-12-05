package vadiole.unicode.ui.common

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.TextView
import vadiole.unicode.R
import vadiole.unicode.data.config.Prototype

class PrototypeCell(context: Context, val prototype: Prototype, selected: Int, private val onSelected: (Int) -> Unit) : FrameLayout(context) {
    private val chipHeight = CHIP_HEIGHT.dp(context)
    private val chipInset = (TOUCH_HEIGHT.dp(context) - chipHeight) / 2
    private var current = selected
    private var forced: Int? = null

    val cell = ActionCell(context, prototype.title).apply {
        isClickable = false
        isFocusable = false
        gravity = Gravity.LEFT or Gravity.TOP
        setPadding(paddingLeft, 12.dp(context), paddingRight, TOUCH_HEIGHT.dp(context) + 6.dp(context))
    }

    private val chips = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(12.dp(context), 0, 12.dp(context), 0)
        prototype.options.forEachIndexed { index, option ->
            addView(chip(option, index == selected) { select(index) }, linearParams(wrapContent, TOUCH_HEIGHT.dp(context)))
        }
    }

    init {
        addView(cell, frameParams(matchParent, wrapContent))
        addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            addView(chips)
        }, frameParams(matchParent, wrapContent, Gravity.BOTTOM, marginBottom = 4.dp(context)))
    }

    fun setConstraint(forced: Int?, unavailable: Set<Int>, labels: Map<Int, String>) {
        this.forced = forced
        for (i in 0 until chips.childCount) {
            val chip = chips.getChildAt(i) as TextView
            val isAvailable = i !in unavailable
            chip.isEnabled = isAvailable
            chip.alpha = if (isAvailable) 1f else DISABLED_ALPHA
            chip.text = labels[i] ?: prototype.options[i]
        }
        showSelection()
    }

    private fun select(index: Int) {
        if (index == current && forced == null) return
        current = index
        forced = null
        showSelection()
        onSelected(index)
    }

    private fun showSelection() {
        val shown = forced ?: current
        for (i in 0 until chips.childCount) chips.getChildAt(i).isSelected = i == shown
    }

    private fun chip(label: String, isSelected: Boolean, onClick: () -> Unit) = TextView(context).apply {
        text = label
        textSize = TEXT_SECONDARY
        typeface = fontRegular
        gravity = Gravity.CENTER
        includeFontPadding = false
        maxLines = 1
        val radius = 10.dp(context)
        val fill = SquircleDrawable(radius).apply {
            colors = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf()),
                intArrayOf(context.getColor(R.color.windowTextPrimary), context.getColor(R.color.layer0)),
            )
        }
        val inset = 4.dp(context)
        background = context.rippleDrawable(InsetDrawable(fill, inset, chipInset, inset, chipInset), InsetDrawable(SquircleDrawable(radius), inset, chipInset, inset, chipInset))
        setPadding(inset + CHIP_PADDING.dp(context), 0, inset + CHIP_PADDING.dp(context), 0)
        setTextColor(
            ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf()),
                intArrayOf(context.getColor(R.color.layer1), context.getColor(R.color.windowTextPrimary)),
            ),
        )
        this.isSelected = isSelected
        setOnClickListener { onClick() }
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = RadioButton::class.java.name
                info.isCheckable = true
                @Suppress("DEPRECATION")
                info.isChecked = host.isSelected
                info.isSelected = false
            }
        }
    }

    private companion object {
        const val CHIP_HEIGHT = 32
        const val CHIP_PADDING = 14
        const val TOUCH_HEIGHT = 44
        const val DISABLED_ALPHA = 0.38f
    }
}
