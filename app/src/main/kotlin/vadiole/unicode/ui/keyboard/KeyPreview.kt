package vadiole.unicode.ui.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.widget.PopupWindow
import vadiole.unicode.R
import vadiole.unicode.ui.common.FloatingSurfaceDrawable
import vadiole.unicode.ui.common.addSquircle
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.sp

class KeyPreview(private val anchor: View) {
    private val context: Context = anchor.context
    private val baseWidth = 60.dp(context)
    private val baseHeight = 68.dp(context)
    private val gap = 6.dp(context)
    private val gutter = 4.dp(context)
    private val extra = baseHeight + gap
    private val glyphSize = 36f.dp(context)
    private val labelSize = 24f.sp(context)
    private val abbreviationSize = 16f.dp(context)
    private val textPadding = 12f.dp(context)
    private val surfaceRect = RectF()
    private val surface = FloatingSurfaceDrawable(context, { bounds, borderInset, surfacePath, borderPath ->
        val radius = 14f.dp(context)
        surfaceRect.set(bounds)
        surfacePath.addSquircle(surfaceRect, radius)
        surfaceRect.inset(borderInset, borderInset)
        borderPath.addSquircle(surfaceRect, radius - borderInset)
    })
    private val textColor = context.getColor(R.color.windowTextPrimary)
    private val abbreviationColor = context.getColor(R.color.characterAbbreviation)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val anchorLocation = IntArray(2)
    private val sourceLocation = IntArray(2)
    private var text: String? = null
    private var owner: View? = null
    private var textSize = 0f
    private var bubbleWidth = 0
    private var bubbleHeight = 0

    private val overlay = object : View(context) {
        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = INVISIBLE
        }

        override fun onDraw(canvas: Canvas) {
            val text = text ?: return
            surface.draw(canvas)
            textPaint.textSize = textSize
            val baseline = (bubbleHeight - textPaint.descent() - textPaint.ascent()) / 2f
            canvas.drawText(text, bubbleWidth / 2f, baseline, textPaint)
        }
    }
    private val popup = PopupWindow(overlay).apply {
        isTouchable = false
        isFocusable = false
        isClippingEnabled = false
        animationStyle = 0
        setBackgroundDrawable(ColorDrawable(0))
    }
    private val hideRunnable = Runnable { hide() }

    fun show(
        source: View,
        text: String,
        isAbbreviation: Boolean,
        isLetter: Boolean,
        centerX: Float,
        top: Float,
        cellGlyphSize: Float = 0f,
        inkScale: Float = 1f,
    ) {
        if (anchor.windowToken == null || anchor.windowVisibility != View.VISIBLE || anchor.width == 0) return
        anchor.removeCallbacks(hideRunnable)
        val scale = (cellGlyphSize * ZOOM / glyphSize).coerceIn(1f, MAX_SCALE)
        val width = (baseWidth * scale).toInt()
        val height = (baseHeight * scale).toInt()
        if (width != bubbleWidth || height != bubbleHeight) {
            bubbleWidth = width
            bubbleHeight = height
            surface.setBounds(0, 0, width, height)
        }
        anchor.getLocationInWindow(anchorLocation)
        source.getLocationInWindow(sourceLocation)
        val minX = anchorLocation[0] + gutter
        val maxX = anchorLocation[0] + anchor.width - gutter - width
        val x = (sourceLocation[0] + centerX - width / 2f).toInt().coerceIn(minX, maxOf(minX, maxX))
        val y = maxOf(anchorLocation[1] - extra, (sourceLocation[1] + top).toInt() - gap - height)
        if (!placeWindow(x, y, width, height)) return
        this.text = text
        owner = source
        textPaint.color = if (isAbbreviation) abbreviationColor else textColor
        textSize = when {
            isAbbreviation -> abbreviationSize * scale
            isLetter -> labelSize
            else -> glyphSize * scale * inkScale
        }
        textPaint.textSize = textSize
        val maxTextWidth = width - textPadding * scale
        val measured = textPaint.measureText(text)
        if (measured > maxTextWidth) textSize *= maxTextWidth / measured
        overlay.visibility = View.VISIBLE
        overlay.invalidate()
    }

    fun hide(source: View? = null, delayed: Boolean = false) {
        if (text == null || (source != null && source !== owner)) return
        anchor.removeCallbacks(hideRunnable)
        if (delayed) {
            anchor.postDelayed(hideRunnable, LINGER)
            return
        }
        text = null
        owner = null
        overlay.visibility = View.INVISIBLE
    }

    fun dismiss() {
        anchor.removeCallbacks(hideRunnable)
        text = null
        owner = null
        overlay.visibility = View.INVISIBLE
        if (popup.isShowing) popup.dismiss()
    }

    private fun placeWindow(x: Int, y: Int, width: Int, height: Int): Boolean {
        if (!popup.isShowing) {
            popup.width = width
            popup.height = height
            return try {
                popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
                true
            } catch (_: RuntimeException) {
                false
            }
        }
        popup.update(x, y, width, height)
        return true
    }

    private companion object {
        const val LINGER = 70L
        const val ZOOM = 1.6f
        const val MAX_SCALE = 2f
    }
}
