package vadiole.unicode.ui.settings

import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import vadiole.unicode.R
import vadiole.unicode.ui.common.SquircleDrawable
import vadiole.unicode.ui.common.TextField
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.groupRadius

class KeyboardTryField(context: Context) : TextField(context) {
    init {
        background = SquircleDrawable(groupRadius(context), color = context.getColor(R.color.layer1))
        hint = context.getString(R.string.keyboard_setup_try)
        minHeight = 48.dp(context)
        setPadding(16.dp(context), 10.dp(context), 16.dp(context), 10.dp(context))
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        maxLines = 4
    }
}
