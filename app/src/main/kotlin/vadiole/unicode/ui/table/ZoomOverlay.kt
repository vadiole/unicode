package vadiole.unicode.ui.table

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Looper
import android.os.MessageQueue
import android.view.MotionEvent
import android.view.ViewGroup
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.showsLayoutBounds

class ZoomOverlay(context: Context) : ViewGroup(context), MessageQueue.IdleHandler {
    private val slots = Array(SLOTS) { ZoomGridLayer(context) }
    private lateinit var ladder: ZoomLadder
    private lateinit var controller: TableController
    private lateinit var list: TableView
    private lateinit var host: TableZoom.Host
    private var bandHeight = 0
    private var panMargin = 0f
    private var rowLeft = 0
    private var rowWidth = 0
    private var viewportHeight = 0
    private var padTop = 0
    private var padBottom = 0
    private var totalChars = 0
    private var anchorIndex = 0
    private var anchorU = 0f
    private var anchorV = 0f
    private var lastQ = 0f
    private var lastLo = -1
    private var lastHi = -1
    private var lastAlphaS = 0f
    private var lastAlphaL = 1f
    private var lastSigma = 0f
    private var visibleFirst = 0
    private var visibleLast = -1
    private var lastTargetY = 0f
    private var isRendering = false
    private var isIdleQueued = false
    private var prepareCursor = 0
    private val prepareRunnable = Runnable { prepare() }
    var readout: TableZoom? = null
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

    fun configure(ladder: ZoomLadder, controller: TableController, list: TableView, host: TableZoom.Host) {
        this.ladder = ladder
        this.controller = controller
        this.list = list
        this.host = host
    }

    fun scheduleRows() {
        if (isIdleQueued) return
        isIdleQueued = true
        Looper.myQueue().addIdleHandler(this)
    }

    override fun queueIdle(): Boolean {
        for (slot in slots) if (slot.count != 0) return true
        val more = createRows(ROWS_PER_IDLE)
        if (!more) isIdleQueued = false
        return more
    }

    private fun createRows(limit: Int): Boolean {
        val needed = rowsPerSlot()
        if (needed == 0) return true
        var created = 0
        for (slot in slots) {
            while (slot.rowsCreated < needed) {
                if (created == limit) return true
                slot.addRow(CharRow(context, ladder.maxColumns, ladder.defaultColumns, null, isInert = true))
                created++
            }
        }
        return false
    }

    private fun rowsPerSlot(): Int {
        val width = list.width - list.paddingLeft - list.paddingRight
        val rowHeight = width / ladder.maxColumns
        if (rowHeight <= 0 || bandHeight == 0) return 0
        return (bandHeight + rowHeight - 1) / rowHeight + 2
    }

    fun beginPrepare(startIndex: Int, firstNeighbour: Int, secondNeighbour: Int, index: Int, u: Float, v: Float, anchorY: Float): Boolean {
        hideAll()
        if (rowsPerSlot() == 0) return false
        rowLeft = list.paddingLeft
        rowWidth = list.width - list.paddingLeft - list.paddingRight
        viewportHeight = list.height
        padTop = list.paddingTop
        padBottom = list.paddingBottom
        totalChars = host.totalChars
        createRows(Int.MAX_VALUE)
        anchorIndex = index
        anchorU = u
        anchorV = v
        lastQ = ladder.logSteps[startIndex]
        lastLo = startIndex
        lastHi = startIndex
        lastAlphaS = 0f
        lastAlphaL = 1f
        lastTargetY = anchorY
        assign(slots[0], startIndex)
        if (firstNeighbour >= 0) assign(slots[1], firstNeighbour)
        if (secondNeighbour >= 0) assign(slots[2], secondNeighbour)
        return true
    }

    private fun assign(slot: ZoomGridLayer, index: Int) {
        val count = ladder.steps[index]
        val rowHeight = rowWidth / count
        val originTop = (lastTargetY / S_MIN + panMargin - anchorV * rowHeight).roundToInt()
        slot.assign(count, index, anchorIndex / count, originTop, rowHeight, (totalChars + count - 1) / count, bandHeight)
        slot.pivotX = rowLeft.toFloat()
        slot.pivotY = 0f
        if (slot.boundCount == 0 && slot.visibility != INVISIBLE) slot.visibility = INVISIBLE
        removeCallbacks(prepareRunnable)
        postOnAnimation(prepareRunnable)
    }

    fun ensureSlot(index: Int, sigma: Float) = ensureSlot(index, lastLo, lastHi, index, sigma)

    private fun ensureSlot(index: Int, wanted0: Int, wanted1: Int, wanted2: Int, sigma: Float) {
        if (index < 0) return
        for (slot in slots) if (slot.index == index) return
        var victim: ZoomGridLayer? = null
        var farthest = -1f
        for (slot in slots) {
            val slotIndex = slot.index
            if (slotIndex >= 0 && (slotIndex == wanted0 || slotIndex == wanted1 || slotIndex == wanted2)) continue
            val distance = if (slotIndex < 0) Float.MAX_VALUE else abs(slotIndex - sigma)
            if (distance > farthest) {
                farthest = distance
                victim = slot
            }
        }
        if (victim != null) assign(victim, index)
    }

    fun bindVisible(index: Int, q: Float, targetY: Float) {
        val slot = slotAt(index) ?: return
        measureVisible(slot, q, targetY)
        for (row in visibleFirst..visibleLast) if (!slot.isBound(row)) bindRow(slot, row)
    }

    private fun measureVisible(slot: ZoomGridLayer, q: Float, targetY: Float) {
        place(slot, q, targetY)
        val scale = slot.placedScale
        val localTop = -slot.placedY / scale
        val localBottom = (viewportHeight - slot.placedY) / scale
        val rowHeight = slot.rowHeight.toFloat()
        visibleFirst = (slot.originRow + floor((localTop - slot.originTop) / rowHeight).toInt()).coerceAtLeast(slot.firstRow)
        visibleLast = (slot.originRow + floor((localBottom - slot.originTop) / rowHeight).toInt()).coerceAtMost(slot.lastRow)
    }

    fun adoptRowFor(position: Int, count: Int): CharRow? {
        val slot = slotOf(count) ?: return null
        if (!slot.isBound(position)) return null
        val row = slot.childFor(position)
        return if (row.ownsSprites) row else null
    }

    fun nextRowToSharpen(index: Int): CharRow? {
        val slot = slotAt(index) ?: return null
        if (slot.boundCount == 0) return null
        measureVisible(slot, ladder.logSteps[index], lastTargetY)
        val span = maxOf(slot.originRow - slot.firstRow, slot.lastRow - slot.originRow)
        for (pass in 0..1) {
            for (step in 0..span * 2) {
                val position = slot.originRow + ZoomGridLayer.queueOffset(step)
                if (position < slot.firstRow || position > slot.lastRow || !slot.isBound(position)) continue
                if ((position in visibleFirst..visibleLast) != (pass == 0)) continue
                val row = slot.childFor(position)
                if (row.hasEmojiSprites && row.ownsSprites && row.spriteTextSize != row.charSize) return row
            }
        }
        return null
    }

    fun claim(startIndex: Int, index: Int, u: Float, v: Float, targetY: Float) {
        anchorIndex = index
        anchorU = u
        anchorV = v
        lastQ = ladder.logSteps[startIndex]
        lastLo = startIndex
        lastHi = startIndex
        lastAlphaS = 0f
        lastAlphaL = 1f
        lastTargetY = targetY
        val origin = targetY / S_MIN + panMargin
        val drift = bandHeight / 4f
        for (slot in slots) {
            if (slot.count == 0) continue
            val anchorTop = slot.rowTopLocal(index / slot.count) + v * slot.rowHeight
            if (abs(anchorTop - origin) > drift) assign(slot, slot.index)
        }
        val start = slotAt(startIndex) ?: return
        for (child in 0 until start.childCount) {
            val position = start.boundRowAt(child)
            if (position < 0) continue
            val source = list.rowAt(position) ?: continue
            if ((start.getChildAt(child) as CharRow).isBorrowStale(source)) bindRow(start, position)
        }
        bindVisible(startIndex, lastQ, targetY)
    }

    fun render(q: Float, lo: Int, hi: Int, third: Int, sigma: Float, alphaS: Float, alphaL: Float, targetY: Float) {
        lastQ = q
        lastLo = lo
        lastHi = hi
        lastAlphaS = alphaS
        lastAlphaL = alphaL
        lastSigma = sigma
        lastTargetY = targetY
        isRendering = true
        ensureSlot(lo, lo, hi, third, sigma)
        ensureSlot(hi, lo, hi, third, sigma)
        ensureSlot(third, lo, hi, third, sigma)
        for (slot in slots) if (slot.count != 0) applySlot(slot)
        if (showsLayoutBounds) invalidate()
    }

    fun anchorRowTop(count: Int): Int {
        val slot = slotOf(count) ?: return (lastTargetY - anchorV * (rowWidth / count)).roundToInt()
        place(slot, lastQ, lastTargetY)
        return slot.rowTopLocal(anchorIndex / count) + slot.placedY.roundToInt()
    }

    fun hideAll() {
        removeCallbacks(prepareRunnable)
        isRendering = false
        for (slot in slots) {
            if (slot.count == 0 && slot.visibility == INVISIBLE) continue
            slot.visibility = INVISIBLE
            if (slot.layerType != LAYER_TYPE_NONE) slot.setLayerType(LAYER_TYPE_NONE, null)
            slot.release()
        }
        if (showsLayoutBounds) invalidate()
    }

    private fun prepare() {
        val deadline = System.nanoTime() + PREPARE_BUDGET_NANOS
        do {
            if (!bindNextRow()) return
        } while (System.nanoTime() < deadline)
        postOnAnimation(prepareRunnable)
    }

    private fun bindNextRow(): Boolean {
        val start = slotOf(list.spanCount)
        if (start != null && bindQueued(start)) return true
        repeat(SLOTS) {
            val slot = slots[prepareCursor]
            prepareCursor = (prepareCursor + 1) % SLOTS
            if (slot !== start && slot.count != 0 && bindQueued(slot)) return true
        }
        return false
    }

    private fun bindQueued(slot: ZoomGridLayer): Boolean {
        val row = slot.nextQueuedRow()
        if (row < 0) return false
        bindRow(slot, row)
        return true
    }

    private fun bindRow(slot: ZoomGridLayer, position: Int) {
        val row = slot.childFor(position)
        val count = slot.count
        val rowHeight = slot.rowHeight
        row.characterScale = host.characterScale
        row.enlargeSmallChars = host.enlargeSmallChars
        row.setColumns(count)
        val size = controller.fillChars(position, count, row.chars)
        row.bind(size, controller, borrowFrom = if (count == list.spanCount) list.rowAt(position) else null)
        row.measure(exactly(rowWidth), exactly(rowHeight))
        val top = slot.rowTopLocal(position)
        row.layout(rowLeft, top, rowLeft + rowWidth, top + rowHeight)
        if (row.visibility != VISIBLE) row.visibility = VISIBLE
        slot.markBound(position)
        if (slot.visibility != VISIBLE) applySlot(slot)
    }

    private fun applySlot(slot: ZoomGridLayer) {
        if (slot.boundCount == 0) {
            if (slot.visibility != INVISIBLE) slot.visibility = INVISIBLE
            return
        }
        place(slot, lastQ, lastTargetY)
        val alpha = when {
            !isRendering -> 0f
            slot.index == lastLo -> lastAlphaL
            slot.index == lastHi -> lastAlphaS
            else -> 0f
        }
        if (slot.layerType != LAYER_TYPE_HARDWARE) slot.setLayerType(LAYER_TYPE_HARDWARE, null)
        if (slot.visibility != VISIBLE) slot.visibility = VISIBLE
        slot.alpha = maxOf(alpha, WARM_ALPHA)
        slot.scaleX = slot.placedScale
        slot.scaleY = slot.placedScale
        slot.translationX = slot.placedX
        slot.translationY = slot.placedY
    }

    private fun place(slot: ZoomGridLayer, q: Float, targetY: Float) {
        val count = slot.count
        val scale = exp(ladder.logSteps[slot.index] - q)
        val rowHeight = slot.rowHeight
        val anchorRow = anchorIndex / count
        val anchorColumn = anchorIndex % count
        val cell = rowWidth.toFloat() / count
        var ty = targetY - (slot.rowTopLocal(anchorRow) + anchorV * rowHeight) * scale
        val scaled = rowHeight.toDouble() * scale
        val contentTop = targetY - (anchorRow + anchorV) * scaled
        val contentBottom = targetY + (slot.rowCount - anchorRow - anchorV) * scaled
        val end = (viewportHeight - padBottom).toDouble()
        val shift = when {
            contentTop > padTop -> padTop - contentTop
            contentBottom < end -> minOf(end - contentBottom, padTop - contentTop)
            else -> 0.0
        }
        ty += shift.toFloat()
        if (slot.rowTopLocal(slot.rowCount) > bandHeight) ty = maxOf(ty, viewportHeight - bandHeight * scale)
        if (slot.rowTopLocal(0) < 0) ty = minOf(ty, 0f)
        slot.placedScale = scale
        slot.placedX = (anchorColumn + anchorU) * cell * (1f - scale)
        slot.placedY = if (scale == 1f) ty.roundToInt().toFloat() else ty
    }

    private fun slotAt(index: Int): ZoomGridLayer? {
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
        if (showsLayoutBounds) drawReadout(canvas)
    }

    private fun drawReadout(canvas: Canvas) {
        val dominant = slotAt(if (lastAlphaL >= lastAlphaS) lastLo else lastHi) ?: return
        drawCrosshair(canvas, dominant)
        val text = readoutText
        text.setLength(0)
        readout?.appendReadout(text)
        readoutLineEnds[0] = text.length
        text.append("q ").appendFixed(lastQ, 3)
            .append("  c ").appendFixed(exp(lastQ), 2)
            .append("  \u03C3 ").appendFixed(lastSigma, 2)
            .append("  ").append(ladder.steps[lastLo]).append('/').append(ladder.steps[lastHi])
            .append("  \u03B1S ").appendFixed(lastAlphaS, 2)
        readoutLineEnds[1] = text.length
        for (slot in slots) {
            if (slot.count == 0) continue
            text.append(slot.count).append(':').append(slot.boundCount).append('/').append(slot.lastRow - slot.firstRow + 1).append("  ")
        }
        readoutLineEnds[2] = text.length
        readoutBox.draw(canvas, text, readoutLineEnds, rowLeft + readoutBox.margin, padTop + readoutBox.margin)
    }

    private fun drawCrosshair(canvas: Canvas, slot: ZoomGridLayer) {
        val count = slot.count
        val x = rowLeft + (anchorIndex % count + anchorU) * rowWidth / count
        place(slot, lastQ, lastTargetY)
        val y = slot.placedY + (slot.rowTopLocal(anchorIndex / count) + anchorV * slot.rowHeight) * slot.placedScale
        canvas.drawLine(x, 0f, x, height.toFloat(), crosshairPaint)
        canvas.drawLine(0f, lastTargetY, width.toFloat(), lastTargetY, crosshairPaint)
        canvas.drawCircle(x, y, readoutBox.margin, crosshairPaint)
    }

    override fun dispatchTouchEvent(ev: MotionEvent) = false

    override fun onInterceptTouchEvent(ev: MotionEvent) = false

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(prepareRunnable)
        if (isIdleQueued) {
            Looper.myQueue().removeIdleHandler(this)
            isIdleQueued = false
        }
    }

    private fun exactly(size: Int) = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)

    private companion object {
        const val SLOTS = 3
        const val S_MIN = 0.78f
        const val BAND_RATIO = 1.4f
        const val MAX_BAND = 4096
        const val WARM_ALPHA = 1f / 255f
        const val ROWS_PER_IDLE = 8
        const val PREPARE_BUDGET_NANOS = 2_000_000L
        const val READOUT_LINES = 3
    }
}
