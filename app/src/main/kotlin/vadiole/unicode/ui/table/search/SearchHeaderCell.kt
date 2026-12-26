package vadiole.unicode.ui.table.search

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.RecyclerView
import vadiole.unicode.R
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.wrapContent

class SearchHeaderCell(context: Context) : LinearLayout(context) {
    private val title = TextView(context).apply {
        setPadding(16.dp(context), 8.dp(context), 16.dp(context), 8.dp(context))
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        textAlignment = TEXT_ALIGNMENT_VIEW_START
        includeFontPadding = false
        typeface = fontRegular
        textSize = TEXT_SECONDARY
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(context.getColor(R.color.windowTextSecondary))
        ViewCompat.setAccessibilityHeading(this, true)
    }

    init {
        layoutParams = RecyclerView.LayoutParams(matchParent, wrapContent)
        orientation = HORIZONTAL
        minimumHeight = 44.dp(context)
        addView(title, linearParams(0, wrapContent, Gravity.CENTER_VERTICAL, weight = 1f))
    }

    fun setText(@StringRes text: Int) {
        title.setText(text)
    }
}
