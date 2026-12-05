package vadiole.unicode.ui.settings

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityManager
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import vadiole.unicode.R
import vadiole.unicode.UnicodeApp
import vadiole.unicode.data.CharObj
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.CodePointArray
import vadiole.unicode.data.config.Prototype
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.SquircleDrawable
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.animatorsEnabled
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.groupRadius
import vadiole.unicode.ui.common.hairline
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.maxContentWidth
import vadiole.unicode.ui.common.sp
import vadiole.unicode.ui.common.wrapContent
import vadiole.unicode.ui.keyboard.KeyVariants
import vadiole.unicode.ui.keyboard.KeyboardHeader
import vadiole.unicode.ui.keyboard.KeyboardSurfaces
import vadiole.unicode.ui.keyboard.KeyboardView
import vadiole.unicode.ui.settings.PreviewScript.ALMOST_EQUAL
import vadiole.unicode.ui.settings.PreviewScript.ARROW
import vadiole.unicode.ui.settings.PreviewScript.NONE
import vadiole.unicode.ui.settings.PreviewScript.NOT_EQUAL
import vadiole.unicode.ui.settings.PreviewScript.STAR
import vadiole.unicode.ui.settings.PreviewScript.STILL_T
import vadiole.unicode.ui.table.CharRow

@SuppressLint("ViewConstructor")
class KeyboardPreview(context: Context, private val scope: CoroutineScope) : FrameLayout(context) {
    private val userConfig = UnicodeApp.userConfig
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    private val cellWidth = KeyboardView.MIN_CELL.dp(context)
    private val gridInset = KeyboardView.TABLE_PADDING.dp(context)
    private val starSlot = KeyboardView.STAR_WIDTH.dp(context)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var span = PreviewScript.span(minOf(resources.displayMetrics.widthPixels, maxContentWidth(context)) - 32.dp(context) - 2 * gridInset, cellWidth)
    private var rowCodes = fittedRows(span)
    private val field = FieldLine(context)
    private val header = KeyboardHeader(context, chevron = false).apply {
        title = context.getString(R.string.keyboard_suggested)
        trailingInset = starSlot.toFloat()
    }
    private var rows = buildRows()
    private val inner = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        addView(field, linearParams(matchParent, wrapContent))
        addView(header, linearParams(matchParent, HEADER_HEIGHT.dp(context)))
        for (row in rows) addView(row, rowParams())
    }
    private val dotRadius = DOT_SIZE.dp(context) / 2f
    private val dotColor = context.getColor(R.color.windowTextPrimary)
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dotColor }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f.dp(context)
        color = dotColor
    }
    private val starSize = STAR_SIZE.dp(context)
    private val star = context.getDrawable(R.drawable.ic_star)!!.mutate().apply { setTint(dotColor) }
    private val starFilled = context.getDrawable(R.drawable.ic_star_filled)!!.mutate().apply {
        setTint(context.getColor(if (userConfig.favoritesGold) R.color.favoriteGold else R.color.windowTextPrimary))
    }
    private val card = SquircleDrawable(groupRadius(context))
    private val menu = context.getDrawable(R.drawable.ic_more_horiz)!!.mutate().apply { setTint(dotColor) }
    private val menuCenter = MENU_CENTER.dp(context)
    private var hasMenu = false
    private val menuSpring = SpringAnimator(MENU_STIFFNESS, minVisibleChange = 0.002f, value = 1f, onUpdate = { invalidate() })
    private val targets = PreviewScript.Targets().apply { density = resources.displayMetrics.density }
    private val frame = PreviewScript.Frame()
    private var appliedBeat = NONE
    private var appliedPeek = NONE
    private var isStarFilled = false
    private var shownDotX = 0f
    private var shownDotY = 0f
    private var shownDotAlpha = 0f
    private var shownPressed = 0f
    private var shownStarAlpha = 0f
    private var shownStarScale = 1f
    private var rampFrom = 0f
    private var rampStart = 0L
    private var t = 0f
    private var wrapsLeft = WRAPS
    private var isLast = false
    private var isFinished = false
    private var isImeVisible = false
    private val names = arrayOfNulls<CharObj>(PreviewScript.CODE_POINTS.size)
    private val hasNames: Boolean
        get() = names[NOT_EQUAL] != null && names[ALMOST_EQUAL] != null
    private var namesJob: Job? = null
    private var passFrom = 0f
    private var passStart = 0L
    private var isCanceling = false
    private var downX = 0f
    private var downY = 0f
    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = PreviewScript.DURATION
        interpolator = LinearInterpolator()
        addUpdateListener { onTime(it.animatedFraction * PreviewScript.DURATION) }
        addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (isCanceling) return
                onPassEnd()
            }
        })
    }
    private val touchExplorationListener = AccessibilityManager.TouchExplorationStateChangeListener {
        if (isStillForced) finish() else updatePlayback()
    }

    private val isStillForced: Boolean
        get() = userConfig.prototype(Prototype.SetupPreview) == STILL || !animatorsEnabled || accessibility.isTouchExplorationEnabled

    init {
        background = card
        refreshVariants()
        setPadding(0, PADDING.dp(context), 0, PADDING.dp(context))
        addView(inner)
        contentDescription = context.getString(R.string.keyboard_setup_intro)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val visible = insets.isVisible(WindowInsetsCompat.Type.ime())
            if (visible != isImeVisible) {
                isImeVisible = visible
                updatePlayback()
            }
            insets
        }
        if (isStillForced) finish()
    }

    private val visibleRect = Rect()
    private val scrollListener = ViewTreeObserver.OnScrollChangedListener { updatePlayback() }

    fun refreshVariants() {
        KeyboardSurfaces.load(context, userConfig)
        val surface = KeyboardSurfaces.surface
        card.colors = ColorStateList.valueOf(if (surface == context.getColor(R.color.layer0)) context.getColor(R.color.layer1) else surface)
        hasMenu = !KeyVariants.bottomLeftMenu
        header.leadingInset = if (hasMenu) MENU_INSET.dp(context).toFloat() else 0f
        invalidate()
    }

    fun saveState(out: Bundle) {
        out.putBoolean(KEY_FINISHED, isFinished)
        out.putFloat(KEY_TIME, t)
        out.putInt(KEY_WRAPS, wrapsLeft)
        out.putBoolean(KEY_LAST, isLast)
    }

    fun restoreState(state: Bundle) {
        if (!state.containsKey(KEY_FINISHED)) return
        if (state.getBoolean(KEY_FINISHED)) {
            finish()
            return
        }
        t = state.getFloat(KEY_TIME)
        wrapsLeft = state.getInt(KEY_WRAPS, WRAPS)
        isLast = state.getBoolean(KEY_LAST)
    }

    fun replay() {
        if (isStillForced) return
        wrapsLeft = WRAPS
        isLast = false
        rampFrom = shownDotAlpha
        rampStart = SystemClock.uptimeMillis()
        if (isFinished) {
            isFinished = false
            t = STILL_T
        }
        updatePlayback()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        accessibility.addTouchExplorationStateChangeListener(touchExplorationListener)
        viewTreeObserver.addOnScrollChangedListener(scrollListener)
        if (!hasNames && namesJob == null) loadNames()
        if (isStillForced) finish() else updatePlayback()
    }

    override fun onDetachedFromWindow() {
        accessibility.removeTouchExplorationStateChangeListener(touchExplorationListener)
        viewTreeObserver.removeOnScrollChangedListener(scrollListener)
        namesJob?.cancel()
        namesJob = null
        stop()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        updatePlayback()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        updatePlayback()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (isAttachedToWindow) updatePlayback()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val fitting = PreviewScript.span(w - 2 * gridInset, cellWidth)
        if (fitting != span) post { rebuildRows(fitting) }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        placeTarget(ARROW, rows[0], rowCodes[0].indexOf(PreviewScript.CODE_POINTS[ARROW]))
        placeTarget(NOT_EQUAL, rows[1], rowCodes[1].indexOf(PreviewScript.CODE_POINTS[NOT_EQUAL]))
        placeTarget(ALMOST_EQUAL, rows[1], rowCodes[1].indexOf(PreviewScript.CODE_POINTS[ALMOST_EQUAL]))
        targets.x[STAR] = inner.left + header.right - starSlot / 2f
        targets.y[STAR] = inner.top + header.top + header.height / 2f
        render(t, isLast || isFinished)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = true

    override fun onInterceptHoverEvent(event: MotionEvent): Boolean = true

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
            }
            MotionEvent.ACTION_UP -> if (hypot(event.x - downX, event.y - downY) <= touchSlop) replay()
        }
        return true
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val menuAlpha = menuSpring.value
        if (hasMenu && menuAlpha > 0f) {
            val cx = (inner.left + header.left + menuCenter).toInt()
            val cy = inner.top + header.top + header.height / 2
            val half = menu.intrinsicWidth / 2
            menu.setBounds(cx - half, cy - half, cx + half, cy + half)
            menu.alpha = (255 * menuAlpha).roundToInt()
            menu.draw(canvas)
        }
        if (shownDotAlpha > 0f) {
            val radius = dotRadius * (DOT_HOVER_SCALE + (1f - DOT_HOVER_SCALE) * shownPressed)
            val fill = DOT_HOVER_FILL + (DOT_PRESSED_FILL - DOT_HOVER_FILL) * shownPressed
            dotPaint.alpha = (255 * fill * shownDotAlpha).roundToInt()
            canvas.drawCircle(shownDotX, shownDotY, radius, dotPaint)
            if (shownPressed > 0f) {
                ringPaint.alpha = (255 * DOT_RING * shownPressed * shownDotAlpha).roundToInt()
                canvas.drawCircle(shownDotX, shownDotY, radius - ringPaint.strokeWidth / 2f, ringPaint)
            }
        }
        if (shownStarAlpha > 0f) {
            val icon = if (isStarFilled) starFilled else star
            val cx = targets.x[STAR]
            val cy = targets.y[STAR]
            icon.setBounds((cx - starSize / 2f).toInt(), (cy - starSize / 2f).toInt(), (cx + starSize / 2f).toInt(), (cy + starSize / 2f).toInt())
            icon.alpha = (255 * shownStarAlpha).roundToInt()
            val save = canvas.save()
            canvas.scale(shownStarScale, shownStarScale, cx, cy)
            icon.draw(canvas)
            canvas.restoreToCount(save)
        }
    }

    private fun placeTarget(target: Int, row: CharRow, index: Int) {
        val cell = row.width.toFloat() / span
        targets.x[target] = inner.left + row.left + cell * (index + 0.5f)
        targets.y[target] = inner.top + row.top + row.height / 2f
    }

    private fun rowParams() = linearParams(matchParent, wrapContent, marginLeft = gridInset, marginRight = gridInset)

    private fun fittedRows(span: Int) = arrayOf(PreviewScript.fit(PreviewScript.ROW_1, span), PreviewScript.fit(PreviewScript.ROW_2, span))

    private fun buildRows(): Array<CharRow> = Array(rowCodes.size) { index ->
        CharRow(context, span, NoRowDelegate, typing = true).apply {
            bind(CodePointArray(rowCodes[index]), emptyMap())
        }
    }

    private fun rebuildRows(newSpan: Int) {
        if (newSpan == span) return
        span = newSpan
        rowCodes = fittedRows(span)
        for (row in rows) inner.removeView(row)
        rows = buildRows()
        for (row in rows) inner.addView(row, rowParams())
        appliedBeat = NONE
    }

    private fun loadNames() {
        val storage = UnicodeApp.unicodeStorage
        namesJob = scope.launch {
            for (target in intArrayOf(NOT_EQUAL, ALMOST_EQUAL)) names[target] = storage.getCharObj(CodePoint(PreviewScript.CODE_POINTS[target]))
            namesJob = null
            if (!hasNames) return@launch
            appliedBeat = NONE
            render(t, isLast || isFinished)
            updatePlayback()
        }
    }

    private fun updatePlayback() {
        val canPlay = isAttachedToWindow && windowVisibility == VISIBLE && hasWindowFocus() && isShown && !isImeVisible &&
            hasNames && !isFinished && !isFolding() && !isStillForced && getLocalVisibleRect(visibleRect)
        if (canPlay && !animator.isStarted) {
            startPass(t)
        } else if (!canPlay && animator.isStarted) {
            stop()
        }
    }

    private fun isFolding(): Boolean = ((parent as? FoldBox)?.fraction ?: 1f) < 1f

    private fun startPass(from: Float) {
        rampFrom = shownDotAlpha
        rampStart = SystemClock.uptimeMillis()
        passFrom = from
        passStart = rampStart
        animator.setCurrentFraction(from / PreviewScript.DURATION)
        if (!isFinished && !isFolding()) animator.start()
    }

    private fun stop() {
        if (!animator.isStarted) return
        isCanceling = true
        animator.cancel()
        isCanceling = false
    }

    private fun onTime(value: Float) {
        if (isLast && value >= STILL_T) {
            finish()
            return
        }
        if (isFolding()) {
            stop()
            return
        }
        t = value
        render(t, isLast)
    }

    private fun onPassEnd() {
        val elapsed = SystemClock.uptimeMillis() - passStart
        if (isLast || elapsed < (PreviewScript.DURATION - passFrom) / MIN_PASS_SHARE) {
            finish()
            return
        }
        wrapsLeft--
        if (wrapsLeft <= 0) isLast = true
        t = 0f
        startPass(0f)
    }

    private fun finish() {
        stop()
        isFinished = true
        t = STILL_T
        render(STILL_T, true)
    }

    private fun render(time: Float, last: Boolean) {
        PreviewScript.frame(time, last, targets, frame)
        if (frame.beat != appliedBeat) applyBeat(frame.beat)
        val ramp = PreviewScript.decelerate(((SystemClock.uptimeMillis() - rampStart) / RAMP.toFloat()).coerceIn(0f, 1f))
        val dotAlpha = rampFrom + (frame.dotAlpha - rampFrom) * ramp
        if (dotAlpha != shownDotAlpha || frame.pressed != shownPressed || frame.dotX != shownDotX || frame.dotY != shownDotY ||
            frame.starAlpha != shownStarAlpha || frame.starScale != shownStarScale
        ) {
            shownDotAlpha = dotAlpha
            shownPressed = frame.pressed
            shownDotX = frame.dotX
            shownDotY = frame.dotY
            shownStarAlpha = frame.starAlpha
            shownStarScale = frame.starScale
            invalidate()
        }
        field.setState(PreviewScript.BEATS[frame.beat].field, frame.fieldAlpha, frame.cursorOn)
    }

    private fun applyBeat(index: Int) {
        appliedBeat = index
        val beat = PreviewScript.BEATS[index]
        val markRow = if (beat.mark == ARROW) 0 else 1
        for (row in rows.indices) {
            val codes = rowCodes[row]
            if (beat.mark == NONE || row != markRow) {
                rows[row].clearMark()
            } else {
                rows[row].setMark(codes.indexOf(PreviewScript.CODE_POINTS[beat.mark]), beat.ring)
            }
        }
        val char = if (beat.peek == NONE) null else names[beat.peek]
        val peek = if (char == null) NONE else beat.peek
        if (peek != appliedPeek) {
            appliedPeek = peek
            if (char == null) {
                header.endPeek()
                if (animatorsEnabled && !isFinished) menuSpring.animateTo(1f) else snapMenu(1f)
            } else {
                header.peek(char, null)
                header.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_NONE
                snapMenu(0f)
            }
        }
        if (beat.starFilled != isStarFilled) {
            isStarFilled = beat.starFilled
            invalidate()
        }
    }

    private fun snapMenu(alpha: Float) {
        menuSpring.cancel()
        menuSpring.value = alpha
        invalidate()
    }

    private class FieldLine(context: Context) : View(context) {
        private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = TEXT_BODY.sp(context)
            typeface = fontRegular
            color = context.getColor(R.color.windowTextPrimary)
        }
        private val textAlpha = textPaint.alpha
        private val cursorPaint = Paint().apply { color = context.getColor(R.color.searchFieldCursor) }
        private val dividerPaint = Paint().apply { color = context.getColor(R.color.windowDivider) }
        private val widths = FloatArray(PreviewScript.FIELD_TEXTS.size) { textPaint.measureText(PreviewScript.FIELD_TEXTS[it]) }
        private val sidePadding = 16f.dp(context)
        private val cursorWidth = 2f.dp(context)
        private val cursorGap = 1f.dp(context)
        private val minHeight = FIELD_HEIGHT.dp(context)
        private val verticalPadding = 10.dp(context)
        private val divider = hairline(context)
        private var text = 0
        private var alphaFraction = 1f
        private var cursorOn = true

        fun setState(text: Int, alpha: Float, cursorOn: Boolean) {
            if (text == this.text && alpha == alphaFraction && cursorOn == this.cursorOn) return
            this.text = text
            alphaFraction = alpha
            this.cursorOn = cursorOn
            invalidate()
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val line = ceil(textPaint.descent() - textPaint.ascent()).toInt()
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), maxOf(minHeight, line + verticalPadding * 2))
        }

        override fun onDraw(canvas: Canvas) {
            val baseline = (height - divider - textPaint.descent() - textPaint.ascent()) / 2f
            if (text > 0) {
                textPaint.alpha = (textAlpha * alphaFraction).roundToInt()
                canvas.drawText(PreviewScript.FIELD_TEXTS[text], sidePadding, baseline, textPaint)
            }
            if (cursorOn) {
                val left = sidePadding + widths[text] + if (text > 0) cursorGap else 0f
                canvas.drawRect(left, baseline + textPaint.ascent(), left + cursorWidth, baseline + textPaint.descent(), cursorPaint)
            }
            canvas.drawRect(0f, (height - divider).toFloat(), width.toFloat(), height.toFloat(), dividerPaint)
        }
    }

    private object NoRowDelegate : CharRow.Delegate {
        override fun onClick(codePoint: CodePoint, source: View, centerX: Float, centerY: Float, glyphSize: Float) = Unit
        override fun onLongClick(codePoint: CodePoint) = Unit
    }

    private companion object {
        const val STILL = 1
        const val WRAPS = 2
        const val KEY_FINISHED = "preview.finished"
        const val KEY_TIME = "preview.time"
        const val KEY_WRAPS = "preview.wraps"
        const val KEY_LAST = "preview.last"
        const val PADDING = 8
        const val HEADER_HEIGHT = 44
        const val FIELD_HEIGHT = 44
        const val DOT_SIZE = 36
        const val STAR_SIZE = 24
        const val MENU_CENTER = 30
        const val MENU_INSET = 40
        const val MENU_STIFFNESS = 900f
        const val DOT_HOVER_SCALE = 0.8f
        const val DOT_HOVER_FILL = 0.05f
        const val DOT_PRESSED_FILL = 0.12f
        const val DOT_RING = 0.3f
        const val RAMP = 120L
        const val MIN_PASS_SHARE = 4
    }
}
