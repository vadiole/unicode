package vadiole.unicode.ui.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.os.Bundle
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.Button
import android.widget.SeekBar
import androidx.core.view.ViewCompat
import vadiole.unicode.R
import vadiole.unicode.ui.common.DISABLED_ALPHA
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.SquircleDrawable
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.TEXT_CAPTION
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.cancelTouches
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.fontSemibold
import vadiole.unicode.ui.common.formatNumber
import vadiole.unicode.ui.common.rippleDrawable
import vadiole.unicode.ui.common.showsLayoutBounds
import vadiole.unicode.ui.common.sp
import kotlin.math.roundToInt

internal class ResizeBar(context: Context, private val delegate: Delegate) : ViewGroup(context) {
    interface Delegate {
        fun onResetRows()
        fun onResizeDone()
        fun onStepRows(direction: Int): Boolean
    }

    private val resetButton = BarButton(context, context.getString(R.string.keyboard_resize_reset), fontRegular).apply {
        setOnClickListener { delegate.onResetRows() }
    }
    private val doneButton = BarButton(context, context.getString(R.string.keyboard_resize_done), fontSemibold).apply {
        setOnClickListener { delegate.onResizeDone() }
    }
    private val heightNode = HeightNode(context)
    private val grabberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.windowTextSecondary) }
    private val grabberRect = RectF()
    private val grabberTop = GRABBER_TOP.dp(context).toFloat()
    private val grabberHeight = GRABBER_HEIGHT.dp(context).toFloat()
    private val grabberWidth = GRABBER_WIDTH.dp(context).toFloat()
    private val grabberDragWidth = GRABBER_DRAG_WIDTH.dp(context).toFloat()
    private var grabberProgress = 0f
    private val grabberSpring = SpringAnimator(
        GRABBER_STIFFNESS,
        minVisibleChange = 0.005f,
        onUpdate = {
            grabberProgress = it
            invalidate()
        },
    )
    private val debugPaint = Paint().apply { color = DEBUG_BUTTON }

    var isInteractive = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) cancelTouches()
        }

    init {
        setWillNotDraw(false)
        addView(resetButton)
        addView(heightNode)
        addView(doneButton)
    }

    fun setRows(rows: Int, min: Int, max: Int, auto: Int) {
        heightNode.setRows(rows, min, max)
        val canReset = rows != auto
        if (resetButton.isEnabled == canReset) return
        val movesFocus = !canReset && resetButton.hasAccessibilityFocus
        resetButton.isEnabled = canReset
        resetButton.alpha = if (canReset) 1f else DISABLED_ALPHA
        if (movesFocus) focusHeight()
    }

    fun setDragging(dragging: Boolean) {
        grabberSpring.animateTo(if (dragging) 1f else 0f)
    }

    fun refreshSurface() {
        resetButton.refreshMask()
        doneButton.refreshMask()
    }

    @SuppressLint("AccessibilityFocus")
    fun focusHeight() {
        heightNode.post { if (heightNode.isShown) heightNode.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
    }

    fun isOnButton(x: Float, y: Float): Boolean = isInteractive && (resetButton.isEnabled && resetButton.contains(x, y) || doneButton.contains(x, y))

    private fun View.contains(x: Float, y: Float): Boolean = x >= left && x < right && y >= top && y < bottom

    override fun shouldDelayChildPressedState(): Boolean = false

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        (isInteractive || event.actionMasked != MotionEvent.ACTION_DOWN) && super.dispatchTouchEvent(event)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val maxText = height * MAX_TEXT_SHARE
        val buttonCap = (width * BUTTON_SHARE).toInt()
        resetButton.fit(buttonCap, maxText)
        doneButton.fit(buttonCap, maxText)
        val exactHeight = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
        resetButton.measure(MeasureSpec.makeMeasureSpec(resetButton.fittedWidth, MeasureSpec.EXACTLY), exactHeight)
        doneButton.measure(MeasureSpec.makeMeasureSpec(doneButton.fittedWidth, MeasureSpec.EXACTLY), exactHeight)
        val gap = (width - resetButton.fittedWidth - doneButton.fittedWidth).coerceAtLeast(0)
        heightNode.fit(gap, maxText, width / 2f - resetButton.fittedWidth)
        heightNode.measure(MeasureSpec.makeMeasureSpec(gap, MeasureSpec.EXACTLY), exactHeight)
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = right - left
        val height = bottom - top
        resetButton.layout(0, 0, resetButton.measuredWidth, height)
        doneButton.layout(width - doneButton.measuredWidth, 0, width, height)
        heightNode.layout(resetButton.measuredWidth, 0, width - doneButton.measuredWidth, height)
    }

    override fun onDraw(canvas: Canvas) {
        val half = (grabberWidth + (grabberDragWidth - grabberWidth) * grabberProgress) / 2f
        val center = width / 2f
        grabberRect.set(center - half, grabberTop, center + half, grabberTop + grabberHeight)
        grabberPaint.alpha = ((GRABBER_ALPHA + (1f - GRABBER_ALPHA) * grabberProgress) * 255).roundToInt()
        canvas.drawRoundRect(grabberRect, grabberHeight / 2f, grabberHeight / 2f, grabberPaint)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (!showsLayoutBounds) return
        canvas.drawRect(resetButton.left.toFloat(), 0f, resetButton.right.toFloat(), height.toFloat(), debugPaint)
        canvas.drawRect(doneButton.left.toFloat(), 0f, doneButton.right.toFloat(), height.toFloat(), debugPaint)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        grabberSpring.cancel()
        grabberSpring.value = 0f
        grabberProgress = 0f
    }

    private class FittedText(var text: String, typeface: Typeface, color: Int, tabular: Boolean = false) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            this.color = color
            if (tabular) fontFeatureSettings = "tnum"
        }
        var shown: CharSequence = text
            private set
        var width = 0f
            private set

        fun fit(maxWidth: Float, size: Float, minSize: Float) {
            paint.textSize = size
            val natural = paint.measureText(text)
            if (natural > maxWidth && size > minSize) paint.textSize = maxOf(minSize, size * maxWidth / natural)
            shown = TextUtils.ellipsize(text, paint, maxWidth.coerceAtLeast(0f), TextUtils.TruncateAt.END)
            width = paint.measureText(shown, 0, shown.length)
        }

        fun naturalWidth(size: Float): Float {
            paint.textSize = size
            return paint.measureText(text)
        }

        fun draw(canvas: Canvas, x: Float, height: Int) {
            canvas.drawText(shown, 0, shown.length, x, (height - paint.descent() - paint.ascent()) / 2f, paint)
        }
    }

    private class BarButton(context: Context, private val label: String, typeface: Typeface) : View(context) {
        private val text = FittedText(label, typeface, context.getColor(R.color.windowTextPrimary))
        private val padding = BUTTON_PADDING.dp(context)
        private val minWidth = MIN_BUTTON_WIDTH.dp(context)
        private val textSize = TEXT_BODY.sp(context)
        private val minTextSize = TEXT_CAPTION.sp(context)
        private val maskInsetX = MASK_INSET_X.dp(context)
        private val maskInsetY = MASK_INSET_Y.dp(context)
        var fittedWidth = 0
            private set
        var hasAccessibilityFocus = false
            private set

        init {
            isClickable = true
            isFocusable = true
            contentDescription = label
            refreshMask()
        }

        fun refreshMask() {
            val mask = SquircleDrawable(KeyboardSurfaces.CHIP_RADIUS.dp(context).toInt())
            background = context.rippleDrawable(mask = InsetDrawable(mask, maskInsetX, maskInsetY, maskInsetX, maskInsetY))
        }

        fun fit(cap: Int, maxText: Float) {
            val size = minOf(textSize, maxText)
            val natural = text.naturalWidth(size) + padding * 2
            fittedWidth = natural.toInt().coerceIn(minOf(minWidth, cap), cap)
            text.fit((fittedWidth - padding * 2).toFloat(), size, minOf(minTextSize, size))
        }

        override fun onDraw(canvas: Canvas) {
            text.draw(canvas, (width - text.width) / 2f, height)
        }

        override fun hasOverlappingRendering(): Boolean = false

        override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

        override fun onInitializeAccessibilityEvent(event: AccessibilityEvent) {
            super.onInitializeAccessibilityEvent(event)
            val type = event.eventType
            if (type == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED || type == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED) {
                hasAccessibilityFocus = type == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED
            }
        }
    }

    private inner class HeightNode(context: Context) : View(context) {
        private val label = FittedText("", fontRegular, context.getColor(R.color.windowTextSecondary), tabular = true)
        private val textSize = TEXT_SECONDARY.sp(context)
        private val minTextSize = TEXT_CAPTION.sp(context)
        private val accessibility = context.getSystemService(AccessibilityManager::class.java)
        private var rows = 0
        private var min = 0
        private var max = 0
        private var value = ""
        private var centerX = 0f
        private var announced: String? = null

        init {
            isFocusable = true
            contentDescription = context.getString(R.string.keyboard_height)
        }

        fun setRows(rows: Int, min: Int, max: Int) {
            this.min = min
            this.max = max
            if (rows == this.rows && value.isNotEmpty()) return
            this.rows = rows
            value = resources.getQuantityString(R.plurals.keyboard_rows, rows, resources.formatNumber(rows))
            label.text = value
            requestLayout()
            invalidate()
            announce()
        }

        fun fit(width: Int, maxText: Float, barCenter: Float) {
            val size = minOf(textSize, maxText)
            label.fit(width.toFloat(), size, minOf(minTextSize, size))
            val half = label.width / 2f
            centerX = if (barCenter - half >= 0f && barCenter + half <= width) barCenter else width / 2f
        }

        override fun onDraw(canvas: Canvas) {
            label.draw(canvas, centerX - label.width / 2f, height)
        }

        override fun hasOverlappingRendering(): Boolean = false

        private fun announce() {
            ViewCompat.setStateDescription(this, value)
            if (Build.VERSION.SDK_INT >= 30 || accessibility?.isEnabled != true || value == announced) return
            val isFirst = announced == null
            announced = value
            if (!isFirst) sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED)
        }

        override fun getAccessibilityClassName(): CharSequence = SeekBar::class.java.name

        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            @Suppress("DEPRECATION")
            info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
                AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, min.toFloat(), max.toFloat(), rows.toFloat(),
            )
            if (rows > min) info.addAction(AccessibilityAction.ACTION_SCROLL_BACKWARD)
            if (rows < max) info.addAction(AccessibilityAction.ACTION_SCROLL_FORWARD)
        }

        override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean = when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> delegate.onStepRows(1)
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> delegate.onStepRows(-1)
            else -> super.performAccessibilityAction(action, arguments)
        }
    }

    private companion object {
        const val GRABBER_TOP = 6
        const val GRABBER_HEIGHT = 4
        const val GRABBER_WIDTH = 32
        const val GRABBER_DRAG_WIDTH = 40
        const val GRABBER_STIFFNESS = 700f
        const val GRABBER_ALPHA = 0.5f
        const val BUTTON_PADDING = 12
        const val MIN_BUTTON_WIDTH = 64
        const val BUTTON_SHARE = 0.3f
        const val MAX_TEXT_SHARE = 0.45f
        const val MASK_INSET_X = 4
        const val MASK_INSET_Y = 4
        const val DEBUG_BUTTON = 0x3334C759
    }
}
