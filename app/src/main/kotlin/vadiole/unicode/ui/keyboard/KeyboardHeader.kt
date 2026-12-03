package vadiole.unicode.ui.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import vadiole.unicode.R
import vadiole.unicode.data.CharObj
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.TEXT_TITLE
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontSemibold
import vadiole.unicode.ui.common.sp

class KeyboardHeader(context: Context) : View(context) {
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TEXT_TITLE.sp(context)
        typeface = fontSemibold
        color = context.getColor(R.color.windowTextPrimary)
    }
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 22f.dp(context)
        color = context.getColor(R.color.windowTextPrimary)
    }
    private val namePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TEXT_BODY.sp(context)
        typeface = fontSemibold
        color = context.getColor(R.color.windowTextPrimary)
    }
    private val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        textSize = TEXT_SECONDARY.sp(context)
        fontFeatureSettings = "tnum"
        color = context.getColor(R.color.windowTextSecondary)
    }
    private val sidePadding = 16f.dp(context)
    private val glyphWidth = 28f.dp(context)
    private val gap = 12f.dp(context)
    private var fittedTitle: CharSequence = ""
    private var fittedName: CharSequence = ""
    private var glyph = ""
    private var code = ""
    private var name = ""
    private var isPeeking = false

    var title: String = ""
        set(value) {
            if (field == value) return
            field = value
            fit()
        }

    fun peek(char: CharObj) {
        glyph = char.char
        name = char.name
        code = char.infoValues[0]
        isPeeking = true
        fit()
    }

    fun endPeek() {
        if (!isPeeking) return
        isPeeking = false
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = fit()

    private fun fit() {
        val content = width - sidePadding * 2
        if (content > 0f) {
            fittedTitle = TextUtils.ellipsize(title, titlePaint, content, TextUtils.TruncateAt.END)
            val nameWidth = content - glyphWidth - gap * 2 - codePaint.measureText(code)
            fittedName = TextUtils.ellipsize(name, namePaint, maxOf(0f, nameWidth), TextUtils.TruncateAt.END)
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (!isPeeking) {
            canvas.drawText(fittedTitle, 0, fittedTitle.length, sidePadding, baseline(titlePaint), titlePaint)
            return
        }
        canvas.drawText(glyph, sidePadding + glyphWidth / 2f, baseline(glyphPaint), glyphPaint)
        canvas.drawText(fittedName, 0, fittedName.length, sidePadding + glyphWidth + gap, baseline(namePaint), namePaint)
        canvas.drawText(code, width - sidePadding, baseline(codePaint), codePaint)
    }

    private fun baseline(paint: Paint) = (height - paint.descent() - paint.ascent()) / 2f
}
