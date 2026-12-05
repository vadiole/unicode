package vadiole.unicode.ui.common

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Gravity
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.view.ViewCompat
import java.text.BreakIterator
import kotlin.math.ceil
import vadiole.unicode.R

open class ActionCell(
    context: Context,
    name: String,
    topItem: Boolean = false,
    bottomItem: Boolean = false,
    middleItem: Boolean = false,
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
    private val lineBounds = Rect()
    private var leadingMark: Drawable? = null

    var leadingFraction = 1f
        set(value) {
            if (field == value) return
            field = value
            if (leadingMark != null) requestLayout()
        }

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
        compoundDrawableTintList = this.context.getColorStateList(R.color.windowTextPrimary)
        setTextColor(this.context.getColor(R.color.windowTextPrimary))
        text = name
        gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
        minHeight = 48.dp(context)
        includeFontPadding = false
        typeface = fontRegular
        textSize = TEXT_BODY
        isClickable = true
        isFocusable = true
        setPadding(16.dp(context), 10.dp(context), 16.dp(context), 10.dp(context))
        valuePaint.set(paint)
        valuePaint.color = context.getColor(R.color.windowTextSecondary)
        setCorners(
            top = topItem || !bottomItem && !middleItem,
            bottom = bottomItem || !topItem && !middleItem,
        )
    }

    fun setCorners(top: Boolean, bottom: Boolean) {
        val t = if (top) radius else 0f
        val b = if (bottom) radius else 0f
        radii[0] = t
        radii[1] = t
        radii[2] = b
        radii[3] = b
        val r = radius.toInt()
        fun shape() = SquircleDrawable(0, if (top) r else 0, if (top) r else 0, if (bottom) r else 0, if (bottom) r else 0)
        background = context.rippleDrawable(
            shape().apply { colors = ColorStateList.valueOf(context.getColor(R.color.layer1)) },
            shape().apply { colors = ColorStateList.valueOf(Color.WHITE) },
        )
        updateShapePath()
    }

    fun setValueColor(color: Int) {
        valuePaint.color = color
        invalidate()
    }

    fun setIcon(@DrawableRes iconId: Int) {
        setCompoundDrawablesWithIntrinsicBounds(0, 0, iconId, 0)
        iconWidth = context.getDrawable(iconId)?.intrinsicWidth ?: 0
    }

    fun setIconDrawable(drawable: Drawable) {
        setCompoundDrawablesWithIntrinsicBounds(null, null, drawable, null)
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

    fun setChevron() {
        setIcon(R.drawable.ic_chevron_right)
        compoundDrawableTintList = context.getColorStateList(R.color.windowTextSecondary)
    }

    override fun getCompoundPaddingLeft(): Int =
        super.getCompoundPaddingLeft() + if (leadingMark != null) Math.round(leadingSlot * leadingFraction) else 0

    override fun getCompoundPaddingRight(): Int = super.getCompoundPaddingRight() + if (isValueBelow) 0 else valueReserve()

    fun wrapsSameWithoutLeading(): Boolean {
        if (leadingMark == null || width == 0) return true
        val left = super.getCompoundPaddingLeft()
        val right = super.getCompoundPaddingRight()
        fun valueBelow(start: Int) = valueWidth > 0 && longestWord() > width - start - right - valueReserve()
        fun lines(start: Int, below: Boolean): Int {
            val room = width - start - right - if (below) 0 else valueReserve()
            if (room <= 0) return -1
            return StaticLayout.Builder.obtain(text, 0, text.length, paint, room)
                .setBreakStrategy(breakStrategy)
                .setHyphenationFrequency(hyphenationFrequency)
                .setIncludePad(includeFontPadding)
                .build()
                .lineCount
        }
        val withMark = left + leadingSlot
        val belowWith = valueBelow(withMark)
        val belowWithout = valueBelow(left)
        return belowWith == belowWithout && lines(withMark, belowWith) == lines(left, belowWithout)
    }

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
        compoundDrawables[2]?.let { icon ->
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
            val centerY = firstLineCenterY()
            val size = mark.intrinsicWidth
            mark.setBounds(leadingStart, centerY - size / 2, leadingStart + size, centerY - size / 2 + size)
            mark.draw(canvas)
        }
        val value = value ?: return
        val right = width - paddingRight - if (iconWidth > 0) iconWidth + iconGap else 0
        val left = if (isValueBelow) compoundPaddingLeft else right - valueWidth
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
        canvas.scale(valueScale, valueScale, (if (isValueBelow) left else right).toFloat(), centerY)
        canvas.drawText(value, left.toFloat(), y, valuePaint)
        canvas.restoreToCount(save)
    }

    protected fun firstLineCenterY(): Int = Math.round(getLineBounds(0, lineBounds) + (paint.descent() + paint.ascent()) / 2f)

    private fun updateShapePath() {
        shapeRect.set(0f, 0f, width.toFloat(), height.toFloat())
        shapePath.rewind()
        shapePath.addSquircle(shapeRect, radii)
    }
}
