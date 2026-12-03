package vadiole.unicode.ui.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import vadiole.unicode.R
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.sp

class KeyboardQueryView(context: Context) : View(context) {
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TEXT_BODY.sp(context)
        color = context.getColor(R.color.windowTextPrimary)
    }
    private val hintPaint = Paint(textPaint).apply {
        color = context.getColor(R.color.windowTextSecondary)
    }
    private val caretPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.searchFieldCursor)
    }
    private val icon = context.getDrawable(R.drawable.ic_search)!!.mutate().apply {
        setTint(context.getColor(R.color.windowTextSecondary))
    }
    private val hint = context.getString(R.string.search_hint)
    private val iconSize = 24.dp(context)
    private val iconLeft = 12.dp(context)
    private val textLeft = 44f.dp(context)
    private val caretWidth = 2f.dp(context)
    private val caretHeight = 20f.dp(context)
    private val caretGap = 1f.dp(context)
    private var textWidth = 0f
    private var isCaretOn = true
    private val blink = object : Runnable {
        override fun run() {
            isCaretOn = !isCaretOn
            invalidate()
            postDelayed(this, BLINK_INTERVAL)
        }
    }

    var query: String = ""
        set(value) {
            if (field == value) return
            field = value
            textWidth = textPaint.measureText(value)
            contentDescription = value.ifEmpty { hint }
            restartBlink()
        }

    var isActive = false
        set(value) {
            if (field == value) return
            field = value
            restartBlink()
        }

    init {
        contentDescription = hint
    }

    private fun restartBlink() {
        removeCallbacks(blink)
        isCaretOn = true
        if (isActive && isAttachedToWindow && windowVisibility == VISIBLE) postDelayed(blink, BLINK_INTERVAL)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        restartBlink()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(blink)
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        restartBlink()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val top = (h - iconSize) / 2
        icon.setBounds(iconLeft, top, iconLeft + iconSize, top + iconSize)
    }

    override fun onDraw(canvas: Canvas) {
        icon.draw(canvas)
        val baseline = (height - textPaint.descent() - textPaint.ascent()) / 2f
        val room = width - textLeft - caretWidth - caretGap
        val shift = minOf(0f, room - textWidth)
        val save = canvas.save()
        canvas.clipRect(textLeft, 0f, width.toFloat(), height.toFloat())
        if (query.isEmpty()) {
            canvas.drawText(hint, textLeft + caretWidth + caretGap * 3, baseline, hintPaint)
        } else {
            canvas.drawText(query, textLeft + shift, baseline, textPaint)
        }
        if (isCaretOn) {
            val left = if (query.isEmpty()) textLeft else textLeft + shift + textWidth + caretGap
            val top = (height - caretHeight) / 2f
            canvas.drawRoundRect(left, top, left + caretWidth, top + caretHeight, caretWidth / 2f, caretWidth / 2f, caretPaint)
        }
        canvas.restoreToCount(save)
    }

    private companion object {
        const val BLINK_INTERVAL = 530L
    }
}
