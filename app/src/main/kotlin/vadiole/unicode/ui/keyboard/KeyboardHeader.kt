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
import android.text.SpannableStringBuilder
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import vadiole.unicode.R
import vadiole.unicode.data.BlockList
import vadiole.unicode.data.CharObj
import vadiole.unicode.data.isMark
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.TEXT_TITLE
import vadiole.unicode.ui.common.TitleRoll
import vadiole.unicode.ui.common.addSquircle
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontSemibold
import vadiole.unicode.ui.common.rippleDrawable
import vadiole.unicode.ui.common.showsLayoutBounds
import vadiole.unicode.ui.common.sp
import androidx.core.os.ConfigurationCompat
import vadiole.unicode.ui.table.inEnglish
import java.util.Locale

class KeyboardHeader(
    context: Context,
    private val chevron: Boolean = true,
    private val ripple: Boolean = chevron,
    private val expanded: Boolean = false,
) : View(context) {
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
    private var codeFitSize = codeSize
    private val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        textSize = codeSize
        fontFeatureSettings = "tnum"
        color = context.getColor(R.color.windowTextSecondary)
    }
    private val sidePadding = 16f.dp(context)
    private val glyphWidth = 28f.dp(context)
    private val gap = 12f.dp(context)
    private var fittedTitle: CharSequence = ""
    private var fittedName: CharSequence = ""
    private var wrappedName: StaticLayout? = null
    private var wrappedLeft = 0f
    private var glyph = ""
    private var code = ""
    private var spokenCode = ""
    private var name = ""
    var isPeeking = false
        private set
    var peekedCodePoint = -1
        private set
    private var isQuietPeek = false
    private val announcesPeek: Boolean
        get() = isPeeking && !isQuietPeek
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
    var rollDelegate: RollDelegate? = null
    private val titleRoll = TitleRoll(this, object : TitleRoll.Host {
        override val rollDelegate: TitleRoll.Delegate?
            get() = this@KeyboardHeader.rollDelegate
        override val rollTitle: String
            get() = title

        override fun canRollFrom(x: Float): Boolean =
            chevron && isEnabled && isClickable && !isPeeking && x >= leadingInset && x <= width - trailingInset

        override fun pressTouch(event: MotionEvent): Boolean = super@KeyboardHeader.onTouchEvent(event)

        override fun onRollClaimed() {
            chevronSpring.snapTo(0f)
            endStepAnnouncement()
        }

        override fun onRollRest() {
            if (chevronAlpha != 1f) chevronSpring.animateTo(1f)
        }

        override fun onRollTick() = KeyFeedback.tick(this@KeyboardHeader)

        override fun fitUnit(slot: Int, name: String) {
            val content = width - sidePadding * 2 - leadingInset - chevronSize
            unitText[slot] = TextUtils.ellipsize(name, titlePaint, content.coerceAtLeast(0f), TextUtils.TruncateAt.END)
        }

        override fun clipDrum(canvas: Canvas) {
            canvas.clipRect(titleStart - tickerInset, 0f, (width - tickerEnd).toFloat(), height.toFloat())
        }

        override fun drawUnit(canvas: Canvas, slot: Int, alpha: Int) {
            val text = unitText[slot] ?: return
            titlePaint.alpha = alpha
            canvas.drawText(text, 0, text.length, titleStart, baseline(titlePaint), titlePaint)
        }
    })
    private val density = context.resources.displayMetrics.density
    private val tickerInset = TICKER_INSET.dp(context)
    private val tickerEnd = KeyboardView.HEADER_END.dp(context)
    private val unitText = arrayOfNulls<CharSequence>(UNIT_SLOTS)
    private val previousBlockAction by lazy(LazyThreadSafetyMode.NONE) {
        AccessibilityActionCompat(R.id.action_previous_block, context.getString(R.string.keyboard_previous_block))
    }
    private val nextBlockAction by lazy(LazyThreadSafetyMode.NONE) {
        AccessibilityActionCompat(R.id.action_next_block, context.getString(R.string.keyboard_next_block))
    }
    private val debugPaint by lazy(LazyThreadSafetyMode.NONE) { Paint().apply { color = DEBUG_COLOR } }
    private var isStepAnnouncing = false
    val isRolling: Boolean
        get() = titleRoll.isRolling
    private val showsTicker: Boolean
        get() = titleRoll.showsDrum
    var nameOverride: String? = null
        set(value) {
            if (field == value) return
            field = value
            if (!isPeeking) return
            fit()
            if (!isQuietPeek) contentDescription = peekDescription()
        }
    private val showsChevron = chevron || expanded
    private val chevronSize = if (showsChevron) 24.dp(context) else 0
    private val chevronDrawable = context.getDrawable(R.drawable.ic_chevron_down)!!.mutate().apply {
        setTint(context.getColor(R.color.windowTextSecondary))
    }
    private var chevronAlpha = 1f
    private val chevronSpring by lazy(LazyThreadSafetyMode.NONE) {
        SpringAnimator(
            KeyboardView.SLOT_IN_STIFFNESS,
            minVisibleChange = CHEVRON_VISIBLE_CHANGE,
            value = 1f,
            onUpdate = {
                chevronAlpha = it
                invalidate()
            },
        )
    }
    private var titleWidth = 0f
    private val chooseBlock = context.getString(R.string.table_choose_block)
    private val maskInsetX = 8f.dp(context)
    private val maskInsetY = 6f.dp(context)
    private val maskChevronEnd = 2f.dp(context)
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.ripple) }
    var isHighlighted = expanded
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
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

    var title: String = ""
        set(value) {
            if (field == value) return
            field = value
            fit()
            updateDescription()
        }

    init {
        if (ripple) background = context.rippleDrawable(mask = mask)
        if (chevron) initChevron() else ViewCompat.setAccessibilityHeading(this, true)
        updateDescription()
    }

    private fun initChevron() {
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                if (announcesPeek) return
                val delegate = rollDelegate ?: return
                if (!stepsByAccessibility(delegate)) return
                val index = delegate.startIndex()
                if (index > 0) info.addAction(previousBlockAction)
                if (index < delegate.sectionCount() - 1) info.addAction(nextBlockAction)
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                when (action) {
                    R.id.action_previous_block -> return stepBlock(-1)
                    R.id.action_next_block -> return stepBlock(1)
                }
                return super.performAccessibilityAction(host, action, args)
            }
        })
    }

    private fun stepsByAccessibility(delegate: RollDelegate): Boolean =
        isClickable && !announcesPeek && delegate.canRoll(byTouch = false) &&
            delegate.sectionCount() > 1

    private fun stepBlock(direction: Int): Boolean {
        val delegate = rollDelegate ?: return false
        if (!stepsByAccessibility(delegate)) return false
        cancelRoll()
        val count = delegate.onRollStart()
        val start = delegate.startIndex().coerceIn(0, count - 1)
        val target = (start + direction).coerceIn(0, count - 1)
        if (target == start) return false
        isStepAnnouncing = true
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        delegate.onRollCommit(target)
        delegate.onRollLand(target)
        return true
    }

    fun endStepAnnouncement() {
        if (!isStepAnnouncing) return
        isStepAnnouncing = false
        if (!announcesPeek) accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_NONE
        updateDescription()
    }

    fun peek(char: CharObj, abbreviation: String?, announce: Boolean = true) {
        val glyph = when {
            abbreviation != null -> abbreviation
            isMark(char.codePointRaw) -> BlockList.MARK_BASE + char.char
            else -> char.char
        }
        showPeek(glyph, abbreviation != null, char.name, char.infoValues[0], char.codePointRaw, announce)
    }

    fun peekSequence(text: String, name: String, code: String, spokenCode: String, cell: Int) =
        showPeek(text, isAbbreviation = false, name, code, cell, announce = true, spokenCode)

    private fun showPeek(glyph: String, isAbbreviation: Boolean, name: String, code: String, cell: Int, announce: Boolean, spokenCode: String = code) {
        cancelRoll()
        isStepAnnouncing = false
        isQuietPeek = !announce
        this.glyph = glyph
        glyphPaint.color = if (isAbbreviation) abbreviationColor else glyphColor
        val size = if (isAbbreviation) glyphSize * ABBREVIATION_SCALE else glyphSize
        glyphPaint.textSize = size
        val width = glyphPaint.measureText(glyph)
        if (width > glyphWidth) glyphPaint.textSize = size * glyphWidth / width
        this.name = name
        this.code = code
        this.spokenCode = spokenCode
        peekedCodePoint = cell
        nameOverride = null
        isPeeking = true
        fit()
        if (!announce) {
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_NONE
            updateDescription()
            return
        }
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        contentDescription = peekDescription()
    }

    private fun peekDescription(): CharSequence =
        SpannableStringBuilder(nameOverride ?: inEnglish(name)).append(", ").append(spokenCode)

    fun endPeek() {
        if (!isPeeking) return
        isPeeking = false
        isQuietPeek = false
        isStepAnnouncing = false
        peekedCodePoint = -1
        nameOverride = null
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_NONE
        updateDescription()
        invalidate()
    }

    private fun updateDescription() {
        if (announcesPeek) return
        if (!chevron || isStepAnnouncing) {
            contentDescription = title
            return
        }
        contentDescription = if (title.isEmpty()) chooseBlock else context.getString(R.string.keyboard_header, title)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val maxText = h * MAX_TEXT_SHARE
        titlePaint.textSize = minOf(titleSize, maxText)
        namePaint.textSize = minOf(nameSize, maxText)
        codeFitSize = minOf(codeSize, maxText)
        codePaint.textSize = codeFitSize
        wrapPaint.textSize = minOf(codeSize, h * MAX_WRAP_SHARE)
        fit()
        titleRoll.onSizeChanged()
    }

    private fun fit() {
        val content = width - sidePadding * 2
        if (content > 0f) {
            fittedTitle = TextUtils.ellipsize(title, titlePaint, content - leadingInset - chevronSize, TextUtils.TruncateAt.END)
            titleWidth = titlePaint.measureText(fittedTitle, 0, fittedTitle.length)
            if (isPeeking) fitName(content)
            if (ripple) {
                val maskEnd = if (showsChevron) maskChevronEnd else maskInsetX
                maskRect.set(titleStart - maskInsetX, maskInsetY, titleStart + titleWidth + chevronSize + maskEnd, height - maskInsetY)
                maskPath.rewind()
                maskPath.addSquircle(maskRect, KeyboardSurfaces.CHIP_RADIUS.dp(context))
                mask.invalidateSelf()
            }
        }
        invalidate()
    }

    fun refreshSurface() {
        if (ripple) fit()
    }

    private fun fitName(content: Float) {
        val room = content - trailingInset - glyphWidth - gap * 2
        codePaint.textSize = codeFitSize
        var nameWidth = maxOf(0f, room - codePaint.measureText(code))
        val shownName = nameOverride ?: name
        val fits = namePaint.measureText(shownName) <= nameWidth
        if (!fits && wrapPaint.textSize < codeFitSize) {
            codePaint.textSize = wrapPaint.textSize
            nameWidth = maxOf(0f, room - codePaint.measureText(code))
        }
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
        wrappedLeft = wrappedName?.blockLeft() ?: 0f
    }

    override fun onDraw(canvas: Canvas) {
        if (!isPeeking && showsTicker) {
            titleRoll.draw(canvas)
            titlePaint.alpha = 255
            if (showsLayoutBounds) drawRollDebug(canvas)
            return
        }
        if (!isPeeking) {
            if (showsLayoutBounds && rollDelegate != null) drawRollDebug(canvas)
            if (isHighlighted && ripple) canvas.drawPath(maskPath, highlightPaint)
            canvas.drawText(fittedTitle, 0, fittedTitle.length, titleStart, baseline(titlePaint), titlePaint)
            if (!showsChevron) return
            val left = (titleStart + titleWidth).toInt()
            val top = (height - chevronSize) / 2
            chevronDrawable.setBounds(left, top, left + chevronSize, top + chevronSize)
            chevronDrawable.alpha = (chevronAlpha * 255).toInt()
            if (expanded) {
                val save = canvas.save()
                canvas.rotate(180f, left + chevronSize / 2f, height / 2f)
                chevronDrawable.draw(canvas)
                canvas.restoreToCount(save)
            } else {
                chevronDrawable.draw(canvas)
            }
            return
        }
        canvas.drawText(glyph, sidePadding + glyphWidth / 2f, baseline(glyphPaint), glyphPaint)
        val wrapped = wrappedName
        if (wrapped == null) {
            canvas.drawText(fittedName, 0, fittedName.length, sidePadding + glyphWidth + gap, baseline(namePaint), namePaint)
        } else {
            val save = canvas.save()
            canvas.translate(sidePadding + glyphWidth + gap - wrappedLeft, (height - wrapped.height) / 2f)
            wrapped.draw(canvas)
            canvas.restoreToCount(save)
        }
        canvas.drawText(code, width - sidePadding - trailingInset, baseline(codePaint), codePaint)
    }

    private fun baseline(paint: Paint) = (height - paint.descent() - paint.ascent()) / 2f

    override fun onTouchEvent(event: MotionEvent): Boolean = titleRoll.onTouchEvent(event)

    fun finishSettle() = titleRoll.finishSettle()

    fun endRoll() = titleRoll.end()

    fun slideTitle(to: String, direction: Int) {
        val from = title
        title = to
        if (width > 0 && !isPeeking) titleRoll.startSlide(from, to, direction)
    }

    fun setTitleSlide(progress: Float) = titleRoll.slideTo(progress)

    fun endTitleSlide() = titleRoll.endSlide()

    fun cancelRoll() {
        endStepAnnouncement()
        titleRoll.end()
    }

    private fun drawRollDebug(canvas: Canvas) {
        val paint = debugPaint
        val zoneLeft = leadingInset
        val zoneRight = width - trailingInset
        val line = density
        canvas.drawRect(zoneLeft, 0f, zoneRight, line, paint)
        canvas.drawRect(zoneLeft, height - line, zoneRight, height.toFloat(), paint)
        canvas.drawRect(zoneLeft, 0f, zoneLeft + line, height.toFloat(), paint)
        canvas.drawRect(zoneRight - line, 0f, zoneRight, height.toFloat(), paint)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        endStepAnnouncement()
        titleRoll.detach()
        if (chevronAlpha != 1f) chevronSpring.snapTo(1f)
    }

    interface RollDelegate : TitleRoll.Delegate

    private companion object {
        const val ABBREVIATION_SCALE = 0.5f
        const val MAX_TEXT_SHARE = 0.45f
        const val MAX_WRAP_SHARE = 0.34f
        const val UNIT_SLOTS = 2
        const val TICKER_INSET = 4f
        const val CHEVRON_VISIBLE_CHANGE = 0.002f
        const val DEBUG_COLOR = 0x80FF0080.toInt()
    }
}
