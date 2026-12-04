package vadiole.unicode.ui.table

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.OvalShape
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.floor
import kotlin.math.sqrt
import vadiole.unicode.R
import vadiole.unicode.data.CodePoint
import vadiole.unicode.ui.common.showsLayoutBounds
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.rippleDrawable

interface CharLabels {
    fun label(codePoint: Int): String
    fun isAbbreviation(codePoint: Int): Boolean
    val widestAbbreviationEm: Float
}

class CharRow(
    context: Context,
    private val maxColumns: Int,
    private val defaultColumns: Int,
    private val delegate: Delegate?,
) : View(context) {
    private val isInert = delegate == null
    val chars = IntArray(maxColumns)
    var size = 0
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
            if (index in 0 until size) {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                delegate?.onLongClick(CodePoint(chars[index]))
                releaseClick(index)
            }
        }
    }
    private val clearHighlightRunnable = object : Runnable {
        override fun run() = clearHighlight()
    }
    private val longClickDuration: Long = ViewConfiguration.getLongPressTimeout().toLong()
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val baseCharSize = 18f.dp(context)
    private val columnScale: Float
        get() = defaultColumns.toFloat() / columns
    val charSize: Float
        get() = baseCharSize * characterScale * columnScale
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
            field = value
            updateTextSizes()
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
    private val charRipples: BooleanArray = BooleanArray(maxColumns)
    private val spritePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val spriteSource = Rect()
    private val spriteTarget = RectF()
    private val isSprite = BooleanArray(maxColumns)
    private val labels = arrayOfNulls<String>(maxColumns)
    private val isAbbreviation = BooleanArray(maxColumns)
    private val spriteInk = IntArray(maxColumns * 4)
    private val sharpenChars = arrayOfNulls<String>(maxColumns)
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
    val hasEmojiSprites: Boolean
        get() = spriteTextSize > 0f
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
    }

    fun setColumns(value: Int) {
        if (value == columns) return
        columns = value
        charPaint.textSize = charSize
        abbreviationPaint.textSize = abbreviationSize
        forceLayout()
        if (width > 0 && height == width / value) updateGeometry(width, height)
    }

    fun bind(size: Int, source: CharLabels, borrowFrom: CharRow? = null, adoptFrom: CharRow? = null, deferSprites: Boolean = false) {
        this.size = size
        if (abbreviationEm != source.widestAbbreviationEm) {
            abbreviationEm = source.widestAbbreviationEm
            updateTextSizes()
        }
        for (index in 0 until size) {
            val codePoint = chars[index]
            isAbbreviation[index] = source.isAbbreviation(codePoint)
            labels[index] = source.label(codePoint)
        }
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
            else -> loadSprites(charSize * PREVIEW_SCALE)
        }
        if (!isInert) {
            removeCallbacks(clearHighlightRunnable)
            clearHighlight()
            charRipples.fill(false)
            clearRipple()
        }
        invalidate()
    }

    fun colorCandidates(): Int {
        if (!hasEmojiChars) return 0
        var count = 0
        for (index in 0 until size) if (!isAbbreviation[index] && EmojiGlyphs.mayBeColored(chars[index])) count++
        return count
    }

    fun isBorrowStale(source: CharRow) = source.hasEmojiSprites && source.sprites !== sprites && hasSameChars(source)

    private fun hasSameChars(other: CharRow): Boolean {
        if (other.columns != columns || other.size != size) return false
        for (index in 0 until size) if (other.chars[index] != chars[index]) return false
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
        source.spriteInk.copyInto(spriteInk, 0, 0, size * 4)
        source.isSprite.copyInto(isSprite, 0, 0, size)
        spriteTextSize = source.spriteTextSize
        isSpritePreview = source.isSpritePreview
        for (index in 0 until size) {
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
        for (index in 0 until size) {
            val wanted = if (deferred) !isAbbreviation[index] && EmojiGlyphs.mayBeColored(chars[index]) else isSprite[index]
            if (!wanted) continue
            sharpenChars[index] = labels[index]
            hasChars = true
        }
        if (!hasChars) {
            spritesDeferred = false
            onDone.run()
            return
        }
        sharpener.render(sharpenChars, columns, textSize) { strip, ink, colored ->
            if (generation == spriteGeneration) {
                if (!deferred || resolveSprites(ink, colored)) {
                    dropSprites()
                    sprites = strip
                    ink.copyInto(spriteInk)
                    spriteTextSize = textSize
                    isSpritePreview = false
                    invalidate()
                }
                spritesDeferred = false
            }
            onDone.run()
        }
    }

    private fun resolveSprites(ink: IntArray, colored: BooleanArray): Boolean {
        var any = false
        for (index in 0 until size) {
            val offset = index * 4
            val drawn = ink[offset + 2] > ink[offset] && ink[offset + 3] > ink[offset + 1]
            isSprite[index] = drawn && EmojiGlyphs.resolveColored(chars[index], colored[index])
            if (!isSprite[index]) continue
            GlyphInk.load(CodePoint(chars[index]), inkBoxes, offset)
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
        spriteTextSize = 0f
        dropSprites()
    }

    fun recycle() {
        releaseSprites()
        hasEmojiChars = false
        spritesDeferred = false
        size = 0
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
        for (index in 0 until size) {
            isSprite[index] = false
            val codePoint = chars[index]
            if (!EmojiGlyphs.mayBeColored(codePoint) || isAbbreviation[index]) continue
            val target = strip ?: obtainSprites(EmojiGlyphs.cellSize(textSize)).also {
                EmojiGlyphs.painter.begin(it, textSize)
                strip = it
            }
            if (EmojiGlyphs.draw(target, codePoint, labels[index]!!, index, spriteInk)) {
                GlyphInk.load(CodePoint(codePoint), inkBoxes, index * 4)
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
                spriteTextSize != size -> canvas.drawRect(spriteTarget, stretchedTintPaint)
            }
        }
        return true
    }

    fun highlightChar(index: Int) {
        clearHighlight()
        charRipples[index] = true
        highlightIndex = index
        handler.postDelayed(clearHighlightRunnable, 2000)
    }

    private fun clearHighlight() {
        if (highlightIndex != -1) {
            charRipples[highlightIndex] = false
            invalidate()
            highlightIndex = -1
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isInert) return false
        val index = floor(event.x / width * columns).toInt()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (index !in 0 until size) return false
                startRipple(index, event.x, event.y)
                postDelayed(longClickRunnable, longClickDuration)
            }

            MotionEvent.ACTION_UP -> {
                if (actionDownIndex >= 0) {
                    if (actionDownIndex == index && index < size) {
                        val scale = inkScales[index]
                        val centerX = inkPivotsX[index] + (charCoordsX[index] - inkPivotsX[index]) * scale
                        val centerY = inkPivotsY[index] + (charPivotY - inkPivotsY[index]) * scale
                        delegate?.onClick(CodePoint(chars[index]), this, centerX, centerY, charSize * scale)
                    }
                    releaseClick(actionDownIndex)
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                if (actionDownIndex >= 0) {
                    releaseClick(actionDownIndex)
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (actionDownIndex >= 0) {
                    if (actionDownIndex != index) {
                        releaseClick(actionDownIndex)
                        return false
                    }
                    ripple?.setHotspot(event.x, event.y)
                }
            }
        }
        return true
    }

    private fun releaseClick(index: Int) {
        if (actionDownIndex != index) return
        actionDownIndex = -1
        removeCallbacks(longClickRunnable)
        ripple?.state = EMPTY_STATE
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

    fun cancelPress() {
        if (actionDownIndex >= 0) clearRipple()
    }

    private fun clearRipple() {
        val ripple = ripple ?: return
        ripple.state = EMPTY_STATE
        ripple.jumpToCurrentState()
        actionDownIndex = -1
        removeCallbacks(longClickRunnable)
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
        releaseSprites()
        clearRipple()
        removeCallbacks(clearHighlightRunnable)
        clearHighlight()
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
        ripple?.draw(canvas)
        for (index in 0 until size) {
            val charCoordX = charCoordsX[index]
            if (charRipples[index]) {
                canvas.drawCircle(charCoordX, charPivotY, rippleRadius, ripplePaint)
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
        for (index in 0 until size) {
            if (isAbbreviation[index]) {
                inkBoxes.fill(0f, index * 4, index * 4 + 4)
            } else {
                GlyphInk.load(CodePoint(chars[index]), inkBoxes, index * 4)
            }
        }
    }

    private fun updateInkTransforms() {
        inkScales.fill(1f)
        if (!enlargeSmallChars || width == 0) return
        val cellWidth = width.toFloat() / columns
        val halfCell = cellWidth / 2f
        for (index in 0 until size) {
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
    }

    private companion object {
        val PRESSED_STATE = intArrayOf(android.R.attr.state_enabled, android.R.attr.state_pressed)
        val EMPTY_STATE = intArrayOf()
        const val SMALL_EXTENT = 0.6f
        const val MAX_BOOST = 2f
        const val PREVIEW_SCALE = 0.5f
        const val SPRITE_MIN_SIZE = 12f
        const val ABBREVIATION_FILL = 0.9f
        const val PREVIEW_TINT = 0x66FF3B30
        const val STRETCHED_TINT = 0x66007AFF
    }
}