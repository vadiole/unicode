package vadiole.unicode.ui.table.dock

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.text.TextPaint
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat.replaceAccessibilityAction
import androidx.core.view.updateLayoutParams
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import kotlin.math.abs
import kotlin.math.ceil
import vadiole.unicode.R
import vadiole.unicode.data.font.CharFace
import vadiole.unicode.ui.common.IconButton
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.TEXT_CAPTION
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.animatorsEnabled
import vadiole.unicode.ui.common.borderWidth
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.isLanguageRtl
import vadiole.unicode.ui.common.isRtl
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.rippleDrawable
import vadiole.unicode.ui.common.strongEaseOut
import vadiole.unicode.ui.common.wrapContent
import vadiole.unicode.ui.common.onClick
import vadiole.unicode.ui.common.gateSystemHaptics
import vadiole.unicode.ui.common.onLongClick

class DockView(context: Context, private val delegate: Delegate) : LinearLayout(context) {
    interface Delegate {
        fun onBackspace()
        fun onClear()
        fun onCopyAll()
        fun onRestore(): Boolean
        fun onTipCollapse(offset: Float)
        fun onTipCollapsed()
    }

    enum class Tip { Copy, Hidden }

    companion object {
        private const val BOUNCE_VELOCITY = 6f

        fun glyphSize(context: Context): Float = 24f.dp(context)
    }

    val contentHeight = 56.dp(context)
    val chromeHeight: Int
        get() = contentHeight + if (tipView.visibility == VISIBLE) tipHeight else 0
    private val buttonWidth = 48.dp(context)
    private val edgePadding = 4.dp(context)
    private var leftInset = -1
    private var rightInset = -1
    private val backspaceExtraStart = (contentHeight - buttonWidth) / 2
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val dividerHeight = borderWidth(context)
    private val dividerPaint = Paint().apply {
        color = context.getColor(R.color.floatingBorder)
    }
    private val tipView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_CAPTION)
        typeface = fontRegular
        includeFontPadding = false
        gravity = Gravity.CENTER
        isSingleLine = true
        setPadding(16.dp(context), 0, 16.dp(context), 0)
        setTextColor(context.getColor(R.color.windowTextSecondary))
        visibility = GONE
    }
    private val tipHeight = maxOf(28.dp(context), tipView.paint.getFontMetricsInt(null) + 8.dp(context))
    private val emptyHint = TextView(context).apply {
        setText(R.string.dock_tip_collect)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SECONDARY)
        typeface = fontRegular
        includeFontPadding = false
        gravity = Gravity.CENTER
        setPadding(16.dp(context), 4.dp(context), 16.dp(context), 4.dp(context))
        setTextColor(context.getColor(R.color.windowTextSecondary))
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = GONE
    }
    private val textView = DockTextView(context).apply {
        setPaddingRelative(16.dp(context), 0, 8.dp(context), 0)
    }
    private var scrollToEndPending = false
    private var tapDownX = 0f
    private var isTapTracking = false
    private val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
    private val longPressRunnable = Runnable {
        if (!isTapTracking) return@Runnable
        stopTap()
        performLongClick()
    }
    private var pendingScroll = -1
    private val scrollView = object : HorizontalScrollView(context) {
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            if (pendingScroll >= 0) {
                scrollTo(mirrorScroll(pendingScroll), 0)
                pendingScroll = -1
            } else if (scrollToEndPending) {
                scrollToEndPending = false
                scrollTo(textView.endScroll(width), 0)
            }
            textView.redrawIfUncovered()
        }

        override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
            super.onScrollChanged(l, t, oldl, oldt)
            textView.redrawIfUncovered()
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            trackTap(event)
            return super.dispatchTouchEvent(event)
        }

        override fun dispatchDraw(canvas: Canvas) {
            val count = canvas.save()
            canvas.clipRect(scrollX.toFloat(), -height.toFloat(), (scrollX + width).toFloat(), height * 2f)
            super.dispatchDraw(canvas)
            canvas.restoreToCount(count)
        }
    }.apply {
        clipChildren = false
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        overScrollMode = OVER_SCROLL_NEVER
        addView(textView, LayoutParams(wrapContent, matchParent))
    }
    private val backspaceButton = IconButton(
        context = context,
        icon = context.getDrawable(R.drawable.ic_backspace)!!,
        size = buttonWidth,
        floating = false,
    ).apply {
        setPaddingRelative(backspaceExtraStart, 0, 0, 0)
        contentDescription = context.getString(R.string.dock_backspace)
        onClick = { delegate.onBackspace() }
        onLongClick = { delegate.onClear() }
        replaceAccessibilityAction(this, AccessibilityActionCompat.ACTION_LONG_CLICK, context.getString(R.string.dock_clear_all), null)
    }
    private val row = FrameLayout(context).apply {
        clipChildren = false
        addView(scrollView, frameParams(matchParent, matchParent, marginEnd = buttonWidth + edgePadding))
        addView(emptyHint, frameParams(matchParent, matchParent))
        addView(backspaceButton, frameParams(buttonWidth + backspaceExtraStart, matchParent, Gravity.END, marginEnd = edgePadding))
    }
    private var hasContent = true
    private var tip = Tip.Hidden
    private var tipAnimator: ValueAnimator? = null
    private val tmpLocation = IntArray(2)

    init {
        orientation = VERTICAL
        clipChildren = false
        background = context.rippleDrawable(
            content = ColorDrawable(context.getColor(R.color.layer1)),
            mask = ColorDrawable(Color.WHITE),
        )
        setWillNotDraw(false)
        isClickable = true
        contentDescription = context.getString(R.string.dock_copy_all)
        onClick = { if (hasContent) delegate.onCopyAll() }
        setOnLongClickListener {
            gateSystemHaptics()
            onLongPress()
        }
        addView(tipView, linearParams(matchParent, tipHeight))
        addView(row, linearParams(matchParent, contentHeight))
    }

    fun setInsets(left: Int, right: Int, bottom: Int) {
        if (paddingBottom != bottom) setPadding(0, 0, 0, bottom)
        if (left == leftInset && right == rightInset) return
        leftInset = left
        rightInset = right
        val center = maxOf(left, right)
        tipView.updateLayoutParams<MarginLayoutParams> {
            leftMargin = center
            rightMargin = center
        }
        emptyHint.updateLayoutParams<MarginLayoutParams> {
            leftMargin = center
            rightMargin = center
        }
        val isRtl = isRtl
        scrollView.updateLayoutParams<MarginLayoutParams> { marginStart = if (isRtl) right else left }
        backspaceButton.updateLayoutParams<MarginLayoutParams> { marginEnd = edgePadding + if (isRtl) left else right }
    }

    val textWidth: Float
        get() = textView.textWidth

    fun setFaces(faceFor: ((String) -> CharFace)?) = textView.setFaces(faceFor)

    fun setText(text: String, popFrom: Int = -1, hiddenFrom: Int = -1) {
        textView.setText(text, popFrom, hiddenFrom)
        scrollToEndPending = true
        scrollView.scrollTo(textView.endScroll(scrollView.width), 0)
        setHasContent(text.isNotEmpty())
    }

    fun reveal(end: Int) = textView.reveal(end, bounce = true)

    var scrollPosition: Int
        get() {
            val scroll = scrollView.scrollX
            val end = minOf(textView.endScroll(scrollView.width), textView.width - scrollView.width)
            val isAtEnd = if (textView.isMirrored) scroll == end else scroll >= end
            return if (scrollToEndPending || isAtEnd) -1 else mirrorScroll(scroll)
        }
        set(value) {
            if (value < 0) return
            scrollToEndPending = false
            pendingScroll = value
            scrollView.requestLayout()
        }

    private fun mirrorScroll(scroll: Int): Int = if (textView.isMirrored) textView.width - scrollView.width - scroll else scroll

    private fun onLongPress(): Boolean {
        if (!hasContent) return delegate.onRestore()
        delegate.onCopyAll()
        return true
    }

    fun getSlotCenter(slotStart: Float, slotEnd: Float, out: FloatArray) {
        textView.getLocationInWindow(tmpLocation)
        out[0] = tmpLocation[0] + textView.xOf((slotStart + slotEnd) / 2f) * scaleX
        out[1] = tmpLocation[1] + textView.height / 2f
    }

    fun setTip(value: Tip, animate: Boolean) {
        if (tip == value) return
        tip = value
        tipAnimator?.removeAllListeners()
        tipAnimator?.cancel()
        tipAnimator = null
        val canAnimate = animate && isLaidOut && animatorsEnabled
        val hidden = value == Tip.Hidden
        if (!hidden) {
            if (tipView.visibility == GONE) setTipCollapse(1f)
            tipView.setText(R.string.dock_tip_copy)
            tipView.visibility = VISIBLE
        }
        if (canAnimate) {
            val start = -row.translationY / tipHeight
            val end = if (hidden) 1f else 0f
            tipAnimator = ValueAnimator.ofFloat(start, end).apply {
                duration = (250 * abs(end - start)).toLong()
                interpolator = strongEaseOut
                addUpdateListener { setTipCollapse(it.animatedValue as Float) }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        tipAnimator = null
                        if (hidden) hideTip()
                    }
                })
                start()
            }
        } else if (hidden) {
            hideTip()
        } else {
            setTipCollapse(0f)
        }
    }

    private fun setTipCollapse(fraction: Float) {
        val offset = tipHeight * fraction
        tipView.alpha = (1f - fraction / 0.6f).coerceAtLeast(0f)
        row.translationY = -offset
        delegate.onTipCollapse(offset)
    }

    private fun hideTip() {
        if (tipView.visibility == GONE) return
        tipView.visibility = GONE
        tipView.alpha = 1f
        row.translationY = 0f
        delegate.onTipCollapsed()
    }

    private fun trackTap(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tapDownX = event.x
                isTapTracking = true
                drawableHotspotChanged(event.x + row.left + scrollView.left, event.y + row.top + scrollView.top)
                isPressed = hasContent
                postDelayed(longPressRunnable, longPressTimeout)
            }

            MotionEvent.ACTION_MOVE -> if (isTapTracking && abs(event.x - tapDownX) > touchSlop) stopTap()

            MotionEvent.ACTION_UP -> if (isTapTracking) {
                stopTap()
                if (hasContent) delegate.onCopyAll()
            }

            MotionEvent.ACTION_CANCEL -> stopTap()
        }
    }

    private fun stopTap() {
        isTapTracking = false
        isPressed = false
        removeCallbacks(longPressRunnable)
    }

    private fun setHasContent(value: Boolean) {
        if (hasContent == value) return
        val animate = isLaidOut && animatorsEnabled
        hasContent = value
        emptyHint.visibility = if (value) GONE else VISIBLE
        isClickable = value
        contentDescription = context.getString(if (value) R.string.dock_copy_all else R.string.dock_tip_collect)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            tooltipText = if (value) null else context.getString(R.string.dock_tip_collect)
        }
        backspaceButton.isEnabled = value
        backspaceButton.animate().cancel()
        val alpha = if (value) 1f else 0f
        val scale = if (value) 1f else 0.9f
        if (value) backspaceButton.visibility = VISIBLE
        if (animate) {
            backspaceButton.animate()
                .alpha(alpha)
                .scaleX(scale)
                .scaleY(scale)
                .setDuration(150)
                .setInterpolator(strongEaseOut)
                .withEndAction { if (!hasContent) backspaceButton.visibility = INVISIBLE }
                .start()
        } else {
            backspaceButton.alpha = alpha
            backspaceButton.scaleX = scale
            backspaceButton.scaleY = scale
            backspaceButton.visibility = if (value) VISIBLE else INVISIBLE
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), dividerHeight, dividerPaint)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopTap()
        backspaceButton.animate().cancel()
        tipAnimator?.end()
    }

    private class DockTextView(context: Context) : View(context) {
        private val charPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = glyphSize(context)
            isSubpixelText = true
        }
        private val charColor = context.getColor(R.color.windowTextPrimary)
        val isMirrored = context.isLanguageRtl
        private val text = DockText(charPaint, isMirrored)
        val textWidth: Float
            get() = text.width
        private var drawnLeft = 0f
        private var drawnRight = 0f
        private var revealed = 0
        private var popStart = 0
        private var popStartWidth = 0f
        private var popEndWidth = 0f
        private var charBaseline = 0f
        private var popProgress = 1f
        private var isBounce = false
        private val bounceSpring = SpringAnimator(
            stiffness = 700f,
            dampingRatio = 0.35f,
            minVisibleChange = 0.001f,
            value = 1f,
            onUpdate = { invalidate() },
            onEnd = {
                isBounce = false
                invalidate()
            },
        )
        private val popAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 120
            interpolator = strongEaseOut
            addUpdateListener {
                popProgress = it.animatedValue as Float
                invalidate()
            }
        }

        init {
            charPaint.color = charColor
        }

        fun setFaces(faceFor: ((String) -> CharFace)?) {
            text.setFaces(faceFor)
            popAnimator.cancel()
            bounceSpring.cancel()
            popProgress = 1f
            requestLayout()
            invalidate()
        }

        fun setText(value: String, popFrom: Int, hiddenFrom: Int) {
            text.set(value)
            when {
                hiddenFrom >= 0 -> {
                    revealed = minOf(revealed, hiddenFrom, value.length)
                    popStart = minOf(popStart, revealed)
                }

                popFrom in 0 until value.length -> {
                    revealed = minOf(revealed, popFrom)
                    reveal(value.length, bounce = false)
                }

                else -> {
                    popAnimator.cancel()
                    bounceSpring.cancel()
                    isBounce = false
                    popProgress = 1f
                    revealed = value.length
                }
            }
            requestLayout()
            invalidate()
        }

        fun reveal(end: Int, bounce: Boolean) {
            val target = minOf(end, text.value.length)
            if (target <= revealed) return
            popAnimator.cancel()
            bounceSpring.cancel()
            if (animatorsEnabled) {
                popStart = revealed
                popStartWidth = text.prefixWidth(popStart)
                popEndWidth = text.prefixWidth(target)
                revealed = target
                isBounce = bounce
                if (bounce) {
                    popProgress = 1f
                    bounceSpring.value = 1f
                    bounceSpring.velocity = BOUNCE_VELOCITY
                    bounceSpring.animateTo(1f)
                } else {
                    popProgress = 0f
                    popAnimator.start()
                }
            } else {
                popProgress = 1f
                revealed = target
            }
            invalidate()
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val desired = paddingLeft + ceil(textWidth).toInt() + paddingRight
            setMeasuredDimension(
                resolveSize(desired.coerceAtLeast(suggestedMinimumWidth), widthMeasureSpec),
                MeasureSpec.getSize(heightMeasureSpec),
            )
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            charBaseline = (h - charPaint.descent() - charPaint.ascent()) / 2f
        }

        private val origin: Float
            get() = if (isMirrored) width - paddingRight - textWidth else paddingLeft.toFloat()

        fun xOf(offset: Float): Float = origin + if (isMirrored) text.mirroredX(offset) else offset

        fun endScroll(viewportWidth: Int): Int =
            if (isMirrored) (xOf(textWidth) + paddingRight - viewportWidth).toInt().coerceAtLeast(0) else width

        fun redrawIfUncovered() {
            val viewport = parent as? View ?: return
            val left = viewport.scrollX - height
            val right = viewport.scrollX + viewport.width + height
            if (left < drawnLeft || right > drawnRight) invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val viewport = parent as View
            val overscan = viewport.width + height
            drawnLeft = (viewport.scrollX - overscan).toFloat()
            drawnRight = (viewport.scrollX + viewport.width + overscan).toFloat()
            if (revealed <= 0) return
            if ((popProgress >= 1f && !isBounce) || popStart >= revealed) {
                drawText(canvas, 0, revealed, drawnLeft, drawnRight)
                return
            }
            if (popStart > 0) drawText(canvas, 0, popStart, drawnLeft, drawnRight)
            val scale = if (isBounce) bounceSpring.value else 0.9f + 0.1f * popProgress
            val count = canvas.save()
            val pivotX = xOf((popStartWidth + popEndWidth) / 2f)
            canvas.scale(scale, scale, pivotX, height / 2f)
            charPaint.alpha = (255 * popProgress).toInt()
            val left = pivotX + (drawnLeft - pivotX) / scale
            val right = pivotX + (drawnRight - pivotX) / scale
            drawText(canvas, popStart, revealed, left, right)
            charPaint.color = charColor
            canvas.restoreToCount(count)
        }

        private fun drawText(canvas: Canvas, start: Int, end: Int, left: Float, right: Float) {
            val x = origin
            if (isMirrored) {
                text.drawMirrored(canvas, start, end, x, charBaseline, left, right)
            } else {
                text.draw(canvas, start, end, x, if (start == 0) x else x + popStartWidth, charBaseline, left, right)
            }
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            popAnimator.cancel()
            bounceSpring.cancel()
            isBounce = false
            popProgress = 1f
        }
    }
}
