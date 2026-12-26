package vadiole.unicode.ui.settings

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.animation.LinearInterpolator
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import kotlin.math.roundToInt
import vadiole.unicode.R
import vadiole.unicode.ui.common.ActionCell
import vadiole.unicode.ui.common.StepMark
import vadiole.unicode.ui.common.animatorsEnabled
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.setBoundsRelative

class LessonCell(context: Context) : ActionCell(context, "") {
    private val mark = StepMark(context, digit = null, size = MARK_SIZE.dp(context)).apply { callback = this@LessonCell }
    private val markGap = 12.dp(context)
    private val doneText = context.getString(R.string.keyboard_lesson_done)
    private val textColor = context.getColor(R.color.windowTextPrimary)

    var lesson = 0
        private set
    private var isDone = false
    private var leading: Drawable? = null
    private var pendingLeading: Drawable? = null
    private var pendingLabel: CharSequence? = null
    private var swap: ValueAnimator? = null

    val isSwapping: Boolean
        get() = swap != null

    private var contentAlpha = 1f
        set(value) {
            if (field == value) return
            field = value
            val alpha = (value * 255).roundToInt()
            setTextColor(ColorUtils.setAlphaComponent(textColor, alpha))
            leading?.alpha = alpha
            mark.alpha = alpha
        }

    init {
        minHeight = 48.dp(context)
        setPadding(paddingLeft, 6.dp(context), paddingRight, 6.dp(context))
        ViewCompat.replaceAccessibilityAction(
            this, AccessibilityActionCompat.ACTION_CLICK, context.getString(R.string.keyboard_lesson_try_action), null,
        )
    }

    fun bind(lesson: Int, leading: Drawable, label: CharSequence) {
        swap?.cancel()
        this.lesson = lesson
        setDone(false, animate = false)
        show(leading, label)
    }

    fun swapTo(lesson: Int, leading: Drawable, label: CharSequence) {
        swap?.cancel()
        if (!animatorsEnabled || !isAttachedToWindow) {
            bind(lesson, leading, label)
            return
        }
        this.lesson = lesson
        isDone = false
        ViewCompat.setStateDescription(this, null)
        pendingLeading = leading
        pendingLabel = label
        swap = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = SWAP_OUT + SWAP_IN
            interpolator = LinearInterpolator()
            addUpdateListener { animator ->
                val time = animator.animatedFraction * duration
                if (time < SWAP_OUT) {
                    contentAlpha = 1f - time / SWAP_OUT
                } else {
                    showPending()
                    contentAlpha = (time - SWAP_OUT) / SWAP_IN
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    swap = null
                    showPending()
                    contentAlpha = 1f
                }
            })
            start()
        }
    }

    fun setDone(done: Boolean, animate: Boolean) {
        if (isDone == done) return
        isDone = done
        if (pendingLabel == null) mark.setState(if (done) StepMark.State.Done else StepMark.State.Locked, animate)
        ViewCompat.setStateDescription(this, if (done) doneText else null)
    }

    private fun showPending() {
        val leading = pendingLeading ?: return
        val label = pendingLabel ?: return
        pendingLeading = null
        pendingLabel = null
        show(leading, label)
    }

    private fun show(leading: Drawable, label: CharSequence) {
        this.leading?.alpha = 255
        this.leading = leading
        leading.alpha = (contentAlpha * 255).roundToInt()
        setLeadingMark(leading)
        text = label
        mark.setState(if (isDone) StepMark.State.Done else StepMark.State.Locked, animate = false)
    }

    override fun endReserve(): Int = super.endReserve() + mark.intrinsicWidth + markGap

    override fun verifyDrawable(who: Drawable): Boolean = who === mark || super.verifyDrawable(who)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val centerY = markCenterY()
        val size = mark.intrinsicWidth
        val end = width - paddingEnd
        mark.setBoundsRelative(this, end - size, centerY - size / 2, end, centerY - size / 2 + size)
        mark.draw(canvas)
    }

    override fun onDetachedFromWindow() {
        swap?.cancel()
        mark.setState(if (isDone) StepMark.State.Done else StepMark.State.Locked, animate = false)
        super.onDetachedFromWindow()
    }

    class Leading private constructor(context: Context, private val icon: Drawable?, private val glyph: String?) : Drawable() {
        private val size = SLOT_SIZE.dp(context)
        private val color = context.getColor(R.color.windowTextPrimary)
        private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fontRegular
            textSize = ICON_SIZE.dp(context).toFloat()
            textAlign = Paint.Align.CENTER
            color = this@Leading.color
        }

        init {
            icon?.setTint(color)
        }

        override fun onBoundsChange(bounds: Rect) {
            val inset = (bounds.width() - ICON_SIZE * bounds.width() / SLOT_SIZE) / 2
            icon?.setBounds(bounds.left + inset, bounds.top + inset, bounds.right - inset, bounds.bottom - inset)
        }

        override fun draw(canvas: Canvas) {
            icon?.draw(canvas)
            glyph ?: return
            val bounds = bounds
            canvas.drawText(glyph, bounds.exactCenterX(), bounds.exactCenterY() - (glyphPaint.descent() + glyphPaint.ascent()) / 2f, glyphPaint)
        }

        override fun getIntrinsicWidth(): Int = size

        override fun getIntrinsicHeight(): Int = size

        override fun setAlpha(alpha: Int) {
            icon?.alpha = alpha
            glyphPaint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        companion object {
            fun icon(context: Context, iconId: Int) = Leading(context, context.getDrawable(iconId)!!.mutate(), null)

            fun glyph(context: Context, glyph: String, fallbackIconId: Int): Leading {
                val leading = Leading(context, null, glyph)
                return if (leading.glyphPaint.hasGlyph(glyph)) leading else icon(context, fallbackIconId)
            }
        }
    }

    private companion object {
        const val SLOT_SIZE = 24
        const val ICON_SIZE = 20
        const val MARK_SIZE = 20
        const val SWAP_OUT = 120L
        const val SWAP_IN = 180L
    }
}
