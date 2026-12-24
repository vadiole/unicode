package vadiole.unicode.ui.table

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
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
import kotlin.math.sqrt
import vadiole.unicode.R
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.CodePointArray
import vadiole.unicode.data.config.FavoriteToggle
import vadiole.unicode.data.font.CharFace
import vadiole.unicode.data.font.CharFaces
import vadiole.unicode.ui.common.animatorsEnabled
import vadiole.unicode.ui.common.playHaptic
import vadiole.unicode.ui.common.showsLayoutBounds
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.rippleDrawable
import vadiole.unicode.ui.keyboard.KeyRoll
import vadiole.unicode.ui.keyboard.KeyTiming
import vadiole.unicode.ui.keyboard.KeyboardSurfaces
import vadiole.unicode.ui.keyboard.Rollable
import vadiole.unicode.ui.keyboard.SequenceCells

interface CharLabels {
    fun label(codePoint: Int): String
    fun isAbbreviation(codePoint: Int): Boolean
    val widestAbbreviationEm: Float
    val faces: CharFaces?
        get() = null
}

class CharRow(
    context: Context,
    private val defaultColumns: Int,
    delegate: Delegate?,
    private val typing: Boolean = false,
    private val longClickDuration: Long = ViewConfiguration.getLongPressTimeout().toLong(),
    private val roll: KeyRoll? = null,
    private val maxColumns: Int = defaultColumns,
    private val dividers: BlockDividers? = null,
) : View(context), Rollable {
    private val isInert = delegate == null
    private val delegate: Delegate = delegate ?: InertDelegate
    val chars = IntArray(maxColumns)
    private val blockEdges = if (dividers != null) BlockEdges() else null
    var cellCount = 0
        private set
    var columns = defaultColumns
        private set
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
            if (index !in 0 until cellCount) return
            if (typing) {
                parent?.requestDisallowInterceptTouchEvent(true)
                actionDownIndex = -1
                removeCallbacks(prefetchRunnable)
                roll?.release(this@CharRow)
                isHolding = true
                this@CharRow.delegate.onHoldStart(this@CharRow, index)
                return
            }
            playHaptic(HapticFeedbackConstants.LONG_PRESS)
            this@CharRow.delegate.onPressEnd(this@CharRow, committed = false)
            this@CharRow.delegate.onLongClick(CodePoint(chars[index]))
            releaseClick(index)
        }
    }
    private val prefetchRunnable = Runnable {
        val index = actionDownIndex
        if (index in 0 until cellCount) this.delegate.onPrefetch(CodePoint(chars[index]))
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
    private val clearHighlightRunnable = object : Runnable {
        override fun run() = clearHighlight()
    }
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var activePointer = MotionEvent.INVALID_POINTER_ID
    private var accessibility: CharRowAccessibility? = null
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val baseCharSize = 18f.dp(context)
    private val columnScale: Float
        get() = defaultColumns.toFloat() / columns
    val charSize: Float
        get() = baseCharSize * characterScale * columnScale
    val spriteSize: Float
        get() = baseCharSize * minOf(characterScale, MAX_SPRITE_SCALE) * columnScale
    private val glyphPaths = arrayOfNulls<Path>(maxColumns)
    private val hasGlyphPath = BooleanArray(maxColumns)
    private val drawsPaths: Boolean
        get() = characterScale > MAX_TEXT_SCALE
    private var abbreviationEm = 0f
    private val abbreviationSize: Float
        get() {
            val size = charSize * 0.5f * sqrt(maxOf(1f, columns / defaultColumns.toFloat()))
            if (abbreviationEm <= 0f || width == 0) return size
            return minOf(size, ABBREVIATION_FILL * width / columns / abbreviationEm)
        }
    var characterScale = 1f
        set(value) {
            if (field == value) return
            val drewPaths = drawsPaths
            field = value
            updateTextSizes()
            if (!drewPaths) loadGlyphPaths() else if (!drawsPaths) EmojiAtlas.clear()
            updateInkTransforms()
            if (!hasEmojiCandidates) releaseSprites() else if (!isInert) restoreSprites()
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
    private val inkBoxes = FloatArray(maxColumns * 4)
    private val inkScales = FloatArray(maxColumns) { 1f }
    private val inkPivotsX = FloatArray(maxColumns)
    private val inkPivotsY = FloatArray(maxColumns)
    private val spritePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val atlasPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val atlasTextSize = ATLAS_TEXT_SIZE.dp(context)
    private var drewAtlas = false
    private var atlasFadeStart = 0L
    private val spriteSource = Rect()
    private val spriteTarget = RectF()
    private val isSprite = BooleanArray(maxColumns)
    private val labels = arrayOfNulls<String>(maxColumns)
    private val isAbbreviation = BooleanArray(maxColumns)
    private val isSequence = BooleanArray(maxColumns)
    private val spriteInk = IntArray(maxColumns * 4)
    private val sharpenChars = arrayOfNulls<String>(maxColumns)
    private val faces = Array(maxColumns) { CharFace.System }
    private val sharpenFaces = Array(maxColumns) { CharFace.System }
    private var hasFaces = false
    private val spriteMinSize = SPRITE_MIN_SIZE.dp(context)
    private var hasEmojiChars = false
    private val hasEmojiCandidates: Boolean
        get() = hasEmojiChars && charSize >= spriteMinSize
    private var spriteGeneration = 0
    private var sprites: Bitmap? = null
    private var spritesBorrowed = false
    val ownsSprites: Boolean
        get() = sprites != null && !spritesBorrowed
    var spriteTextSize = 0f
        private set
    var isSpritePreview = false
        private set
    var spritesDeferred = false
        private set
    private val previewTintPaint = Paint().apply { color = PREVIEW_TINT }
    private val stretchedTintPaint = Paint().apply { color = STRETCHED_TINT }
    var keepsSpritesDetached = false
    val hasEmojiSprites: Boolean
        get() = spriteTextSize > 0f || spritesDeferred
    private val charCoordsX: FloatArray = FloatArray(maxColumns)
    private var charCoordY: Float = 0f
    private var abbreviationCoordY: Float = 0f
    private var charPivotY: Float = 0f
    private val maxRippleRadius = 25f.dp(context)
    private val rippleInset = 1.5f.dp(context)
    private var rippleRadius: Float = maxRippleRadius
    private var actionDownIndex = -1
    private var highlightIndex = -1
    private val ripple = if (isInert) {
        null
    } else {
        context.rippleDrawable(mask = ShapeDrawable(OvalShape())).apply { callback = this@CharRow }
    }

    init {
        charPaint.color = context.getColor(R.color.windowTextPrimary)
        abbreviationPaint.color = context.getColor(R.color.characterAbbreviation)
        ripplePaint.color = context.getColor(R.color.ripple)
        charPaint.textSize = charSize
        abbreviationPaint.textSize = abbreviationSize
        isClickable = !isInert
        isFocusable = !isInert
        if (isInert) importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    fun setColumns(value: Int) {
        if (value == columns) return
        columns = value
        charPaint.textSize = charSize
        abbreviationPaint.textSize = abbreviationSize
        forceLayout()
        if (width > 0 && height == width / value) updateGeometry(width, height)
    }

    fun bind(codePoints: CodePointArray, abbreviations: Map<CodePoint, String>, sequences: CellText? = null, faces: CharFaces? = null) {
        val count = codePoints.size
        codePoints.storage.copyInto(chars, 0, 0, count)
        for (index in 0 until count) {
            val codePoint = CodePoint(chars[index])
            val sequence = sequences?.textOf(codePoint.value)
            val abbreviation = if (sequence == null) abbreviations[codePoint] else null
            isSequence[index] = sequence != null
            isAbbreviation[index] = abbreviation != null
            labels[index] = sequence ?: abbreviation ?: codePoint.char
        }
        if (abbreviationEm != 0f) {
            abbreviationEm = 0f
            updateTextSizes()
        }
        onBound(count, faces, null, null, deferSprites = false)
    }

    fun bind(size: Int, source: CharLabels, borrowFrom: CharRow? = null, adoptFrom: CharRow? = null, deferSprites: Boolean = false) {
        if (abbreviationEm != source.widestAbbreviationEm) {
            abbreviationEm = source.widestAbbreviationEm
            updateTextSizes()
        }
        for (index in 0 until size) {
            val codePoint = chars[index]
            isSequence[index] = SequenceCells.isSequence(codePoint)
            isAbbreviation[index] = source.isAbbreviation(codePoint)
            labels[index] = source.label(codePoint)
        }
        onBound(size, source.faces, borrowFrom, adoptFrom, deferSprites)
    }

    private fun onBound(size: Int, charFaces: CharFaces?, borrowFrom: CharRow?, adoptFrom: CharRow?, deferSprites: Boolean) {
        cellCount = size
        resolveFaces(charFaces)
        loadGlyphPaths()
        if (enlargeSmallChars) loadInk()
        updateInkTransforms()
        hasEmojiChars = false
        for (index in 0 until size) {
            if (EmojiGlyphs.isCandidate(chars[index])) {
                hasEmojiChars = true
                break
            }
        }
        spritesDeferred = false
        when {
            !hasEmojiCandidates -> releaseSprites()
            adoptFrom != null && adoptFrom.ownsSprites && hasSameChars(adoptFrom) -> takeSprites(adoptFrom)
            borrowFrom != null && borrowFrom.hasEmojiSprites && hasSameChars(borrowFrom) && borrowSprites(borrowFrom) -> Unit
            deferSprites -> {
                releaseSprites()
                spritesDeferred = true
            }
            else -> prepareSprites()
        }
        if (!isInert) {
            removeCallbacks(clearHighlightRunnable)
            clearHighlight()
            markIndex = -1
            flashIndex = -1
            clearRipple()
        }
        invalidate()
        accessibility?.onContentChanged()
    }

    private fun resolveFaces(charFaces: CharFaces?) {
        if (charFaces == null) {
            if (hasFaces) faces.fill(CharFace.System)
            hasFaces = false
            return
        }
        hasFaces = true
        for (index in 0 until cellCount) {
            faces[index] = when {
                isAbbreviation[index] -> CharFace.System
                isSequence[index] -> charFaces.faceFor(labels[index]!!)
                else -> charFaces.faceFor(chars[index])
            }
        }
    }

    fun bindDividers(source: BlockEdgeSource, position: Int) {
        val edges = blockEdges ?: return
        val wasEmpty = edges.isEmpty
        if (dividers?.isEnabled == true) source.findBlockEdges(position, columns, edges) else edges.clear()
        if (wasEmpty && edges.isEmpty) return
        invalidate()
        accessibility?.onContentChanged()
    }

    internal fun startedBlockName(index: Int): String? =
        blockEdges?.let { if (it.isStart(index)) it.titles.names[it.titles.lastStartedAt(chars[index])] else null }

    internal val isStartedBlockLocalized: Boolean
        get() = blockEdges?.titles?.isLocalized == true

    private fun isColorCandidate(index: Int) = !isAbbreviation[index] && !isSequence[index] &&
        faces[index] !== CharFace.Missing && EmojiGlyphs.mayBeColored(faces[index], chars[index])

    fun colorCandidates(): Int {
        if (!hasEmojiChars) return 0
        var count = 0
        for (index in 0 until cellCount) if (isColorCandidate(index)) count++
        return count
    }

    fun isBorrowStale(source: CharRow) = source.spriteTextSize > 0f && source.sprites !== sprites && hasSameChars(source)

    private fun hasSameChars(other: CharRow): Boolean {
        if (other.columns != columns || other.cellCount != cellCount) return false
        for (index in 0 until cellCount) if (other.chars[index] != chars[index] || other.faces[index] !== faces[index]) return false
        return true
    }

    private fun borrowSprites(source: CharRow): Boolean {
        val strip = source.sprites ?: return false
        if (!EmojiGlyphs.pin(strip)) return false
        dropSprites()
        copySpriteState(source)
        sprites = strip
        spritesBorrowed = true
        spriteGeneration++
        return true
    }

    private fun takeSprites(source: CharRow) {
        dropSprites()
        copySpriteState(source)
        sprites = source.sprites
        spritesBorrowed = false
        spriteGeneration++
        source.sprites = null
        source.spriteTextSize = 0f
        source.spriteGeneration++
    }

    private fun copySpriteState(source: CharRow) {
        source.spriteInk.copyInto(spriteInk, 0, 0, cellCount * 4)
        source.isSprite.copyInto(isSprite, 0, 0, cellCount)
        spriteTextSize = source.spriteTextSize
        isSpritePreview = source.isSpritePreview
        for (index in 0 until cellCount) {
            if (isSprite[index]) source.inkBoxes.copyInto(inkBoxes, index * 4, index * 4, index * 4 + 4)
        }
    }

    private fun dropSprites() {
        val strip = sprites ?: return
        if (!spritesBorrowed) EmojiGlyphs.releaseStrip(strip, isSpritePreview)
        sprites = null
        spritesBorrowed = false
    }

    fun sharpenEmoji(textSize: Float, sharpener: EmojiSharpener, onDone: Runnable) {
        val generation = spriteGeneration
        val deferred = spritesDeferred
        var hasChars = false
        sharpenChars.fill(null)
        for (index in 0 until cellCount) {
            val wanted = if (deferred) isColorCandidate(index) else isSprite[index]
            if (!wanted) continue
            sharpenChars[index] = labels[index]
            sharpenFaces[index] = faces[index]
            hasChars = true
        }
        if (!hasChars) {
            spritesDeferred = false
            invalidate()
            onDone.run()
            return
        }
        sharpener.render(sharpenChars, sharpenFaces, columns, textSize) { strip, ink, colored ->
            if (generation == spriteGeneration) {
                if (!deferred || resolveSprites(ink, colored)) {
                    dropSprites()
                    sprites = strip
                    ink.copyInto(spriteInk)
                    spriteTextSize = textSize
                    isSpritePreview = false
                    if (deferred && drewAtlas) atlasFadeStart = SystemClock.uptimeMillis()
                }
                drewAtlas = false
                spritesDeferred = false
                invalidate()
            }
            onDone.run()
        }
    }

    private fun resolveSprites(ink: IntArray, colored: BooleanArray): Boolean {
        var any = false
        for (index in 0 until cellCount) {
            val offset = index * 4
            val drawn = ink[offset + 2] > ink[offset] && ink[offset + 3] > ink[offset + 1]
            isSprite[index] = drawn && EmojiGlyphs.resolveColored(faces[index], chars[index], colored[index])
            if (!isSprite[index]) continue
            GlyphInk.load(faces[index], CodePoint(chars[index]), inkBoxes, offset)
            any = true
        }
        return any
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        restoreSprites()
    }

    fun releaseSprites() {
        spriteGeneration++
        drewAtlas = false
        atlasFadeStart = 0L
        spriteTextSize = 0f
        spritesDeferred = false
        dropSprites()
    }

    fun recycle() {
        releaseSprites()
        hasEmojiChars = false
        cellCount = 0
        blockEdges?.clear()
    }

    fun restoreSprites() {
        if (hasEmojiCandidates && spriteTextSize == 0f) {
            prepareSprites()
            invalidate()
        }
    }

    private fun prepareSprites() {
        if (colorCandidates() == 0) {
            releaseSprites()
            return
        }
        if (drawsPaths) {
            for (index in 0 until cellCount) if (isColorCandidate(index)) EmojiAtlas.of(faces[index], atlasTextSize)
        }
        if (EmojiGlyphs.budget.isSpent) {
            releaseSprites()
            spritesDeferred = true
        } else {
            val startedAt = System.nanoTime()
            loadSprites(spriteSize * PREVIEW_SCALE)
            EmojiGlyphs.budget.spend(startedAt)
        }
    }

    private fun loadSprites(textSize: Float) {
        spriteGeneration++
        spriteTextSize = 0f
        spritesDeferred = false
        var strip: Bitmap? = null
        for (index in 0 until cellCount) {
            isSprite[index] = false
            if (!isColorCandidate(index)) continue
            val codePoint = chars[index]
            val target = strip ?: obtainSprites(EmojiGlyphs.cellSize(textSize)).also {
                EmojiGlyphs.painter.begin(it, textSize)
                strip = it
            }
            if (EmojiGlyphs.draw(target, faces[index], codePoint, labels[index]!!, index, spriteInk)) {
                GlyphInk.load(faces[index], CodePoint(codePoint), inkBoxes, index * 4)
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
        val width = cell * columns
        if (current != null && !spritesBorrowed && current.height == cell && current.width == width) return current
        dropSprites()
        return EmojiGlyphs.obtainStrip(width, cell).also { sprites = it }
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
                spriteTextSize != spriteSize -> canvas.drawRect(spriteTarget, stretchedTintPaint)
            }
        }
        return true
    }

    fun highlightChar(index: Int) {
        if (index !in 0 until cellCount) return
        clearHighlight()
        highlightIndex = index
        invalidate()
        handler.postDelayed(clearHighlightRunnable, 2000)
    }

    fun flashRing(index: Int) {
        if (index !in 0 until cellCount) return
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
            invalidate()
            highlightIndex = -1
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isInert) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val index = indexAt(event.x)
                if (index !in 0 until cellCount) return false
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
                if (index in 0 until cellCount) {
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
                    ripple?.jumpToCurrentState()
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
                    ripple?.setHotspot(x, y)
                }
            }
        }
        return true
    }

    private fun isInCell(index: Int, x: Float, y: Float): Boolean =
        x >= width * index / columns - touchSlop && x < width * (index + 1) / columns + touchSlop &&
            y >= -touchSlop && y < height + touchSlop

    private fun slide(x: Float, y: Float): Boolean {
        val index = actionDownIndex
        if (y < -touchSlop || y >= height + touchSlop) {
            delegate.onPressEnd(this, committed = false)
            releaseClick(index)
            return false
        }
        if (isNearCell(index, x, y)) return true
        val next = indexAt(x).coerceIn(0, cellCount - 1)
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
        if (typing) {
            roll?.press(this)
            actionDownIndex = index
            invalidate()
            delegate.onPress(this)
            previewCell(index, owner = this)
            restartTimers()
        } else {
            startRipple(index, x, y)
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

    fun cancelPress() {
        if (isHolding) endHold(canceled = true)
        if (actionDownIndex < 0) return
        delegate.onPressEnd(this, committed = false)
        clearRipple()
    }

    internal fun setMark(index: Int, ring: Boolean) {
        if (markIndex == index && isMarkRing == ring) return
        markIndex = index
        isMarkRing = ring
        invalidate()
    }

    internal fun clearMark() = setMark(-1, ring = false)

    internal fun isNearCell(index: Int, x: Float, y: Float): Boolean =
        x >= width * index / columns - cellHysteresis && x < width * (index + 1) / columns + cellHysteresis &&
            y >= -cellHysteresis && y < height + cellHysteresis

    internal fun previewCell(index: Int, owner: View) {
        if (index !in 0 until cellCount) return
        delegate.onPreview(this, owner, labels[index]!!, isAbbreviation[index], charCoordsX[index], charSize, inkScales[index])
    }

    private fun commit() {
        val index = actionDownIndex
        delegate.onPressEnd(this, committed = true)
        clickCell(index)
        releaseClick(index)
    }

    internal fun indexAt(x: Float): Int = floor(x / width * columns).toInt()

    internal val hasHoldAction: Boolean
        get() = !typing

    internal fun codePointAt(index: Int): CodePoint = CodePoint(chars[index])

    internal fun sequenceAt(index: Int): String? = if (isSequence[index]) labels[index] else null

    internal fun indexOf(codePoint: CodePoint): Int {
        for (index in 0 until cellCount) if (chars[index] == codePoint.value) return index
        return -1
    }

    internal fun cellBounds(index: Int, out: Rect) {
        out.set(width * index / columns, 0, width * (index + 1) / columns, height)
    }

    internal fun clickCell(index: Int) {
        val scale = inkScales[index]
        val centerX = inkPivotsX[index] + (charCoordsX[index] - inkPivotsX[index]) * scale
        val centerY = inkPivotsY[index] + (charPivotY - inkPivotsY[index]) * scale
        delegate.onClick(codePointAt(index), this, centerX, centerY, charSize * scale)
    }

    internal fun longClickCell(index: Int) = delegate.onLongClick(codePointAt(index))

    internal fun favoriteState(index: Int): FavoriteState = delegate.favoriteState(codePointAt(index), this)

    internal fun toggleFavorite(index: Int): FavoriteToggle = delegate.onToggleFavorite(codePointAt(index), this)

    fun focusCell(index: Int) {
        if (index in 0 until cellCount) accessibilityProvider().focus(index)
    }

    fun clearCellFocus() {
        accessibility?.clearFocus()
    }

    private fun accessibilityProvider(): CharRowAccessibility = accessibility ?: CharRowAccessibility(this).also { accessibility = it }

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider? =
        if (isInert) super.getAccessibilityNodeProvider() else accessibilityProvider()

    override fun dispatchHoverEvent(event: MotionEvent): Boolean =
        !isInert && accessibilityProvider().onHover(event) || super.dispatchHoverEvent(event)

    private fun releaseClick(index: Int) {
        if (actionDownIndex != index) return
        actionDownIndex = -1
        removeCallbacks(longClickRunnable)
        removeCallbacks(prefetchRunnable)
        roll?.release(this)
        if (typing) invalidate() else ripple?.state = EMPTY_STATE
    }

    private fun startRipple(index: Int, x: Float, y: Float) {
        val ripple = ripple ?: return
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
        if (!typing) {
            ripple?.state = EMPTY_STATE
            ripple?.jumpToCurrentState()
        }
        actionDownIndex = -1
        removeCallbacks(longClickRunnable)
        removeCallbacks(prefetchRunnable)
        roll?.release(this)
        invalidate()
    }

    override fun verifyDrawable(who: Drawable): Boolean {
        return who === ripple || super.verifyDrawable(who)
    }

    override fun jumpDrawablesToCurrentState() {
        super.jumpDrawablesToCurrentState()
        ripple?.jumpToCurrentState()
    }

    override fun onDetachedFromWindow() {
        isHolding = false
        EmojiAtlas.forget(this)
        if (!keepsSpritesDetached) releaseSprites()
        clearRipple()
        removeCallbacks(clearHighlightRunnable)
        clearHighlight()
        flashIndex = -1
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = updateGeometry(w, h)

    private fun updateGeometry(w: Int, h: Int) {
        abbreviationPaint.textSize = abbreviationSize
        val cell = w.toFloat() / columns
        for (index in 0 until columns) {
            charCoordsX[index] = (index + 0.5f) * cell
        }
        updateBaselines(h)
        charPivotY = h / 2f
        rippleRadius = minOf(maxRippleRadius * columnScale, minOf(cell, h.toFloat()) / 2f - rippleInset)
        updateInkTransforms()
    }

    private fun updateTextSizes() {
        charPaint.textSize = charSize
        abbreviationPaint.textSize = abbreviationSize
        updateBaselines(height)
    }

    private fun updateBaselines(height: Int) {
        charPaint.typeface = null
        charCoordY = (height - charPaint.descent() - charPaint.ascent()) / 2
        abbreviationCoordY = (height - abbreviationPaint.descent() - abbreviationPaint.ascent()) / 2
    }

    override fun onMeasure(width: Int, height: Int) {
        val widthSize = MeasureSpec.getSize(width)
        val heightSpec = MeasureSpec.makeMeasureSpec(widthSize / columns, MeasureSpec.EXACTLY)
        super.onMeasure(width, heightSpec)
    }

    @SuppressLint("MissingSuperCall")
    override fun draw(canvas: Canvas) {
        if (!typing) ripple?.draw(canvas) else ripplePaint.color = KeyboardSurfaces.keyPress
        if (blockEdges != null) dividers?.draw(canvas, blockEdges, chars, width, height, columns)
        val fillIndex = if (typing) actionDownIndex else -1
        val atlasFade = atlasFade()
        for (index in 0 until cellCount) {
            val charCoordX = charCoordsX[index]
            val isMarked = index == markIndex
            if (index == highlightIndex || index == fillIndex || (isMarked && !isMarkRing)) {
                canvas.drawCircle(charCoordX, charPivotY, rippleRadius, ripplePaint)
            }
            if (isMarked && isMarkRing) {
                canvas.drawCircle(charCoordX, charPivotY, rippleRadius - ringPaint.strokeWidth / 2f, ringPaint)
            } else if (index == flashIndex) {
                drawFlash(canvas, charCoordX)
            }
            val scale = inkScales[index]
            val bitmap = sprites
            if (spriteTextSize > 0f && isSprite[index] && bitmap != null && drawSprite(canvas, index, bitmap)) {
                if (atlasFade > 0) drawAtlas(canvas, index, charCoordX, atlasFade)
                continue
            }
            if (scale > 1f) {
                val save = canvas.save()
                canvas.scale(scale, scale, inkPivotsX[index], inkPivotsY[index])
                drawChar(canvas, index, charCoordX, charCoordY)
                canvas.restoreToCount(save)
            } else {
                drawChar(canvas, index, charCoordX, charCoordY)
            }
        }
        if (atlasFade > 0) postInvalidateOnAnimation()
    }

    private fun atlasFade(): Int {
        if (atlasFadeStart == 0L) return 0
        val elapsed = SystemClock.uptimeMillis() - atlasFadeStart
        if (elapsed >= ATLAS_FADE_DURATION) {
            atlasFadeStart = 0L
            return 0
        }
        return (255 * (ATLAS_FADE_DURATION - elapsed) / ATLAS_FADE_DURATION).toInt().coerceAtLeast(1)
    }

    private fun drawAtlas(canvas: Canvas, index: Int, charCoordX: Float, alpha: Int): Boolean {
        val atlas = EmojiAtlas.of(faces[index], atlasTextSize)
        if (atlas == null) {
            EmojiAtlas.redrawWhenReady(this, faces[index])
            return false
        }
        atlasPaint.alpha = alpha
        return atlas.draw(canvas, chars[index], charCoordX, charCoordY, charSize, atlasPaint)
    }

    private fun hasInk(index: Int) = !isAbbreviation[index] && !isSequence[index] && faces[index] !== CharFace.Missing

    private fun loadInk() {
        var isMissing = false
        for (index in 0 until cellCount) {
            if (hasInk(index)) {
                if (GlyphInk.loadInBudget(faces[index], codePointAt(index), inkBoxes, index * 4)) continue
                isMissing = true
            }
            inkBoxes.fill(0f, index * 4, index * 4 + 4)
        }
        if (isMissing) GlyphInk.measureLater(this)
    }

    fun copyMissingInk(out: IntArray, outFaces: Array<CharFace?>, from: Int): Int {
        if (!enlargeSmallChars) return 0
        var count = 0
        for (index in 0 until cellCount) {
            if (!hasInk(index) || GlyphInk.isMeasured(faces[index], codePointAt(index))) continue
            out[from + count] = chars[index]
            outFaces[from + count++] = faces[index]
        }
        return count
    }

    fun reloadInk() {
        if (!enlargeSmallChars) return
        loadInk()
        updateInkTransforms()
        invalidate()
    }

    private fun updateInkTransforms() {
        inkScales.fill(1f)
        if (!enlargeSmallChars || width == 0) return
        val cellWidth = width.toFloat() / columns
        val halfCell = cellWidth / 2f
        for (index in 0 until cellCount) {
            val offset = index * 4
            val inkWidth = inkBoxes[offset + 2] - inkBoxes[offset]
            val inkHeight = inkBoxes[offset + 3] - inkBoxes[offset + 1]
            val extent = maxOf(inkWidth, inkHeight)
            if (extent <= 0f || extent >= SMALL_EXTENT) continue
            val scale = minOf(minOf(MAX_BOOST, SMALL_EXTENT / extent), minOf(cellWidth / (inkWidth * charSize), height / (inkHeight * charSize)))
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

    private fun loadGlyphPaths() {
        if (!drawsPaths) return
        charPaint.textSize = PATH_SIZE
        for (index in 0 until cellCount) {
            hasGlyphPath[index] = !isAbbreviation[index] && !isSequence[index] && !EmojiGlyphs.isCandidate(chars[index]) && loadGlyphPath(index)
        }
        charPaint.textSize = charSize
        charPaint.typeface = null
    }

    private fun loadGlyphPath(index: Int): Boolean {
        val path = glyphPaths[index] ?: Path().also { glyphPaths[index] = it }
        val face = faces[index]
        val label = face.textOf(labels[index]!!)
        if (charPaint.typeface !== face.typeface) charPaint.typeface = face.typeface
        path.rewind()
        charPaint.getTextPath(label, 0, label.length, 0f, 0f, path)
        return !path.isEmpty
    }

    private fun drawChar(canvas: Canvas, index: Int, charCoordX: Float, charCoordY: Float) {
        if (isAbbreviation[index]) {
            canvas.drawText(labels[index]!!, charCoordX, abbreviationCoordY, abbreviationPaint)
        } else if (drawsPaths && hasGlyphPath[index]) {
            val scale = charSize / PATH_SIZE
            val save = canvas.save()
            canvas.translate(charCoordX, charCoordY)
            canvas.scale(scale, scale)
            canvas.drawPath(glyphPaths[index]!!, charPaint)
            canvas.restoreToCount(save)
        } else if (drawsPaths && spritesDeferred && isColorCandidate(index)) {
            if (drawAtlas(canvas, index, charCoordX, 255)) {
                drewAtlas = true
                return
            }
            val face = faces[index]
            if (charPaint.typeface !== face.typeface) charPaint.typeface = face.typeface
            charPaint.textSize = spriteSize
            canvas.drawText(labels[index]!!, charCoordX, charPivotY + (charCoordY - charPivotY) * spriteSize / charSize, charPaint)
            charPaint.textSize = charSize
        } else {
            val face = faces[index]
            if (charPaint.typeface !== face.typeface) charPaint.typeface = face.typeface
            canvas.drawText(face.textOf(labels[index]!!), charCoordX, charCoordY, charPaint)
        }
    }

    override fun hasOverlappingRendering() = false

    interface Delegate {
        fun onClick(codePoint: CodePoint, source: View, centerX: Float, centerY: Float, glyphSize: Float)
        fun onLongClick(codePoint: CodePoint) = Unit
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

    private object InertDelegate : Delegate {
        override fun onClick(codePoint: CodePoint, source: View, centerX: Float, centerY: Float, glyphSize: Float) = Unit
    }

    private companion object {
        val PRESSED_STATE = intArrayOf(android.R.attr.state_enabled, android.R.attr.state_pressed)
        val EMPTY_STATE = intArrayOf()
        const val SMALL_EXTENT = 0.6f
        const val MAX_BOOST = 2f
        const val PREVIEW_SCALE = 0.5f
        const val ATLAS_TEXT_SIZE = 9f
        const val ATLAS_FADE_DURATION = 120L
        const val MAX_SPRITE_SCALE = 2f
        const val MAX_TEXT_SCALE = 2f
        const val PATH_SIZE = 128f
        const val SPRITE_MIN_SIZE = 12f
        const val ABBREVIATION_FILL = 0.9f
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
