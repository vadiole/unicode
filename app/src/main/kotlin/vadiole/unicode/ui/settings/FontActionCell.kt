package vadiole.unicode.ui.settings

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.ViewCompat
import vadiole.unicode.R
import vadiole.unicode.ui.common.SquircleDrawable
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.addSquircle
import vadiole.unicode.ui.common.animatorsEnabled
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.groupRadius
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.rippleDrawable
import vadiole.unicode.ui.common.wrapContent

class FontActionCell(context: Context) : FrameLayout(context) {
    enum class State(val text: Int) {
        SINGLE(R.string.settings_custom_font),
        ADD(R.string.fonts_add),
        ADDING(R.string.fonts_adding),
        ADDING_MANY(R.string.fonts_adding_many),
        DELETE(R.string.fonts_delete),
    }

    private val radius = groupRadius(context)
    private val radii = FloatArray(4)
    private val evaluator = ArgbEvaluator()
    private val cardColor = context.getColor(R.color.layer1)
    private val armedColor = context.getColor(R.color.primaryControl)
    private val textColor = context.getColor(R.color.windowTextPrimary)
    private val iconColor = context.getColor(R.color.windowTextSecondary)
    private val armedTextColor = context.getColor(R.color.layer0)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillRect = RectF()
    private val fillPath = Path()
    private val labels = State.entries.map { state ->
        TextView(context).apply {
            textSize = TEXT_BODY
            typeface = fontRegular
            includeFontPadding = false
            setText(state.text)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }
    private val addIcon = icon(R.drawable.ic_add)
    private val deleteIcon = icon(R.drawable.ic_delete)
    private var armed = 0f
    private var armAnimator: ValueAnimator? = null

    var state = State.SINGLE
        private set
    var isArmed = false
        private set

    init {
        minimumHeight = 48.dp(context)
        setWillNotDraw(false)
        isClickable = true
        isFocusable = true
        for (label in labels) {
            addView(label, frameParams(matchParent, wrapContent, Gravity.CENTER_VERTICAL, marginTop = 10.dp(context), marginBottom = 10.dp(context), marginStart = 16.dp(context), marginEnd = 56.dp(context)))
        }
        addView(addIcon, frameParams(24.dp(context), 24.dp(context), Gravity.END or Gravity.CENTER_VERTICAL, marginEnd = 16.dp(context)))
        addView(deleteIcon, frameParams(24.dp(context), 24.dp(context), Gravity.END or Gravity.CENTER_VERTICAL, marginEnd = 16.dp(context)))
        setBottom(true)
        applyArmed(0f)
        show(State.SINGLE, animate = false)
    }

    private fun icon(id: Int) = ImageView(context).apply {
        setImageResource(id)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun setBottom(isBottom: Boolean) {
        val corner = if (isBottom) radius else 0
        radii[2] = corner.toFloat()
        radii[3] = corner.toFloat()
        foreground = context.rippleDrawable(mask = SquircleDrawable(0, 0, 0, corner, corner, Color.WHITE))
        updateFill()
    }

    fun show(next: State, animate: Boolean) {
        state = next
        for (state in State.entries) fade(labels[state.ordinal], state == next, animate)
        fade(addIcon, next != State.DELETE, animate)
        fade(deleteIcon, next == State.DELETE, animate)
        val isAdding = next == State.ADDING || next == State.ADDING_MANY
        contentDescription = context.getString(if (isAdding) State.ADD.text else next.text)
        ViewCompat.setStateDescription(this, if (isAdding) context.getString(next.text) else null)
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        var height = 0
        for (state in State.entries) {
            if ((state == State.SINGLE) == (this.state == State.SINGLE)) height = maxOf(height, labels[state.ordinal].measuredHeight)
        }
        setMeasuredDimension(measuredWidth, maxOf(minimumHeight, height + 20.dp(context)))
    }

    private fun fade(view: View, isShown: Boolean, animate: Boolean) {
        val alpha = if (isShown) 1f else 0f
        view.animate().cancel()
        if (animate && animatorsEnabled) {
            view.animate().alpha(alpha).setDuration(FADE).setInterpolator(LinearInterpolator()).start()
        } else {
            view.alpha = alpha
        }
    }

    fun setArmed(isArmed: Boolean) {
        if (this.isArmed == isArmed) return
        this.isArmed = isArmed
        armAnimator?.cancel()
        val target = if (isArmed) 1f else 0f
        if (!animatorsEnabled) {
            applyArmed(target)
            return
        }
        armAnimator = ValueAnimator.ofFloat(armed, target).apply {
            duration = FADE
            interpolator = LinearInterpolator()
            addUpdateListener { applyArmed(it.animatedValue as Float) }
            start()
        }
    }

    private fun applyArmed(value: Float) {
        armed = value
        fillPaint.color = evaluator.evaluate(value, cardColor, armedColor) as Int
        val text = evaluator.evaluate(value, textColor, armedTextColor) as Int
        for (label in labels) label.setTextColor(text)
        val icon = ColorStateList.valueOf(evaluator.evaluate(value, iconColor, armedTextColor) as Int)
        addIcon.imageTintList = icon
        deleteIcon.imageTintList = icon
        invalidate()
    }

    private fun updateFill() {
        fillRect.set(0f, 0f, width.toFloat(), height.toFloat())
        fillPath.rewind()
        fillPath.addSquircle(fillRect, radii)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateFill()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawPath(fillPath, fillPaint)
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        armAnimator?.cancel()
        isArmed = false
        applyArmed(0f)
    }

    private companion object {
        const val FADE = 120L
    }
}
