package vadiole.unicode.ui.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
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
    private val label: String? = null,
    private val repeats: Boolean = false,
    cornerRadius: Float = 14f,
    labelSize: Float = TEXT_SECONDARY,
    @ColorRes labelColor: Int = R.color.windowTextSecondary,
    flat: Boolean = false,
    private val insets: Rect = Rect(),
    private val extendLeft: Float = 0f,
    private val extendRight: Float = 0f,
    private val roll: KeyRoll? = null,
    private val preview: KeyPreview? = null,
    private val onPress: () -> Unit,
    private val onHold: (() -> Unit)? = null,
) : View(context) {
    private val radius = cornerRadius.dp(context)
    private val iconSize = 24.dp(context)
    private val icon: Drawable? = icon?.mutate()?.apply { setTint(context.getColor(R.color.windowTextPrimary)) }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = labelSize.sp(context)
        color = context.getColor(labelColor)
    }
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
    private val holdTimeout = ViewConfiguration.getLongPressTimeout().toLong()
    private var isHeld = false
    private var isPending = false
    private var isRepeating = false
    private var repeatTick = 0
    private val holdRunnable = object : Runnable {
        override fun run() {
            if (repeats) {
                isRepeating = true
                repeat(KeyRepeat.count(repeatTick++)) { onPress() }
                postDelayed(this, KeyRepeat.INTERVAL)
            } else {
                isHeld = true
                performLongClick()
            }
        }
    }

    init {
        isClickable = true
        isFocusable = true
        if (label != null) contentDescription = label
        if (onHold != null) {
            setOnLongClickListener {
                onHold.invoke()
                true
            }
        }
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
        val left = keyBounds.centerX() - iconSize / 2
        val top = keyBounds.centerY() - iconSize / 2
        icon?.setBounds(left, top, left + iconSize, top + iconSize)
        applyPress(pressSpring.value)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                roll?.press(this)
                isPressed = true
                animatePress(true)
                isHeld = false
                isRepeating = false
                isPending = !repeats
                key.setHotspot(event.x, event.y)
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                if (repeats) onPress()
                if (label != null) preview?.show(this, label, isAbbreviation = false, isLetter = true, keyBounds.exactCenterX(), keyBounds.top.toFloat())
                if (repeats) {
                    repeatTick = 0
                    postDelayed(holdRunnable, KeyRepeat.START)
                } else if (onHold != null) {
                    postDelayed(holdRunnable, holdTimeout)
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (roll != null && isPressed && !repeats) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    flush()
                    isPending = true
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (isPressed && !isRepeating && isOutside(event.x, event.y)) release()
            }

            MotionEvent.ACTION_UP -> {
                val fire = isPressed && isPending && !isHeld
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

    internal fun flush() {
        if (!isPending) return
        isPending = false
        performClick()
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
        if (hidePreview) preview?.hide(this)
        if (isPressed) animatePress(false)
        isPressed = false
        isPending = false
        isRepeating = false
        roll?.release(this)
        removeCallbacks(holdRunnable)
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
        val save = canvas.save()
        canvas.scale(pressScaleX, pressScaleY, keyBounds.exactCenterX(), keyBounds.exactCenterY())
        key.draw(canvas)
        icon?.draw(canvas)
        if (label != null) {
            val baseline = keyBounds.exactCenterY() - (labelPaint.descent() + labelPaint.ascent()) / 2f
            canvas.drawText(label, keyBounds.exactCenterX(), baseline, labelPaint)
        }
        canvas.restoreToCount(save)
    }

    private companion object {
        const val PRESS_INSET = 1.5f
        const val PRESS_STIFFNESS = 3000f
        const val RELEASE_STIFFNESS = 800f
    }
}

class KeyRoll {
    private var held: KeyView? = null

    fun press(key: KeyView) {
        val previous = held
        held = key
        if (previous !== key) previous?.flush()
    }

    fun release(key: KeyView) {
        if (held === key) held = null
    }
}

internal object KeyRepeat {
    const val START = 400L
    const val INTERVAL = 50L
    private const val FAST_AFTER = 20

    fun count(tick: Int): Int = if (tick < FAST_AFTER) 1 else 2
}
