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
import android.graphics.drawable.InsetDrawable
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
    inset: Int = 0,
    private val firesOnDown: Boolean = false,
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
    private val pressInset = PRESS_INSET.dp(context)
    private val pressSpring = SpringAnimator(PRESS_STIFFNESS, minVisibleChange = 0.002f, value = 0f, onUpdate = { applyPress(it) })
    private val holdTimeout = ViewConfiguration.getLongPressTimeout().toLong()
    private var isHeld = false
    private val holdRunnable = object : Runnable {
        override fun run() {
            if (repeats) {
                onPress()
                postDelayed(this, REPEAT_INTERVAL)
            } else {
                isHeld = true
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onHold?.invoke()
            }
        }
    }

    init {
        isClickable = true
        isFocusable = true
        val ripple = context.rippleDrawable(content = if (flat) null else surface, mask = mask)
        background = if (inset == 0) ripple else InsetDrawable(ripple, inset)
        if (label != null) contentDescription = label
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val left = (w - iconSize) / 2
        val top = (h - iconSize) / 2
        icon?.setBounds(left, top, left + iconSize, top + iconSize)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isPressed = true
                animatePress(true)
                isHeld = false
                background.setHotspot(event.x, event.y)
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                if (repeats || firesOnDown) onPress()
                if (label != null) preview?.show(this, label, isAbbreviation = false, isLetter = true, width / 2f, 0f)
                if (repeats || onHold != null) postDelayed(holdRunnable, holdTimeout)
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (firesOnDown) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onPress()
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (isPressed && (event.x < 0f || event.y < 0f || event.x > width || event.y > height)) release()
            }

            MotionEvent.ACTION_UP -> {
                val fire = isPressed && !repeats && !firesOnDown && !isHeld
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

    private fun animatePress(pressed: Boolean) {
        pressSpring.stiffness = if (pressed) PRESS_STIFFNESS else RELEASE_STIFFNESS
        pressSpring.animateTo(if (pressed) 1f else 0f)
    }

    private fun applyPress(progress: Float) {
        if (width > 0) scaleX = 1f - progress * 2f * pressInset / width
        if (height > 0) scaleY = 1f - progress * 2f * pressInset / height
    }

    private fun release(hidePreview: Boolean = true) {
        if (hidePreview) preview?.hide(this)
        if (isPressed) animatePress(false)
        isPressed = false
        removeCallbacks(holdRunnable)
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
        icon?.draw(canvas)
        if (label != null) {
            canvas.drawText(label, width / 2f, (height - labelPaint.descent() - labelPaint.ascent()) / 2f, labelPaint)
        }
    }

    private companion object {
        const val REPEAT_INTERVAL = 60L
        const val PRESS_INSET = 1.5f
        const val PRESS_STIFFNESS = 3000f
        const val RELEASE_STIFFNESS = 800f
    }
}
