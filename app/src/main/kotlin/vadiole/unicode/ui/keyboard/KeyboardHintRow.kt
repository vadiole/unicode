package vadiole.unicode.ui.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import vadiole.unicode.R
import vadiole.unicode.ui.common.TEXT_CAPTION
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.sp
import vadiole.unicode.ui.common.wrapContent

@SuppressLint("WrongConstant")
class KeyboardHintRow(context: Context, private val spanCount: Int) : TextView(context) {
    private val iconSize = ICON_SIZE.dp(context)
    private val verticalPadding = VERTICAL_PADDING.dp(context)
    private val baseTextSize = TEXT_SECONDARY.sp(context)
    private val minTextSize = minOf(TEXT_CAPTION.sp(context), TEXT_CAPTION.dp(context))
    private val measurePaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var cellWidth = -1
    private var fittedWidth = -1
    private var fittedText = ""

    init {
        layoutParams = RecyclerView.LayoutParams(matchParent, wrapContent)
        setTextColor(context.getColor(R.color.windowTextSecondary))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SECONDARY)
        typeface = fontRegular
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        includeFontPadding = false
        ellipsize = TextUtils.TruncateAt.END
        breakStrategy = Layout.BREAK_STRATEGY_BALANCED
        val star = context.getDrawable(R.drawable.ic_star)!!.mutate().apply {
            setTint(context.getColor(R.color.windowTextSecondary))
            setBounds(0, 0, iconSize, iconSize)
        }
        setCompoundDrawablesRelative(star, null, null, null)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val cell = width / spanCount
        if (cell != cellWidth) {
            cellWidth = cell
            val start = maxOf(0, (cell - iconSize) / 2)
            setPaddingRelative(start, verticalPadding, start, verticalPadding)
            compoundDrawablePadding = maxOf(0, cell - start - iconSize)
            minHeight = cell
        }
        if (width != fittedWidth || !TextUtils.equals(text, fittedText)) {
            fittedWidth = width
            fittedText = text.toString()
            fitToRow(width - compoundPaddingLeft - compoundPaddingRight, cell - verticalPadding * 2)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        layout?.let { scrollTo(it.blockLeft().toInt(), 0) }
    }

    private fun fitToRow(textWidth: Int, available: Int) {
        measurePaint.set(paint)
        measurePaint.textSize = baseTextSize
        val lineShare = measurePaint.fontMetrics.let { it.descent - it.ascent } / baseTextSize
        var lines = 1
        var size = minOf(baseTextSize, available / lineShare)
        if (!fits(size, lines, textWidth)) {
            lines = MAX_LINES
            size = (available / (lines * lineShare)).coerceIn(minTextSize, baseTextSize)
            while (size > minTextSize && !fits(size, lines, textWidth)) size = maxOf(minTextSize, size * SHRINK)
        }
        maxLines = lines
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
    }

    private fun fits(size: Float, lines: Int, textWidth: Int): Boolean {
        if (textWidth <= 0) return true
        measurePaint.textSize = size
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, measurePaint, textWidth)
            .setIncludePad(false)
            .setBreakStrategy(breakStrategy)
            .setHyphenationFrequency(hyphenationFrequency)
            .build()
        return layout.lineCount <= lines
    }

    private companion object {
        const val MAX_LINES = 2
        const val ICON_SIZE = 24
        const val VERTICAL_PADDING = 4
        const val SHRINK = 0.92f
    }
}
