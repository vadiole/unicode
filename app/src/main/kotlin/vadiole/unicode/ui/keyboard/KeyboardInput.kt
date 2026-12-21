package vadiole.unicode.ui.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.annotation.DrawableRes
import java.util.Locale
import vadiole.unicode.R

fun enterAction(imeOptions: Int, actionId: Int, hasActionLabel: Boolean): Int? {
    if (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return null
    if (hasActionLabel && actionId != EditorInfo.IME_ACTION_UNSPECIFIED) return actionId
    val action = imeOptions and EditorInfo.IME_MASK_ACTION
    return if (action == EditorInfo.IME_ACTION_NONE || action == EditorInfo.IME_ACTION_UNSPECIFIED) null else action
}

enum class EnterIcon(@DrawableRes val drawable: Int) {
    ENTER(R.drawable.ic_enter),
    SEND(R.drawable.ic_send),
    FORWARD(R.drawable.ic_arrow_forward),
    BACK(R.drawable.ic_arrow_back),
    DONE(R.drawable.ic_check),
}

fun enterIcon(action: Int?): EnterIcon = when (action) {
    EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_NEXT -> EnterIcon.FORWARD
    EditorInfo.IME_ACTION_SEND -> EnterIcon.SEND
    EditorInfo.IME_ACTION_PREVIOUS -> EnterIcon.BACK
    EditorInfo.IME_ACTION_DONE -> EnterIcon.DONE
    else -> EnterIcon.ENTER
}

fun isLineBreak(codePoint: Int) = codePoint == 0x0A || codePoint == 0x0D

fun isMultiLine(inputType: Int): Boolean =
    inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT && inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0

fun isPassword(inputType: Int): Boolean {
    val variation = inputType and InputType.TYPE_MASK_VARIATION
    return when (inputType and InputType.TYPE_MASK_CLASS) {
        InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD

        InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
        else -> false
    }
}

fun takesSymbols(inputType: Int): Boolean = when (inputType and InputType.TYPE_MASK_CLASS) {
    InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME -> false
    else -> !isPassword(inputType)
}

fun spokenName(name: String?, label: String): String =
    if (name.isNullOrBlank()) label.toList().joinToString(" ") else name.lowercase(Locale.ROOT)
