package vadiole.unicode.ui.common

import android.content.Context
import android.text.TextUtils
import android.view.View

interface StatusHost {
    fun announce(text: CharSequence)
}

fun View.announceStatus(text: CharSequence) {
    var parent = parent
    while (parent != null) {
        if (parent is StatusHost) {
            parent.announce(text)
            return
        }
        parent = parent.parent
    }
}

class LiveStatus(context: Context) : View(context) {
    private var spoken: CharSequence? = null
    private var next: CharSequence? = null
    private val show = Runnable {
        contentDescription = next
        postDelayed(clear, HOLD)
    }
    private val clear = Runnable { clear() }

    init {
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }

    fun say(text: CharSequence) {
        next = text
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
