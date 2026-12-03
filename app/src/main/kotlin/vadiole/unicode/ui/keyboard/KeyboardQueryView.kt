package vadiole.unicode.ui.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import vadiole.unicode.R
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.sp

class KeyboardQueryView(context: Context, private val onTextSet: (String) -> Unit) : View(context) {
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TEXT_BODY.sp(context)
        color = context.getColor(R.color.windowTextPrimary)
    }
    private val hintPaint = Paint(textPaint).apply {
        color = context.getColor(R.color.windowTextSecondary)
    }
    private val statusPaint = Paint(hintPaint).apply {
        textAlign = Paint.Align.RIGHT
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
    private val statusGap = 12f.dp(context)
    private var statusWidth = 0f
    private var textWidth = 0f
    private var isCaretOn = true
    private val blink = object : Runnable {
        override fun run() {
            isCaretOn = !isCaretOn
            invalidate()
            postDelayed(this, BLINK_INTERVAL)
        }
    }

    private val accessibility = context.getSystemService(AccessibilityManager::class.java)

    var query: String = ""
        set(value) {
            if (field == value) return
            val before = field
            field = value
            textWidth = textPaint.measureText(value)
            restartBlink()
            sendTextChanged(before, value)
        }

    var status: String = ""
        set(value) {
            if (field == value) return
            field = value
            statusWidth = statusPaint.measureText(value)
            invalidate()
        }

    var isActive = false
        set(value) {
            if (field == value) return
            field = value
            restartBlink()
        }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun getAccessibilityClassName(): CharSequence = EditText::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isEditable = true
        info.text = query.ifEmpty { hint }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            info.hintText = hint
            info.isShowingHintText = query.isEmpty()
        }
        info.setTextSelection(query.length, query.length)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (action != AccessibilityNodeInfo.ACTION_SET_TEXT) return super.performAccessibilityAction(action, arguments)
        onTextSet(arguments?.getCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE)?.toString().orEmpty())
        return true
    }

    private fun sendTextChanged(before: String, after: String) {
        if (!accessibility.isEnabled || !isShown) return
        val prefix = before.commonPrefixWith(after).length
        val suffix = minOf(before.length, after.length).minus(prefix).let { room ->
            var length = 0
            while (length < room && before[before.length - 1 - length] == after[after.length - 1 - length]) length++
            length
        }
        @Suppress("DEPRECATION")
        val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED)
        onInitializeAccessibilityEvent(event)
        event.text.add(after)
        event.beforeText = before
        event.fromIndex = prefix
        event.removedCount = before.length - prefix - suffix
        event.addedCount = after.length - prefix - suffix
        parent?.requestSendAccessibilityEvent(this, event)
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
        if (status.isNotEmpty() && textLeft + textWidth + caretGap + caretWidth + statusGap + statusWidth <= width) {
            canvas.drawText(status, width.toFloat(), baseline, statusPaint)
        }
    }

    private companion object {
        const val BLINK_INTERVAL = 530L
    }
}
