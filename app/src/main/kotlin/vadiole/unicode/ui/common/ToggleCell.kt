package vadiole.unicode.ui.common

import android.content.Context
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import vadiole.unicode.R

class ToggleCell(
    context: Context,
    private val label: String,
    checked: Boolean,
    description: String? = null,
    onChanged: (Boolean) -> Unit,
) : FrameLayout(context) {
    val switch = ToggleSwitch(context).apply {
        setState(checked, animate = false)
        onToggle = onChanged
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    val cell = ActionCell(context, label).apply {
        setPadding(paddingLeft, paddingTop, 84.dp(context), paddingBottom)
        accessibilityDelegate = object : AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.Switch::class.java.name
                info.setToggleState(switch.isChecked)
            }
        }
        onClick = { switch.toggle() }
    }

    init {
        addView(cell, frameParams(matchParent, wrapContent))
        addView(switch, frameParams(wrapContent, wrapContent, Gravity.RIGHT or Gravity.CENTER_VERTICAL, marginRight = 16.dp(context)))
        if (description != null) setDescription(description)
    }

    fun setCellEnabled(enabled: Boolean) {
        cell.isEnabled = enabled
        cell.setTextColor(context.getColor(if (enabled) R.color.windowTextPrimary else R.color.windowTextSecondary))
        switch.isEnabled = enabled
        switch.alpha = if (enabled) 1f else DISABLED_ALPHA
    }

    fun setDescription(description: String) {
        cell.setLineSpacing(2f.dp(context), 1f)
        cell.hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NORMAL
        cell.text = SpannableStringBuilder(label).append('\n').append(description).apply {
            val start = label.length + 1
            val size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, TEXT_SECONDARY, resources.displayMetrics)
            setSpan(AbsoluteSizeSpan(size.toInt()), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(context.getColor(R.color.windowTextSecondary)), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
}
