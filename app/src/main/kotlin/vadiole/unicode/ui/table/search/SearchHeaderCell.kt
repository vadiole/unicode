package vadiole.unicode.ui.table.search

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.InsetDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.recyclerview.widget.RecyclerView
import vadiole.unicode.R
import vadiole.unicode.ui.common.SquircleDrawable
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.fontSemibold
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.rippleDrawable
import vadiole.unicode.ui.common.wrapContent

class SearchHeaderCell(context: Context) : LinearLayout(context) {
    private val title = TextView(context).apply {
        setPadding(16.dp(context), 8.dp(context), 16.dp(context), 8.dp(context))
        gravity = Gravity.CENTER_VERTICAL
        includeFontPadding = false
        typeface = fontRegular
        textSize = TEXT_SECONDARY
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(context.getColor(R.color.windowTextSecondary))
        ViewCompat.setAccessibilityHeading(this, true)
    }
    private val action = TextView(context).apply {
        gravity = Gravity.CENTER
        includeFontPadding = false
        typeface = fontSemibold
        textSize = TEXT_SECONDARY
        maxLines = 1
        setTextColor(context.getColor(R.color.windowTextPrimary))
        val inset = 4.dp(context)
        val mask = SquircleDrawable(10.dp(context)).apply { colors = ColorStateList.valueOf(Color.WHITE) }
        background = InsetDrawable(context.rippleDrawable(mask = mask), 0, inset, 0, inset)
        setPadding(12.dp(context), 0, 12.dp(context), 0)
        isClickable = true
        isFocusable = true
        visibility = GONE
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
            }
        })
    }
    private val plainHeight = 40.dp(context)
    private val actionHeight = 44.dp(context)

    init {
        layoutParams = RecyclerView.LayoutParams(matchParent, wrapContent)
        orientation = HORIZONTAL
        minimumHeight = plainHeight
        addView(title, linearParams(0, wrapContent, Gravity.CENTER_VERTICAL, weight = 1f))
        addView(action, linearParams(wrapContent, matchParent, marginRight = 4.dp(context)))
    }

    fun setText(@StringRes text: Int) {
        title.setText(text)
    }

    fun setAction(@StringRes text: Int, @StringRes description: Int, onClick: OnClickListener) {
        action.setText(text)
        action.contentDescription = context.getString(description)
        action.setOnClickListener(onClick)
        action.visibility = View.VISIBLE
        minimumHeight = actionHeight
    }

    fun clearAction() {
        action.setOnClickListener(null)
        action.visibility = View.GONE
        minimumHeight = plainHeight
    }
}
