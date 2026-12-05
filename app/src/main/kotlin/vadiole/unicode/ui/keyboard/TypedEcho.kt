package vadiole.unicode.ui.keyboard

import android.content.Context
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.LocaleSpan
import android.view.View
import android.view.accessibility.AccessibilityManager
import java.util.Locale
import vadiole.unicode.R

class TypedEcho(private val view: View, onTimeout: () -> Unit) {
    private var pendingCode = NONE
    private var tappedAt = 0L
    private var linger = LINGER
    private val timeout = Runnable(onTimeout)

    fun loadLinger(accessibility: AccessibilityManager) {
        linger = if (Build.VERSION.SDK_INT >= 29) {
            accessibility.getRecommendedTimeoutMillis(LINGER.toInt(), AccessibilityManager.FLAG_CONTENT_TEXT).toLong()
        } else {
            LINGER
        }
    }

    fun await(codePoint: Int, now: Long) {
        pendingCode = codePoint
        tappedAt = now
    }

    fun isAwaiting(codePoint: Int): Boolean = pendingCode == codePoint

    fun take(codePoint: Int, now: Long): Boolean {
        if (pendingCode != codePoint) return false
        pendingCode = NONE
        return isInTime(tappedAt, now)
    }

    fun restart() {
        view.removeCallbacks(timeout)
        view.postDelayed(timeout, linger)
    }

    fun clear() {
        pendingCode = NONE
        view.removeCallbacks(timeout)
    }

    companion object {
        private const val NONE = -1
        private const val SPACE = 0x20
        const val LINGER = 1500L
        const val LOOKUP_WINDOW = 300L

        fun echoes(codePoint: Int, label: String?): Boolean = label != null && codePoint != SPACE && !isLineBreak(codePoint)

        fun isInTime(tappedAt: Long, now: Long): Boolean = now - tappedAt in 0..LOOKUP_WINDOW
    }
}

class TypedStatus(context: Context) : View(context) {
    private var spoken: String? = null
    private var next: CharSequence? = null
    private val show = Runnable {
        contentDescription = next
        postDelayed(clear, HOLD)
    }
    private val clear = Runnable { clear() }

    init {
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }

    fun say(name: String) {
        val text = context.getString(R.string.keyboard_typed, name)
        val start = text.indexOf(name)
        next = SpannableString(text).apply {
            if (start >= 0) setSpan(LocaleSpan(Locale.ENGLISH), start, start + name.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        removeCallbacks(show)
        removeCallbacks(clear)
        val isRepeat = TextUtils.equals(text, spoken)
        spoken = text
        if (isRepeat) {
            contentDescription = null
            postDelayed(show, REPEAT_GAP)
        } else {
            show.run()
        }
    }

    fun clear() {
        removeCallbacks(show)
        removeCallbacks(clear)
        spoken = null
        next = null
        contentDescription = null
    }

    override fun onDetachedFromWindow() {
        clear()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val HOLD = 5000L
        const val REPEAT_GAP = 150L
    }
}
