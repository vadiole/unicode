package vadiole.unicode.ui.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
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
import vadiole.unicode.ui.common.rippleDrawable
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
    var isPeeking = false
        private set
    private val chevronSize = 24.dp(context)
    private val chevron = context.getDrawable(R.drawable.ic_chevron_down)!!.mutate().apply {
        setTint(context.getColor(R.color.windowTextSecondary))
    }
    private var titleWidth = 0f

    var openProgress = 0f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var title: String = ""
        set(value) {
            if (field == value) return
            field = value
            fit()
        }

    init {
        background = context.rippleDrawable(mask = ColorDrawable(Color.WHITE))
        contentDescription = context.getString(R.string.table_choose_block)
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
            fittedTitle = TextUtils.ellipsize(title, titlePaint, content - chevronSize, TextUtils.TruncateAt.END)
            titleWidth = titlePaint.measureText(fittedTitle, 0, fittedTitle.length)
            val nameWidth = content - glyphWidth - gap * 2 - codePaint.measureText(code)
            fittedName = TextUtils.ellipsize(name, namePaint, maxOf(0f, nameWidth), TextUtils.TruncateAt.END)
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (!isPeeking) {
            canvas.drawText(fittedTitle, 0, fittedTitle.length, sidePadding, baseline(titlePaint), titlePaint)
            val left = (sidePadding + titleWidth).toInt()
            val top = (height - chevronSize) / 2
            chevron.setBounds(left, top, left + chevronSize, top + chevronSize)
            val save = canvas.save()
            canvas.rotate(180f * openProgress, left + chevronSize / 2f, height / 2f)
            chevron.draw(canvas)
            canvas.restoreToCount(save)
            return
        }
        canvas.drawText(glyph, sidePadding + glyphWidth / 2f, baseline(glyphPaint), glyphPaint)
        canvas.drawText(fittedName, 0, fittedName.length, sidePadding + glyphWidth + gap, baseline(namePaint), namePaint)
        canvas.drawText(code, width - sidePadding, baseline(codePaint), codePaint)
    }

    private fun baseline(paint: Paint) = (height - paint.descent() - paint.ascent()) / 2f
}
