package vadiole.unicode.ui.common

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.doOnPreDraw
import vadiole.unicode.R

class UndoBar(context: Context) : LinearLayout(context) {
    private val radius = groupRadius(context).toFloat()
    private val rise = RISE.dp(context)
    private val gap = 12.dp(context)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.primaryControl) }
    private val fillRect = RectF()
    private val fillPath = Path()
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    private var onUndo: (() -> Unit)? = null
    private var onEnd: (() -> Unit)? = null
    private val timeout = Runnable { dismiss() }

    private val message = TextView(context).apply {
        textSize = TEXT_BODY
        typeface = fontRegular
        includeFontPadding = false
        maxLines = UNDO_LINES
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(context.getColor(R.color.layer0))
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val undo = TextView(context).apply {
        textSize = TEXT_BODY
        typeface = fontSemibold
        includeFontPadding = false
        gravity = Gravity.CENTER
        minWidth = 64.dp(context)
        minHeight = 48.dp(context)
        setPadding(16.dp(context), 0, 16.dp(context), 0)
        setText(R.string.undo)
        setTextColor(context.getColor(R.color.layer0))
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isFocusable = true
        background = RippleDrawable(ColorStateList.valueOf(context.getColor(R.color.layer0) and 0x00FFFFFF or RIPPLE_ALPHA), null, SquircleDrawable(radius.toInt(), color = Color.WHITE))
        onClick = { this@UndoBar.undo() }
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = 48.dp(context)
        setPadding(16.dp(context), 0, 0, 0)
        setWillNotDraw(false)
        isClickable = true
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        addView(message, linearParams(0, wrapContent, Gravity.CENTER_VERTICAL, weight = 1f, marginTop = 14.dp(context), marginBottom = 14.dp(context)))
        addView(undo, linearParams(wrapContent, matchParent))
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            (layoutParams as? MarginLayoutParams)?.bottomMargin = maxOf(insets.navigationBars.bottom, insets.ime.bottom) + gap
            requestLayout()
            insets
        }
    }

    fun show(text: CharSequence, onUndo: () -> Unit, onEnd: () -> Unit) {
        present(text, onUndo, onEnd)
        if (accessibility?.isTouchExplorationEnabled == true) {
            post { performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
        } else {
            startTimeout(AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS)
        }
    }

    fun showMessage(text: CharSequence) {
        dismiss()
        present(text, onUndo = null, onEnd = {})
        announceStatus(text)
        startTimeout(AccessibilityManager.FLAG_CONTENT_TEXT)
    }

    private fun startTimeout(content: Int) {
        val shown = onEnd
        doOnPreDraw { if (onEnd === shown) postDelayed(timeout, timeoutMillis(content)) }
    }

    private fun present(text: CharSequence, onUndo: (() -> Unit)?, onEnd: () -> Unit) {
        removeCallbacks(timeout)
        val wasShown = this.onEnd != null && visibility == VISIBLE
        this.onUndo = onUndo
        this.onEnd = onEnd
        message.text = text
        message.maxLines = if (onUndo == null) MESSAGE_LINES else UNDO_LINES
        undo.visibility = if (onUndo == null) GONE else VISIBLE
        setPadding(paddingLeft, 0, if (onUndo == null) paddingLeft else 0, 0)
        contentDescription = text
        visibility = VISIBLE
        animate().cancel()
        if (!wasShown && animatorsEnabled) {
            alpha = 0f
            translationY = rise
            animate().alpha(1f).translationY(0f).setDuration(ENTER).setInterpolator(strongEaseOut).start()
        } else {
            alpha = 1f
            translationY = 0f
        }
    }

    private fun timeoutMillis(content: Int): Long {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || accessibility == null) return TIMEOUT
        return accessibility.getRecommendedTimeoutMillis(TIMEOUT.toInt(), content).toLong()
    }

    private fun undo() {
        val onUndo = onUndo ?: return
        clear()
        hide()
        onUndo()
    }

    fun dismiss() {
        val onEnd = onEnd ?: return
        clear()
        hide()
        onEnd()
    }

    private fun clear() {
        removeCallbacks(timeout)
        onUndo = null
        onEnd = null
    }

    private fun hide() {
        animate().cancel()
        if (!animatorsEnabled || !isShown) {
            visibility = GONE
            return
        }
        animate().alpha(0f).setDuration(EXIT).setInterpolator(LinearInterpolator()).withEndAction { visibility = GONE }.start()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val side = 16.dp(context)
        val available = MeasureSpec.getSize(widthMeasureSpec) - side * 2
        super.onMeasure(exactly(minOf(available, maxContentWidth(context) - side * 2)), heightMeasureSpec)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fillRect.set(0f, 0f, w.toFloat(), h.toFloat())
        fillPath.rewind()
        fillPath.addSquircle(fillRect, radius)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawPath(fillPath, fillPaint)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (onUndo == null) return
        info.isClickable = true
        info.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, context.getString(R.string.undo)))
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (action == AccessibilityNodeInfo.ACTION_CLICK && onUndo != null) {
            undo()
            return true
        }
        return super.performAccessibilityAction(action, arguments)
    }

    override fun onDetachedFromWindow() {
        dismiss()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val TIMEOUT = 5000L
        const val ENTER = 250L
        const val EXIT = 150L
        const val RISE = 16f
        const val RIPPLE_ALPHA = 0x33000000
        const val UNDO_LINES = 2
        const val MESSAGE_LINES = 5
    }
}
