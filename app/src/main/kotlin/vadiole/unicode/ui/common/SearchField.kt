package vadiole.unicode.ui.common

import android.content.Context
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Choreographer
import android.view.inputmethod.EditorInfo

class SearchField(context: Context, private val onQueryChanged: (String) -> Unit) : TextField(context) {
    private var lastInput = ""
    private var isReportScheduled = false
    private val choreographer = Choreographer.getInstance()
    private val reportQuery = Choreographer.FrameCallback {
        isReportScheduled = false
        val input = text.toString()
        if (input != lastInput) {
            lastInput = input
            onQueryChanged(input)
        }
    }
    private val textWatcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) = Unit

        override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) = Unit

        override fun afterTextChanged(s: Editable) {
            if (isReportScheduled) return
            isReportScheduled = true
            choreographer.postFrameCallback(reportQuery)
        }
    }

    init {
        background = null
        addTextChangedListener(textWatcher)
        isSingleLine = true
        isLongClickable = true
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        filters = arrayOf(InputFilter.LengthFilter(MAX_QUERY))
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        choreographer.removeFrameCallback(reportQuery)
        isReportScheduled = false
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        background?.state = if (isEnabled && isPressed) PRESSED_STATE else EMPTY_STATE
    }

    fun clearQuery() {
        lastInput = ""
        setText("")
    }

    private companion object {
        const val MAX_QUERY = 128
        val PRESSED_STATE = intArrayOf(android.R.attr.state_enabled, android.R.attr.state_pressed)
        val EMPTY_STATE = intArrayOf()
    }
}
