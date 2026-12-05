package vadiole.unicode.ui.keyboard

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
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
    private val clearLocation = IntArray(2)
    private var text: String? = null
    private var owner: View? = null
    private var textSize = 0f
    private var textX = 0f
    private var shownAt = 0L
    private var isLeaving = false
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
            canvas.drawText(text, textX, baseline, textPaint)
        }
    }
    private val popup = PopupWindow(overlay).apply {
        isTouchable = false
        isFocusable = false
        isClippingEnabled = false
        animationStyle = 0
        setBackgroundDrawable(ColorDrawable(0))
    }
    private val exitInterpolator = DecelerateInterpolator()
    private val exit = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = KeyTiming.PREVIEW_EXIT
        interpolator = LinearInterpolator()
        addUpdateListener { animator -> applyExit(animator.animatedFraction) }
        addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (isLeaving) finish()
            }
        })
    }
    private val exitRunnable = Runnable { exit.start() }
    private val lingerRunnable = Runnable { finish() }

    fun show(
        source: View,
        text: String,
        isAbbreviation: Boolean,
        isLetter: Boolean,
        centerX: Float,
        top: Float,
        cellGlyphSize: Float = 0f,
        inkScale: Float = 1f,
        owner: View = source,
        keepClear: View? = null,
        strict: Boolean = false,
    ) {
        if (!canShow()) return
        stopLeaving()
        anchor.getLocationInWindow(anchorLocation)
        source.getLocationInWindow(sourceLocation)
        val ceiling = anchorLocation[1] - extra
        val sourceTop = (sourceLocation[1] + top).toInt()
        var scale = (cellGlyphSize * ZOOM / glyphSize).coerceIn(1f, MAX_SCALE)
        var height = (baseHeight * scale).toInt()
        var y = maxOf(ceiling, sourceTop - gap - height)
        if (keepClear != null) {
            keepClear.getLocationInWindow(clearLocation)
            val clearTop = clearLocation[1]
            if (y < clearTop + keepClear.height && y + height > clearTop) {
                val room = clearTop - gap - ceiling
                if (room >= baseHeight) {
                    scale = minOf(scale, room.toFloat() / baseHeight)
                    height = (baseHeight * scale).toInt()
                    y = clearTop - gap - height
                } else if (strict) {
                    hide(animate = true)
                    return
                }
            }
        }
        val width = (baseWidth * scale).toInt()
        if (width != bubbleWidth || height != bubbleHeight) {
            bubbleWidth = width
            bubbleHeight = height
            surface.setBounds(0, 0, width, height)
            overlay.pivotX = width / 2f
            overlay.pivotY = height.toFloat()
        }
        val minX = anchorLocation[0] + gutter
        val maxX = anchorLocation[0] + anchor.width - gutter - width
        val x = (sourceLocation[0] + centerX - width / 2f).toInt().coerceIn(minX, maxOf(minX, maxX))
        if (!placeWindow(x, y, width, height)) return
        this.text = text
        this.owner = owner
        shownAt = SystemClock.uptimeMillis()
        textPaint.color = if (isAbbreviation) abbreviationColor else textColor
        textSize = when {
            isAbbreviation -> abbreviationSize * scale
            isLetter -> labelSize
            else -> glyphSize * scale * inkScale
        }
        textPaint.textSize = textSize
        val maxTextWidth = width - textPadding * scale
        var measured = textPaint.measureText(text)
        if (measured > maxTextWidth) {
            textSize *= maxTextWidth / measured
            measured = maxTextWidth
        }
        val margin = textPadding * scale / 2f
        val start = margin + measured / 2f
        val end = width - margin - measured / 2f
        textX = if (start < end) (sourceLocation[0] + centerX - x).coerceIn(start, end) else width / 2f
        overlay.visibility = View.VISIBLE
        overlay.invalidate()
    }

    fun hide(source: View? = null, animate: Boolean = false) {
        if (text == null || (source != null && source !== owner)) return
        if (!animate) {
            finish()
            return
        }
        if (isLeaving) return
        isLeaving = true
        if (KeyVariants.previewLingers) {
            anchor.postDelayed(lingerRunnable, LINGER)
            return
        }
        val visible = SystemClock.uptimeMillis() - shownAt
        if (visible < KeyTiming.PREVIEW_MIN_VISIBLE) anchor.postDelayed(exitRunnable, KeyTiming.PREVIEW_MIN_VISIBLE - visible) else exit.start()
    }

    fun prewarm() {
        if (popup.isShowing || !canShow()) return
        anchor.getLocationInWindow(anchorLocation)
        placeWindow(anchorLocation[0] + gutter, anchorLocation[1] - extra, baseWidth, baseHeight)
    }

    fun dismiss() {
        finish()
        if (popup.isShowing) popup.dismiss()
    }

    private fun canShow(): Boolean = anchor.windowToken != null && anchor.windowVisibility == View.VISIBLE && anchor.width > 0

    private fun applyExit(progress: Float) {
        val scale = 1f - (1f - EXIT_SCALE) * exitInterpolator.getInterpolation(progress)
        overlay.alpha = 1f - progress
        overlay.scaleX = scale
        overlay.scaleY = scale
    }

    private fun stopLeaving() {
        if (!isLeaving) return
        isLeaving = false
        anchor.removeCallbacks(exitRunnable)
        anchor.removeCallbacks(lingerRunnable)
        exit.cancel()
        applyExit(0f)
    }

    private fun finish() {
        stopLeaving()
        text = null
        owner = null
        overlay.visibility = View.INVISIBLE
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
        const val EXIT_SCALE = 0.94f
        const val ZOOM = 1.6f
        const val MAX_SCALE = 2f
    }
}
