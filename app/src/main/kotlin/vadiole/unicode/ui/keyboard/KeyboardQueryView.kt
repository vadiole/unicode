package vadiole.unicode.ui.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.text.TextDirectionHeuristics
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import vadiole.unicode.R
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.sp
import kotlin.math.hypot

class KeyboardQueryView(
    context: Context,
    private val onTextSet: (String) -> Unit,
    private val onPlaceCaret: () -> Unit,
) : View(context) {
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TEXT_BODY.sp(context)
        typeface = fontRegular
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
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.windowTextSelection)
    }
    private val selectionPadding = 2f.dp(context)
    private val selectionRadius = 4f.dp(context)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var isTapping = false
    private val icon = context.getDrawable(R.drawable.ic_search)!!.mutate().apply {
        setTint(context.getColor(R.color.windowTextSecondary))
    }
    private val hint = context.getString(R.string.search_hint)
    private val iconSize = 24.dp(context)
    private val iconLeft = 8.dp(context)
    private val textLeft = 40f.dp(context)
    private val caretWidth = 2f.dp(context)
    private val caretHeight = 20f.dp(context)
    private val caretGap = 1f.dp(context)
    private val statusGap = 12f.dp(context)
    private var statusWidth = 0f
    private var textWidth = 0f
    private var isQueryRtl = false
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
            isQueryRtl = TextDirectionHeuristics.FIRSTSTRONG_LTR.isRtl(value, 0, value.length)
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

    var isQueryReplacing = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) isTapping = false
            restartBlink()
            sendSelectionChanged()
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
        info.setTextSelection(if (isQueryReplacing) 0 else query.length, query.length)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT)
        if (isQueryReplacing) {
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_SELECTION)
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_SET_TEXT -> {
            onTextSet(arguments?.getCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE)?.toString().orEmpty())
            true
        }
        AccessibilityNodeInfo.ACTION_CLICK -> isQueryReplacing && performClick()
        AccessibilityNodeInfo.ACTION_SET_SELECTION -> isQueryReplacing && isCollapsed(arguments) && performClick()
        else -> super.performAccessibilityAction(action, arguments)
    }

    private fun isCollapsed(arguments: Bundle?): Boolean {
        val start = arguments?.getInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, -1) ?: -1
        val end = arguments?.getInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, -1) ?: -1
        return start == end
    }

    override fun performClick(): Boolean {
        super.performClick()
        if (!isQueryReplacing) return false
        onPlaceCaret()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!isQueryReplacing) return false
                downX = event.x
                downY = event.y
                isTapping = true
            }
            MotionEvent.ACTION_MOVE -> if (isTapping && hypot(event.x - downX, event.y - downY) > touchSlop) isTapping = false
            MotionEvent.ACTION_UP -> if (isTapping) {
                isTapping = false
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> isTapping = false
        }
        return true
    }

    private fun sendSelectionChanged() {
        if (!accessibility.isEnabled || !isShown) return
        @Suppress("DEPRECATION")
        val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED)
        onInitializeAccessibilityEvent(event)
        event.text.add(query)
        event.fromIndex = if (isQueryReplacing) 0 else query.length
        event.toIndex = query.length
        event.itemCount = query.length
        parent?.requestSendAccessibilityEvent(this, event)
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
        if (isActive && !isQueryReplacing && isAttachedToWindow && windowVisibility == VISIBLE) postDelayed(blink, BLINK_INTERVAL)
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
        val shift = if (isQueryRtl) 0f else minOf(0f, room - textWidth)
        val showsCaret = isCaretOn && !isQueryReplacing
        val isCaretBeforeText = query.isEmpty() || isQueryRtl
        val save = canvas.save()
        canvas.clipRect(textLeft, 0f, width.toFloat(), height.toFloat())
        if (query.isEmpty()) {
            canvas.drawText(hint, textLeft, baseline, hintPaint)
        } else {
            if (isQueryReplacing) {
                val top = baseline + textPaint.ascent() - selectionPadding
                val bottom = baseline + textPaint.descent() + selectionPadding
                canvas.drawRoundRect(textLeft + shift, top, textLeft + shift + textWidth, bottom, selectionRadius, selectionRadius, selectionPaint)
            }
            canvas.drawText(query, textLeft + shift, baseline, textPaint)
        }
        if (showsCaret && !isCaretBeforeText) drawCaret(canvas, textLeft + shift + textWidth + caretGap)
        canvas.restoreToCount(save)
        if (showsCaret && isCaretBeforeText) drawCaret(canvas, textLeft - caretGap - caretWidth)
        if (status.isNotEmpty() && textLeft + textWidth + caretGap + caretWidth + statusGap + statusWidth <= width) {
            canvas.drawText(status, width.toFloat(), baseline, statusPaint)
        }
    }

    private fun drawCaret(canvas: Canvas, left: Float) {
        val top = (height - caretHeight) / 2f
        canvas.drawRoundRect(left, top, left + caretWidth, top + caretHeight, caretWidth / 2f, caretWidth / 2f, caretPaint)
    }

    private companion object {
        const val BLINK_INTERVAL = 530L
    }
}
