package vadiole.unicode.ui.table

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Region
import android.os.Build
import android.os.Looper
import android.os.MessageQueue
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import vadiole.unicode.R
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.exactly
import vadiole.unicode.ui.common.showsLayoutBounds

class ZoomOverlay(
    context: Context,
    private val ladder: ZoomLadder,
    private val controller: TableController,
    private val list: TableView,
    private val host: TableZoom.Host,
    private val dividers: BlockDividers,
) : ViewGroup(context), MessageQueue.IdleHandler {
    private val slots = Array(SLOTS) { ZoomGridLayer(context) }
    private var bandHeight = 0
    private var panMargin = 0f
    private var rowLeft = 0
    var rowWidth = 0
        private set
    private var viewportHeight = 0
    private var padTop = 0
    private var contentBottom = 0
    private var totalChars = 0
    private var anchorIndex = 0
    private var anchorV = 0f
    private var targetY = 0f
    private var shownIndex = -1
    private var sideIndex = -1
    private var sideLeft = 0
    private var sideRight = 0
    private var sideAlpha = 1f
    private var isSideFadingIn = false
    private var middleLeft = 0f
    private var middleRight = 0f
    private val coverPaint = Paint().apply { color = context.getColor(R.color.layer0) }
    private var lastVisible = -1
    private var lastPartner = -1
    private var isRendering = false
    private var isPrepareQueued = false
    private var isRowsRequested = false
    private var isIdleQueued = false
    private var alternate = false
    private var flip = false
    private var boundColors = 0
    private var rangeFirst = 0
    private var rangeLast = -1
    private var windowCount = 0
    private val windowIndex = IntArray(WINDOWS)
    private val windowFirst = IntArray(WINDOWS)
    private val windowLast = IntArray(WINDOWS)
    private val windowCenter = IntArray(WINDOWS)
    private val prepareRunnable = Runnable { prepare() }
    var zoom: TableZoom? = null
    private val readoutBox = DebugReadout(context)
    private val crosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFF2D55.toInt()
        strokeWidth = 1f.dp(context)
        style = Paint.Style.STROKE
    }
    private val readoutText = StringBuilder()
    private val readoutLineEnds = IntArray(READOUT_LINES)

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        for (slot in slots) {
            slot.visibility = INVISIBLE
            addView(slot)
        }
    }

    fun scheduleRows() {
        isRowsRequested = true
        if (isAttachedToWindow) registerIdle()
    }

    private fun registerIdle() {
        if (isIdleQueued) return
        isIdleQueued = true
        Looper.myQueue().addIdleHandler(this)
    }

    override fun queueIdle(): Boolean {
        for (slot in slots) if (slot.count != 0) return true
        val more = createRows(ROWS_PER_IDLE)
        if (!more) {
            isIdleQueued = false
            isRowsRequested = false
        }
        return more
    }

    private fun createRows(limit: Int): Boolean {
        val needed = rowsPerSlot()
        if (needed == 0) return true
        var created = 0
        for (slot in slots) {
            while (slot.childCount < needed) {
                if (created == limit) return true
                slot.addRow(CharRow(context, ladder.defaultColumns, null, maxColumns = ladder.maxColumns, dividers = dividers))
                created++
            }
        }
        return false
    }

    private fun rowsPerSlot(): Int {
        val rowHeight = list.rowWidth / ladder.maxColumns
        if (rowHeight <= 0 || bandHeight == 0) return 0
        return (bandHeight + rowHeight - 1) / rowHeight + 2
    }

    fun rowHeight(index: Int) = rowWidth / ladder.steps[index]

    fun rowCount(index: Int): Int {
        val count = ladder.steps[index]
        return (totalChars + count - 1) / count
    }

    fun clampTop(top: Double, row: Int, rowCount: Int, pitch: Double): Double {
        val clamped = maxOf(top, contentBottom - (rowCount - row) * pitch)
        return minOf(clamped, padTop + row * pitch)
    }

    private fun anchoredTop(row: Int, rowCount: Int, pitch: Double) = clampTop(targetY - anchorV * pitch, row, rowCount, pitch)

    fun clampRow(row: Int, rowCount: Int, top: Double, pitch: Double): Int {
        var clamped = row.coerceIn(0, rowCount - 1)
        clamped = minOf(clamped, rowCount - ceil((contentBottom - top) / pitch - ROW_EPSILON).toInt())
        return maxOf(clamped, ceil((top - padTop) / pitch - ROW_EPSILON).toInt())
    }

    fun beginPrepare(startIndex: Int, index: Int, v: Float, targetY: Float): Boolean {
        hideAll()
        if (rowsPerSlot() == 0) return false
        rowLeft = list.paddingLeft
        rowWidth = list.rowWidth
        viewportHeight = list.height
        padTop = list.paddingTop
        contentBottom = list.height - list.paddingBottom
        totalChars = host.totalChars
        createRows(Int.MAX_VALUE)
        resetAnchor(index, v, targetY)
        val lower = if (startIndex > 0) startIndex - 1 else startIndex + 2
        val higher = if (startIndex < ladder.lastIndex) startIndex + 1 else startIndex - 2
        assign(slots[0], startIndex)
        if (lower in 0..ladder.lastIndex) assign(slots[1], lower)
        if (higher in 0..ladder.lastIndex) assign(slots[2], higher)
        lastVisible = startIndex
        lastPartner = -1
        addWindow(startIndex, index / ladder.steps[startIndex], identityTop(startIndex), rowHeight(startIndex).toDouble())
        addSwapWindow(lower, startIndex)
        addSwapWindow(higher, startIndex)
        alternate = true
        return true
    }

    private fun resetAnchor(index: Int, v: Float, targetY: Float) {
        anchorIndex = index
        anchorV = v
        this.targetY = targetY
    }

    private fun identityTop(index: Int) = (targetY - anchorV * rowHeight(index)).toDouble()

    private fun assign(slot: ZoomGridLayer, index: Int, originRow: Int = anchorIndex / ladder.steps[index]) {
        val count = ladder.steps[index]
        val rowHeight = rowHeight(index)
        slot.assign(count, index, originRow, originTopFor(count, originRow), rowLeft, rowWidth, rowHeight, rowCount(index), bandHeight)
        slot.pivotX = rowLeft.toFloat()
        slot.pivotY = 0f
        slot.scaleX = 1f
        slot.scaleY = 1f
        slot.translationX = 0f
        slot.translationY = (identityTop(index).roundToInt() - slot.rowTopLocal(originRow)).toFloat()
        if (slot.boundCount == 0 && slot.visibility != INVISIBLE) slot.visibility = INVISIBLE
        queuePrepare()
    }

    private fun originTopFor(count: Int, originRow: Int): Int {
        val rowHeight = rowWidth / count
        val rowCount = (totalChars + count - 1) / count
        val originTop = (targetY / S_MIN + panMargin - anchorV * rowHeight).roundToInt()
        return minOf(maxOf(originTop, bandHeight - (rowCount - originRow) * rowHeight), originRow * rowHeight)
    }

    private fun originDrift(slot: ZoomGridLayer): Int {
        val originRow = anchorIndex / slot.count
        return abs(originTopFor(slot.count, originRow) - slot.rowTopLocal(originRow))
    }

    fun hideWarm() {
        cancelPrepare()
        for (slot in slots) if (slot.alpha != 0f) slot.alpha = 0f
    }

    fun claim(startIndex: Int, index: Int, v: Float, targetY: Float) {
        resetAnchor(index, v, targetY)
        isRendering = true
        for (slot in slots) if (slot.count != 0 && originDrift(slot) > panMargin / 2f) assign(slot, slot.index)
        queuePrepare()
        val start = slotAt(startIndex) ?: return
        for (child in 0 until start.childCount) {
            val position = start.boundRowAt(child)
            if (position < 0) continue
            val source = list.rowAt(position) ?: continue
            if ((start.getChildAt(child) as CharRow).isBorrowStale(source)) bindRow(start, position)
        }
        bindVisible(startIndex, index / ladder.steps[startIndex], identityTop(startIndex), rowHeight(startIndex).toDouble())
    }

    fun bindAhead(index: Int, from: Int) {
        val slot = slotAt(index) ?: return
        val pitch = swapPitch(index, from)
        val row = anchorIndex / slot.count
        bindVisible(index, row, anchoredTop(row, slot.rowCount, pitch), pitch)
        val rowHeight = slot.rowHeight.toDouble()
        bindVisible(index, row, anchoredTop(row, slot.rowCount, rowHeight), rowHeight)
    }

    private fun bindVisible(index: Int, row: Int, top: Double, pitch: Double) {
        val slot = slotAt(index) ?: return
        visibleRange(slot, row, top, pitch, WINDOW_MARGIN)
        for (position in rangeFirst..rangeLast) if (!slot.isBound(position)) bindRow(slot, position)
    }

    fun ready(index: Int, row: Int, top: Double, pitch: Double, force: Boolean, backstop: Boolean): Boolean {
        if (slotAt(index) == null) ensureNeighbours(index)
        val slot = slotAt(index) ?: return true
        reanchor(slot, row, top, pitch)
        visibleRange(slot, row, top, pitch, if (!force && backstop) 0 else WINDOW_MARGIN)
        if (!force && !backstop) {
            var missing = 0
            for (position in rangeFirst..rangeLast) {
                if (slot.isBound(position)) continue
                missing += slot.count
                if (missing > GATE_GLYPHS) return false
            }
        }
        for (position in rangeFirst..rangeLast) if (!slot.isBound(position)) bindRow(slot, position)
        return true
    }

    private fun reanchor(slot: ZoomGridLayer, row: Int, top: Double, pitch: Double) {
        if (slot.originRow == row) return
        val rowHeight = slot.rowHeight.toDouble()
        if (covers(slot, row, top, pitch) && covers(slot, row, anchoredTop(row, slot.rowCount, rowHeight), rowHeight)) return
        assign(slot, slot.index, row)
    }

    private fun covers(slot: ZoomGridLayer, row: Int, top: Double, pitch: Double): Boolean {
        val scale = pitch / slot.rowHeight
        val bandTop = top - slot.rowTopLocal(row) * scale
        val coversTop = slot.firstRow == 0 || bandTop <= COVER_EPSILON
        return coversTop && (slot.lastRow == slot.rowCount - 1 || bandTop + bandHeight * scale >= viewportHeight - COVER_EPSILON)
    }

    fun ensureNeighbours(index: Int) {
        ensure(index, index)
        ensure(index - 1, index)
        ensure(index + 1, index)
    }

    private fun ensure(index: Int, around: Int) {
        if (index !in 0..ladder.lastIndex || slotAt(index) != null) return
        var victim: ZoomGridLayer? = null
        var farthest = -1
        for (slot in slots) {
            val distance = if (slot.index < 0) Int.MAX_VALUE else abs(slot.index - around)
            if (distance > 1 && distance > farthest) {
                farthest = distance
                victim = slot
            }
        }
        if (victim != null) assign(victim, index)
    }

    private fun visibleRange(slot: ZoomGridLayer, row: Int, top: Double, pitch: Double, margin: Int) {
        rangeFirst = maxOf(slot.firstRow, row + floor(-top / pitch).toInt() - margin)
        rangeLast = minOf(slot.lastRow, row + ceil((viewportHeight - top) / pitch).toInt() - 1 + margin)
    }

    private fun swapPitch(index: Int, from: Int) = rowWidth * 2.0 / (ladder.steps[index] + ladder.steps[from])

    fun render(visible: Int, rowV: Int, txV: Float, partner: Int, rowP: Int, txP: Float, q: Float, pitch: Double, top: Double, targetY: Float) {
        this.targetY = targetY
        lastVisible = visible
        lastPartner = partner
        val columns = exp(q.toDouble())
        for (slot in slots) {
            when (slot.index) {
                visible -> place(slot, q, columns, txV, rowV, pitch, top)
                partner -> if (partner >= 0) {
                    reanchor(slot, rowP, top, pitch)
                    place(slot, q, columns, txP, rowP, pitch, top)
                }
            }
        }
        windowCount = 0
        alternate = false
        addWindow(visible, rowV, top, pitch)
        if (partner >= 0) {
            addWindow(partner, rowP, top, pitch)
            val rowHeight = rowHeight(partner).toDouble()
            addWindow(partner, rowP, anchoredTop(rowP, rowCount(partner), rowHeight), rowHeight)
        }
        for (slot in slots) {
            val index = slot.index
            if (index >= 0 && index != visible && index != partner) addSwapWindow(index, visible)
        }
        queuePrepare()
        if (sideIndex >= 0 || showsLayoutBounds) invalidate()
    }

    private fun place(slot: ZoomGridLayer, q: Float, columns: Double, tx: Float, row: Int, pitch: Double, top: Double) {
        if (q == ladder.logSteps[slot.index]) {
            slot.scaleX = 1f
            slot.scaleY = 1f
            slot.translationX = 0f
            slot.translationY = (top.roundToInt() - slot.rowTopLocal(row)).toFloat()
            return
        }
        val scaleY = pitch / slot.rowHeight
        slot.scaleX = (slot.count / columns).toFloat()
        slot.scaleY = scaleY.toFloat()
        slot.translationX = tx
        slot.translationY = (top - slot.rowTopLocal(row) * scaleY).toFloat()
    }

    private fun addWindow(index: Int, row: Int, top: Double, pitch: Double) {
        val slot = slotAt(index) ?: return
        visibleRange(slot, row, top, pitch, WINDOW_MARGIN)
        if (rangeFirst > rangeLast) return
        windowIndex[windowCount] = index
        windowFirst[windowCount] = rangeFirst
        windowLast[windowCount] = rangeLast
        windowCenter[windowCount] = row.coerceIn(rangeFirst, rangeLast)
        windowCount++
    }

    private fun addSwapWindow(index: Int, from: Int) {
        if (index !in 0..ladder.lastIndex) return
        val pitch = swapPitch(index, from)
        val row = anchorIndex / ladder.steps[index]
        addWindow(index, row, anchoredTop(row, rowCount(index), pitch), pitch)
    }

    fun setShown(index: Int) {
        shownIndex = index
        for (slot in slots) if (slot.visibility == VISIBLE) slot.alpha = slotAlpha(slot)
        if (showsLayoutBounds) invalidate()
    }

    fun setSides(wide: Int, leftColumns: Int, rightColumns: Int, fadeIn: Boolean, alpha: Float) {
        sideIndex = wide
        sideLeft = leftColumns
        sideRight = rightColumns
        isSideFadingIn = fadeIn
        setSideAlpha(alpha)
    }

    fun setSideAlpha(alpha: Float) {
        sideAlpha = alpha
        if (!isSideFadingIn) slotAt(sideIndex)?.let { if (it.visibility == VISIBLE) it.alpha = alpha }
        invalidate()
    }

    fun clearSides() {
        if (sideIndex < 0) return
        val slot = slotAt(sideIndex)
        sideIndex = -1
        sideAlpha = 1f
        if (slot != null && slot.visibility == VISIBLE) slot.alpha = slotAlpha(slot)
        invalidate()
    }

    private fun slotAlpha(slot: ZoomGridLayer) = when {
        slot.index == shownIndex -> 1f
        sideIndex >= 0 && slot.index == sideIndex -> sideAlpha
        else -> WARM_ALPHA
    }

    private fun measureMiddle(slot: ZoomGridLayer) {
        val edge = rowLeft + slot.translationX
        val cell = rowWidth * slot.scaleX / slot.count
        middleLeft = edge + sideLeft * cell
        middleRight = edge + (slot.count - sideRight) * cell
    }

    override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
        if (isSideFadingIn || sideIndex < 0 || (child as ZoomGridLayer).index != sideIndex) return super.drawChild(canvas, child, drawingTime)
        measureMiddle(child)
        val save = canvas.save()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            canvas.clipOutRect(middleLeft, 0f, middleRight, height.toFloat())
        } else {
            @Suppress("DEPRECATION")
            canvas.clipRect(middleLeft, 0f, middleRight, height.toFloat(), Region.Op.DIFFERENCE)
        }
        val more = super.drawChild(canvas, child, drawingTime)
        canvas.restoreToCount(save)
        return more
    }

    private fun drawSideCovers(canvas: Canvas) {
        val slot = slotAt(sideIndex) ?: return
        measureMiddle(slot)
        coverPaint.alpha = ((1f - sideAlpha) * 255f).roundToInt()
        if (sideLeft > 0) canvas.drawRect(0f, 0f, middleLeft, height.toFloat(), coverPaint)
        if (sideRight > 0) canvas.drawRect(middleRight, 0f, width.toFloat(), height.toFloat(), coverPaint)
    }

    fun adoptRowFor(position: Int, count: Int): CharRow? {
        val slot = slotOf(count) ?: return null
        if (!slot.isBound(position)) return null
        val row = slot.childFor(position)
        return if (row.ownsSprites) row else null
    }

    fun nextRowToSharpen(index: Int, row: Int): CharRow? {
        val slot = slotAt(index) ?: return null
        if (slot.boundCount == 0) return null
        val rowHeight = slot.rowHeight.toDouble()
        visibleRange(slot, row, anchoredTop(row, slot.rowCount, rowHeight), rowHeight, 0)
        val span = maxOf(slot.originRow - slot.firstRow, slot.lastRow - slot.originRow)
        for (pass in 0..1) {
            for (step in 0..span * 2) {
                val position = slot.originRow + ZoomGridLayer.queueOffset(step)
                if (position < slot.firstRow || position > slot.lastRow || !slot.isBound(position)) continue
                if ((position in rangeFirst..rangeLast) != (pass == 0)) continue
                val candidate = slot.childFor(position)
                if (candidate.spritesDeferred || candidate.hasEmojiSprites && candidate.ownsSprites && candidate.spriteTextSize != candidate.spriteSize) return candidate
            }
        }
        return null
    }

    fun hideAll() {
        cancelPrepare()
        isRendering = false
        shownIndex = -1
        sideIndex = -1
        sideAlpha = 1f
        windowCount = 0
        for (slot in slots) {
            if (slot.count == 0 && slot.visibility == INVISIBLE) continue
            slot.visibility = INVISIBLE
            if (slot.layerType != LAYER_TYPE_NONE) slot.setLayerType(LAYER_TYPE_NONE, null)
            slot.release()
        }
        if (showsLayoutBounds) invalidate()
    }

    private fun queuePrepare() {
        if (isPrepareQueued) return
        isPrepareQueued = true
        postOnAnimation(prepareRunnable)
    }

    private fun cancelPrepare() {
        removeCallbacks(prepareRunnable)
        isPrepareQueued = false
    }

    private fun prepare() {
        isPrepareQueued = false
        val deadline = System.nanoTime() + PREPARE_BUDGET_NANOS
        val densest = maxOf(lastVisible, lastPartner)
        val glyphCap = PREPARE_GLYPHS * if (densest >= 0) maxOf(1, ladder.steps[densest] / ladder.defaultColumns) else 1
        var glyphs = 0
        var colors = 0
        while (true) {
            val bound = bindNextRow()
            if (bound < 0) {
                zoom?.onPrepared()
                return
            }
            glyphs += bound
            colors += boundColors
            if (glyphs >= glyphCap || colors >= PREPARE_COLORS || System.nanoTime() >= deadline) break
        }
        zoom?.onPrepared()
        queuePrepare()
    }

    private fun bindNextRow(): Int {
        flip = !flip
        for (order in 0 until windowCount) {
            val window = if (alternate && flip && order > 0) windowCount - order else order
            val bound = bindInWindow(window)
            if (bound >= 0) return bound
        }
        var bound = bindQueued(slotAt(lastVisible))
        if (bound < 0) bound = bindQueued(slotAt(lastPartner))
        for (slot in slots) if (bound < 0) bound = bindQueued(slot)
        return bound
    }

    private fun bindInWindow(window: Int): Int {
        val slot = slotAt(windowIndex[window]) ?: return -1
        val first = windowFirst[window]
        val last = windowLast[window]
        val center = windowCenter[window]
        val span = maxOf(center - first, last - center)
        for (step in 0..span * 2) {
            val position = center + ZoomGridLayer.queueOffset(step)
            if (position < first || position > last || slot.isBound(position)) continue
            return bindRow(slot, position)
        }
        return -1
    }

    private fun bindQueued(slot: ZoomGridLayer?): Int {
        if (slot == null || slot.count == 0) return -1
        val row = slot.nextQueuedRow()
        if (row < 0) return -1
        return bindRow(slot, row)
    }

    private fun bindRow(slot: ZoomGridLayer, position: Int): Int {
        val row = slot.childFor(position)
        val count = slot.count
        slot.fit(row)
        row.characterScale = host.characterScale
        row.enlargeSmallChars = host.enlargeSmallChars
        val size = controller.fillChars(position, count, row.chars)
        val borrowFrom = if (count == list.spanCount) list.rowAt(position) else null
        row.bind(size, controller, borrowFrom = borrowFrom, deferSprites = true)
        row.bindDividers(controller, position)
        boundColors = row.colorCandidates()
        row.offsetTopAndBottom(slot.rowTopLocal(position) - row.top)
        slot.markBound(position)
        if (slot.visibility != VISIBLE) applySlot(slot)
        return maxOf(size, 1)
    }

    fun refreshDividers() {
        for (slot in slots) {
            for (child in 0 until slot.childCount) {
                val position = slot.boundRowAt(child)
                if (position >= 0) (slot.getChildAt(child) as CharRow).bindDividers(controller, position)
            }
        }
    }

    private fun applySlot(slot: ZoomGridLayer) {
        if (slot.layerType != LAYER_TYPE_HARDWARE) slot.setLayerType(LAYER_TYPE_HARDWARE, null)
        slot.visibility = VISIBLE
        slot.alpha = if (isRendering) slotAlpha(slot) else WARM_ALPHA
    }

    private fun slotAt(index: Int): ZoomGridLayer? {
        if (index < 0) return null
        for (slot in slots) if (slot.index == index) return slot
        return null
    }

    private fun slotOf(count: Int): ZoomGridLayer? {
        for (slot in slots) if (slot.count == count) return slot
        return null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        bandHeight = minOf(MAX_BAND, ceil(height * BAND_RATIO).toInt())
        for (slot in slots) slot.measure(exactly(width), exactly(bandHeight))
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        panMargin = maxOf(0f, (bandHeight - (b - t) / S_MIN) / 2f)
        for (slot in slots) slot.layout(0, 0, r - l, bandHeight)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (isSideFadingIn && sideIndex >= 0) drawSideCovers(canvas)
        if (showsLayoutBounds) drawReadout(canvas)
    }

    private fun drawReadout(canvas: Canvas) {
        val zoom = zoom ?: return
        if (!isRendering) return
        val pivot = rowLeft + zoom.debugPivotX
        canvas.drawLine(pivot, 0f, pivot, height.toFloat(), crosshairPaint)
        canvas.drawLine(0f, targetY, width.toFloat(), targetY, crosshairPaint)
        val text = readoutText
        text.setLength(0)
        zoom.appendReadout(text, 0)
        readoutLineEnds[0] = text.length
        zoom.appendReadout(text, 1)
        text.append("  side ").appendFixed(sideAlpha, 2)
        readoutLineEnds[1] = text.length
        for (slot in slots) {
            if (slot.count == 0) continue
            text.append(slot.count).append(':').append(slot.boundCount).append('/').append(slot.lastRow - slot.firstRow + 1).append("  ")
        }
        readoutLineEnds[2] = text.length
        readoutBox.draw(canvas, text, readoutLineEnds, rowLeft + readoutBox.margin, padTop + readoutBox.margin)
    }

    override fun dispatchTouchEvent(ev: MotionEvent) = false

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (isRowsRequested) registerIdle()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cancelPrepare()
        if (isIdleQueued) {
            Looper.myQueue().removeIdleHandler(this)
            isIdleQueued = false
        }
    }

    private companion object {
        const val SLOTS = 3
        const val WINDOWS = 6
        const val WINDOW_MARGIN = 1
        const val GATE_GLYPHS = 256
        const val S_MIN = 0.76f
        const val BAND_RATIO = 1.4f
        const val MAX_BAND = 4096
        const val WARM_ALPHA = 1f / 255f
        const val ROWS_PER_IDLE = 8
        const val PREPARE_BUDGET_NANOS = 3_000_000L
        const val PREPARE_GLYPHS = 384
        const val PREPARE_COLORS = 96
        const val READOUT_LINES = 3
        const val ROW_EPSILON = 1e-3
        const val COVER_EPSILON = 1.0
    }
}
