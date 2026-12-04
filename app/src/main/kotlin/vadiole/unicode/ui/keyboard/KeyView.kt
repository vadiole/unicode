package vadiole.unicode.ui.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import vadiole.unicode.R
import vadiole.unicode.ui.common.FloatingSurfaceDrawable
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.addSquircle
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.rippleDrawable
import vadiole.unicode.ui.common.sp

class KeyView(
    context: Context,
    icon: Drawable? = null,
    label: String? = null,
    private val repeats: Boolean = false,
    cornerRadius: Float = 14f,
    private val labelSize: Float = TEXT_SECONDARY,
    @ColorRes labelColor: Int = R.color.windowTextSecondary,
    flat: Boolean = false,
    private val insets: Rect = Rect(),
    private val extendLeft: Float = 0f,
    private val extendRight: Float = 0f,
    private val roll: KeyRoll? = null,
    private val preview: KeyPreview? = null,
    private val firesOnUp: Boolean = true,
    private val flushable: Boolean = true,
    private val holdDelay: Long = ViewConfiguration.getLongPressTimeout().toLong(),
    private val holdHaptic: Boolean = true,
    private val firesAfterHold: Boolean = false,
    private val onPress: () -> Unit,
    private val onHold: (() -> Unit)? = null,
) : View(context) {
    var onDown: (() -> Unit)? = null
    var onRelease: (() -> Unit)? = null
    var onAccessibilityClick: (() -> Unit)? = null
    var onHoldEnd: (() -> Unit)? = null
    var onAccessibilityFocusCleared: (() -> Unit)? = null
    var touchX = 0f
        private set
    var touchY = 0f
        private set
    val isHolding: Boolean
        get() = isHeld && isPressed
    private var tracker: HoldTracker? = null
    private val radius = cornerRadius.dp(context)
    private val iconSize = 24.dp(context)
    private var icon: Drawable? = null
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val inkBounds = Rect()
    private var inkTarget = -1f
    private var current = LabelSlot()
    private var previous = LabelSlot()
    private var morph = 1f
    private var currentFrom = 1f
    private var previousFrom = 0f
    val label: String?
        get() = current.text
    val currentTag: Int
        get() = current.tag
    val previousTag: Int
        get() = previous.tag
    val isCrossfading: Boolean
        get() = morph < 1f && previousFrom > 0f
    private val maskRect = RectF()
    private val maskPath = Path()
    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mask = object : Drawable() {
        override fun onBoundsChange(bounds: Rect) {
            maskRect.set(bounds)
            maskPath.rewind()
            maskPath.addSquircle(maskRect, radius)
        }

        override fun draw(canvas: Canvas) = canvas.drawPath(maskPath, maskPaint)
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
    private val surfaceRect = RectF()
    private val surface = FloatingSurfaceDrawable(context, { bounds, borderInset, surfacePath, borderPath ->
        surfaceRect.set(bounds)
        surfacePath.addSquircle(surfaceRect, radius)
        surfaceRect.inset(borderInset, borderInset)
        borderPath.addSquircle(surfaceRect, radius - borderInset)
    })
    private val key = context.rippleDrawable(content = if (flat) null else surface, mask = mask).apply {
        callback = this@KeyView
    }
    private val keyBounds = Rect()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val pressInset = PRESS_INSET.dp(context)
    private var pressScaleX = 1f
    private var pressScaleY = 1f
    private val pressSpring = SpringAnimator(PRESS_STIFFNESS, minVisibleChange = 0.002f, value = 0f, onUpdate = { applyPress(it) })
    private var isDown = false
    private var isHeld = false
    private var isPending = false
    var isRepeating = false
        private set
    private var repeatTick = 0
    private val holdRunnable = object : Runnable {
        override fun run() {
            if (repeats) {
                isRepeating = true
                repeat(KeyRepeat.count(repeatTick++)) { onPress() }
                postDelayed(this, KeyRepeat.INTERVAL)
            } else {
                isHeld = true
                if (holdHaptic) performLongClick() else onHold?.invoke()
            }
        }
    }

    init {
        isClickable = true
        isFocusable = true
        if (icon != null) setIcon(icon)
        if (label != null) {
            setLabel(label, context.getColor(labelColor))
            contentDescription = label
        }
        if (onHold != null && holdHaptic) {
            setOnLongClickListener {
                onHold.invoke()
                true
            }
        }
    }

    fun setIcon(drawable: Drawable) {
        icon = drawable.mutate().apply { setTint(context.getColor(R.color.windowTextPrimary)) }
        placeIcon()
        invalidate()
    }

    fun setLabel(text: String?, @ColorInt color: Int, inkReference: String? = null, tag: Int = current.tag) {
        current.tag = tag
        if (current.matches(text, color, inkReference)) return
        current.set(text, color, inkReference)
        measure(current)
        invalidate()
    }

    fun setPreviousLabel(text: String?, @ColorInt color: Int, inkReference: String? = null) {
        if (!previous.matches(text, color, inkReference)) {
            previous.set(text, color, inkReference)
            measure(previous)
            invalidate()
        }
        if (isCrossfading && previous.matches(current.text, current.color, current.inkReference)) {
            val visible = minOf(1f, currentAlpha() + previousAlpha())
            currentFrom = (visible - morph) / (1f - morph)
            previousFrom = 0f
        }
    }

    fun crossfadeTo(tag: Int, text: String?, @ColorInt color: Int, inkReference: String?) {
        val currentVisible = currentAlpha()
        val previousVisible = previousAlpha()
        when {
            current.matches(text, color, inkReference) -> {
                currentFrom = currentVisible
                previousFrom = previousVisible
            }

            previous.matches(text, color, inkReference) -> {
                val swap = current
                current = previous
                previous = swap
                currentFrom = previousVisible
                previousFrom = currentVisible
            }

            else -> {
                if (currentVisible >= previousVisible) {
                    val swap = previous
                    previous = current
                    current = swap
                    previousFrom = currentVisible
                } else {
                    previousFrom = previousVisible
                }
                current.set(text, color, inkReference)
                measure(current)
                currentFrom = 0f
            }
        }
        current.tag = tag
        morph = 0f
        invalidate()
    }

    fun snapLabel() {
        if (morph == 1f && previousFrom == 0f) return
        morph = 1f
        currentFrom = 1f
        previousFrom = 0f
        previous.tag = current.tag
        invalidate()
    }

    private fun currentAlpha(): Float = currentFrom + (1f - currentFrom) * morph

    private fun previousAlpha(): Float = previousFrom * (1f - morph)

    fun startTracking(tracker: HoldTracker) {
        this.tracker = tracker
        isPending = false
        preview?.hide(this)
    }

    fun stopTracking() {
        tracker = null
    }

    fun getKeyBounds(out: Rect) {
        out.set(keyBounds)
    }

    fun setMorph(progress: Float) {
        if (morph == progress) return
        morph = progress
        invalidate()
    }

    private fun measure(slot: LabelSlot) {
        val text = slot.text ?: return
        val base = labelSize.sp(context)
        var size = base
        labelPaint.textSize = base
        val maxWidth = keyBounds.width() * MAX_LABEL_WIDTH
        val width = labelPaint.measureText(text)
        if (maxWidth > 0f && width > maxWidth) size = base * maxWidth / width
        val reference = slot.inkReference
        if (reference != null) {
            if (inkTarget < 0f) {
                labelPaint.getTextBounds(X_HEIGHT_SAMPLE, 0, 1, inkBounds)
                inkTarget = inkBounds.height() * INK_SHARE
            }
            val target = inkTarget
            labelPaint.textSize = size
            labelPaint.getTextBounds(reference, 0, reference.length, inkBounds)
            if (inkBounds.height() > 0) size = minOf(size, size * target / inkBounds.height())
            labelPaint.textSize = size
            labelPaint.getTextBounds(reference, 0, reference.length, inkBounds)
            slot.dy = -inkBounds.exactCenterY()
            labelPaint.getTextBounds(text, 0, text.length, inkBounds)
            slot.dx = labelPaint.measureText(text) / 2f - inkBounds.exactCenterX()
        } else {
            labelPaint.textSize = size
            slot.dx = 0f
            slot.dy = -(labelPaint.descent() + labelPaint.ascent()) / 2f
        }
        slot.size = size
    }

    private fun placeIcon() {
        val left = keyBounds.centerX() - iconSize / 2
        val top = keyBounds.centerY() - iconSize / 2
        icon?.setBounds(left, top, left + iconSize, top + iconSize)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val unit = (w - (layoutParams?.width ?: 0).coerceAtLeast(0)) / (1f + extendLeft + extendRight)
        keyBounds.set(
            (unit * extendLeft).toInt() + insets.left,
            insets.top,
            w - (unit * extendRight).toInt() - insets.right,
            h - insets.bottom,
        )
        key.bounds = keyBounds
        placeIcon()
        measure(current)
        measure(previous)
        applyPress(pressSpring.value)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchX = event.x
                touchY = event.y
                roll?.press(this)
                isDown = true
                onDown?.invoke()
                isPressed = true
                animatePress(true)
                isHeld = false
                isRepeating = false
                isPending = !repeats && firesOnUp
                key.setHotspot(event.x, event.y)
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                if (repeats) onPress()
                val label = current.text
                if (label != null) preview?.show(this, label, isAbbreviation = false, isLetter = true, keyBounds.exactCenterX(), keyBounds.top.toFloat())
                if (repeats) {
                    repeatTick = 0
                    postDelayed(holdRunnable, KeyRepeat.START)
                } else if (onHold != null) {
                    postDelayed(holdRunnable, holdDelay)
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (roll != null && isPressed && !repeats && firesOnUp && flushable) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    flush()
                    isPending = true
                }
            }

            MotionEvent.ACTION_MOVE -> {
                touchX = event.x
                touchY = event.y
                val tracking = tracker
                if (tracking != null) {
                    tracking.onMove(event.x, event.y)
                } else if (isPressed && !isRepeating && isOutside(event.x, event.y)) {
                    release()
                }
            }

            MotionEvent.ACTION_UP -> {
                takeTracker()?.onCommit()
                val fire = isPressed && isPending && (!isHeld || firesAfterHold)
                preview?.hide(this, delayed = true)
                release(hidePreview = false)
                if (fire) performClick()
            }

            MotionEvent.ACTION_CANCEL -> release()
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        onPress()
        return true
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val hook = onAccessibilityClick
        if (action != AccessibilityNodeInfo.ACTION_CLICK || hook == null) return super.performAccessibilityAction(action, arguments)
        if (!isEnabled) return false
        hook()
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED)
        return true
    }

    override fun onInitializeAccessibilityEvent(event: AccessibilityEvent) {
        super.onInitializeAccessibilityEvent(event)
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED) onAccessibilityFocusCleared?.invoke()
    }

    override fun setEnabled(enabled: Boolean) {
        if (enabled == isEnabled) return
        super.setEnabled(enabled)
        if (!enabled) release()
        invalidate()
    }

    internal fun flush() {
        takeTracker()?.let {
            it.onCommit()
            return
        }
        if (!flushable) {
            release()
            return
        }
        if (!repeats) removeCallbacks(holdRunnable)
        if (isPending) {
            isPending = false
            performClick()
        }
        endHold()
    }

    private fun takeTracker(): HoldTracker? {
        val tracking = tracker
        tracker = null
        return tracking
    }

    private fun endHold() {
        if (!isHeld) return
        isHeld = false
        onHoldEnd?.invoke()
    }

    private fun isOutside(x: Float, y: Float): Boolean =
        x < -touchSlop || y < -touchSlop || x > width + touchSlop || y > height + touchSlop

    private fun animatePress(pressed: Boolean) {
        pressSpring.stiffness = if (pressed) PRESS_STIFFNESS else RELEASE_STIFFNESS
        pressSpring.animateTo(if (pressed) 1f else 0f)
    }

    private fun applyPress(progress: Float) {
        val keyWidth = keyBounds.width()
        val keyHeight = keyBounds.height()
        pressScaleX = if (keyWidth > 0) 1f - progress * 2f * pressInset / keyWidth else 1f
        pressScaleY = if (keyHeight > 0) 1f - progress * 2f * pressInset / keyHeight else 1f
        invalidate()
    }

    private fun release(hidePreview: Boolean = true) {
        takeTracker()?.onCancel()
        if (hidePreview) preview?.hide(this)
        if (isPressed) animatePress(false)
        isPressed = false
        isPending = false
        isRepeating = false
        roll?.release(this)
        removeCallbacks(holdRunnable)
        endHold()
        if (isDown) {
            isDown = false
            onRelease?.invoke()
        }
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        if (key.isStateful && key.setState(drawableState)) invalidate()
    }

    override fun verifyDrawable(who: Drawable): Boolean = who === key || super.verifyDrawable(who)

    override fun jumpDrawablesToCurrentState() {
        super.jumpDrawablesToCurrentState()
        key.jumpToCurrentState()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) release()
    }

    override fun onDetachedFromWindow() {
        release()
        pressSpring.cancel()
        pressSpring.value = 0f
        applyPress(0f)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val save = if (isEnabled) canvas.save() else canvas.saveLayerAlpha(null, DISABLED_ALPHA)
        canvas.scale(pressScaleX, pressScaleY, keyBounds.exactCenterX(), keyBounds.exactCenterY())
        key.draw(canvas)
        icon?.draw(canvas)
        if (morph < 1f) drawLabel(canvas, previous, previousAlpha())
        drawLabel(canvas, current, currentAlpha())
        canvas.restoreToCount(save)
    }

    private fun drawLabel(canvas: Canvas, slot: LabelSlot, alpha: Float) {
        val text = slot.text ?: return
        if (alpha <= 0f) return
        labelPaint.textSize = slot.size
        labelPaint.color = slot.color
        labelPaint.alpha = (Color.alpha(slot.color) * alpha).toInt()
        canvas.drawText(text, keyBounds.exactCenterX() + slot.dx, keyBounds.exactCenterY() + slot.dy, labelPaint)
    }

    interface HoldTracker {
        fun onMove(x: Float, y: Float)
        fun onCommit()
        fun onCancel()
    }

    private class LabelSlot {
        var text: String? = null
        var color = 0
        var inkReference: String? = null
        var tag = -1
        var size = 0f
        var dx = 0f
        var dy = 0f

        fun set(text: String?, color: Int, inkReference: String?) {
            this.text = text
            this.color = color
            this.inkReference = inkReference
        }

        fun matches(text: String?, color: Int, inkReference: String?): Boolean =
            text == this.text && color == this.color && inkReference == this.inkReference
    }

    private companion object {
        const val MAX_LABEL_WIDTH = 0.7f
        const val INK_SHARE = 0.75f
        const val X_HEIGHT_SAMPLE = "x"
        const val DISABLED_ALPHA = 97
        const val PRESS_INSET = 1.5f
        const val PRESS_STIFFNESS = 3000f
        const val RELEASE_STIFFNESS = 800f
    }
}

class KeyRoll(private val onPress: (() -> Unit)? = null) {
    private var held: KeyView? = null

    fun press(key: KeyView) {
        val previous = held
        held = key
        if (previous !== key) previous?.flush()
        onPress?.invoke()
    }

    fun release(key: KeyView) {
        if (held === key) held = null
    }

    fun flush() {
        val previous = held
        held = null
        previous?.flush()
    }
}

internal object KeyRepeat {
    const val START = 400L
    const val INTERVAL = 50L
    private const val FAST_AFTER = 20

    fun count(tick: Int): Int = if (tick < FAST_AFTER) 1 else 2
}
