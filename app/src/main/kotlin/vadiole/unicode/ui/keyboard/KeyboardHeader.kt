package vadiole.unicode.ui.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import vadiole.unicode.R
import vadiole.unicode.data.BlockList
import vadiole.unicode.data.CharObj
import vadiole.unicode.data.isMark
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.TEXT_TITLE
import vadiole.unicode.ui.common.addSquircle
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontSemibold
import vadiole.unicode.ui.common.rippleDrawable
import vadiole.unicode.ui.common.sp
import androidx.core.os.ConfigurationCompat
import java.util.Locale

class KeyboardHeader(context: Context, private val chevron: Boolean = true) : View(context) {
    private val titleSize = TEXT_TITLE.sp(context)
    private val nameSize = TEXT_BODY.sp(context)
    private val codeSize = TEXT_SECONDARY.sp(context)
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = titleSize
        typeface = fontSemibold
        color = context.getColor(R.color.windowTextPrimary)
    }
    private val glyphSize = 22f.dp(context)
    private val glyphColor = context.getColor(R.color.windowTextPrimary)
    private val abbreviationColor = context.getColor(R.color.characterAbbreviation)
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = glyphSize
        color = glyphColor
    }
    private val namePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = nameSize
        typeface = fontSemibold
        color = context.getColor(R.color.windowTextPrimary)
    }
    private val uiLocale = ConfigurationCompat.getLocales(context.resources.configuration)[0] ?: Locale.getDefault()
    private val wrapPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = codeSize
        typeface = fontSemibold
        color = namePaint.color
    }
    private val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        textSize = codeSize
        fontFeatureSettings = "tnum"
        color = context.getColor(R.color.windowTextSecondary)
    }
    private val sidePadding = 16f.dp(context)
    private val glyphWidth = 28f.dp(context)
    private val gap = 12f.dp(context)
    private val contentGap = 8f.dp(context)
    private var fittedTitle: CharSequence = ""
    private var fittedName: CharSequence = ""
    private var wrappedName: StaticLayout? = null
    private var glyph = ""
    private var code = ""
    private var name = ""
    var isPeeking = false
        private set
    var peekedCodePoint = -1
        private set
    var trailingInset = 0f
        set(value) {
            if (field == value) return
            field = value
            fit()
        }
    var leadingInset = 0f
        set(value) {
            if (field == value) return
            field = value
            fit()
        }
    var onContentChanged: (() -> Unit)? = null
    private var titleBottom = 0f
    private var peekBottom = 0f
    val contentBottom: Float
        get() = if (isPeeking) peekBottom else titleBottom
    val contentEnd: Float
        get() = if (isPeeking) width.toFloat() else titleStart + titleWidth + chevronSize + contentGap
    private var notifiedContentEnd = 0f
    var nameOverride: String? = null
        set(value) {
            if (field == value) return
            field = value
            if (!isPeeking) return
            fit()
            contentDescription = "${value ?: name}, $code"
        }
    private val chevronSize = if (chevron) 24.dp(context) else 0
    private val chevronDrawable = context.getDrawable(R.drawable.ic_chevron_down)!!.mutate().apply {
        setTint(context.getColor(R.color.windowTextSecondary))
    }
    private var titleWidth = 0f
    private val chooseBlock = context.getString(R.string.table_choose_block)
    private val expandedState = context.getString(R.string.keyboard_header_expanded)
    private val collapsedState = context.getString(R.string.keyboard_header_collapsed)
    private val maskInsetX = 8f.dp(context)
    private val maskInsetY = 4f.dp(context)
    private val titleStart: Float
        get() = sidePadding + leadingInset
    private val maskRect = RectF()
    private val maskPath = Path()
    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mask = object : Drawable() {
        override fun draw(canvas: Canvas) = canvas.drawPath(maskPath, maskPaint)
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    var openProgress = 0f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var isExpanded = false
        set(value) {
            if (field == value) return
            field = value
            updateDescription()
        }

    var title: String = ""
        set(value) {
            if (field == value) return
            field = value
            fit()
            updateDescription()
        }

    init {
        if (chevron) initChevron() else ViewCompat.setAccessibilityHeading(this, true)
        updateDescription()
    }

    private fun initChevron() {
        background = context.rippleDrawable(mask = mask)
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                if (isPeeking) return
                info.addAction(if (isExpanded) AccessibilityActionCompat.ACTION_COLLAPSE else AccessibilityActionCompat.ACTION_EXPAND)
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                val toggles = (action == AccessibilityNodeInfo.ACTION_EXPAND && !isExpanded) ||
                    (action == AccessibilityNodeInfo.ACTION_COLLAPSE && isExpanded)
                if (toggles && !isPeeking) return performClick()
                return super.performAccessibilityAction(host, action, args)
            }
        })
    }

    fun peek(char: CharObj, abbreviation: String?) {
        glyph = when {
            abbreviation != null -> abbreviation
            isMark(char.codePointRaw) -> BlockList.MARK_BASE + char.char
            else -> char.char
        }
        glyphPaint.color = if (abbreviation != null) abbreviationColor else glyphColor
        val size = if (abbreviation != null) glyphSize * ABBREVIATION_SCALE else glyphSize
        glyphPaint.textSize = size
        val width = glyphPaint.measureText(glyph)
        if (width > glyphWidth) glyphPaint.textSize = size * glyphWidth / width
        name = char.name
        code = char.infoValues[0]
        peekedCodePoint = char.codePointRaw
        nameOverride = null
        val wasPeeking = isPeeking
        isPeeking = true
        fit()
        if (!wasPeeking) onContentChanged?.invoke()
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        ViewCompat.setStateDescription(this, null)
        contentDescription = "$name, $code"
    }

    fun endPeek() {
        if (!isPeeking) return
        isPeeking = false
        peekedCodePoint = -1
        nameOverride = null
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_NONE
        updateDescription()
        invalidate()
        onContentChanged?.invoke()
    }

    private fun updateDescription() {
        if (isPeeking) return
        if (!chevron) {
            contentDescription = title
            return
        }
        contentDescription = if (title.isEmpty()) chooseBlock else context.getString(R.string.keyboard_header, title)
        ViewCompat.setStateDescription(this, if (isExpanded) expandedState else collapsedState)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val maxText = h * MAX_TEXT_SHARE
        titlePaint.textSize = minOf(titleSize, maxText)
        namePaint.textSize = minOf(nameSize, maxText)
        codePaint.textSize = minOf(codeSize, maxText)
        wrapPaint.textSize = minOf(codeSize, h * MAX_WRAP_SHARE)
        measureContentBottom(h)
        fit()
    }

    private fun measureContentBottom(h: Int) {
        val center = h / 2f
        titleBottom = maxOf(textBottom(titlePaint, h), center + chevronSize / 2f)
        val glyphBottom = center + (glyphPaint.descent() - glyphPaint.ascent()) * glyphSize / glyphPaint.textSize / 2f
        val wrapBottom = center + wrapPaint.descent() - wrapPaint.ascent()
        peekBottom = maxOf(glyphBottom, wrapBottom, textBottom(namePaint, h), textBottom(codePaint, h))
        onContentChanged?.invoke()
    }

    private fun textBottom(paint: Paint, h: Int) = h / 2f + (paint.descent() - paint.ascent()) / 2f

    private fun fit() {
        val content = width - sidePadding * 2
        if (content > 0f) {
            fittedTitle = TextUtils.ellipsize(title, titlePaint, content - leadingInset - chevronSize, TextUtils.TruncateAt.END)
            titleWidth = titlePaint.measureText(fittedTitle, 0, fittedTitle.length)
            if (isPeeking) fitName(content)
            if (chevron) {
                val maskLeft = if (leadingInset > 0f) titleStart - maskInsetX / 2f else sidePadding - maskInsetX
                maskRect.set(maskLeft, maskInsetY, titleStart + titleWidth + chevronSize + maskInsetX / 2f, height - maskInsetY)
                maskPath.rewind()
                maskPath.addSquircle(maskRect, KeyboardSurfaces.chipRadius.dp(context))
                mask.invalidateSelf()
            }
        }
        if (contentEnd != notifiedContentEnd) {
            notifiedContentEnd = contentEnd
            onContentChanged?.invoke()
        }
        invalidate()
    }

    fun refreshSurface() {
        if (chevron) fit()
    }

    private fun fitName(content: Float) {
        val nameWidth = maxOf(0f, content - trailingInset - glyphWidth - gap * 2 - codePaint.measureText(code))
        val shownName = nameOverride ?: name
        val fits = namePaint.measureText(shownName) <= nameWidth
        fittedName = if (fits) shownName else ""
        wrappedName = if (fits || nameWidth < 1f) {
            null
        } else {
            wrapPaint.textLocale = if (nameOverride == null) Locale.ENGLISH else uiLocale
            StaticLayout.Builder.obtain(shownName, 0, shownName.length, wrapPaint, nameWidth.toInt())
                .setIncludePad(false)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL)
                .setMaxLines(2)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (!isPeeking) {
            canvas.drawText(fittedTitle, 0, fittedTitle.length, titleStart, baseline(titlePaint), titlePaint)
            if (!chevron) return
            val left = (titleStart + titleWidth).toInt()
            val top = (height - chevronSize) / 2
            chevronDrawable.setBounds(left, top, left + chevronSize, top + chevronSize)
            val save = canvas.save()
            canvas.rotate(180f * openProgress, left + chevronSize / 2f, height / 2f)
            chevronDrawable.draw(canvas)
            canvas.restoreToCount(save)
            return
        }
        canvas.drawText(glyph, sidePadding + glyphWidth / 2f, baseline(glyphPaint), glyphPaint)
        val wrapped = wrappedName
        if (wrapped == null) {
            canvas.drawText(fittedName, 0, fittedName.length, sidePadding + glyphWidth + gap, baseline(namePaint), namePaint)
        } else {
            val save = canvas.save()
            canvas.translate(sidePadding + glyphWidth + gap, (height - wrapped.height) / 2f)
            wrapped.draw(canvas)
            canvas.restoreToCount(save)
        }
        canvas.drawText(code, width - sidePadding - trailingInset, baseline(codePaint), codePaint)
    }

    private fun baseline(paint: Paint) = (height - paint.descent() - paint.ascent()) / 2f

    private companion object {
        const val ABBREVIATION_SCALE = 0.5f
        const val MAX_TEXT_SHARE = 0.45f
        const val MAX_WRAP_SHARE = 0.34f
    }
}
