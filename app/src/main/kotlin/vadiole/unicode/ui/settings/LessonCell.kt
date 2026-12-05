package vadiole.unicode.ui.settings

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import vadiole.unicode.R
import vadiole.unicode.ui.common.ActionCell
import vadiole.unicode.ui.common.StepMark
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular

class LessonCell(context: Context, val lesson: Int, leading: Drawable) : ActionCell(context, "") {
    private val mark = StepMark(context, digit = null, size = MARK_SIZE.dp(context)).apply { callback = this@LessonCell }
    private val markGap = 12.dp(context)
    private val doneText = context.getString(R.string.keyboard_lesson_done)

    private var isDone = false

    init {
        minHeight = 48.dp(context)
        setPadding(paddingLeft, 6.dp(context), paddingRight, 6.dp(context))
        setLeadingMark(leading)
        ViewCompat.replaceAccessibilityAction(
            this, AccessibilityActionCompat.ACTION_CLICK, context.getString(R.string.keyboard_lesson_try_action), null,
        )
    }

    fun setLabel(label: String, note: String? = null) {
        if (note == null) {
            text = label
            return
        }
        text = SpannableStringBuilder(label).append('\n').apply {
            val start = length
            append(note)
            setSpan(RelativeSizeSpan(TEXT_SECONDARY / TEXT_BODY), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(context.getColor(R.color.windowTextSecondary)), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    fun setDone(done: Boolean, animate: Boolean) {
        if (isDone == done) return
        isDone = done
        mark.setState(if (done) StepMark.State.Done else StepMark.State.Locked, animate)
        ViewCompat.setStateDescription(this, if (done) doneText else null)
    }

    override fun getCompoundPaddingRight(): Int = super.getCompoundPaddingRight() + mark.intrinsicWidth + markGap

    override fun verifyDrawable(who: Drawable): Boolean = who === mark || super.verifyDrawable(who)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val centerY = firstLineCenterY()
        val size = mark.intrinsicWidth
        val right = width - paddingRight
        mark.setBounds(right - size, centerY - size / 2, right, centerY - size / 2 + size)
        mark.draw(canvas)
    }

    override fun onDetachedFromWindow() {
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
    }
}
