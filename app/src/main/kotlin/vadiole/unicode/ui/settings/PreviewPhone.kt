package vadiole.unicode.ui.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.view.View
import android.view.ViewGroup
import kotlin.math.roundToInt
import vadiole.unicode.R
import vadiole.unicode.data.CharObj
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.CodePointArray
import vadiole.unicode.ui.common.FloatingSurfaceDrawable
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.keyboard.BottomRow
import vadiole.unicode.ui.keyboard.KeyboardHeader
import vadiole.unicode.ui.keyboard.KeyboardSurfaces
import vadiole.unicode.ui.keyboard.KeyboardView
import vadiole.unicode.ui.keyboard.paintAsKey
import vadiole.unicode.ui.settings.PreviewScript.ALMOST_EQUAL
import vadiole.unicode.ui.settings.PreviewScript.ARROW
import vadiole.unicode.ui.settings.PreviewScript.NONE
import vadiole.unicode.ui.settings.PreviewScript.NOT_EQUAL
import vadiole.unicode.ui.settings.PreviewScript.SEND
import vadiole.unicode.ui.settings.PreviewScript.SPAN
import vadiole.unicode.ui.settings.PreviewScript.STAR
import vadiole.unicode.ui.table.CharRow

@SuppressLint("ViewConstructor")
internal class PreviewScreen(context: Context) : ViewGroup(context) {
    val targets = PreviewScript.Targets().apply { density = resources.displayMetrics.density }
    val names = arrayOfNulls<CharObj>(PreviewScript.CODE_POINTS.size)
    private val gridInset = KeyboardView.TABLE_PADDING.dp(context)
    private val starSlot = KeyboardView.STAR_WIDTH.dp(context)
    private val header = KeyboardHeader(context, chevron = false).apply {
        title = context.getString(R.string.keyboard_suggested)
        leadingInset = MENU_INSET.dp(context).toFloat()
        trailingInset = starSlot.toFloat()
    }
    private val rowCodes = arrayOf(PreviewScript.ROW_1, PreviewScript.ROW_2)
    private val rows = Array(rowCodes.size) { index ->
        CharRow(context, SPAN, NoRowDelegate, typing = true).apply { bind(CodePointArray(rowCodes[index]), emptyMap()) }
    }

    private val primaryText = context.getColor(R.color.windowTextPrimary)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val screenColor = context.getColor(R.color.layer1)
    private val fieldColor = context.getColor(R.color.layer0)
    private val placeholderColor = context.getColor(R.color.windowDivider)
    private val accentColor = context.getColor(R.color.colorPrimary)
    private val handleColor = context.getColor(R.color.windowTextSecondary)
    private val fieldPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TEXT_BODY.dp(context)
        typeface = fontRegular
        color = primaryText
    }
    private val bubblePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TEXT_BODY.dp(context)
        typeface = fontRegular
        color = BUBBLE_TEXT
    }
    private val cursorPaint = Paint().apply { color = context.getColor(R.color.searchFieldCursor) }
    private val fieldWidths = FloatArray(PreviewScript.FIELD_TEXTS.size) { fieldPaint.measureText(PreviewScript.FIELD_TEXTS[it]) }
    private val sent = PreviewScript.FIELD_TEXTS.last()
    private val bubbleWidth = bubblePaint.measureText(sent) + 2 * BUBBLE_PADDING.dp(context)
    private val sendIcon = icon(R.drawable.ic_send, BUBBLE_TEXT)
    private val keyIcons = arrayOf(
        icon(R.drawable.ic_search, primaryText),
        icon(R.drawable.ic_letter_styles, primaryText),
        null,
        icon(R.drawable.ic_enter, primaryText),
        icon(R.drawable.ic_backspace, primaryText),
    )
    private val keys = Array(keyIcons.size) { FloatingSurfaceDrawable(context, FloatingSurfaceDrawable.squircle { KeyboardSurfaces.KEY_RADIUS.dp(context) }) }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primaryText }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = RING_STROKE.dp(context)
        color = primaryText
    }
    private val dotRadius = DOT_SIZE.dp(context) / 2f
    private val starSize = STAR_SIZE.dp(context)
    private val star = icon(R.drawable.ic_star, primaryText)
    private val starFilled = icon(R.drawable.ic_star_filled, primaryText)
    private val menu = icon(R.drawable.ic_more_horiz, primaryText)
    private val menuSpring = SpringAnimator(MENU_STIFFNESS, minVisibleChange = 0.002f, value = 1f, onUpdate = { invalidate() })
    private val rect = RectF()
    private var appliedBeat = NONE
    private var appliedPeek = NONE
    private var isStarFilled = false
    val frame = PreviewScript.Frame()
    private var dotAlpha = 0f
    private var sentCount = 0

    init {
        setWillNotDraw(false)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        addView(header)
        for (row in rows) addView(row)
        refreshSurfaces()
    }

    fun refreshSurfaces() {
        for (key in keys) key.paintAsKey(context)
        invalidate()
    }

    fun resetBeat() {
        appliedBeat = NONE
    }

    fun show(dotAlpha: Float, sentCount: Int, animateMenu: Boolean) {
        if (frame.beat != appliedBeat) applyBeat(frame.beat, animateMenu)
        this.dotAlpha = dotAlpha
        this.sentCount = sentCount
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = WIDTH.dp(context)
        header.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(HEADER_HEIGHT.dp(context), MeasureSpec.EXACTLY))
        val rowWidth = MeasureSpec.makeMeasureSpec(width - 2 * gridInset, MeasureSpec.EXACTLY)
        for (row in rows) row.measure(rowWidth, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        setMeasuredDimension(width, HEIGHT.dp(context))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        var y = KEYBOARD_TOP.dp(context)
        header.layout(0, y, header.measuredWidth, y + header.measuredHeight)
        y += header.measuredHeight
        for (row in rows) {
            row.layout(gridInset, y, gridInset + row.measuredWidth, y + row.measuredHeight)
            y += row.measuredHeight
        }
        placeTarget(ARROW, 0)
        placeTarget(NOT_EQUAL, 1)
        placeTarget(ALMOST_EQUAL, 1)
        targets.x[STAR] = header.right - starSlot / 2f
        targets.y[STAR] = header.top + header.height / 2f
        targets.x[SEND] = startX(SEND_CENTER_X.dp(context))
        targets.y[SEND] = COMPOSER_CENTER_Y.dp(context)
        placeKeys()
    }

    override fun onDraw(canvas: Canvas) {
        val keyboardTop = KEYBOARD_TOP.dp(context).toFloat()
        fillPaint.color = screenColor
        canvas.drawRect(0f, 0f, width.toFloat(), keyboardTop, fillPaint)
        drawComposer(canvas)
        drawBubbles(canvas)
        fillPaint.color = KeyboardSurfaces.surface
        canvas.drawRect(0f, keyboardTop, width.toFloat(), height.toFloat(), fillPaint)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        drawKeys(canvas)
        drawHandle(canvas)
        drawOverlays(canvas)
    }

    private fun drawComposer(canvas: Canvas) {
        val center = COMPOSER_CENTER_Y.dp(context)
        val half = FIELD_HEIGHT.dp(context) / 2f
        setStartRect(FIELD_START.dp(context), center - half, FIELD_END.dp(context), center + half)
        fillPaint.color = fieldColor
        canvas.drawRoundRect(rect, half, half, fillPaint)
        val text = PreviewScript.BEATS[frame.beat].field
        val baseline = center - (fieldPaint.descent() + fieldPaint.ascent()) / 2f
        val textStart = FIELD_START.dp(context) + FIELD_PADDING.dp(context)
        val textLeft = if (isRtl) width - textStart - fieldWidths[text] else textStart
        if (text > 0) {
            fieldPaint.alpha = (255 * frame.fieldAlpha).roundToInt()
            canvas.drawText(PreviewScript.FIELD_TEXTS[text], textLeft, baseline, fieldPaint)
        }
        if (frame.cursorOn) {
            val gap = if (text > 0) CURSOR_GAP.dp(context) else 0f
            val cursorWidth = CURSOR_WIDTH.dp(context)
            val cursorLeft = if (isRtl) textLeft - gap - cursorWidth else textLeft + fieldWidths[text] + gap
            canvas.drawRect(cursorLeft, baseline + fieldPaint.ascent(), cursorLeft + cursorWidth, baseline + fieldPaint.descent(), cursorPaint)
        }
        val sendX = startX(SEND_CENTER_X.dp(context))
        fillPaint.color = accentColor
        fillPaint.alpha = (255 * frame.sendFill).roundToInt()
        canvas.drawCircle(sendX, center, half, fillPaint)
        drawIcon(canvas, sendIcon, sendX, center, SEND_ICON.dp(context))
    }

    private fun drawBubbles(canvas: Canvas) {
        val rising = frame.sendAlpha > 0f
        val step = BUBBLE_STEP.dp(context)
        val lift = step * frame.sendProgress
        val half = BUBBLE_HEIGHT.dp(context) / 2f
        val receivedY = RECEIVED_Y.dp(context) - step * sentCount - lift
        if (receivedY + half > 0f) {
            val start = BUBBLE_INSET.dp(context)
            setStartRect(start, receivedY - half, start + RECEIVED_WIDTH.dp(context), receivedY + half)
            fillPaint.color = fieldColor
            canvas.drawRoundRect(rect, half, half, fillPaint)
            val barHalf = PLACEHOLDER_HEIGHT.dp(context) / 2f
            val barStart = start + BUBBLE_PADDING.dp(context)
            setStartRect(barStart, receivedY - barHalf, barStart + PLACEHOLDER_WIDTH.dp(context), receivedY + barHalf)
            fillPaint.color = placeholderColor
            canvas.drawRoundRect(rect, barHalf, barHalf, fillPaint)
        }
        val older = minOf(sentCount, if (rising) MAX_BUBBLES - 1 else MAX_BUBBLES)
        for (index in 0 until older) drawSentBubble(canvas, SENT_Y.dp(context) - step * index - lift, 1f)
        if (rising) {
            val from = COMPOSER_CENTER_Y.dp(context)
            drawSentBubble(canvas, from + (SENT_Y.dp(context) - from) * frame.sendProgress, frame.sendAlpha)
        }
    }

    private fun drawSentBubble(canvas: Canvas, centerY: Float, alpha: Float) {
        val half = BUBBLE_HEIGHT.dp(context) / 2f
        if (centerY + half <= 0f) return
        val end = (WIDTH - BUBBLE_INSET).dp(context)
        setStartRect(end - bubbleWidth, centerY - half, end, centerY + half)
        fillPaint.color = accentColor
        fillPaint.alpha = (255 * alpha).roundToInt()
        canvas.drawRoundRect(rect, half, half, fillPaint)
        bubblePaint.alpha = fillPaint.alpha
        val baseline = centerY - (bubblePaint.descent() + bubblePaint.ascent()) / 2f
        canvas.drawText(sent, rect.left + BUBBLE_PADDING.dp(context), baseline, bubblePaint)
    }

    private fun placeKeys() {
        val edge = BottomRow.EDGE.dp(context).toFloat()
        val half = BottomRow.HALF.dp(context).toFloat()
        val keyBottom = height - NAV_HEIGHT.dp(context) - edge
        val keyTop = keyBottom - BottomRow.KEY.dp(context)
        val modeKey = BottomRow.MODE.dp(context)
        val searchEnd = edge + modeKey
        val stylesStart = searchEnd + 2 * half
        val stylesEnd = stylesStart + modeKey
        val columnStart = WIDTH.dp(context) - gridInset - (WIDTH.dp(context) - 2f * gridInset) / SPAN
        val enterStart = columnStart + half
        val enterEnd = WIDTH.dp(context) - edge
        val backspaceBottom = keyTop - BottomRow.GRID_TOP.dp(context)
        placeKey(0, edge, keyTop, searchEnd, keyBottom)
        placeKey(1, stylesStart, keyTop, stylesEnd, keyBottom)
        placeKey(2, stylesEnd + 2 * half, keyTop, enterStart - 2 * half, keyBottom)
        placeKey(3, enterStart, keyTop, enterEnd, keyBottom)
        placeKey(4, enterStart, backspaceBottom - BottomRow.KEY.dp(context), enterEnd, backspaceBottom)
    }

    private fun placeKey(index: Int, start: Float, top: Float, end: Float, bottom: Float) {
        setStartRect(start, top, end, bottom)
        keys[index].setBounds(rect.left.roundToInt(), rect.top.roundToInt(), rect.right.roundToInt(), rect.bottom.roundToInt())
        val icon = keyIcons[index] ?: return
        icon.layoutDirection = layoutDirection
        placeIcon(icon, rect.centerX(), rect.centerY(), KEY_ICON.dp(context))
    }

    private fun drawKeys(canvas: Canvas) {
        for (index in keys.indices) {
            keys[index].draw(canvas)
            keyIcons[index]?.draw(canvas)
        }
    }

    private fun drawHandle(canvas: Canvas) {
        val centerY = height - NAV_HEIGHT.dp(context) / 2f
        val halfWidth = HANDLE_WIDTH.dp(context) / 2f
        val halfHeight = HANDLE_HEIGHT.dp(context) / 2f
        rect.set(width / 2f - halfWidth, centerY - halfHeight, width / 2f + halfWidth, centerY + halfHeight)
        fillPaint.color = handleColor
        fillPaint.alpha = (255 * HANDLE_ALPHA).roundToInt()
        canvas.drawRoundRect(rect, halfHeight, halfHeight, fillPaint)
    }

    private fun drawOverlays(canvas: Canvas) {
        val menuAlpha = menuSpring.value
        if (menuAlpha > 0f) {
            menu.alpha = (255 * menuAlpha).roundToInt()
            drawIcon(canvas, menu, header.left + MENU_CENTER.dp(context).toFloat(), header.top + header.height / 2f, menu.intrinsicWidth.toFloat())
        }
        if (dotAlpha > 0f) {
            val pressed = frame.pressed
            val radius = dotRadius * (DOT_HOVER_SCALE + (1f - DOT_HOVER_SCALE) * pressed)
            val fill = DOT_HOVER_FILL + (DOT_PRESSED_FILL - DOT_HOVER_FILL) * pressed
            dotPaint.alpha = (255 * fill * dotAlpha).roundToInt()
            canvas.drawCircle(frame.dotX, frame.dotY, radius, dotPaint)
            if (pressed > 0f) {
                ringPaint.alpha = (255 * DOT_RING * pressed * dotAlpha).roundToInt()
                canvas.drawCircle(frame.dotX, frame.dotY, radius - ringPaint.strokeWidth / 2f, ringPaint)
            }
        }
        if (frame.starAlpha > 0f) {
            val icon = if (isStarFilled) starFilled else star
            icon.alpha = (255 * frame.starAlpha).roundToInt()
            val cx = targets.x[STAR]
            val cy = targets.y[STAR]
            val save = canvas.save()
            canvas.scale(frame.starScale, frame.starScale, cx, cy)
            drawIcon(canvas, icon, cx, cy, starSize.toFloat())
            canvas.restoreToCount(save)
        }
    }

    private fun applyBeat(index: Int, animateMenu: Boolean) {
        appliedBeat = index
        val beat = PreviewScript.BEATS[index]
        val markRow = if (beat.mark == ARROW) 0 else 1
        for (row in rows.indices) {
            if (beat.mark == NONE || row != markRow) {
                rows[row].clearMark()
            } else {
                rows[row].setMark(rowCodes[row].indexOf(PreviewScript.CODE_POINTS[beat.mark]), beat.ring)
            }
        }
        val char = if (beat.peek == NONE) null else names[beat.peek]
        val peek = if (char == null) NONE else beat.peek
        if (peek != appliedPeek) {
            appliedPeek = peek
            if (char == null) {
                header.endPeek()
                if (animateMenu) menuSpring.animateTo(1f) else snapMenu(1f)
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

    private fun placeTarget(target: Int, row: Int) {
        val view = rows[row]
        val cell = view.width.toFloat() / SPAN
        targets.x[target] = view.left + cell * (rowCodes[row].indexOf(PreviewScript.CODE_POINTS[target]) + 0.5f)
        targets.y[target] = view.top + view.height / 2f
    }

    private val isRtl: Boolean
        get() = layoutDirection == LAYOUT_DIRECTION_RTL

    private fun startX(x: Float): Float = if (isRtl) width - x else x

    private fun setStartRect(start: Float, top: Float, end: Float, bottom: Float) {
        if (isRtl) rect.set(width - end, top, width - start, bottom) else rect.set(start, top, end, bottom)
    }

    private fun icon(id: Int, color: Int): Drawable = context.getDrawable(id)!!.mutate().apply { setTint(color) }

    private fun drawIcon(canvas: Canvas, icon: Drawable, cx: Float, cy: Float, size: Float) {
        icon.layoutDirection = layoutDirection
        placeIcon(icon, cx, cy, size)
        icon.draw(canvas)
    }

    private fun placeIcon(icon: Drawable, cx: Float, cy: Float, size: Float) {
        val half = size / 2f
        icon.setBounds((cx - half).roundToInt(), (cy - half).roundToInt(), (cx + half).roundToInt(), (cy + half).roundToInt())
    }

    private object NoRowDelegate : CharRow.Delegate {
        override fun onClick(codePoint: CodePoint, source: View, centerX: Float, centerY: Float, glyphSize: Float) = Unit
        override fun onLongClick(codePoint: CodePoint) = Unit
    }

    companion object {
        const val WIDTH = 360
        const val HEIGHT = 330
        private const val KEYBOARD_TOP = 120
        private const val HEADER_HEIGHT = 44
        private const val NAV_HEIGHT = 20
        private const val COMPOSER_CENTER_Y = 92f
        private const val FIELD_START = 12f
        private const val FIELD_END = 300f
        private const val FIELD_HEIGHT = 40f
        private const val FIELD_PADDING = 16f
        private const val CURSOR_WIDTH = 2f
        private const val CURSOR_GAP = 1f
        private const val SEND_CENTER_X = 328f
        private const val SEND_ICON = 20f
        private const val BUBBLE_INSET = 12f
        private const val BUBBLE_HEIGHT = 32f
        private const val BUBBLE_PADDING = 12f
        private const val BUBBLE_STEP = 40f
        private const val BUBBLE_TEXT = 0xFFFFFFFF.toInt()
        private const val SENT_Y = 40f
        private const val RECEIVED_Y = 32f
        private const val RECEIVED_WIDTH = 150f
        private const val PLACEHOLDER_WIDTH = 96f
        private const val PLACEHOLDER_HEIGHT = 8f
        private const val MAX_BUBBLES = 3
        private const val KEY_ICON = 24f
        private const val HANDLE_WIDTH = 108f
        private const val HANDLE_HEIGHT = 4f
        private const val HANDLE_ALPHA = 0.5f
        private const val DOT_SIZE = 36
        private const val RING_STROKE = 1.5f
        private const val STAR_SIZE = 24
        private const val MENU_CENTER = 30
        private const val MENU_INSET = 40
        private const val MENU_STIFFNESS = 900f
        private const val DOT_HOVER_SCALE = 0.8f
        private const val DOT_HOVER_FILL = 0.05f
        private const val DOT_PRESSED_FILL = 0.12f
        private const val DOT_RING = 0.3f
    }
}
