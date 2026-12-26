package vadiole.unicode.ui.common

import android.content.Context
import android.util.TypedValue
import android.view.ContextMenu
import android.view.Gravity
import android.view.MotionEvent
import android.widget.EditText
import vadiole.unicode.R

open class TextField(context: Context) : EditText(context) {
    init {
        setCursorDrawable(R.drawable.cursor)
        setTextColor(this.context.getColor(R.color.windowTextPrimary))
        setHintTextColor(this.context.getColor(R.color.windowTextSecondary))
        highlightColor = this.context.getColor(R.color.windowTextSelection)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_BODY)
        typeface = fontRegular
        includeFontPadding = false
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        textAlignment = TEXT_ALIGNMENT_VIEW_START
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) gateSystemHaptics()
        return super.onTouchEvent(event)
    }

    override fun onCreateContextMenu(menu: ContextMenu) {
        try {
            super.onCreateContextMenu(menu)
        } catch (e: RuntimeException) {
            // Honor Pad 9 API 34 theme resolves action mode icons to a pointer-icon: https://play.google.com/console/developers/4763171503902347202/app/4974791172247945696/vitals/crashes/5faded67c504eae0f9a9f71e8f64ccac/details
            menu.clear()
        }
    }
}
