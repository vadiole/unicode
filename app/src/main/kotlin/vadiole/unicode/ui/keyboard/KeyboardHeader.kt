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
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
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
import vadiole.unicode.ui.common.addSquircle
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontSemibold
import vadiole.unicode.ui.common.rippleDrawable
import vadiole.unicode.ui.common.showsLayoutBounds
import vadiole.unicode.ui.common.sp
import androidx.core.os.ConfigurationCompat
import vadiole.unicode.ui.table.inEnglish
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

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
    var onContentChanged: (() -> Unit)? = null
    var rollDelegate: RollDelegate? = null
    private val roll = BlockRoll()
    private var rollState = ROLL_NONE
    private var activeId = MotionEvent.INVALID_POINTER_ID
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastTime = 0L
    private var claimX = 0f
    private var rollStart = 0
    private var stepWidth = 0f
    private var baseStep = 0f
    private var speedsUp = false
    private var travelSinceTick = 0f
    private var hasTicked = false
    private var shownPosition = 0f
    private var isSettling = false
    private var velocityTracker: VelocityTracker? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val density = context.resources.displayMetrics.density
    private val tickerInset = TICKER_INSET.dp(context)
    private val unitIndex = intArrayOf(-1, -1, -1)
    private val unitText = arrayOfNulls<CharSequence>(UNIT_SLOTS)
    private val unitWidth = FloatArray(UNIT_SLOTS)
    private var unitBase = Int.MIN_VALUE
    private var unitCommitted = -1
    private val settleSpring by lazy(LazyThreadSafetyMode.NONE) {
        SpringAnimator(
            BlockRoll.SETTLE_STIFFNESS,
            minVisibleChange = SETTLE_VISIBLE_CHANGE,
            onUpdate = { setRollPosition(it) },
            onEnd = { canceled -> if (!canceled) endTicker() },
        )
    }
    private val previousBlockAction by lazy(LazyThreadSafetyMode.NONE) {
        AccessibilityActionCompat(R.id.action_previous_block, context.getString(R.string.keyboard_previous_block))
    }
    private val nextBlockAction by lazy(LazyThreadSafetyMode.NONE) {
        AccessibilityActionCompat(R.id.action_next_block, context.getString(R.string.keyboard_next_block))
    }
    private val debugPaint by lazy(LazyThreadSafetyMode.NONE) { Paint().apply { color = DEBUG_COLOR } }
    private var isStepAnnouncing = false
    val isRolling: Boolean
        get() = rollState == ROLL_ACTIVE
    private val showsTicker: Boolean
        get() = rollState == ROLL_ACTIVE || isSettling
    private var titleBottom = 0f
    private var peekBottom = 0f
    val contentBottom: Float
        get() = if (isPeeking) peekBottom else titleBottom
    val contentEnd: Float
        get() = if (isPeeking || showsTicker) width.toFloat() else titleStart + titleWidth + chevronSize + contentGap
    private var notifiedContentEnd = 0f
    var nameOverride: String? = null
        set(value) {
            if (field == value) return
            field = value
            if (!isPeeking) return
            fit()
            if (!isQuietPeek) contentDescription = peekDescription()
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
            if (value) cancelRoll()
            endStepAnnouncement()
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
                if (announcesPeek) return
                info.addAction(if (isExpanded) AccessibilityActionCompat.ACTION_COLLAPSE else AccessibilityActionCompat.ACTION_EXPAND)
                val delegate = rollDelegate ?: return
                if (!stepsByAccessibility(delegate)) return
                val index = delegate.startIndex()
                if (index > 0) info.addAction(previousBlockAction)
                if (index < delegate.sectionCount() - 1) info.addAction(nextBlockAction)
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                val toggles = (action == AccessibilityNodeInfo.ACTION_EXPAND && !isExpanded) ||
                    (action == AccessibilityNodeInfo.ACTION_COLLAPSE && isExpanded)
                if (toggles && !announcesPeek) return performClick()
                when (action) {
                    R.id.action_previous_block -> return stepBlock(-1)
                    R.id.action_next_block -> return stepBlock(1)
                }
                return super.performAccessibilityAction(host, action, args)
            }
        })
    }

    private fun stepsByAccessibility(delegate: RollDelegate): Boolean =
        KeyVariants.blockRoll != BlockRoll.OFF && isClickable && !announcesPeek && !isExpanded && delegate.canRoll(byTouch = false) &&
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
        val wasPeeking = isPeeking
        isPeeking = true
        fit()
        if (!wasPeeking) onContentChanged?.invoke()
        if (!announce) {
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_NONE
            updateDescription()
            return
        }
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        ViewCompat.setStateDescription(this, null)
        contentDescription = peekDescription()
    }

    private fun peekDescription(): CharSequence {
        val override = nameOverride
        val shown = if (override == null) inEnglish(name) else override
        return SpannableStringBuilder(shown).append(", ").append(spokenCode)
    }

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
        onContentChanged?.invoke()
    }

    private fun updateDescription() {
        if (announcesPeek) return
        if (!chevron) {
            contentDescription = title
            return
        }
        if (isStepAnnouncing) {
            contentDescription = title
            ViewCompat.setStateDescription(this, null)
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
        clearUnits()
        fit()
        if (showsTicker) refreshUnits()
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
        notifyContentEnd()
        invalidate()
    }

    private fun notifyContentEnd() {
        if (contentEnd == notifiedContentEnd) return
        notifiedContentEnd = contentEnd
        onContentChanged?.invoke()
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
        if (!isPeeking && showsTicker) {
            drawTicker(canvas)
            if (showsLayoutBounds) drawRollDebug(canvas)
            return
        }
        if (!isPeeking) {
            if (showsLayoutBounds && rollDelegate != null && KeyVariants.blockRoll != BlockRoll.OFF) drawRollDebug(canvas)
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

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) startGesture(event)
        val handled = when (rollState) {
            ROLL_NONE -> super.onTouchEvent(event)
            ROLL_WATCH -> watch(event)
            ROLL_ACTIVE -> rollWith(event)
            else -> {
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) rollState = ROLL_NONE
                true
            }
        }
        val isDeciding = rollState == ROLL_WATCH && action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL
        if (rollState != ROLL_ACTIVE && !isDeciding) resumeSettle()
        return handled
    }

    private fun startGesture(event: MotionEvent) {
        if (isSettling) settleSpring.cancel()
        rollState = ROLL_NONE
        val delegate = rollDelegate ?: return
        if (!chevron || KeyVariants.blockRoll == BlockRoll.OFF || !isEnabled || !isClickable) return
        if (isPeeking || isExpanded || event.x < leadingInset || event.x > width - trailingInset) return
        if (!delegate.canRoll(byTouch = true)) return
        activeId = event.getPointerId(0)
        downX = event.x
        downY = event.y
        rollState = ROLL_WATCH
    }

    private fun watch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                cancelPress(event)
                rollState = ROLL_IGNORED
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(activeId)
                if (index < 0) return true
                val dx = event.getX(index) - downX
                val dy = event.getY(index) - downY
                if (dx * dx + dy * dy > touchSlop.toFloat() * touchSlop) {
                    if (abs(dx) > abs(dy) && claim(event, index)) return true
                    rollState = ROLL_NONE
                }
            }
        }
        return super.onTouchEvent(event)
    }

    private fun claim(event: MotionEvent, index: Int): Boolean {
        val delegate = rollDelegate ?: return false
        if (isPeeking || !delegate.canRoll(byTouch = true)) return false
        val count = delegate.onRollStart()
        if (count < 2) return false
        cancelPress(event)
        jumpDrawablesToCurrentState()
        parent?.requestDisallowInterceptTouchEvent(true)
        endStepAnnouncement()
        val tracker = velocityTracker ?: VelocityTracker.obtain().also { velocityTracker = it }
        tracker.clear()
        tracker.addMovement(event)
        rollStart = delegate.startIndex().coerceIn(0, count - 1)
        if (isSettling && count == roll.count && rollStart == roll.index) roll.start(count, rollStart, shownPosition) else roll.start(count, rollStart)
        isSettling = false
        speedsUp = KeyVariants.blockRoll == BlockRoll.SPEEDS_UP
        baseStep = BlockRoll.stepDp(KeyVariants.blockRollStep).toFloat().dp(context)
        stepWidth = baseStep
        lastX = event.getX(index)
        lastTime = event.eventTime
        claimX = lastX
        travelSinceTick = 0f
        hasTicked = false
        clearUnits()
        rollState = ROLL_ACTIVE
        setRollPosition(roll.drawPosition)
        notifyContentEnd()
        return true
    }

    private fun rollWith(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                endRoll()
                return true
            }
            MotionEvent.ACTION_MOVE -> drag(event)
            MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(event.actionIndex) == activeId) lift(event, event.actionIndex)
            MotionEvent.ACTION_UP -> lift(event, event.actionIndex)
            MotionEvent.ACTION_CANCEL -> cancelRoll()
        }
        return true
    }

    private fun drag(event: MotionEvent) {
        val index = event.findPointerIndex(activeId)
        if (index < 0) return
        val tracker = velocityTracker ?: return
        tracker.addMovement(event)
        val x = event.getX(index)
        val dx = x - lastX
        lastX = x
        if (speedsUp) {
            tracker.computeCurrentVelocity(1)
            val speedDp = tracker.getXVelocity(activeId) / density
            val target = BlockRoll.stepWidth(speedDp, baseStep)
            stepWidth = BlockRoll.smooth(stepWidth, target, (event.eventTime - lastTime).toFloat())
        }
        lastTime = event.eventTime
        travelSinceTick += abs(dx)
        if (roll.drag(BlockRoll.steps(dx, stepWidth))) {
            rollDelegate?.onRollCommit(roll.index)
            if (!speedsUp || BlockRoll.shouldTick(travelSinceTick, baseStep, firstCommit = !hasTicked)) {
                KeyFeedback.tick(this)
                travelSinceTick = 0f
                hasTicked = true
            }
        }
        setRollPosition(roll.drawPosition)
    }

    private fun lift(event: MotionEvent, index: Int) {
        val tracker = velocityTracker
        tracker?.addMovement(event)
        tracker?.computeCurrentVelocity(1000)
        val velocity = -(tracker?.getXVelocity(activeId) ?: 0f) / stepWidth
        val x = event.getX(index)
        val y = event.getY(index)
        val isTap = roll.isTap() && x >= 0f && x <= width && y >= 0f && y <= height
        val from = roll.drawPosition
        val settleVelocity = roll.releaseVelocity(velocity)
        roll.land()
        isSettling = true
        rollState = if (event.actionMasked == MotionEvent.ACTION_UP) ROLL_NONE else ROLL_IGNORED
        if (roll.committedThisGesture) rollDelegate?.onRollLand(roll.index)
        settle(from, settleVelocity)
        if (isTap && rollDelegate?.allowsTap() != false) performClick()
    }

    private fun settle(from: Float, velocity: Float) {
        val target = roll.index.toFloat()
        if (from == target) {
            endTicker()
            return
        }
        val spring = settleSpring
        spring.value = from
        spring.velocity = velocity
        spring.animateTo(target)
    }

    private fun resumeSettle() {
        if (isSettling && !settleSpring.isRunning) settle(shownPosition, 0f)
    }

    fun finishSettle() {
        if (!isSettling) return
        settleSpring.cancel()
        endTicker()
    }

    fun endRoll() {
        finishSettle()
        if (rollState == ROLL_WATCH) rollState = ROLL_NONE
        if (rollState != ROLL_ACTIVE) return
        rollState = ROLL_IGNORED
        roll.land()
        if (roll.committedThisGesture) rollDelegate?.onRollLand(roll.index)
        endTicker()
    }

    fun cancelRoll() {
        endStepAnnouncement()
        endRoll()
    }

    private fun endTicker() {
        isSettling = false
        notifyContentEnd()
        invalidate()
    }

    private fun cancelPress(event: MotionEvent) {
        val cancel = MotionEvent.obtain(event)
        cancel.action = MotionEvent.ACTION_CANCEL
        super.onTouchEvent(cancel)
        cancel.recycle()
    }

    private fun setRollPosition(position: Float) {
        shownPosition = position
        refreshUnits()
        invalidate()
    }

    private fun refreshUnits() {
        val base = floor(shownPosition).toInt()
        val committed = roll.index
        if (base == unitBase && committed == unitCommitted) return
        unitBase = base
        unitCommitted = committed
        fillUnit(base, base, committed)
        fillUnit(base + 1, base, committed)
        fillUnit(committed, base, committed)
    }

    private fun fillUnit(index: Int, base: Int, committed: Int) {
        if (index !in 0 until roll.count || slotOf(index) >= 0) return
        var slot = 0
        while (slot < UNIT_SLOTS - 1) {
            val held = unitIndex[slot]
            if (held != base && held != base + 1 && held != committed) break
            slot++
        }
        val content = width - sidePadding * 2 - leadingInset - chevronSize
        val name = if (index == rollStart) title else rollDelegate?.nameAt(index).orEmpty()
        val text = TextUtils.ellipsize(name, titlePaint, content.coerceAtLeast(0f), TextUtils.TruncateAt.END)
        unitIndex[slot] = index
        unitText[slot] = text
        unitWidth[slot] = titlePaint.measureText(text, 0, text.length)
    }

    private fun clearUnits() {
        unitIndex.fill(-1)
        unitBase = Int.MIN_VALUE
    }

    private fun slotOf(index: Int): Int {
        for (slot in 0 until UNIT_SLOTS) if (unitIndex[slot] == index) return slot
        return -1
    }

    private fun drawTicker(canvas: Canvas) {
        val save = canvas.save()
        canvas.clipRect(titleStart - tickerInset, 0f, width.toFloat(), height.toFloat())
        val committed = roll.index
        val distance = abs(shownPosition - committed)
        drawUnit(canvas, committed, BlockRoll.unitAlpha(distance, committed = true))
        val neighbour = BlockRoll.neighbourOf(shownPosition, committed, roll.count)
        if (neighbour >= 0) drawUnit(canvas, neighbour, BlockRoll.unitAlpha(distance, committed = false))
        canvas.restoreToCount(save)
        titlePaint.alpha = 255
        chevronDrawable.alpha = 255
    }

    private fun drawUnit(canvas: Canvas, index: Int, alpha: Float) {
        val slot = slotOf(index)
        if (slot < 0 || alpha <= 0f) return
        val text = unitText[slot] ?: return
        val left = titleStart + (index - shownPosition) * stepWidth
        val shown = (alpha * 255).toInt()
        titlePaint.alpha = shown
        canvas.drawText(text, 0, text.length, left, baseline(titlePaint), titlePaint)
        val chevronLeft = (left + unitWidth[slot]).toInt()
        val top = (height - chevronSize) / 2
        chevronDrawable.alpha = shown
        chevronDrawable.setBounds(chevronLeft, top, chevronLeft + chevronSize, top + chevronSize)
        chevronDrawable.draw(canvas)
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
        if (rollState != ROLL_ACTIVE) return
        var tick = claimX - floor(claimX / stepWidth) * stepWidth
        while (tick < width) {
            canvas.drawRect(tick - line / 2f, height - DEBUG_TICK * line, tick + line / 2f, height.toFloat(), paint)
            tick += stepWidth
        }
        val rest = lastX + (roll.position - roll.index) * stepWidth
        for (edge in DEBUG_EDGES) {
            val offset = edge * stepWidth
            canvas.drawRect(rest - offset - line / 2f, 0f, rest - offset + line / 2f, DEBUG_TICK * line, paint)
            canvas.drawRect(rest + offset - line / 2f, 0f, rest + offset + line / 2f, DEBUG_TICK * line, paint)
        }
        canvas.drawCircle(lastX, height / 2f, DEBUG_TICK * line / 2f, paint)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cancelRoll()
        rollState = ROLL_NONE
        velocityTracker?.recycle()
        velocityTracker = null
    }

    interface RollDelegate {
        fun canRoll(byTouch: Boolean): Boolean
        fun sectionCount(): Int
        fun startIndex(): Int
        fun nameAt(index: Int): String
        fun onRollStart(): Int
        fun onRollCommit(index: Int)
        fun onRollLand(index: Int)
        fun allowsTap(): Boolean
    }

    private companion object {
        const val ABBREVIATION_SCALE = 0.5f
        const val MAX_TEXT_SHARE = 0.45f
        const val MAX_WRAP_SHARE = 0.34f
        const val ROLL_NONE = 0
        const val ROLL_WATCH = 1
        const val ROLL_ACTIVE = 2
        const val ROLL_IGNORED = 3
        const val UNIT_SLOTS = 3
        const val TICKER_INSET = 4f
        const val SETTLE_VISIBLE_CHANGE = 0.005f
        const val DEBUG_COLOR = 0x80FF0080.toInt()
        const val DEBUG_TICK = 6f
        val DEBUG_EDGES = floatArrayOf(BlockRoll.FADE_START, BlockRoll.COMMIT_AT)
    }
}
