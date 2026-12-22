package vadiole.unicode.ui.common

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat

private var enabled: Boolean = true
private val ENABLE_AGAIN = object : Runnable {
    override fun run() {
        enabled = true
    }
}

var <T : View> T.onClick: T.() -> Unit
    @Deprecated("There is no getter for onClick")
    get() = throw Exception()
    set(action) = setOnClickListener { view ->
        if (enabled) {
            enabled = false
            view.post(ENABLE_AGAIN)
            @Suppress("UNCHECKED_CAST")
            action.invoke(view as T)
        }
    }

var <T : View> T.onLongClick: T.() -> Unit
    @Deprecated("There is no getter for onLongClick")
    get() = throw Exception()
    set(action) = setOnLongClickListener { view ->
        view.gateSystemHaptics()
        @Suppress("UNCHECKED_CAST")
        action.invoke(view as T)
        true
    }

fun View.hideKeyboard() {
    try {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        if (!imm.isActive) {
            return
        }
        imm.hideSoftInputFromWindow(windowToken, 0)
    } catch (e: Exception) {
        Log.e("KEYBOARD", "hideKeyboard failed:", e)
    }
}

fun View.windowInsetsController(): WindowInsetsControllerCompat =
    WindowCompat.getInsetsController((context as Activity).window, this)

val View.showsLayoutBounds: Boolean
    get() = Build.VERSION.SDK_INT >= 30 && isShowingLayoutBounds

fun AccessibilityNodeInfo.setToggleState(checked: Boolean) {
    isCheckable = true
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
        setChecked(if (checked) AccessibilityNodeInfo.CHECKED_STATE_TRUE else AccessibilityNodeInfo.CHECKED_STATE_FALSE)
    } else {
        @Suppress("DEPRECATION")
        isChecked = checked
    }
}

fun VelocityTracker.addRawMovement(event: MotionEvent) {
    val offsetX = event.rawX - event.x
    val offsetY = event.rawY - event.y
    event.offsetLocation(offsetX, offsetY)
    try {
        addMovement(event)
    } finally {
        event.offsetLocation(-offsetX, -offsetY)
    }
}

fun View.cancelTouches() {
    val now = SystemClock.uptimeMillis()
    val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
    dispatchTouchEvent(event)
    event.recycle()
}
