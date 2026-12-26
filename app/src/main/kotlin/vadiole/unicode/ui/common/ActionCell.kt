package vadiole.unicode.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.text.TextPaint
import android.view.Gravity
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.core.view.ViewCompat
import java.text.BreakIterator
import kotlin.math.ceil
import vadiole.unicode.R

open class ActionCell(
    context: Context,
    name: String,
    top: Boolean = true,
    bottom: Boolean = true,
) : TextView(context) {
    private val radius = groupRadius(context).toFloat()
    private val valueGap = 16.dp(context)
    private val iconGap = 4.dp(context)
    private val valuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val radii = FloatArray(4)
    private val shapeRect = RectF()
    protected val shapePath = Path()
    private var valueWidth = 0
    private var iconWidth = 0
    private var isValueBelow = false
    private val wordBreaks = BreakIterator.getLineInstance()
    private val leadingStart = 16.dp(context)
    private val leadingSlot = 36.dp(context)
    private var leadingMark: Drawable? = null

    var value: String? = null
        set(value) {
            if (field == value) return
            field = value
            if (importantForAccessibility != IMPORTANT_FOR_ACCESSIBILITY_NO) ViewCompat.setStateDescription(this, value)
            val width = value?.let { valuePaint.measureText(it).toInt() } ?: 0
            if (width != valueWidth) {
                valueWidth = width
                requestLayout()
            }
            invalidate()
        }

    var valueScale = 1f
        set(value) {
            field = value
            invalidate()
        }

    var valueMaxScale = 1f
        set(value) {
            field = value
            requestLayout()
        }

    init {
        setTextColor(this.context.getColor(R.color.windowTextPrimary))
        text = name
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        textAlignment = TEXT_ALIGNMENT_VIEW_START
        minHeight = 48.dp(context)
        includeFontPadding = false
        typeface = fontRegular
        textSize = TEXT_BODY
        isClickable = true
        isFocusable = true
        setPadding(16.dp(context), 10.dp(context), 16.dp(context), 10.dp(context))
        valuePaint.set(paint)
        valuePaint.color = context.getColor(R.color.windowTextSecondary)
        setCorners(top, bottom)
    }

    fun setCorners(top: Boolean, bottom: Boolean) {
        val t = if (top) radius else 0f
        val b = if (bottom) radius else 0f
        radii[0] = t
        radii[1] = t
        radii[2] = b
        radii[3] = b
        val r = radius.toInt()
        fun shape(color: Int) =
            SquircleDrawable(0, if (top) r else 0, if (top) r else 0, if (bottom) r else 0, if (bottom) r else 0, color)
        val content = shape(context.getColor(R.color.layer1))
        val mask = shape(Color.WHITE)
        val ripple = background as? RippleDrawable
        if (ripple == null) {
            background = context.rippleDrawable(content, mask)
        } else {
            ripple.setDrawable(0, content)
            ripple.setDrawableByLayerId(android.R.id.mask, mask)
            ripple.invalidateSelf()
        }
        updateShapePath()
    }

    fun setValueColor(color: Int) {
        valuePaint.color = color
        invalidate()
    }

    fun setIcon(@DrawableRes iconId: Int, @ColorRes tint: Int = R.color.windowTextPrimary) {
        setIconDrawable(context.getDrawable(iconId)!!.mutate().apply { setTint(context.getColor(tint)) })
    }

    fun setIconDrawable(drawable: Drawable) {
        setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, drawable, null)
        iconWidth = drawable.intrinsicWidth
    }

    fun setLeadingMark(mark: Drawable?) {
        if (leadingMark === mark) return
        leadingMark?.callback = null
        leadingMark = mark
        mark?.callback = this
        requestLayout()
        invalidate()
    }

    override fun verifyDrawable(who: Drawable): Boolean = who === leadingMark || super.verifyDrawable(who)

    fun setChevron() = setIcon(R.drawable.ic_chevron_right, R.color.windowTextSecondary)

    override fun getCompoundPaddingLeft(): Int = super.getCompoundPaddingLeft() + if (isRtl) endReserve() else startReserve()

    override fun getCompoundPaddingRight(): Int = super.getCompoundPaddingRight() + if (isRtl) startReserve() else endReserve()

    private fun startReserve(): Int = if (leadingMark != null) leadingSlot else 0

    protected open fun endReserve(): Int = if (isValueBelow) 0 else valueReserve()

    override fun getCompoundPaddingBottom(): Int =
        super.getCompoundPaddingBottom() + if (isValueBelow) ceil(valueLineHeight()).toInt() else 0

    private fun valueLineHeight(): Float = valuePaint.fontSpacing * valueMaxScale

    private fun valueReserve(): Int =
        if (valueWidth > 0) ceil(valueWidth * valueMaxScale).toInt() + valueGap + if (iconWidth > 0) iconGap else 0 else 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        isValueBelow = false
        if (valueWidth > 0 && MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            val room = MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
            isValueBelow = longestWord() > room
        }
        compoundDrawablesRelative[2]?.let { icon ->
            val shift = if (isValueBelow) ceil(valueLineHeight() / 2f).toInt() else 0
            icon.setBounds(0, shift, icon.intrinsicWidth, icon.intrinsicHeight + shift)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun longestWord(): Float {
        val text = text.toString()
        wordBreaks.setText(text)
        var longest = 0f
        var start = wordBreaks.first()
        var end = wordBreaks.next()
        while (end != BreakIterator.DONE) {
            var trimmed = end
            while (trimmed > start && text[trimmed - 1].isWhitespace()) trimmed--
            longest = maxOf(longest, paint.measureText(text, start, trimmed))
            start = end
            end = wordBreaks.next()
        }
        return longest
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateShapePath()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        leadingMark?.let { mark ->
            val centerY = markCenterY()
            val size = mark.intrinsicWidth
            mark.setBoundsRelative(this, leadingStart, centerY - size / 2, leadingStart + size, centerY - size / 2 + size)
            mark.draw(canvas)
        }
        val value = value ?: return
        val iconSpace = if (iconWidth > 0) iconWidth + iconGap else 0
        val left = when {
            isValueBelow -> if (isRtl) width - compoundPaddingRight - valueWidth else compoundPaddingLeft
            isRtl -> paddingLeft + iconSpace
            else -> width - paddingRight - iconSpace - valueWidth
        }
        val centerY = if (isValueBelow) {
            height - super.getCompoundPaddingBottom() - valueLineHeight() / 2f
        } else {
            (paddingTop + height - paddingBottom) / 2f
        }
        val y = centerY - (valuePaint.descent() + valuePaint.ascent()) / 2f
        if (valueScale == 1f) {
            canvas.drawText(value, left.toFloat(), y, valuePaint)
            return
        }
        val save = canvas.save()
        canvas.scale(valueScale, valueScale, (if (isValueBelow == isRtl) left + valueWidth else left).toFloat(), centerY)
        canvas.drawText(value, left.toFloat(), y, valuePaint)
        canvas.restoreToCount(save)
    }

    protected fun markCenterY(): Int = (paddingTop + height - paddingBottom) / 2

    private fun updateShapePath() {
        shapeRect.set(0f, 0f, width.toFloat(), height.toFloat())
        shapePath.rewind()
        shapePath.addSquircle(shapeRect, radii)
    }
}
