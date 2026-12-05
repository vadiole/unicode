package vadiole.unicode.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.OvalShape
import android.os.Build
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import vadiole.unicode.R

class IconButton(
    context: Context,
    icon: Drawable,
    private val iconSize: Int = 24.dp(context),
    private val size: Int = 48.dp(context),
    iconColor: Int = context.getColor(R.color.windowTextPrimary),
    private val floating: Boolean = true,
    altIcon: Drawable? = null,
    surfaceShadow: Drawable? = null,
    altIconColor: Int = iconColor,
    pressScale: Boolean = true,
) : View(context) {

    private val currentIcon: Drawable = icon.mutate().apply {
        setTint(iconColor)
    }
    private val altIcon: Drawable? = altIcon?.mutate()?.apply {
        setTint(altIconColor)
    }
    private val surfaceDrawable = FloatingSurfaceDrawable(context, FloatingSurfaceDrawable.circle(), surfaceShadow)
    private val rippleMask = ShapeDrawable(OvalShape())
    private var ripple: Drawable? = null
    private var progressSpring: SpringAnimator? = null
    private var scaleSpring: SpringAnimator? = null
    private var offsetSpring: SpringAnimator? = null
    private val shakeVelocity = SwapIcon.SHAKE_VELOCITY.dp(context)
    private val insets = Rect(-1, -1, -1, -1)

    var iconProgress = 0f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var iconScale = 1f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var iconOffsetX = 0f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var checkable = false
    var isChecked = false
    var showsTooltip = true
        set(value) {
            field = value
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) tooltipText = if (value) contentDescription else null
        }

    init {
        isClickable = true
        isFocusable = true
        minimumWidth = size
        minimumHeight = size
        updateBackgroundInset()
        if (pressScale) setOnTouchListener(TouchEffect(maxDragPx = 8f.dp(context)))
    }

    fun setAltIconColor(color: Int) {
        altIcon?.setTint(color)
        invalidate()
    }

    fun animateIconProgress(target: Float) {
        val spring = progressSpring ?: SpringAnimator(
            SwapIcon.PROGRESS_STIFFNESS, minVisibleChange = SwapIcon.MIN_VISIBLE_CHANGE, onUpdate = { iconProgress = it },
        ).also { progressSpring = it }
        if (!spring.isRunning) spring.value = iconProgress
        spring.animateTo(target)
    }

    fun snapIconProgress(value: Float) {
        progressSpring?.cancel()
        iconProgress = value
    }

    fun pop() {
        val spring = scaleSpring ?: SpringAnimator(
            SwapIcon.POP_STIFFNESS, SwapIcon.POP_DAMPING, minVisibleChange = SwapIcon.MIN_VISIBLE_CHANGE, onUpdate = { iconScale = it },
        ).also { scaleSpring = it }
        SwapIcon.impulse(spring, iconScale, SwapIcon.POP_VELOCITY, 1f)
    }

    fun shake() {
        val spring = offsetSpring ?: SpringAnimator(SwapIcon.SHAKE_STIFFNESS, SwapIcon.SHAKE_DAMPING, onUpdate = { iconOffsetX = it })
            .also { offsetSpring = it }
        SwapIcon.impulse(spring, iconOffsetX, shakeVelocity, 0f)
    }

    fun stopImpulses() {
        scaleSpring?.cancel()
        offsetSpring?.cancel()
        iconScale = 1f
        iconOffsetX = 0f
    }

    override fun getAccessibilityClassName(): CharSequence =
        if (checkable) TOGGLE_BUTTON_CLASS else super.getAccessibilityClassName()

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (!checkable) return
        info.isCheckable = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            info.setChecked(if (isChecked) AccessibilityNodeInfo.CHECKED_STATE_TRUE else AccessibilityNodeInfo.CHECKED_STATE_FALSE)
        } else {
            @Suppress("DEPRECATION")
            info.isChecked = isChecked
        }
    }

    override fun onInitializeAccessibilityEvent(event: AccessibilityEvent) {
        super.onInitializeAccessibilityEvent(event)
        if (checkable) event.isChecked = isChecked
    }

    override fun setContentDescription(contentDescription: CharSequence?) {
        super.setContentDescription(contentDescription)
        if (showsTooltip && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) tooltipText = contentDescription
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredWidth = size + paddingLeft + paddingRight
        val desiredHeight = size + paddingTop + paddingBottom
        setMeasuredDimension(
            resolveSizeAndState(desiredWidth.coerceAtLeast(suggestedMinimumWidth), widthMeasureSpec, 0),
            resolveSizeAndState(desiredHeight.coerceAtLeast(suggestedMinimumHeight), heightMeasureSpec, 0)
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        updateIconBounds()
        if (!floating) updateRippleInset()
    }

    override fun setPadding(left: Int, top: Int, right: Int, bottom: Int) {
        super.setPadding(left, top, right, bottom)
        updateBackgroundInset()
        updateIconBounds()
    }

    private fun updateBackgroundInset() {
        if (!floating) {
            updateRippleInset()
            return
        }
        background = InsetDrawable(surfaceDrawable, paddingLeft, paddingTop, paddingRight, paddingBottom)
        val mask = InsetDrawable(rippleMask, paddingLeft, paddingTop, paddingRight, paddingBottom)
        foreground = context.rippleDrawable(mask = mask)
    }

    private fun updateRippleInset() {
        val ripple = ripple ?: context.rippleDrawable(mask = rippleMask).apply {
            radius = 20.dp(context)
        }.also { ripple = it }
        val extraWidth = (width - paddingLeft - paddingRight - size).coerceAtLeast(0)
        val extraHeight = (height - paddingTop - paddingBottom - size).coerceAtLeast(0)
        val left = paddingLeft + extraWidth / 2
        val top = paddingTop + extraHeight / 2
        val right = paddingRight + extraWidth - extraWidth / 2
        val bottom = paddingBottom + extraHeight - extraHeight / 2
        val current = background as? InsetDrawable
        if (current != null && current.drawable === ripple && insets.left == left && insets.top == top &&
            insets.right == right && insets.bottom == bottom
        ) {
            return
        }
        insets.set(left, top, right, bottom)
        background = InsetDrawable(ripple, left, top, right, bottom)
    }

    private fun updateIconBounds() {
        if (width <= 0 || height <= 0) return
        val left = paddingLeft + (width - paddingLeft - paddingRight - iconSize) / 2
        val top = (paddingTop + (height - paddingTop - paddingBottom - iconSize) / 2f).toInt()
        currentIcon.setBounds(left, top, left + iconSize, top + iconSize)
        altIcon?.setBounds(left, top, left + iconSize, top + iconSize)
        pivotX = left + iconSize / 2f
        pivotY = top + iconSize / 2f
    }

    override fun onDraw(canvas: Canvas) {
        if (iconScale == 1f && iconOffsetX == 0f) {
            drawIcon(canvas)
            return
        }
        val count = canvas.save()
        canvas.translate(iconOffsetX, 0f)
        canvas.scale(iconScale, iconScale, pivotX, pivotY)
        drawIcon(canvas)
        canvas.restoreToCount(count)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        progressSpring?.let { if (it.isRunning) snapIconProgress(it.target) }
        stopImpulses()
    }

    private fun drawIcon(canvas: Canvas) {
        val alt = altIcon
        if (alt == null) {
            currentIcon.alpha = 255
            currentIcon.draw(canvas)
            return
        }
        SwapIcon.draw(canvas, currentIcon, alt, iconProgress, pivotX, pivotY)
    }

    companion object {
        private const val TOGGLE_BUTTON_CLASS = "android.widget.ToggleButton"
    }
}
