package vadiole.unicode.ui.keyboard

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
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
    private var exitProgress = 0f
    private var windowRoot: View? = null
    private var bandX = 0
    private var bandY = 0

    private val bubble = object : Drawable() {
        override fun draw(canvas: Canvas) = drawBubble(canvas, bounds.left.toFloat(), bounds.top.toFloat())
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private val overlay = object : View(context) {
        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = INVISIBLE
        }

        override fun onDraw(canvas: Canvas) = drawBubble(canvas, bandX.toFloat(), bandY.toFloat())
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
        }
        val minX = anchorLocation[0] + gutter
        val maxX = anchorLocation[0] + anchor.width - gutter - width
        val x = (sourceLocation[0] + centerX - width / 2f).toInt().coerceIn(minX, maxOf(minX, maxX))
        val root = anchor.rootView
        if (y >= 0 && y + height <= root.height) {
            if (windowRoot !== root) {
                windowRoot?.overlay?.remove(bubble)
                root.overlay.add(bubble)
                windowRoot = root
            }
            overlay.visibility = View.INVISIBLE
            bubble.setBounds(x, y, x + width, y + height)
        } else {
            leaveWindowRoot()
            if (!placeBand()) return
            bandX = x - anchorLocation[0]
            bandY = y - ceiling
        }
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
        if (windowRoot != null) {
            bubble.invalidateSelf()
        } else {
            overlay.visibility = View.VISIBLE
            overlay.invalidate()
        }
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
        if (anchorLocation[1] - extra >= 0) return
        placeBand()
    }

    fun dismiss() {
        finish()
        if (popup.isShowing) popup.dismiss()
    }

    private fun canShow(): Boolean = anchor.windowToken != null && anchor.windowVisibility == View.VISIBLE && anchor.width > 0

    private fun drawBubble(canvas: Canvas, left: Float, top: Float) {
        val text = text ?: return
        val save = if (exitProgress > 0f) {
            canvas.saveLayerAlpha(left, top, left + bubbleWidth, top + bubbleHeight, ((1f - exitProgress) * 255).toInt())
        } else {
            canvas.save()
        }
        canvas.translate(left, top)
        if (exitProgress > 0f) {
            val scale = 1f - (1f - EXIT_SCALE) * exitInterpolator.getInterpolation(exitProgress)
            canvas.scale(scale, scale, bubbleWidth / 2f, bubbleHeight.toFloat())
        }
        surface.draw(canvas)
        textPaint.textSize = textSize
        val baseline = (bubbleHeight - textPaint.descent() - textPaint.ascent()) / 2f
        canvas.drawText(text, textX, baseline, textPaint)
        canvas.restoreToCount(save)
    }

    private fun applyExit(progress: Float) {
        exitProgress = progress
        if (windowRoot != null) bubble.invalidateSelf() else overlay.invalidate()
    }

    private fun leaveWindowRoot() {
        windowRoot?.overlay?.remove(bubble)
        windowRoot = null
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
        leaveWindowRoot()
    }

    private fun placeBand(): Boolean {
        val x = anchorLocation[0]
        val y = anchorLocation[1] - extra
        val width = anchor.width
        val height = maxOf(0, -y) + (baseHeight * MAX_SCALE).toInt()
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
