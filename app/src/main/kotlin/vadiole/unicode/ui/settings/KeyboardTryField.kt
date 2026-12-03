package vadiole.unicode.ui.settings

import android.content.Context
import android.content.res.ColorStateList
import android.text.InputType
import android.util.TypedValue
import android.view.ContextMenu
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import vadiole.unicode.R
import vadiole.unicode.ui.common.SquircleDrawable
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.setCursorDrawable

class KeyboardTryField(context: Context) : EditText(context) {
    init {
        setCursorDrawable(R.drawable.cursor)
        setTextColor(context.getColor(R.color.windowTextPrimary))
        setHintTextColor(context.getColor(R.color.windowTextSecondary))
        highlightColor = context.getColor(R.color.windowTextSelection)
        background = SquircleDrawable(13.dp(context)).apply {
            colors = ColorStateList.valueOf(context.getColor(R.color.layer1))
        }
        hint = context.getString(R.string.keyboard_setup_try)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_BODY)
        typeface = fontRegular
        includeFontPadding = false
        gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
        minHeight = 48.dp(context)
        maxLines = 4
        setPadding(16.dp(context), 10.dp(context), 16.dp(context), 10.dp(context))
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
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
