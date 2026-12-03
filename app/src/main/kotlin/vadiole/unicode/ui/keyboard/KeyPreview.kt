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

class KeyPreview(private val anchor: View) {
    private val context: Context = anchor.context
    private val bubbleWidth = 60.dp(context)
    private val bubbleHeight = 68.dp(context)
    private val gap = 6.dp(context)
    private val gutter = 4.dp(context)
    private val extra = bubbleHeight + gap
    private val glyphSize = 36f.dp(context)
    private val labelSize = 24f.dp(context)
    private val abbreviationSize = 16f.dp(context)
    private val maxTextWidth = bubbleWidth - 12f.dp(context)
    private val surfaceRect = RectF()
    private val surface = FloatingSurfaceDrawable(context, { bounds, borderInset, surfacePath, borderPath ->
        val radius = 14f.dp(context)
        surfaceRect.set(bounds)
        surfacePath.addSquircle(surfaceRect, radius)
        surfaceRect.inset(borderInset, borderInset)
        borderPath.addSquircle(surfaceRect, radius - borderInset)
    }).apply { setBounds(0, 0, bubbleWidth, bubbleHeight) }
    private val textColor = context.getColor(R.color.windowTextPrimary)
    private val abbreviationColor = context.getColor(R.color.characterAbbreviation)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val anchorLocation = IntArray(2)
    private val sourceLocation = IntArray(2)
    private var text: String? = null
    private var owner: View? = null
    private var textSize = 0f
    private var bubbleX = 0f
    private var bubbleY = 0f

    private val overlay = object : View(context) {
        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onDraw(canvas: Canvas) {
            val text = text ?: return
            val save = canvas.save()
            canvas.translate(bubbleX, bubbleY)
            surface.draw(canvas)
            textPaint.textSize = textSize
            val baseline = (bubbleHeight - textPaint.descent() - textPaint.ascent()) / 2f
            canvas.drawText(text, bubbleWidth / 2f, baseline, textPaint)
            canvas.restoreToCount(save)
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

    fun show(source: View, text: String, isAbbreviation: Boolean, isLetter: Boolean, centerX: Float, top: Float) {
        if (anchor.windowToken == null || anchor.windowVisibility != View.VISIBLE || anchor.width == 0) return
        anchor.removeCallbacks(hideRunnable)
        if (!placeWindow()) return
        source.getLocationInWindow(sourceLocation)
        val x = sourceLocation[0] - anchorLocation[0] + centerX
        val y = sourceLocation[1] - anchorLocation[1] + top + extra
        bubbleX = (x - bubbleWidth / 2f).coerceIn(gutter.toFloat(), (anchor.width - gutter - bubbleWidth).toFloat())
        bubbleY = maxOf(0f, y - gap - bubbleHeight)
        this.text = text
        owner = source
        textPaint.color = if (isAbbreviation) abbreviationColor else textColor
        textSize = when {
            isAbbreviation -> abbreviationSize
            isLetter -> labelSize
            else -> glyphSize
        }
        textPaint.textSize = textSize
        val width = textPaint.measureText(text)
        if (width > maxTextWidth) textSize *= maxTextWidth / width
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
        overlay.invalidate()
    }

    fun dismiss() {
        anchor.removeCallbacks(hideRunnable)
        text = null
        owner = null
        if (popup.isShowing) popup.dismiss()
    }

    private fun placeWindow(): Boolean {
        anchor.getLocationInWindow(anchorLocation)
        val x = anchorLocation[0]
        val y = anchorLocation[1] - extra
        val width = anchor.width
        val height = anchor.height + extra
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
    }
}
