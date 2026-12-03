package vadiole.unicode.ui.keyboard

import android.view.inputmethod.EditorInfo

fun lastCodePointLength(before: CharSequence): Int {
    val length = before.length
    if (length == 0) return 0
    return if (length >= 2 && before[length - 1].isLowSurrogate() && before[length - 2].isHighSurrogate()) 2 else 1
}

fun enterAction(imeOptions: Int, actionId: Int, hasActionLabel: Boolean): Int? {
    if (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return null
    if (hasActionLabel && actionId != EditorInfo.IME_ACTION_UNSPECIFIED) return actionId
    val action = imeOptions and EditorInfo.IME_MASK_ACTION
    return if (action == EditorInfo.IME_ACTION_NONE || action == EditorInfo.IME_ACTION_UNSPECIFIED) null else action
}

fun isLineBreak(codePoint: Int) = codePoint == 0x0A || codePoint == 0x0D
