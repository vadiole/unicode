package vadiole.unicode.ui.table

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.OvalShape
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeProvider
import kotlin.math.floor
import vadiole.unicode.BuildConfig
import vadiole.unicode.R
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.CodePointArray
import vadiole.unicode.data.config.FavoriteList
import vadiole.unicode.data.config.FavoriteRepository
import vadiole.unicode.ui.common.PressFade
import vadiole.unicode.ui.common.animatorsEnabled
import vadiole.unicode.ui.common.showsLayoutBounds
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.rippleDrawable
import vadiole.unicode.ui.keyboard.KeyRoll
import vadiole.unicode.ui.keyboard.KeyTiming
import vadiole.unicode.ui.keyboard.KeyVariants
import vadiole.unicode.ui.keyboard.Rollable

class CharRow(
    context: Context,
    private val count: Int,
    private val delegate: Delegate,
    private val typing: Boolean = false,
    private val longClickDuration: Long = ViewConfiguration.getLongPressTimeout().toLong(),
    private val roll: KeyRoll? = null,
) : View(context), Rollable {
    private var codePoints: CodePointArray = CodePointArray(0)
    private val charPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isSubpixelText = true
    }
    private val abbreviationPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isSubpixelText = true
    }
    private val longClickRunnable = object : Runnable {
        override fun run() {
            val index = actionDownIndex
            if (index < 0) return
            if (typing) {
                parent?.requestDisallowInterceptTouchEvent(true)
                actionDownIndex = -1
                removeCallbacks(prefetchRunnable)
                roll?.release(this@CharRow)
                isHolding = true
                delegate.onHoldStart(this@CharRow, index)
                return
            }
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            delegate.onPressEnd(this@CharRow, committed = false)
            delegate.onLongClick(codePoints[index])
            releaseClick(index)
        }
    }
    private val prefetchRunnable = Runnable {
        val index = actionDownIndex
        if (index in codePoints.indices) delegate.onPrefetch(codePoints[index])
    }
    private var isHolding = false
    private var markIndex = -1
    private var isMarkRing = false
    private val cellHysteresis = CELL_HYSTERESIS.dp(context)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = RING_WIDTH.dp(context)
        color = context.getColor(R.color.windowTextSecondary)
    }
    private val ringAlpha = ringPaint.alpha
    private var flashIndex = -1
    private var flashStart = 0L
    private var flashFades = true
    private val pressRunnable = object : Runnable {
        override fun run() = showPress()
    }
    private val tapTimeout: Long = ViewConfiguration.getTapTimeout().toLong()
    private var isPressShown = false
    private val clearHighlightRunnable = object : Runnable {
        override fun run() = clearHighlight()
    }
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var activePointer = MotionEvent.INVALID_POINTER_ID
    private var accessibility: CharRowAccessibility? = null
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val baseCharSize = 18f.dp(context)
    val charSize: Float
        get() = baseCharSize * characterScale
    private val abbreviationSize: Float
        get() = charSize * 0.5f
    var characterScale = 1f
        set(value) {
            if (field == value) return
            field = value
            charPaint.textSize = charSize
            abbreviationPaint.textSize = abbreviationSize
            updateBaselines(height)
            updateInkTransforms()
            invalidate()
        }
    var enlargeSmallChars = false
        set(value) {
            if (field == value) return
            field = value
            if (value) loadInk()
            updateInkTransforms()
            invalidate()
        }
    private val inkBoxes = FloatArray(count * 4)
    private val inkScales = FloatArray(count) { 1f }
    private val inkPivotsX = FloatArray(count)
    private val inkPivotsY = FloatArray(count)
    private val charRipples: BooleanArray = BooleanArray(count)
    private val spritePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val spriteSource = Rect()
    private val spriteTarget = RectF()
    private val isSprite = BooleanArray(count)
    private val labels = arrayOfNulls<String>(count)
    private val isAbbreviation = BooleanArray(count)
    private val isSequence = BooleanArray(count)
    private val spriteInk = IntArray(count * 4)
    private var hasEmojiCandidates = false
    private var spriteGeneration = 0
    private var sprites: Bitmap? = null
    var spriteTextSize = 0f
        private set
    var isSpritePreview = false
        private set
    private val previewTintPaint = Paint().apply { color = PREVIEW_TINT }
    private val stretchedTintPaint = Paint().apply { color = STRETCHED_TINT }
    val hasEmojiSprites: Boolean
        get() = spriteTextSize > 0f
    private val charCoordsX: FloatArray = FloatArray(count)
    private var charCoordY: Float = 0f
    private var abbreviationCoordY: Float = 0f
    private var charPivotY: Float = 0f
    private val maxRippleRadius = 25f.dp(context)
    private val rippleInset = 1.5f.dp(context)
    private var rippleRadius: Float = maxRippleRadius
    private var actionDownIndex = -1
    private var highlightIndex = -1
    private var fadeIndex = -1
    private val fillColor = context.getColor(R.color.ripple)
    private val fadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
    private val fillFade = if (typing && BuildConfig.PROTOTYPES) PressFade(this, FILL_FADE) else null
    private val ripple = context.rippleDrawable(mask = ShapeDrawable(OvalShape())).apply {
        callback = this@CharRow
    }

    init {
        charPaint.color = context.getColor(R.color.windowTextPrimary)
        abbreviationPaint.color = context.getColor(R.color.characterAbbreviation)
        ripplePaint.color = context.getColor(R.color.ripple)
        charPaint.textSize = charSize
        abbreviationPaint.textSize = abbreviationSize
        isClickable = true
        isFocusable = true
    }

    fun bind(codePoints: CodePointArray, abbreviations: Map<CodePoint, String>, sequences: CellText? = null) {
        this.codePoints = codePoints
        for (i in codePoints.storage.indices) {
            val codePoint = CodePoint(codePoints.storage[i])
            val sequence = sequences?.textOf(codePoint.value)
            val abbreviation = if (sequence == null) abbreviations[codePoint] else null
            isSequence[i] = sequence != null
            isAbbreviation[i] = abbreviation != null
            labels[i] = sequence ?: abbreviation ?: codePoint.char
        }
        if (enlargeSmallChars) loadInk()
        updateInkTransforms()
        hasEmojiCandidates = false
        for (value in codePoints.storage) {
            if (EmojiGlyphs.isCandidate(value)) {
                hasEmojiCandidates = true
                break
            }
        }
        if (hasEmojiCandidates) loadSprites(charSize * PREVIEW_SCALE) else releaseSprites()
        removeCallbacks(clearHighlightRunnable)
        clearHighlight()
        charRipples.fill(false)
        markIndex = -1
        flashIndex = -1
        clearRipple()
        invalidate()
        accessibility?.onContentChanged()
    }

    fun sharpenEmoji(textSize: Float, sharpener: EmojiSharpener, onDone: Runnable) {
        val generation = spriteGeneration
        val chars = arrayOfNulls<String>(count)
        val storage = codePoints.storage
        for (index in storage.indices) {
            if (isSprite[index]) chars[index] = labels[index]
        }
        sharpener.render(chars, textSize) { strip, ink ->
            if (generation == spriteGeneration) {
                sprites?.let(EmojiGlyphs::releaseStrip)
                sprites = strip
                ink.copyInto(spriteInk)
                spriteTextSize = textSize
                isSpritePreview = false
                invalidate()
            }
            onDone.run()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        restoreSprites()
    }

    fun releaseSprites() {
        spriteGeneration++
        spriteTextSize = 0f
        sprites?.let(EmojiGlyphs::releaseStrip)
        sprites = null
    }

    fun restoreSprites() {
        if (hasEmojiCandidates && spriteTextSize == 0f) {
            loadSprites(charSize * PREVIEW_SCALE)
            invalidate()
        }
    }

    private fun loadSprites(textSize: Float) {
        spriteGeneration++
        spriteTextSize = 0f
        var strip: Bitmap? = null
        val storage = codePoints.storage
        for (index in storage.indices) {
            isSprite[index] = false
            val codePoint = CodePoint(storage[index])
            if (!EmojiGlyphs.mayBeColored(codePoint.value) || isAbbreviation[index] || isSequence[index]) continue
            val target = strip ?: obtainSprites(EmojiGlyphs.cellSize(textSize)).also {
                EmojiGlyphs.painter.begin(it, textSize)
                strip = it
            }
            if (EmojiGlyphs.draw(target, codePoint.value, codePoint.char, index, spriteInk)) {
                GlyphInk.load(codePoint, inkBoxes, index * 4)
                isSprite[index] = true
                spriteTextSize = textSize
                isSpritePreview = true
            }
        }
        if (strip != null) EmojiGlyphs.painter.end()
        if (spriteTextSize == 0f) releaseSprites()
    }

    private fun obtainSprites(cell: Int): Bitmap {
        val current = sprites
        if (current != null && current.height == cell) return current
        current?.let(EmojiGlyphs::releaseStrip)
        return EmojiGlyphs.obtainStrip(cell * count, cell).also { sprites = it }
    }

    private fun drawSprite(canvas: Canvas, index: Int, bitmap: Bitmap): Boolean {
        val offset = index * 4
        val centerX = charCoordsX[index]
        val size = charSize
        if (spriteInk[offset + 2] <= spriteInk[offset] || spriteInk[offset + 3] <= spriteInk[offset + 1]) return false
        spriteSource.set(spriteInk[offset], spriteInk[offset + 1], spriteInk[offset + 2], spriteInk[offset + 3])
        spriteTarget.set(
            centerX + inkBoxes[offset] * size,
            charCoordY + inkBoxes[offset + 1] * size,
            centerX + inkBoxes[offset + 2] * size,
            charCoordY + inkBoxes[offset + 3] * size,
        )
        canvas.drawBitmap(bitmap, spriteSource, spriteTarget, spritePaint)
        if (showsLayoutBounds) {
            when {
                isSpritePreview -> canvas.drawRect(spriteTarget, previewTintPaint)
                spriteTextSize != size -> canvas.drawRect(spriteTarget, stretchedTintPaint)
            }
        }
        return true
    }

    fun highlightChar(index: Int) {
        clearHighlight()
        charRipples[index] = true
        highlightIndex = index
        invalidate()
        handler.postDelayed(clearHighlightRunnable, 2000)
    }

    fun flashRing(index: Int) {
        if (index !in codePoints.indices) return
        flashIndex = index
        flashStart = SystemClock.uptimeMillis()
        flashFades = animatorsEnabled
        invalidate()
    }

    private fun drawFlash(canvas: Canvas, centerX: Float) {
        val elapsed = SystemClock.uptimeMillis() - flashStart
        if (elapsed >= FLASH_DURATION) {
            flashIndex = -1
            return
        }
        val alpha = if (flashFades) 1f - elapsed.toFloat() / FLASH_DURATION else 1f
        ringPaint.alpha = (ringAlpha * alpha).toInt()
        canvas.drawCircle(centerX, charPivotY, rippleRadius - ringPaint.strokeWidth / 2f, ringPaint)
        ringPaint.alpha = ringAlpha
        if (flashFades) postInvalidateOnAnimation() else postInvalidateDelayed(FLASH_DURATION - elapsed)
    }

    private fun clearHighlight() {
        if (highlightIndex != -1) {
            charRipples[highlightIndex] = false
            invalidate()
            highlightIndex = -1
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val index = indexAt(event.x)
                if (index !in codePoints.indices) return false
                isHolding = false
                if (typing && !delegate.canPress(this)) {
                    activePointer = MotionEvent.INVALID_POINTER_ID
                    return true
                }
                activePointer = event.getPointerId(0)
                beginPress(index, event.x, event.y)
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (!typing || isHolding || !delegate.canPress(this)) return true
                if (actionDownIndex >= 0) commit()
                val pointer = event.actionIndex
                val x = event.getX(pointer)
                val index = indexAt(x)
                if (index in codePoints.indices) {
                    activePointer = event.getPointerId(pointer)
                    beginPress(index, x, event.getY(pointer))
                } else {
                    activePointer = MotionEvent.INVALID_POINTER_ID
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (typing && event.getPointerId(event.actionIndex) == activePointer) {
                    if (isHolding) endHold(canceled = false) else if (actionDownIndex >= 0) commit()
                    activePointer = MotionEvent.INVALID_POINTER_ID
                }
            }

            MotionEvent.ACTION_UP -> {
                val isActive = !typing || event.getPointerId(0) == activePointer
                activePointer = MotionEvent.INVALID_POINTER_ID
                if (isHolding) {
                    endHold(canceled = false)
                } else if (isActive && actionDownIndex >= 0 && (typing || isInCell(actionDownIndex, event.x, event.y))) {
                    commit()
                } else if (actionDownIndex >= 0) {
                    delegate.onPressEnd(this, committed = false)
                    releaseClick(actionDownIndex)
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                activePointer = MotionEvent.INVALID_POINTER_ID
                if (isHolding) endHold(canceled = true)
                if (actionDownIndex >= 0) {
                    delegate.onPressEnd(this, committed = false)
                    releaseClick(actionDownIndex)
                    ripple.jumpToCurrentState()
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (isHolding) {
                    val pointer = event.findPointerIndex(activePointer)
                    if (pointer >= 0) delegate.onHoldMove(this, event.getX(pointer), event.getY(pointer))
                } else if (actionDownIndex >= 0) {
                    val pointer = if (typing) event.findPointerIndex(activePointer) else 0
                    if (pointer < 0) return true
                    val x = event.getX(pointer)
                    val y = event.getY(pointer)
                    if (typing) return slide(x, y)
                    if (!isInCell(actionDownIndex, x, y)) {
                        delegate.onPressEnd(this, committed = false)
                        releaseClick(actionDownIndex)
                        return false
                    }
                    ripple.setHotspot(x, y)
                }
            }
        }
        return true
    }

    private fun isInCell(index: Int, x: Float, y: Float): Boolean =
        x >= width * index / count - touchSlop && x < width * (index + 1) / count + touchSlop &&
            y >= -touchSlop && y < height + touchSlop

    private fun slide(x: Float, y: Float): Boolean {
        val index = actionDownIndex
        if (y < -touchSlop || y >= height + touchSlop) {
            delegate.onPressEnd(this, committed = false)
            releaseClick(index)
            return false
        }
        if (isNearCell(index, x, y)) return true
        val next = indexAt(x).coerceIn(0, codePoints.size - 1)
        if (next == index) return true
        actionDownIndex = next
        restartTimers()
        invalidate()
        previewCell(next, owner = this)
        return true
    }

    private fun endHold(canceled: Boolean) {
        isHolding = false
        delegate.onHoldEnd(this, canceled)
    }

    private fun beginPress(index: Int, x: Float, y: Float) {
        flashIndex = -1
        if (typing) roll?.press(this)
        startRipple(index, x, y)
        isPressShown = false
        if (typing) {
            delegate.onPress(this)
            showPress()
            restartTimers()
        } else {
            postDelayed(pressRunnable, tapTimeout)
            postDelayed(longClickRunnable, longClickDuration)
        }
    }

    private fun restartTimers() {
        removeCallbacks(longClickRunnable)
        removeCallbacks(prefetchRunnable)
        postDelayed(longClickRunnable, longClickDuration)
        postDelayed(prefetchRunnable, KeyTiming.PEEK_PREFETCH)
    }

    override fun flush() {
        if (!isHolding && actionDownIndex >= 0) commit()
    }

    internal fun setMark(index: Int, ring: Boolean) {
        if (markIndex == index && isMarkRing == ring) return
        markIndex = index
        isMarkRing = ring
        invalidate()
    }

    internal fun clearMark() = setMark(-1, ring = false)

    internal fun isNearCell(index: Int, x: Float, y: Float): Boolean =
        x >= width * index / count - cellHysteresis && x < width * (index + 1) / count + cellHysteresis &&
            y >= -cellHysteresis && y < height + cellHysteresis

    internal fun previewCell(index: Int, owner: View) {
        if (index !in codePoints.indices) return
        delegate.onPreview(this, owner, labels[index]!!, isAbbreviation[index], charCoordsX[index], charSize, inkScales[index])
    }

    private fun commit() {
        val index = actionDownIndex
        if (!isPressShown) showPress()
        delegate.onPressEnd(this, committed = true)
        clickCell(index)
        releaseClick(index, fade = true)
    }

    internal fun indexAt(x: Float): Int = floor(x / width * count).toInt()

    internal val cellCount: Int
        get() = codePoints.size

    internal val hasHoldAction: Boolean
        get() = !typing

    internal fun codePointAt(index: Int): CodePoint = codePoints[index]

    internal fun sequenceAt(index: Int): String? = if (isSequence[index]) labels[index] else null

    internal fun indexOf(codePoint: CodePoint): Int = codePoints.storage.indexOf(codePoint.value)

    internal fun cellBounds(index: Int, out: Rect) {
        out.set(width * index / count, 0, width * (index + 1) / count, height)
    }

    internal fun clickCell(index: Int) {
        val codePoint = codePoints[index]
        val scale = inkScales[index]
        val centerX = inkPivotsX[index] + (charCoordsX[index] - inkPivotsX[index]) * scale
        val centerY = inkPivotsY[index] + (charPivotY - inkPivotsY[index]) * scale
        delegate.onClick(codePoint, this, centerX, centerY, charSize * scale)
    }

    internal fun longClickCell(index: Int) = delegate.onLongClick(codePoints[index])

    internal fun favoriteState(index: Int): FavoriteState = delegate.favoriteState(codePoints[index], this)

    internal fun toggleFavorite(index: Int): FavoriteToggle = delegate.onToggleFavorite(codePoints[index], this)

    fun focusCell(index: Int) {
        if (index in 0 until cellCount) accessibilityProvider().focus(index)
    }

    fun clearCellFocus() {
        accessibility?.clearFocus()
    }

    private fun accessibilityProvider(): CharRowAccessibility = accessibility ?: CharRowAccessibility(this).also { accessibility = it }

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = accessibilityProvider()

    override fun dispatchHoverEvent(event: MotionEvent): Boolean = accessibilityProvider().onHover(event) || super.dispatchHoverEvent(event)

    private fun releaseClick(index: Int, fade: Boolean = false) {
        if (actionDownIndex != index) return
        actionDownIndex = -1
        removeCallbacks(longClickRunnable)
        removeCallbacks(pressRunnable)
        removeCallbacks(prefetchRunnable)
        roll?.release(this)
        if (typing) releaseFill(index, fade) else ripple.state = EMPTY_STATE
    }

    private fun releaseFill(index: Int, fade: Boolean) {
        val fading = fillFade
        if (fade && KeyVariants.fillFades && fading != null) {
            fadeIndex = index
            fading.start()
        } else {
            invalidate()
        }
    }

    private fun clearFill() {
        fadeIndex = -1
        fillFade?.stop()
        invalidate()
    }

    private fun showPress() {
        isPressShown = true
        previewCell(actionDownIndex, owner = this)
    }

    private fun startRipple(index: Int, x: Float, y: Float) {
        if (typing) {
            removeCallbacks(longClickRunnable)
            removeCallbacks(prefetchRunnable)
            actionDownIndex = index
            invalidate()
            return
        }
        clearRipple()
        actionDownIndex = index
        val centerX = charCoordsX[index]
        ripple.setBounds(
            (centerX - rippleRadius).toInt(),
            (charPivotY - rippleRadius).toInt(),
            (centerX + rippleRadius).toInt(),
            (charPivotY + rippleRadius).toInt(),
        )
        ripple.setHotspot(x, y)
        ripple.state = PRESSED_STATE
    }

    private fun clearRipple() {
        if (typing) {
            clearFill()
        } else {
            ripple.state = EMPTY_STATE
            ripple.jumpToCurrentState()
        }
        actionDownIndex = -1
        removeCallbacks(longClickRunnable)
        removeCallbacks(pressRunnable)
        removeCallbacks(prefetchRunnable)
        roll?.release(this)
        invalidate()
    }

    override fun verifyDrawable(who: Drawable): Boolean {
        return who === ripple || super.verifyDrawable(who)
    }

    override fun jumpDrawablesToCurrentState() {
        super.jumpDrawablesToCurrentState()
        ripple.jumpToCurrentState()
    }

    override fun onDetachedFromWindow() {
        isHolding = false
        releaseSprites()
        clearRipple()
        removeCallbacks(clearHighlightRunnable)
        clearHighlight()
        flashIndex = -1
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val singleCharWidth = w / count
        val centerOffsetX = singleCharWidth / 2f
        repeat(count) { index ->
            charCoordsX[index] = singleCharWidth * index + centerOffsetX
        }
        updateBaselines(h)
        charPivotY = h / 2f
        rippleRadius = minOf(maxRippleRadius, minOf(singleCharWidth, h) / 2f - rippleInset)
        updateInkTransforms()
    }

    private fun updateBaselines(height: Int) {
        charCoordY = (height - charPaint.descent() - charPaint.ascent()) / 2
        abbreviationCoordY = (height - abbreviationPaint.descent() - abbreviationPaint.ascent()) / 2
    }

    override fun onMeasure(width: Int, height: Int) {
        val widthSize = MeasureSpec.getSize(width)
        val heightSpec = MeasureSpec.makeMeasureSpec(widthSize / count, MeasureSpec.EXACTLY)
        super.onMeasure(width, heightSpec)
    }

    @SuppressLint("MissingSuperCall")
    override fun draw(canvas: Canvas) {
        if (!typing) ripple.draw(canvas)
        val fadeAlpha = fillFade?.alpha ?: 0f
        val fillIndex = if (typing) actionDownIndex else -1
        if (fadeAlpha > 0f && fadeIndex in 0 until codePoints.size && fadeIndex != fillIndex) {
            fadePaint.alpha = (Color.alpha(fillColor) * fadeAlpha).toInt()
            canvas.drawCircle(charCoordsX[fadeIndex], charPivotY, rippleRadius, fadePaint)
        }
        for (index in 0 until codePoints.storage.size) {
            val charCoordX = charCoordsX[index]
            val isMarked = index == markIndex
            if (charRipples[index] || index == fillIndex || (isMarked && !isMarkRing)) {
                canvas.drawCircle(charCoordX, charPivotY, rippleRadius, ripplePaint)
            }
            if (isMarked && isMarkRing) {
                canvas.drawCircle(charCoordX, charPivotY, rippleRadius - ringPaint.strokeWidth / 2f, ringPaint)
            } else if (index == flashIndex) {
                drawFlash(canvas, charCoordX)
            }
            val scale = inkScales[index]
            val bitmap = sprites
            if (spriteTextSize > 0f && isSprite[index] && bitmap != null && drawSprite(canvas, index, bitmap)) continue
            if (scale > 1f) {
                val save = canvas.save()
                canvas.scale(scale, scale, inkPivotsX[index], inkPivotsY[index])
                drawChar(canvas, index, charCoordX, charCoordY)
                canvas.restoreToCount(save)
            } else {
                drawChar(canvas, index, charCoordX, charCoordY)
            }
        }
    }

    private fun loadInk() {
        for (index in 0 until codePoints.size) {
            if (isAbbreviation[index] || isSequence[index]) {
                inkBoxes.fill(0f, index * 4, index * 4 + 4)
            } else {
                GlyphInk.load(codePoints[index], inkBoxes, index * 4)
            }
        }
    }

    private fun updateInkTransforms() {
        inkScales.fill(1f)
        if (!enlargeSmallChars || width == 0) return
        val cellWidth = width.toFloat() / count
        val halfCell = cellWidth / 2f
        for (index in 0 until codePoints.size) {
            val offset = index * 4
            val inkWidth = inkBoxes[offset + 2] - inkBoxes[offset]
            val inkHeight = inkBoxes[offset + 3] - inkBoxes[offset + 1]
            val extent = maxOf(inkWidth, inkHeight)
            if (extent <= 0f || extent >= SMALL_EXTENT) continue
            val scale = minOf(MAX_BOOST, SMALL_EXTENT / extent, cellWidth / (inkWidth * charSize), height / (inkHeight * charSize))
            if (scale <= 1f) continue
            val centerX = charCoordsX[index]
            inkScales[index] = scale
            inkPivotsX[index] = inkPivot(
                centerX + inkBoxes[offset] * charSize,
                centerX + inkBoxes[offset + 2] * charSize,
                centerX - halfCell,
                centerX + halfCell,
            )
            inkPivotsY[index] = inkPivot(
                charCoordY + inkBoxes[offset + 1] * charSize,
                charCoordY + inkBoxes[offset + 3] * charSize,
                0f,
                height.toFloat(),
            )
        }
    }

    private fun inkPivot(start: Float, end: Float, areaStart: Float, areaEnd: Float): Float {
        val before = maxOf(0f, start - areaStart)
        val after = maxOf(0f, areaEnd - end)
        val space = before + after
        return if (space > 0f) start + (end - start) * before / space else (start + end) / 2f
    }

    private fun drawChar(canvas: Canvas, index: Int, charCoordX: Float, charCoordY: Float) {
        if (isAbbreviation[index]) {
            canvas.drawText(labels[index]!!, charCoordX, abbreviationCoordY, abbreviationPaint)
        } else {
            canvas.drawText(labels[index]!!, charCoordX, charCoordY, charPaint)
        }
    }

    override fun hasOverlappingRendering() = false

    interface Delegate {
        fun onClick(codePoint: CodePoint, source: View, centerX: Float, centerY: Float, glyphSize: Float)
        fun onLongClick(codePoint: CodePoint)
        fun onPress(source: View) = Unit
        fun onPreview(source: View, owner: View, label: String, isAbbreviation: Boolean, centerX: Float, charSize: Float, inkScale: Float) = Unit
        fun onPressEnd(source: View, committed: Boolean) = Unit
        fun canPress(source: View): Boolean = true
        fun onPrefetch(codePoint: CodePoint) = Unit
        fun onHoldStart(source: CharRow, index: Int) = Unit
        fun onHoldMove(source: CharRow, x: Float, y: Float) = Unit
        fun onHoldEnd(source: CharRow, canceled: Boolean) = Unit
        fun favoriteState(codePoint: CodePoint, source: View): FavoriteState = FavoriteState.NONE
        fun onToggleFavorite(codePoint: CodePoint, source: View): FavoriteToggle = FavoriteToggle.NONE
    }

    enum class FavoriteState { NONE, OFF, ON, ON_QUIET }

    enum class FavoriteToggle { NONE, ADDED, REMOVED, FULL }

    private companion object {
        val PRESSED_STATE = intArrayOf(android.R.attr.state_enabled, android.R.attr.state_pressed)
        val EMPTY_STATE = intArrayOf()
        const val SMALL_EXTENT = 0.6f
        const val MAX_BOOST = 2f
        const val PREVIEW_SCALE = 0.5f
        const val FILL_FADE = 80L
        const val CELL_HYSTERESIS = 4f
        const val RING_WIDTH = 1.5f
        const val FLASH_DURATION = 600L
        const val PREVIEW_TINT = 0x66FF3B30
        const val STRETCHED_TINT = 0x66007AFF
    }
}

fun interface CellText {
    fun textOf(cell: Int): String?
}

fun FavoriteRepository.toggle(text: String): CharRow.FavoriteToggle = when {
    indexOf(text) >= 0 -> if (remove(text) >= 0) CharRow.FavoriteToggle.REMOVED else CharRow.FavoriteToggle.NONE
    add(text) == FavoriteList.FULL -> CharRow.FavoriteToggle.FULL
    else -> CharRow.FavoriteToggle.ADDED
}

fun FavoriteRepository.toggle(codePoint: CodePoint): CharRow.FavoriteToggle = when {
    contains(codePoint) -> if (remove(codePoint) >= 0) CharRow.FavoriteToggle.REMOVED else CharRow.FavoriteToggle.NONE
    add(codePoint) == FavoriteList.FULL -> CharRow.FavoriteToggle.FULL
    else -> CharRow.FavoriteToggle.ADDED
}
