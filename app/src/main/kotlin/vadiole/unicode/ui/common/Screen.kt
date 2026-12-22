package vadiole.unicode.ui.common

import android.content.Context
import android.os.Bundle
import android.util.Log
import android.widget.FrameLayout
import android.widget.Toast
import vadiole.unicode.R
import vadiole.unicode.data.Tasks

abstract class Screen(context: Context) : FrameLayout(context) {
    protected val tasks = Tasks { throwable ->
        Toast.makeText(context, throwable.localizedMessage ?: context.getString(R.string.error_unknown), Toast.LENGTH_SHORT).show()
        Log.e("Screen", throwable.message ?: "unknown error", throwable)
    }

    init {
        isMotionEventSplittingEnabled = false
        isClickable = true
        isFocusable = true
    }

    open fun onBackStarted() = Unit

    open fun saveScreenState(out: Bundle) = Unit

    open fun restoreScreenState(state: Bundle) = Unit

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        tasks.cancelAll()
    }
}
