package vadiole.unicode.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import vadiole.unicode.R
import vadiole.unicode.data.font.CharFace

internal const val CHAR_LETTER_SPACING = -0.02f

class CharTextView(context: Context) : View(context) {
    var text: String = ""
        set(value) {
            field = value
            postInvalidate()
        }
    var face = CharFace.System
        set(value) {
            field = value
            postInvalidate()
        }
    var abbreviation: String? = null
        set(value) {
            field = value
            postInvalidate()
        }
    var textSize: Float
        get() = textPaint.textSize
        set(value) {
            abbreviationPaint.textSize = value * 0.5f
            textPaint.textSize = value
            requestLayout()
        }
    var textColor: Int
        get() = textPaint.color
        set(value) {
            abbreviationPaint.color = context.getColor(R.color.characterAbbreviation)
            textPaint.color = value
            postInvalidate()
        }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 17f.dp(context)
        letterSpacing = CHAR_LETTER_SPACING
        isSubpixelText = true
    }
    private val abbreviationPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 7f.dp(context)
        letterSpacing = CHAR_LETTER_SPACING
        isSubpixelText = true
    }
    private var textPositionY: Float = 0f
    private var textPositionX: Float = 0f
    private var abbreviationY: Float = 0f

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        textPaint.typeface = null
        textPositionY = 0.5f * (h - textPaint.descent() - textPaint.ascent())
        abbreviationY = 0.5f * (h - abbreviationPaint.descent() - abbreviationPaint.ascent())
        textPositionX = (w - paddingLeft - paddingRight) / 2f + paddingLeft
    }

    override fun onDraw(canvas: Canvas) {
        val abbreviation = abbreviation
        if (abbreviation != null) {
            canvas.drawText(abbreviation, textPositionX, abbreviationY, abbreviationPaint)
        } else {
            textPaint.typeface = face.typeface
            canvas.drawText(face.textOf(text), textPositionX, textPositionY, textPaint)
        }
    }

    override fun hasOverlappingRendering() = false
}