package vadiole.unicode.ui.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import vadiole.unicode.R
import vadiole.unicode.ui.common.FloatingSurfaceDrawable
import vadiole.unicode.ui.common.SquircleDrawable
import vadiole.unicode.ui.common.TEXT_TITLE
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.rippleDrawable
import vadiole.unicode.ui.common.sp

class StyleChipCell(context: Context) : View(context) {
    private val inset = INSET.dp(context)
    private val padding = PADDING.dp(context)
    private val textSize = TEXT_TITLE.sp(context)
    private val primaryColor = context.getColor(R.color.windowTextPrimary)
    private val secondaryColor = context.getColor(R.color.windowTextSecondary)
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val surface = FloatingSurfaceDrawable(context, FloatingSurfaceDrawable.squircle { KeyboardSurfaces.CHIP_RADIUS.dp(context) })
    private var surfaceVersion = -1
    private var maskRadius = -1f
    private val source = StringBuilder(MAX_SOURCE)
    private var map = LetterStyle.PLAIN.base
    private var text: CharSequence = ""
    private var segments = 0
    private val segmentEnds = IntArray(MAX_SOURCE * 2 + 2)
    private val segmentHoles = BooleanArray(MAX_SOURCE * 2 + 2)
    private val segmentX = FloatArray(MAX_SOURCE * 2 + 2)
    private val rendered = StringBuilder(MAX_SOURCE * 2)
    private val holeStarts = IntArray(MAX_SOURCE)
    private val holeEnds = IntArray(MAX_SOURCE)
    private var holes = 0
    private var textLeft = 0f
    private var drawnSize = 0f
    private var isDimmed = false

    var isChecked = false
    var surfaceAlpha = 0f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    init {
        isClickable = true
        isFocusable = true
        applySurface()
    }

    fun refreshSurface() {
        applySurface()
        surface.rebuildPath()
        invalidate()
    }

    private fun applySurface() {
        surfaceVersion = KeyboardSurfaces.version
        surface.paintAsKey(context)
        val radius = KeyboardSurfaces.CHIP_RADIUS
        if (radius == maskRadius) return
        maskRadius = radius
        foreground = context.rippleDrawable(mask = InsetDrawable(SquircleDrawable(radius.dp(context).toInt()), inset))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (surfaceVersion != KeyboardSurfaces.version) refreshSurface()
    }

    fun setSpecimen(specimen: CharSequence, map: IntArray, dimmable: Boolean) {
        val start = maxOf(0, specimen.length - MAX_SOURCE)
        if (map === this.map && isSource(specimen, start)) return
        source.setLength(0)
        source.append(specimen, start, specimen.length)
        this.map = map
        isDimmed = dimmable && isUnchanged(specimen, map)
        if (width > 0) fit()
    }

    private fun isSource(specimen: CharSequence, start: Int): Boolean {
        if (specimen.length - start != source.length) return false
        for (i in source.indices) if (source[i] != specimen[start + i]) return false
        return true
    }

    private fun isUnchanged(specimen: CharSequence, map: IntArray): Boolean {
        for (i in specimen.indices) {
            val char = specimen[i]
            if (LetterStyles.codePoint(char, map) != char.code) return false
        }
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        surface.setBounds(inset, inset, w - inset, h - inset)
        fit()
    }

    private fun fit() {
        rendered.setLength(0)
        holes = 0
        for (i in source.indices) {
            val char = source[i]
            val start = rendered.length
            rendered.appendCodePoint(LetterStyles.codePoint(char, map))
            if (LetterStyles.isHole(char, map)) {
                holeStarts[holes] = start
                holeEnds[holes] = rendered.length
                holes++
            }
        }
        val available = width - padding * 2
        drawnSize = textSize
        paint.textSize = textSize
        text = rendered
        var drawnWidth = paint.measureText(rendered, 0, rendered.length)
        if (available > 0f && drawnWidth > available) {
            val full = drawnWidth
            drawnSize = textSize * maxOf(MIN_SCALE, available / full)
            paint.textSize = drawnSize
            drawnWidth = full * drawnSize / textSize
            if (drawnWidth > available) {
                text = TextUtils.ellipsize(rendered, paint, available, TextUtils.TruncateAt.START)
                drawnWidth = paint.measureText(text, 0, text.length)
            }
        }
        buildSegments()
        textLeft = (width - drawnWidth) / 2f
        invalidate()
    }

    private fun buildSegments() {
        val cut = if (text.length == rendered.length) 0 else rendered.length - text.length + 1
        val lead = if (cut == 0) 0 else 1
        segments = 0
        var position = 0
        for (i in 0 until holes) {
            if (holeEnds[i] <= cut) continue
            val start = maxOf(holeStarts[i] - cut, 0) + lead
            val end = holeEnds[i] - cut + lead
            if (start > position) addSegment(position, start, false)
            addSegment(start, end, true)
            position = end
        }
        if (position < text.length) addSegment(position, text.length, false)
    }

    private fun addSegment(start: Int, end: Int, hole: Boolean) {
        segmentX[segments] = paint.measureText(text, 0, start)
        segmentEnds[segments] = end
        segmentHoles[segments] = hole
        segments++
    }

    override fun onDraw(canvas: Canvas) {
        val alpha = surfaceAlpha
        if (alpha >= 1f) {
            surface.draw(canvas)
        } else if (alpha > 0f) {
            val bottom = height - inset + surface.shadeOffset
            val save = canvas.saveLayerAlpha(inset.toFloat(), inset.toFloat(), (width - inset).toFloat(), bottom, (alpha * 255f).toInt())
            surface.draw(canvas)
            canvas.restoreToCount(save)
        }
        paint.textSize = drawnSize
        val baseline = (height - paint.descent() - paint.ascent()) / 2f
        var start = 0
        for (i in 0 until segments) {
            val end = segmentEnds[i]
            paint.color = if (isDimmed || segmentHoles[i]) secondaryColor else primaryColor
            canvas.drawText(text, start, end, textLeft + segmentX[i], baseline, paint)
            start = end
        }
    }

    override fun getAccessibilityClassName(): CharSequence = RADIO_BUTTON_CLASS

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isCheckable = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            info.setChecked(if (isChecked) AccessibilityNodeInfo.CHECKED_STATE_TRUE else AccessibilityNodeInfo.CHECKED_STATE_FALSE)
        } else {
            @Suppress("DEPRECATION")
            info.isChecked = isChecked
        }
    }

    override fun onInitializeAccessibilityEvent(event: AccessibilityEvent) {
        super.onInitializeAccessibilityEvent(event)
        event.isChecked = isChecked
    }

    private companion object {
        const val INSET = 3
        const val PADDING = 8f
        const val MIN_SCALE = 0.7f
        const val MAX_SOURCE = 32
        const val RADIO_BUTTON_CLASS = "android.widget.RadioButton"
    }
}
