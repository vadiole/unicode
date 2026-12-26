package vadiole.unicode.ui.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.Button
import android.widget.FrameLayout
import android.widget.PopupWindow
import vadiole.unicode.R
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.setRootDirection
import kotlin.math.hypot

class SearchScrim(private val anchor: View) {
    private val context: Context = anchor.context
    val stripHeight = STRIP_HEIGHT.dp(context)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val metrics = DisplayMetrics()
    private val screenLocation = IntArray(2)
    private val windowLocation = IntArray(2)
    private val gapPaint = Paint()
    private var isOpen = false
    private var isSuspended = false
    private var width = 0
    private var height = 0
    private var popupX = 0
    private var popupY = 0
    var delegate: Delegate? = null

    private val dim = object : View(context) {
        private var downX = 0f
        private var downY = 0f
        private var isTapping = false

        override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

        override fun hasOverlappingRendering() = false

        override fun performClick(): Boolean {
            super.performClick()
            if (!isOpen) return false
            delegate?.onScrimTap()
            return true
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    isTapping = isOpen && delegate?.onScrimDown() != true
                }
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> isTapping = false
                MotionEvent.ACTION_MOVE -> if (isTapping && hypot(event.x - downX, event.y - downY) > touchSlop) isTapping = false
                MotionEvent.ACTION_UP -> if (isTapping) {
                    isTapping = false
                    performClick()
                }
            }
            return true
        }
    }.apply {
        isClickable = true
        alpha = 0f
        contentDescription = context.getString(R.string.search_close)
    }
    private val root = FrameLayout(context).apply {
        setRootDirection(mirrors = false)
        addView(dim, frameParams(matchParent, matchParent))
    }
    private val popup = PopupWindow(root).apply {
        isFocusable = false
        isClippingEnabled = false
        animationStyle = 0
        setBackgroundDrawable(ColorDrawable(0))
    }
    private val spring = SpringAnimator(
        KeyboardView.PANEL_STIFFNESS,
        minVisibleChange = 0.004f,
        onUpdate = { dim.alpha = it },
        onEnd = { canceled -> if (!canceled && !isOpen) dismissPopup() },
    )
    private val place = Runnable { place() }

    init {
        refreshSurface()
        anchor.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (!isOpen) return@addOnLayoutChangeListener
            anchor.removeCallbacks(place)
            anchor.post(place)
        }
    }

    fun setOpen(open: Boolean, animate: Boolean) {
        if (open) isSuspended = false
        if (isOpen != open) {
            isOpen = open
            popup.isTouchable = open
            if (popup.isShowing) popup.update()
        }
        if (open) place()
        val target = if (open) 1f else 0f
        if (!animate) spring.snapTo(target) else if (spring.value != target || spring.isRunning) spring.animateTo(target)
    }

    fun suspend() {
        isSuspended = true
        anchor.removeCallbacks(place)
        spring.snapTo(if (isOpen) 1f else 0f)
        dismissPopup()
    }

    fun resume() {
        isSuspended = false
        place()
    }

    fun refreshSurface() {
        dim.setBackgroundColor(KeyboardSurfaces.scrim)
        gapPaint.color = KeyboardSurfaces.scrim
    }

    fun drawGap(canvas: Canvas, bottom: Float) {
        val progress = spring.value
        if (bottom <= 0f || progress <= 0f || !popup.isShowing) return
        gapPaint.alpha = ((KeyboardSurfaces.scrim ushr 24) * progress).toInt()
        canvas.drawRect(0f, 0f, anchor.width.toFloat(), bottom, gapPaint)
    }

    val canHostStrip: Boolean
        get() = isOpen && popup.isShowing && height >= stripHeight

    fun addStrip(strip: View) = root.addView(strip, frameParams(matchParent, stripHeight, Gravity.BOTTOM))

    fun alignStrip(strip: View, column: View) {
        column.getLocationOnScreen(screenLocation)
        val start = screenLocation[0]
        strip.setPadding(start, 0, maxOf(0, width - start - column.width), 0)
    }

    private fun place() {
        if (!isOpen || isSuspended || anchor.windowToken == null || anchor.windowVisibility != View.VISIBLE || anchor.height == 0) return
        anchor.getLocationOnScreen(screenLocation)
        anchor.getLocationInWindow(windowLocation)
        @Suppress("DEPRECATION")
        anchor.display?.getRealMetrics(metrics) ?: return
        val free = screenLocation[1]
        if (free <= 0) {
            dismissPopup()
            return
        }
        val x = windowLocation[0] - screenLocation[0]
        val y = windowLocation[1] - free
        val isSame = width == metrics.widthPixels && height == free && popupX == x && popupY == y
        if (popup.isShowing && isSame) return
        width = metrics.widthPixels
        height = free
        popupX = x
        popupY = y
        if (popup.isShowing) {
            popup.update(x, y, width, height)
            return
        }
        popup.width = width
        popup.height = height
        try {
            popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
        } catch (_: RuntimeException) {
            dismissPopup()
        }
    }

    private fun dismissPopup() {
        if (popup.isShowing) popup.dismiss()
    }

    interface Delegate {
        fun onScrimDown(): Boolean
        fun onScrimTap()
    }

    companion object {
        const val STRIP_HEIGHT = 44
    }
}
