package vadiole.unicode.ui.common

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import kotlin.math.abs
import androidx.core.view.doOnPreDraw
import vadiole.unicode.R

class UndoBar(context: Context) : LinearLayout(context) {
    private val radius = groupRadius(context).toFloat()
    private val rise = RISE.dp(context)
    private val gap = 12.dp(context)
    private val side = 16.dp(context)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.primaryControl) }
    private val fillRect = RectF()
    private val fillPath = Path()
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    private var onUndo: (() -> Unit)? = null
    private var onEnd: (() -> Unit)? = null
    private val timeout = Runnable { dismiss() }
    private var deadline = NO_DEADLINE
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val swipeDistance = SWIPE_DISTANCE.dp(context)
    private val swipeVelocity = SWIPE_VELOCITY.dp(context)
    private val liftLimit = LIFT_LIMIT.dp(context)
    private var drag = DRAG_NONE
    private var isHorizontal = true
    private var pointerId = MotionEvent.INVALID_POINTER_ID
    private var isLeaving = false
    private var downX = 0f
    private var downY = 0f
    private var dragStart = 0f
    private var velocityTracker: VelocityTracker? = null
    private val swipeSpring = SpringAnimator(
        RETURN_STIFFNESS,
        minVisibleChange = 0.5f,
        onUpdate = { applyOffset(it) },
        onEnd = { canceled -> if (!canceled && isLeaving) endLeave() },
    )

    private val message = TextView(context).apply {
        textSize = TEXT_BODY
        typeface = fontRegular
        includeFontPadding = false
        maxLines = UNDO_LINES
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(context.getColor(R.color.layer0))
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val undo = TextView(context).apply {
        textSize = TEXT_BODY
        typeface = fontSemibold
        includeFontPadding = false
        gravity = Gravity.CENTER
        minWidth = 64.dp(context)
        minHeight = 48.dp(context)
        setText(R.string.undo)
        setTextColor(context.getColor(R.color.layer0))
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isFocusable = true
        val inset = UNDO_INSET.dp(context)
        val mask = InsetDrawable(SquircleDrawable(radius.toInt() - inset, color = Color.WHITE), inset)
        background = RippleDrawable(ColorStateList.valueOf(context.getColor(R.color.layer0) and 0x00FFFFFF or RIPPLE_ALPHA), null, mask)
        setPadding(16.dp(context), 0, 16.dp(context), 0)
        onClick = { this@UndoBar.undo() }
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = 48.dp(context)
        setPaddingRelative(side, 0, 0, 0)
        setWillNotDraw(false)
        isClickable = true
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        addView(message, linearParams(0, wrapContent, Gravity.CENTER_VERTICAL, weight = 1f, marginTop = 14.dp(context), marginBottom = 14.dp(context)))
        addView(undo, linearParams(wrapContent, matchParent))
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            (layoutParams as? MarginLayoutParams)?.bottomMargin = maxOf(insets.navigationBars.bottom, insets.ime.bottom) + gap
            requestLayout()
            insets
        }
    }

    fun show(text: CharSequence, onUndo: () -> Unit, onEnd: () -> Unit) {
        present(text, onUndo, onEnd)
        if (accessibility?.isTouchExplorationEnabled == true) {
            post { performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
        } else {
            startTimeout(AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS)
        }
    }

    fun showMessage(text: CharSequence) {
        dismiss()
        present(text, onUndo = null, onEnd = {})
        announceStatus(text)
        startTimeout(AccessibilityManager.FLAG_CONTENT_TEXT)
    }

    private fun startTimeout(content: Int) {
        val shown = onEnd
        doOnPreDraw { if (onEnd === shown) postTimeout(timeoutMillis(content)) }
    }

    private fun postTimeout(millis: Long) {
        removeCallbacks(timeout)
        deadline = SystemClock.uptimeMillis() + millis
        if (drag == DRAG_NONE) postDelayed(timeout, millis)
    }

    private fun resumeTimeout() {
        if (deadline == NO_DEADLINE || onEnd == null) return
        removeCallbacks(timeout)
        postDelayed(timeout, maxOf(deadline - SystemClock.uptimeMillis(), AFTER_TOUCH))
    }

    private fun leaveDistance(): Float =
        if (isHorizontal) width + side * 2f else height + ((layoutParams as? MarginLayoutParams)?.bottomMargin ?: 0).toFloat()

    private fun applyOffset(offset: Float) {
        if (isHorizontal) translationX = offset else translationY = offset
        val distance = leaveDistance()
        alpha = if (distance <= 0f || offset < 0f && !isHorizontal) 1f else 1f - (abs(offset) / distance).coerceIn(0f, 1f)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean = onEnd != null && !isLeaving && super.dispatchTouchEvent(event)

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> beginTouch(event)
            MotionEvent.ACTION_MOVE -> track(event)
            MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(event.actionIndex) == pointerId) endTouch(canceled = true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> endTouch(canceled = true)
        }
        return drag == DRAG_ACTIVE
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> track(event)
            MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(event.actionIndex) == pointerId) endTouch(canceled = false)
            MotionEvent.ACTION_UP -> endTouch(canceled = false)
            MotionEvent.ACTION_CANCEL -> endTouch(canceled = true)
        }
        return true
    }

    private fun beginTouch(event: MotionEvent) {
        drag = DRAG_WATCH
        pointerId = event.getPointerId(0)
        downX = event.rawX
        downY = event.rawY
        removeCallbacks(timeout)
        velocityTracker = (velocityTracker ?: VelocityTracker.obtain()).also {
            it.clear()
            addRawMovement(it, event)
        }
    }

    private fun addRawMovement(tracker: VelocityTracker, event: MotionEvent) {
        val dx = event.rawX - event.x
        val dy = event.rawY - event.y
        event.offsetLocation(dx, dy)
        tracker.addMovement(event)
        event.offsetLocation(-dx, -dy)
    }

    private fun track(event: MotionEvent) {
        if (drag == DRAG_NONE) return
        val pointer = event.findPointerIndex(pointerId)
        if (pointer < 0) return
        velocityTracker?.let { addRawMovement(it, event) }
        val rawX = event.rawX - event.x + event.getX(pointer)
        val rawY = event.rawY - event.y + event.getY(pointer)
        val dx = rawX - downX
        val dy = rawY - downY
        if (drag == DRAG_WATCH) {
            if (maxOf(abs(dx), abs(dy)) <= touchSlop) return
            animate().cancel()
            swipeSpring.cancel()
            alpha = 1f
            drag = DRAG_ACTIVE
            isHorizontal = abs(dx) > abs(dy)
            if (isHorizontal) translationY = 0f else translationX = 0f
            dragStart = if (isHorizontal) translationX else translationY
            downX = rawX
            downY = rawY
            parent?.requestDisallowInterceptTouchEvent(true)
            return
        }
        val offset = dragStart + if (isHorizontal) dx else dy
        applyOffset(if (!isHorizontal && offset < 0f) offset / (LIFT_EASE + -offset / liftLimit) else offset)
    }

    private fun endTouch(canceled: Boolean) {
        val wasDragging = drag == DRAG_ACTIVE
        drag = DRAG_NONE
        if (!wasDragging) {
            resumeTimeout()
            return
        }
        val tracker = velocityTracker
        tracker?.computeCurrentVelocity(1000)
        val velocity = (if (isHorizontal) tracker?.getXVelocity(pointerId) else tracker?.getYVelocity(pointerId)) ?: 0f
        val offset = if (isHorizontal) translationX else translationY
        val isAway = if (isHorizontal) velocity * offset >= 0f else velocity >= 0f
        val isFlung = abs(velocity) > swipeVelocity && isAway && (isHorizontal || offset > 0f)
        val isFar = (isHorizontal || offset > 0f) && abs(offset) > swipeDistance && (isAway || abs(velocity) < swipeVelocity)
        swipeSpring.value = offset
        swipeSpring.velocity = velocity
        if (!canceled && (isFlung || isFar) && onEnd != null) {
            leave(if (offset < 0f || offset == 0f && velocity < 0f) -leaveDistance() else leaveDistance())
        } else {
            swipeSpring.stiffness = RETURN_STIFFNESS
            swipeSpring.animateTo(0f)
            resumeTimeout()
        }
    }

    private fun leave(target: Float) {
        val onEnd = onEnd ?: return
        clear()
        isLeaving = true
        if (animatorsEnabled) {
            swipeSpring.stiffness = LEAVE_STIFFNESS
            swipeSpring.animateTo(target)
        } else {
            endLeave()
        }
        onEnd()
    }

    private fun endLeave() {
        isLeaving = false
        visibility = GONE
        resetOffset()
    }

    private fun resetOffset() {
        swipeSpring.cancel()
        translationX = 0f
        translationY = 0f
    }

    private fun present(text: CharSequence, onUndo: (() -> Unit)?, onEnd: () -> Unit) {
        removeCallbacks(timeout)
        val wasShown = this.onEnd != null && visibility == VISIBLE
        this.onUndo = onUndo
        this.onEnd = onEnd
        message.text = text
        message.maxLines = if (onUndo == null) MESSAGE_LINES else UNDO_LINES
        undo.visibility = if (onUndo == null) GONE else VISIBLE
        setPaddingRelative(side, 0, if (onUndo == null) side else 0, 0)
        contentDescription = text
        visibility = VISIBLE
        animate().cancel()
        isLeaving = false
        drag = DRAG_NONE
        resetOffset()
        if (!wasShown && animatorsEnabled) {
            alpha = 0f
            translationY = rise
            animate().alpha(1f).translationY(0f).setDuration(ENTER).setInterpolator(strongEaseOut).start()
        } else {
            alpha = 1f
            translationY = 0f
        }
    }

    private fun timeoutMillis(content: Int): Long {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || accessibility == null) return TIMEOUT
        return accessibility.getRecommendedTimeoutMillis(TIMEOUT.toInt(), content).toLong()
    }

    private fun undo() {
        val onUndo = onUndo ?: return
        clear()
        hide()
        onUndo()
    }

    fun dismiss() {
        val onEnd = onEnd ?: return
        clear()
        hide()
        onEnd()
    }

    private fun clear() {
        removeCallbacks(timeout)
        deadline = NO_DEADLINE
        onUndo = null
        onEnd = null
    }

    private fun hide() {
        animate().cancel()
        if (!animatorsEnabled || !isShown) {
            visibility = GONE
            drag = DRAG_NONE
            resetOffset()
            return
        }
        animate().alpha(0f).setDuration(EXIT).setInterpolator(LinearInterpolator()).withEndAction { visibility = GONE }.start()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec) - side * 2
        super.onMeasure(exactly(minOf(available, maxContentWidth(context) - side * 2)), heightMeasureSpec)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fillRect.set(0f, 0f, w.toFloat(), h.toFloat())
        fillPath.rewind()
        fillPath.addSquircle(fillRect, radius)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawPath(fillPath, fillPaint)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (onEnd != null) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_DISMISS)
        if (onUndo == null) return
        info.isClickable = true
        info.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, context.getString(R.string.undo)))
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (action == AccessibilityNodeInfo.ACTION_CLICK && onUndo != null) {
            undo()
            return true
        }
        if (action == AccessibilityNodeInfo.ACTION_DISMISS && onEnd != null) {
            dismiss()
            return true
        }
        return super.performAccessibilityAction(action, arguments)
    }

    override fun onDetachedFromWindow() {
        dismiss()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val TIMEOUT = 5000L
        const val ENTER = 250L
        const val EXIT = 150L
        const val RISE = 16f
        const val RIPPLE_ALPHA = 0x33000000
        const val UNDO_LINES = 2
        const val MESSAGE_LINES = 5
        const val UNDO_INSET = 6
        const val NO_DEADLINE = -1L
        const val AFTER_TOUCH = 2000L
        const val SWIPE_DISTANCE = 48f
        const val SWIPE_VELOCITY = 600f
        const val LIFT_LIMIT = 20f
        const val LIFT_EASE = 1.5f
        const val RETURN_STIFFNESS = 900f
        const val LEAVE_STIFFNESS = 400f
        const val DRAG_NONE = 0
        const val DRAG_WATCH = 1
        const val DRAG_ACTIVE = 2
    }
}
