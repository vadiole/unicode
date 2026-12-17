package vadiole.unicode.ui.keyboard

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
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
import vadiole.unicode.ui.common.dp

class KeyPreview(private val anchor: View) {
    private val context: Context = anchor.context
    private val density = context.resources.displayMetrics.density
    private val gap = 6.dp(context)
    private val gutter = 4.dp(context)
    private var specOption = -1
    private var spec = PreviewGeometry.spec(PreviewGeometry.COMPACT)
    private var extra = 0
    private var padding = 0f
    private var minWidth = 0f
    private var maxWidth = 0f
    private var minHeight = 0f
    private var maxHeight = 0f
    private val surface = FloatingSurfaceDrawable(context, FloatingSurfaceDrawable.squircle { KeyboardSurfaces.bubbleRadius.dp(context) }).apply {
        setFill(KeyboardSurfaces.floating)
    }
    private val shadowExtent = SHADOW_EXTENT.dp(context)
    private var shadowPad = 0
    private val shadowPath = Path()
    private val shadowKeyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowAmbientPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textColor = context.getColor(R.color.windowTextPrimary)
    private var abbreviationColor = KeyboardSurfaces.floatingTextSecondary
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val anchorLocation = IntArray(2)
    private val sourceLocation = IntArray(2)
    private val clearLocation = IntArray(2)
    private val inkBounds = Rect()
    private var text: String? = null
    private var owner: View? = null
    private var textSize = 0f
    private var textX = 0f
    private var textBaseline = 0f
    private var shownAt = 0L
    private var isLeaving = false
    private var bubbleWidth = 0
    private var bubbleHeight = 0
    private var exitProgress = 0f
    private var windowRoot: View? = null
    private var bandX = 0
    private var bandY = 0

    private val bubble = object : Drawable() {
        override fun draw(canvas: Canvas) = drawBubble(canvas, (bounds.left + shadowPad).toFloat(), (bounds.top + shadowPad).toFloat())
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

    fun show(
        source: View,
        text: String,
        isAbbreviation: Boolean,
        centerX: Float,
        top: Float,
        glyphSize: Float = 0f,
        inkScale: Float = 1f,
        owner: View = source,
        keepClear: View? = null,
        strict: Boolean = false,
    ) {
        if (!canShow()) return
        stopLeaving()
        applySpec()
        applyShadow()
        anchor.getLocationInWindow(anchorLocation)
        source.getLocationInWindow(sourceLocation)
        val ceiling = anchorLocation[1] - extra
        val sourceTop = (sourceLocation[1] + top).toInt()
        val spec = spec
        val growth = PreviewGeometry.growth(spec, glyphSize / density)
        textSize = (if (isAbbreviation) spec.abbreviation * growth else spec.glyph * growth * inkScale) * density
        textPaint.color = if (isAbbreviation) abbreviationColor else textColor
        textPaint.textSize = textSize
        textPaint.getTextBounds(text, 0, text.length, inkBounds)
        val advance = textPaint.measureText(text)
        val inkWidth = if (isAbbreviation) advance else inkBounds.width().toFloat()
        val inkHeight = inkBounds.height().toFloat()
        var fit = fitFactor(inkWidth, inkHeight, maxHeight)
        var height = PreviewGeometry.side(inkHeight * fit, padding, minHeight, maxHeight).toInt()
        var y = maxOf(ceiling, sourceTop - gap - height)
        if (keepClear != null) {
            keepClear.getLocationInWindow(clearLocation)
            val clearTop = clearLocation[1]
            if (y < clearTop + keepClear.height && y + height > clearTop) {
                val room = clearTop - gap - ceiling
                if (room >= minHeight) {
                    val roomHeight = minOf(maxHeight, room.toFloat())
                    fit = fitFactor(inkWidth, inkHeight, roomHeight)
                    height = PreviewGeometry.side(inkHeight * fit, padding, minHeight, roomHeight).toInt()
                    y = clearTop - gap - height
                } else if (strict) {
                    hide(animate = true)
                    return
                }
            }
        }
        val width = PreviewGeometry.side(inkWidth * fit, padding, minWidth, maxWidth).toInt()
        if (width != bubbleWidth || height != bubbleHeight) {
            bubbleWidth = width
            bubbleHeight = height
            surface.setBounds(0, 0, width, height)
            surface.copySurfacePath(shadowPath)
        }
        val minX = anchorLocation[0] + gutter
        val maxX = anchorLocation[0] + anchor.width - gutter - width
        val x = (sourceLocation[0] + centerX - width / 2f).toInt().coerceIn(minX, maxOf(minX, maxX))
        val root = anchor.rootView
        if (y - shadowPad >= 0 && y + height + shadowPad <= root.height) {
            if (windowRoot !== root) {
                windowRoot?.overlay?.remove(bubble)
                root.overlay.add(bubble)
                windowRoot = root
            }
            overlay.visibility = View.INVISIBLE
            bubble.setBounds(x - shadowPad, y - shadowPad, x + width + shadowPad, y + height + shadowPad)
        } else {
            leaveWindowRoot()
            if (!placeBand()) return
            bandX = x - anchorLocation[0] + shadowPad
            bandY = y - ceiling + shadowPad
        }
        this.text = text
        this.owner = owner
        shownAt = SystemClock.uptimeMillis()
        textSize *= fit
        textPaint.textSize = textSize
        val inkCenterOffset = (inkBounds.exactCenterX() - advance / 2f) * fit
        val halfInk = inkWidth * fit / 2f
        val start = padding / 2f + halfInk
        val end = width - padding / 2f - halfInk
        val inkCenter = if (start < end) (sourceLocation[0] + centerX - x).coerceIn(start, end) else width / 2f
        textX = inkCenter - inkCenterOffset
        val metricsBaseline = (height - textPaint.descent() - textPaint.ascent()) / 2f
        textBaseline = PreviewGeometry.baseline(inkBounds.top * fit, inkBounds.bottom * fit, height.toFloat(), padding, metricsBaseline)
        if (windowRoot != null) {
            bubble.invalidateSelf()
        } else {
            overlay.visibility = View.VISIBLE
            overlay.invalidate()
        }
    }

    private fun fitFactor(inkWidth: Float, inkHeight: Float, heightLimit: Float): Float =
        minOf(PreviewGeometry.fit(inkWidth, padding, maxWidth), PreviewGeometry.fit(inkHeight, padding, heightLimit))

    private fun applySpec() {
        val option = KeyVariants.previewSize
        if (option == specOption) return
        specOption = option
        val spec = PreviewGeometry.spec(option)
        this.spec = spec
        extra = (minOf(spec.maxHeight, CEILING) * density).toInt() + gap
        padding = spec.padding * density
        minWidth = spec.minWidth * density
        maxWidth = spec.maxWidth * density
        minHeight = spec.minHeight * density
        maxHeight = spec.maxHeight * density
    }

    fun refreshSurface() {
        surface.setFill(KeyboardSurfaces.floating)
        surface.rebuildPath()
        surface.copySurfacePath(shadowPath)
        abbreviationColor = KeyboardSurfaces.floatingTextSecondary
    }

    fun hide(source: View? = null, animate: Boolean = false) {
        if (text == null || (source != null && source !== owner)) return
        if (!animate) {
            finish()
            return
        }
        if (isLeaving) return
        isLeaving = true
        val visible = SystemClock.uptimeMillis() - shownAt
        if (visible < KeyTiming.PREVIEW_MIN_VISIBLE) anchor.postDelayed(exitRunnable, KeyTiming.PREVIEW_MIN_VISIBLE - visible) else exit.start()
    }

    fun prewarm() {
        if (popup.isShowing || !canShow()) return
        applySpec()
        applyShadow()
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
            val pad = shadowPad.toFloat()
            canvas.saveLayerAlpha(left - pad, top - pad, left + bubbleWidth + pad, top + bubbleHeight + pad, ((1f - exitProgress) * 255).toInt())
        } else {
            canvas.save()
        }
        canvas.translate(left, top)
        if (exitProgress > 0f) {
            val scale = 1f - (1f - EXIT_SCALE) * exitInterpolator.getInterpolation(exitProgress)
            canvas.scale(scale, scale, bubbleWidth / 2f, bubbleHeight.toFloat())
        }
        if (shadowPad > 0) {
            canvas.drawPath(shadowPath, shadowAmbientPaint)
            canvas.drawPath(shadowPath, shadowKeyPaint)
        }
        surface.draw(canvas)
        textPaint.textSize = textSize
        canvas.drawText(text, textX, textBaseline, textPaint)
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

    private fun applyShadow() {
        val key = KeyboardSurfaces.bubbleShadowKey
        val ambient = KeyboardSurfaces.bubbleShadowAmbient
        shadowPad = if (Color.alpha(key) == 0 && Color.alpha(ambient) == 0) 0 else shadowExtent
        if (shadowPad == 0) return
        val fill = KeyboardSurfaces.floating
        shadowKeyPaint.color = fill
        shadowKeyPaint.setShadowLayer(SHADOW_KEY_RADIUS * density, 0f, SHADOW_KEY_DY * density, key)
        shadowAmbientPaint.color = fill
        shadowAmbientPaint.setShadowLayer(SHADOW_AMBIENT_RADIUS * density, 0f, SHADOW_AMBIENT_DY * density, ambient)
    }

    private fun placeBand(): Boolean {
        val pad = shadowPad
        val x = anchorLocation[0] - pad
        val y = anchorLocation[1] - extra - pad
        val width = anchor.width + pad * 2
        val height = maxOf(0, -(y + pad)) + maxHeight.toInt() + pad * 2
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
        const val EXIT_SCALE = 0.94f
        const val SHADOW_EXTENT = 14
        const val SHADOW_KEY_RADIUS = 2f
        const val SHADOW_KEY_DY = 1f
        const val SHADOW_AMBIENT_RADIUS = 10f
        const val SHADOW_AMBIENT_DY = 4f
        const val CEILING = 80f
    }
}
