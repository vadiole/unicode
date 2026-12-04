package vadiole.unicode.ui.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.ViewConfiguration
import android.view.ViewGroup
import vadiole.unicode.R
import vadiole.unicode.ui.common.FloatingSurfaceDrawable
import vadiole.unicode.ui.common.addSquircle
import vadiole.unicode.ui.common.dp

class KeyPopup(private val host: ViewGroup, private val onChoose: (Char) -> Unit) : KeyView.HoldTracker {
    private val context = host.context
    private val cellWidth = CELL_WIDTH.dp(context)
    private val margin = MARGIN.dp(context)
    private val gap = GAP.dp(context)
    private val highlightInset = HIGHLIGHT_INSET.dp(context)
    private val highlightRadius = HIGHLIGHT_RADIUS.dp(context)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val tickInterval = if (Build.VERSION.SDK_INT >= 34) 17L else 30L
    private val tick = if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK
    private val surface = FloatingSurfaceDrawable(context, FloatingSurfaceDrawable.squircle(RADIUS.dp(context)))
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.ripple) }
    private val highlightPath = Path()
    private val highlightRect = RectF()
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = context.getColor(R.color.windowTextPrimary)
    }
    private val bounds = RectF()
    private val keyRect = Rect()
    private var key: KeyView? = null
    private var sources = ""
    private var labels = emptyArray<String>()
    private var count = 0
    private val sizes = FloatArray(MAX_CELLS)
    private val baselines = FloatArray(MAX_CELLS)
    private var keyLeft = 0f
    private var keyTop = 0f
    private var keyBottom = 0f
    private var originX = 0f
    private var originY = 0f
    private var isSliding = false
    private var highlight = NONE
    private var lastTick = 0L

    val isOpen: Boolean
        get() = key != null

    fun open(key: KeyView, sources: String, labels: Array<String>, textSize: Float, cellHeight: Int, areaLeft: Int, areaRight: Int) {
        close()
        val count = minOf(sources.length, labels.size, MAX_CELLS)
        if (count == 0) return
        this.count = count
        keyRect.setEmpty()
        host.offsetDescendantRectToMyCoords(key, keyRect)
        keyLeft = keyRect.left.toFloat()
        keyTop = keyRect.top.toFloat()
        keyBottom = keyTop + key.height
        key.getKeyBounds(keyRect)
        val width = cellWidth * count
        val right = keyLeft + keyRect.right
        val left = right.coerceAtMost(areaRight - margin) - width
        val clampedLeft = left.coerceAtLeast(areaLeft + margin)
        val bottom = keyTop + keyRect.top - gap
        bounds.set(clampedLeft, bottom - cellHeight, clampedLeft + width, bottom)
        surface.setBounds(bounds.left.toInt(), bounds.top.toInt(), bounds.right.toInt(), bounds.bottom.toInt())
        this.sources = sources
        this.labels = labels
        val maxWidth = cellWidth * MAX_LABEL_WIDTH
        for (i in 0 until count) {
            textPaint.textSize = textSize
            val measured = textPaint.measureText(labels[i])
            val size = if (measured > maxWidth) textSize * maxWidth / measured else textSize
            textPaint.textSize = size
            sizes[i] = size
            baselines[i] = bounds.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
        }
        originX = keyLeft + key.touchX
        originY = keyTop + key.touchY
        isSliding = false
        lastTick = 0L
        this.key = key
        setHighlight(count - 1)
        key.startTracking(this)
        key.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        host.invalidate()
    }

    fun close() {
        val owner = key ?: return
        owner.stopTracking()
        dismiss()
    }

    override fun onMove(x: Float, y: Float) {
        val owner = key ?: return
        val hostX = keyLeft + x
        val hostY = keyTop + y
        if (!isSliding) {
            val dx = hostX - originX
            val dy = hostY - originY
            if (dx * dx + dy * dy <= touchSlop * touchSlop) return
            isSliding = true
        }
        val next = if (hostY < bounds.top - bounds.height() || hostY > keyBottom) {
            NONE
        } else {
            ((hostX - bounds.left) / cellWidth).toInt().coerceIn(0, count - 1)
        }
        if (next == highlight) return
        if (next != NONE && highlight != NONE) {
            val now = SystemClock.uptimeMillis()
            if (now - lastTick >= tickInterval) {
                owner.performHapticFeedback(tick)
                lastTick = now
            }
        }
        setHighlight(next)
        host.invalidate()
    }

    override fun onCommit() {
        val chosen = if (highlight != NONE) sources[highlight] else null
        dismiss()
        if (chosen != null) onChoose(chosen)
    }

    override fun onCancel() = dismiss()

    fun draw(canvas: Canvas) {
        if (key == null) return
        surface.draw(canvas)
        if (highlight != NONE) canvas.drawPath(highlightPath, highlightPaint)
        for (i in 0 until count) {
            textPaint.textSize = sizes[i]
            canvas.drawText(labels[i], bounds.left + cellWidth * (i + 0.5f), baselines[i], textPaint)
        }
    }

    private fun setHighlight(index: Int) {
        highlight = index
        highlightPath.rewind()
        if (index == NONE) return
        val left = bounds.left + cellWidth * index
        highlightRect.set(left + highlightInset, bounds.top + highlightInset, left + cellWidth - highlightInset, bounds.bottom - highlightInset)
        highlightPath.addSquircle(highlightRect, highlightRadius)
    }

    private fun dismiss() {
        if (key == null) return
        key = null
        highlight = NONE
        highlightPath.rewind()
        host.invalidate()
    }

    private companion object {
        const val NONE = -1
        const val MAX_CELLS = 8
        const val CELL_WIDTH = 36f
        const val MARGIN = 8f
        const val GAP = 6f
        const val RADIUS = 14f
        const val HIGHLIGHT_INSET = 3f
        const val HIGHLIGHT_RADIUS = 9f
        const val MAX_LABEL_WIDTH = 0.7f
    }
}
