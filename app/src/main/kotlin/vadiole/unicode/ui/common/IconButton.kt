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
    pressScale: Boolean = true,
    private val rippleRadius: Int = 20.dp(context),
) : View(context) {

    private val swapIcon = SwapIconDrawable(context, icon, altIcon ?: icon).apply {
        setColors(iconColor, iconColor)
        callback = this@IconButton
    }
    private val surfaceDrawable = FloatingSurfaceDrawable(context, FloatingSurfaceDrawable.circle(), surfaceShadow)
    private val rippleMask = ShapeDrawable(OvalShape())
    private var ripple: Drawable? = null
    private val insets = Rect(-1, -1, -1, -1)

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

    fun animateIconProgress(target: Float) = swapIcon.animateProgress(target)

    fun snapIconProgress(value: Float) = swapIcon.snapProgress(value)

    fun pop() = swapIcon.pop()

    fun shake() = swapIcon.shake()

    fun stopImpulses() = swapIcon.stopImpulses()

    override fun invalidateDrawable(drawable: Drawable) {
        if (drawable === swapIcon) invalidate() else super.invalidateDrawable(drawable)
    }

    override fun getAccessibilityClassName(): CharSequence =
        if (checkable) TOGGLE_BUTTON_CLASS else super.getAccessibilityClassName()

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (!checkable) return
        info.setToggleState(isChecked)
    }

    override fun onInitializeAccessibilityEvent(event: AccessibilityEvent) {
        super.onInitializeAccessibilityEvent(event)
        if (checkable) event.isChecked = isChecked
    }

    override fun setContentDescription(contentDescription: CharSequence?) {
        super.setContentDescription(contentDescription)
        if (showsTooltip && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) tooltipText = contentDescription
    }

    override fun performLongClick(): Boolean {
        gateSystemHaptics()
        return super.performLongClick()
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
        if (!floating) updateRippleInset() else if (insets.left != paddingLeft || insets.right != paddingRight) updateBackgroundInset()
    }

    override fun onRtlPropertiesChanged(layoutDirection: Int) {
        super.onRtlPropertiesChanged(layoutDirection)
        swapIcon.layoutDirection = layoutDirection
    }

    override fun setPadding(left: Int, top: Int, right: Int, bottom: Int) {
        super.setPadding(left, top, right, bottom)
        updateBackgroundInset()
        updateIconBounds()
    }

    override fun setPaddingRelative(start: Int, top: Int, end: Int, bottom: Int) {
        super.setPaddingRelative(start, top, end, bottom)
        updateBackgroundInset()
        updateIconBounds()
    }

    private fun updateBackgroundInset() {
        if (!floating) {
            updateRippleInset()
            return
        }
        insets.set(paddingLeft, paddingTop, paddingRight, paddingBottom)
        background = InsetDrawable(surfaceDrawable, paddingLeft, paddingTop, paddingRight, paddingBottom)
        val mask = InsetDrawable(rippleMask, paddingLeft, paddingTop, paddingRight, paddingBottom)
        foreground = context.rippleDrawable(mask = mask)
    }

    private fun updateRippleInset() {
        val ripple = ripple ?: context.rippleDrawable(mask = rippleMask).apply {
            radius = rippleRadius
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
        swapIcon.setBounds(left, top, left + iconSize, top + iconSize)
        pivotX = left + iconSize / 2f
        pivotY = top + iconSize / 2f
    }

    override fun onDraw(canvas: Canvas) = swapIcon.draw(canvas)

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        swapIcon.stop()
    }

    companion object {
        private const val TOGGLE_BUTTON_CLASS = "android.widget.ToggleButton"
    }
}
