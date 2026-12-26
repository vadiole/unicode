package vadiole.unicode.ui.common

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout

class ToggleCell(
    context: Context,
    label: String,
    checked: Boolean,
    onChanged: (Boolean) -> Unit,
) : FrameLayout(context) {
    val switch = ToggleSwitch(context).apply {
        setState(checked, animate = false)
        onToggle = onChanged
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    val cell = ActionCell(context, label).apply {
        setPaddingRelative(paddingStart, paddingTop, 84.dp(context), paddingBottom)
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
        addView(switch, frameParams(wrapContent, wrapContent, Gravity.END or Gravity.CENTER_VERTICAL, marginEnd = 16.dp(context)))
    }
}
