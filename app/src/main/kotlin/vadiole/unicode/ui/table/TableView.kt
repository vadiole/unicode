package vadiole.unicode.ui.table

import android.content.Context
import android.graphics.Canvas
import android.graphics.Picture
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import androidx.core.view.doOnNextLayout
import androidx.recyclerview.widget.LinearLayoutManager
import vadiole.unicode.ui.common.CollectionView
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.animatorsEnabled
import vadiole.unicode.ui.common.showsLayoutBounds

open class TableView(
    context: Context,
    private val adapter: TableAdapter,
    private val defaultColumns: Int,
    private val delegate: Delegate,
    private val maxColumns: Int = defaultColumns,
) : CollectionView(context) {
    var spanCount = defaultColumns
    var zoom: TableZoom? = null
    private val cachedRows = defaultColumns * 2
    private var pendingRow = -1
    private var pendingRowOffset = 0
    private var wheelZoom = 0f
    private val tableLayoutManager = object : LinearLayoutManager(context) {
        override fun calculateExtraLayoutSpace(state: State, extraLayoutSpace: IntArray) {
            val rowHeight = if (spanCount > 0) rowWidth / spanCount else 0
            extraLayoutSpace[0] = if (keepsRowsUnderPadding) maxOf(rowHeight, paddingTop) else rowHeight
            extraLayoutSpace[1] = if (keepsRowsUnderPadding) rowHeight + paddingBottom else rowHeight
        }
    }

    init {
        layoutDirection = LAYOUT_DIRECTION_LTR
        recycledViewPool.setMaxRecycledViews(0, defaultColumns * 6)
        layoutManager = tableLayoutManager
        setItemViewCacheSize(cachedRows)
        setAdapter(adapter)
    }

    override fun onScrolled(dx: Int, dy: Int) {
        val block = currentBlock()
        if (block != null) {
            delegate.onBlockChanged(block.name)
        }
        delegate.onScrollProgressChanged(getScrollProgress())
        if (dy != 0) trackSpeed(dy)
        if (showsLayoutBounds) invalidate()
    }

    private var rowsPerSecond = 0f
    private var lastScrollTime = 0L
    private var isAdjustingScale = false
    private val refineEmoji = object : Runnable {
        override fun run() {
            val zoom = zoom
            if (zoom != null && zoom.isSettling) {
                if (isSharpening || !isWindowShown) return
                val row = zoom.nextRowToSharpen()
                if (row == null) {
                    postOnAnimation(this)
                    return
                }
                sharpen(row)
                return
            }
            if (!canSharpen() || isSharpening || !isWindowShown) return
            for (pass in 0..1) {
                for (index in 0 until childCount) {
                    val row = getChildAt(index) as? CharRow ?: continue
                    if (!row.hasEmojiSprites || row.spriteTextSize == row.spriteSize || isRowVisible(row) != (pass == 0)) continue
                    sharpen(row)
                    return
                }
            }
        }
    }
    private fun sharpen(row: CharRow) {
        isSharpening = true
        if (showsLayoutBounds) invalidate()
        row.sharpenEmoji(row.spriteSize, emojiSharpener, sharpened)
    }

    private val sharpened = Runnable {
        isSharpening = false
        if (showsLayoutBounds) invalidate()
        if (zoom?.isSettling == true) refineEmoji.run() else scheduleRefineEmoji(0L)
    }
    private var sharpener: EmojiSharpener? = null
    val emojiSharpener: EmojiSharpener
        get() = sharpener ?: EmojiSharpener().also { sharpener = it }
    private var isWindowShown = true
    private var isSharpening = false
    private val readoutBox = DebugReadout(context)
    private val readout = StringBuilder()
    private val readoutLineEnds = IntArray(1)

    override fun onDetachedFromWindow() {
        finishGlide()
        zoom?.finishNow(forceReveal = true)
        releaseRowSprites()
        super.onDetachedFromWindow()
        removeCallbacks(refineEmoji)
        sharpener?.release()
        sharpener = null
        isSharpening = false
    }

    private fun canSharpen() = !isAdjustingScale && zoom?.isActive != true && (scrollState == SCROLL_STATE_IDLE || rowsPerSecond <= FAST_ROWS_PER_SECOND)

    private fun isRowVisible(row: View) = row.bottom > paddingTop && row.top < height - paddingBottom

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        val shown = visibility == VISIBLE
        if (shown == isWindowShown) return
        if (!shown) zoom?.finishNow(forceReveal = true)
        isWindowShown = shown
        if (shown) {
            for (index in 0 until childCount) (getChildAt(index) as? CharRow)?.restoreSprites()
            scheduleRefineEmoji(SHARPEN_DELAY)
        } else {
            removeCallbacks(refineEmoji)
            releaseRowSprites()
            EmojiGlyphs.clearFree()
        }
    }

    override fun onChildAttachedToWindow(child: View) {
        (child as? CharRow)?.keepsSpritesDetached = true
    }

    private fun releaseRowSprites() {
        for (index in 0 until childCount) (getChildAt(index) as? CharRow)?.releaseSprites()
        setItemViewCacheSize(0)
        setItemViewCacheSize(cachedRows)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        finishGlide()
        zoom?.finishNow()
        super.onSizeChanged(w, h, oldw, oldh)
        val densestRow = rowWidth / maxColumns
        if (maxColumns > defaultColumns && densestRow > 0) recycledViewPool.setMaxRecycledViews(0, (h + densestRow - 1) / densestRow + POOL_EXTRA_ROWS)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) caughtGlide = catchGlide()
        val zoom = zoom ?: return super.dispatchTouchEvent(event)
        return zoom.onTouchEvent(event) || super.dispatchTouchEvent(event)
    }

    fun dispatchToList(ev: MotionEvent) = super.dispatchTouchEvent(ev)

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        val intercepted = super.onInterceptTouchEvent(event)
        return intercepted || (caughtGlide && event.actionMasked == MotionEvent.ACTION_DOWN)
    }

    fun rowAt(position: Int) = tableLayoutManager.findViewByPosition(position) as? CharRow

    fun onZoomFinished() = scheduleRefineEmoji(SHARPEN_DELAY)

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (showsLayoutBounds) drawReadout(canvas)
    }

    private fun drawReadout(canvas: Canvas) {
        var preview = 0
        var sharp = 0
        var scaled = 0
        var text = 0
        for (index in 0 until childCount) {
            val row = getChildAt(index) as? CharRow ?: continue
            if (!row.hasEmojiSprites || !isRowVisible(row)) continue
            when {
                row.spritesDeferred -> text++
                row.isSpritePreview -> preview++
                row.spriteTextSize == row.spriteSize -> sharp++
                else -> scaled++
            }
        }
        readout.setLength(0)
        readout.append((rowsPerSecond + 0.5f).toInt()).append(if (canSharpen()) " rows/s on" else " rows/s off")
            .append("  low ").append(preview).append("  sharp ").append(sharp)
            .append("  scaled ").append(scaled).append("  text ").append(text).append("  wait ").append(if (isSharpening) 1 else 0)
        if (zoom != null) readout.append("  zoom")
        readoutLineEnds[0] = readout.length
        readoutBox.draw(canvas, readout, readoutLineEnds, paddingLeft + readoutBox.margin, paddingTop + readoutBox.margin)
    }

    fun scheduleRefineEmoji(delay: Long) {
        removeCallbacks(refineEmoji)
        if (delay > 0L) postDelayed(refineEmoji, delay) else postOnAnimation(refineEmoji)
    }

    fun setScaleAdjusting(adjusting: Boolean) {
        if (isAdjustingScale == adjusting) return
        isAdjustingScale = adjusting
        if (showsLayoutBounds) invalidate()
        if (!adjusting) scheduleRefineEmoji(0L)
    }

    fun onCharacterScaleChanged() {
        if (!isAdjustingScale) scheduleRefineEmoji(0L)
    }

    override fun onScrollStateChanged(state: Int) {
        if (state != SCROLL_STATE_IDLE) return
        rowsPerSecond = 0f
        if (showsLayoutBounds) invalidate()
        scheduleRefineEmoji(SHARPEN_DELAY)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        pendingRow = -1
        super.onLayout(changed, l, t, r, b)
        zoom?.let { if (it.isRevealPending) it.reveal() }
        if (scrollState == SCROLL_STATE_IDLE && !isAdjustingScale) scheduleRefineEmoji(SHARPEN_DELAY)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val zoom = zoom
        if (zoom == null || event.actionMasked != MotionEvent.ACTION_SCROLL || event.metaState and KeyEvent.META_CTRL_ON == 0) return super.onGenericMotionEvent(event)
        val delta = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
        if (delta == 0f) return true
        finishGlide()
        if ((wheelZoom > 0f && delta < 0f) || (wheelZoom < 0f && delta > 0f)) wheelZoom = 0f
        wheelZoom += delta
        if (abs(wheelZoom) >= 1f) {
            val direction = if (wheelZoom > 0f) -1 else 1
            wheelZoom = 0f
            zoom.step(direction, event.x, event.y, announce = false)
        }
        return true
    }

    private fun trackSpeed(dy: Int) {
        val now = SystemClock.uptimeMillis()
        val elapsed = now - lastScrollTime
        lastScrollTime = now
        val rowHeight = getChildAt(0)?.height ?: 0
        if (elapsed > SPEED_WINDOW || rowHeight == 0) {
            rowsPerSecond = 0f
        } else if (elapsed > 0L) {
            rowsPerSecond += (abs(dy) * 1000f / rowHeight / elapsed - rowsPerSecond) * SPEED_SMOOTHING
        }
        if (scrollState != SCROLL_STATE_IDLE && rowsPerSecond <= FAST_ROWS_PER_SECOND) scheduleRefineEmoji(0L)
    }

    fun currentBlock() = adapter.getBlock(firstVisibleRow * spanCount)

    fun getScrollProgress(): Float {
        val range = computeVerticalScrollRange()
        val extent = computeVerticalScrollExtent()
        val offset = computeVerticalScrollOffset()
        val scrollable = range - extent
        if (scrollable <= 0) return 0f
        return (offset.toFloat() / scrollable).coerceIn(0f, 1f)
    }

    fun scrollToProgress(progress: Float, precisionLevel: Int) {
        finishGlide()
        val itemCount = adapter.itemCount
        if (itemCount <= 0) return
        pendingRow = -1
        if (precisionLevel == 2) {
            val range = computeVerticalScrollRange()
            val extent = computeVerticalScrollExtent()
            val scrollable = range - extent
            val rowHeight = range / itemCount
            if (scrollable > 0 && rowHeight > 0) {
                val targetPx = (scrollable * progress.coerceIn(0f, 1f)).toLong()
                val row = (targetPx / rowHeight).toInt().coerceAtMost(itemCount - 1)
                val intraRowOffset = (targetPx - row.toLong() * rowHeight).toInt()
                tableLayoutManager.scrollToPositionWithOffset(row, -intraRowOffset)
                return
            }
        }
        val targetPosition = (itemCount * progress).toInt().coerceIn(0, itemCount - 1)
        tableLayoutManager.scrollToPositionWithOffset(targetPosition, 0)
    }

    fun scrollToPositionInCenter(row: Int, indexInRow: Int) {
        finishGlide()
        val offset = measuredHeight / 2
        tableLayoutManager.scrollToPositionWithOffset(row, offset)
        doOnNextLayout {
            val cell = tableLayoutManager.findViewByPosition(row) as? CharRow ?: return@doOnNextLayout
            cell.highlightChar(indexInRow)
        }
    }

    private var glideListener: GlideListener? = null
    private var caughtGlide = false
    private var glideRow = -1
    private var glideDirection = 0
    private var glideTravel = 0
    private var glideDone = 0
    private var glideOld: Picture? = null
    private var glideShift = 0f
    private val glideSpring = SpringAnimator(
        GLIDE_STIFFNESS,
        minVisibleChange = GLIDE_VISIBLE_CHANGE,
        onUpdate = { applyGlide(it) },
        onEnd = { canceled -> if (!canceled) endGlide(landed = true) },
    )
    val isGliding: Boolean
        get() = glideListener != null

    fun glideTo(row: Int, listener: GlideListener): Int {
        finishGlide()
        stopScroll()
        val rowHeight = getChildAt(0)?.height ?: 0
        val viewport = height - paddingTop - paddingBottom
        val first = tableLayoutManager.findFirstVisibleItemPosition()
        val firstTop = tableLayoutManager.findViewByPosition(first)?.top
        if (!animatorsEnabled || rowHeight <= 0 || viewport <= 0 || firstTop == null || pendingRow >= 0 || zoom?.isActive == true) {
            placeTop(row)
            return 0
        }
        val current = first.toLong() * rowHeight - (firstTop - paddingTop)
        val end = maxOf(0L, adapter.itemCount.toLong() * rowHeight - viewport)
        val target = (row.toLong() * rowHeight).coerceIn(0L, end)
        val distance = target - current
        if (distance == 0L) return 0
        val isFar = abs(distance) > viewport.toLong() * GLIDE_NEAR_VIEWPORTS
        if (isFar && Build.VERSION.SDK_INT in 26..27) {
            placeTop(row)
            return 0
        }
        val direction = if (distance > 0L) 1 else -1
        glideRow = row
        glideDirection = direction
        glideDone = 0
        glideTravel = distance.toInt()
        if (isFar) {
            glideOld = snapshot()
            glideShift = direction * height.toFloat()
            glideTravel = 0
            placeTop(row)
        }
        glideListener = listener
        glideSpring.value = 0f
        glideSpring.velocity = 0f
        glideSpring.animateTo(1f)
        return direction
    }

    private fun snapshot(): Picture {
        val picture = Picture()
        super.draw(picture.beginRecording(width, height))
        picture.endRecording()
        EmojiGlyphs.holdReuse()
        return picture
    }

    private fun applyGlide(progress: Float) {
        val listener = glideListener ?: return
        if (glideOld != null) {
            invalidate()
        } else if (pendingRow < 0) {
            val reached = (glideTravel * progress).toInt()
            scrollBy(0, reached - glideDone)
            glideDone = reached
        }
        listener.onGlide(progress)
    }

    fun finishGlide() {
        if (glideListener == null) return
        glideSpring.cancel()
        if (glideOld == null) placeTop(glideRow)
        endGlide(landed = true)
    }

    private fun catchGlide(): Boolean {
        if (glideListener == null) return false
        if (glideOld != null) {
            finishGlide()
            return true
        }
        glideSpring.cancel()
        endGlide(landed = false)
        return true
    }

    private fun endGlide(landed: Boolean) {
        val listener = glideListener ?: return
        glideListener = null
        val old = glideOld
        glideOld = null
        if (old != null) {
            EmojiGlyphs.resumeReuse()
            invalidate()
        }
        if (landed && old == null && pendingRow < 0) {
            val top = tableLayoutManager.findViewByPosition(glideRow)?.top
            if (top == null || (top != paddingTop && canScrollVertically(if (top > paddingTop) 1 else -1))) placeTop(glideRow)
        }
        scheduleRefineEmoji(SHARPEN_DELAY)
        listener.onGlideEnd(landed)
    }

    override fun draw(canvas: Canvas) {
        val old = glideOld
        if (old == null) {
            super.draw(canvas)
            return
        }
        val shift = glideShift * (1f - glideSpring.value)
        val save = canvas.save()
        canvas.clipRect(0, 0, width, height)
        canvas.save()
        canvas.translate(0f, shift - glideShift)
        canvas.clipRect(0, 0, width, height)
        canvas.drawPicture(old)
        canvas.restore()
        canvas.translate(0f, shift)
        canvas.clipRect(0, 0, width, height)
        super.draw(canvas)
        canvas.restoreToCount(save)
    }

    fun scrollToPositionTop(row: Int, offset: Int = 0) {
        finishGlide()
        placeTop(row, offset)
    }

    private fun placeTop(row: Int, offset: Int = 0) {
        pendingRow = row
        pendingRowOffset = offset
        tableLayoutManager.scrollToPositionWithOffset(row, offset)
    }

    val firstVisibleRow: Int
        get() = if (pendingRow >= 0) pendingRow - pendingRowsAbove() else tableLayoutManager.findFirstVisibleItemPosition()

    val firstVisibleRowOffset: Int
        get() = if (pendingRow >= 0) {
            pendingRowOffset - pendingRowsAbove() * pendingRowHeight()
        } else {
            tableLayoutManager.findViewByPosition(firstVisibleRow)?.let { it.top - paddingTop } ?: 0
        }

    val rowWidth: Int
        get() = width - paddingLeft - paddingRight

    private fun pendingRowHeight() = rowWidth / spanCount

    private fun pendingRowsAbove(): Int {
        val rowHeight = pendingRowHeight()
        return when {
            rowHeight <= 0 -> 0
            pendingRowOffset > 0 -> minOf(pendingRow, (pendingRowOffset + rowHeight - 1) / rowHeight)
            else -> -(-pendingRowOffset / rowHeight)
        }
    }

    private companion object {
        const val SPEED_WINDOW = 100L
        const val SPEED_SMOOTHING = 0.5f
        const val FAST_ROWS_PER_SECOND = 40f
        const val SHARPEN_DELAY = 67L
        const val POOL_EXTRA_ROWS = 4
        const val GLIDE_STIFFNESS = 320f
        const val GLIDE_VISIBLE_CHANGE = 0.0005f
        const val GLIDE_NEAR_VIEWPORTS = 2
    }

    interface GlideListener {
        fun onGlide(progress: Float)
        fun onGlideEnd(landed: Boolean)
    }

    interface Delegate {
        fun onBlockChanged(name: String?)
        fun onScrollProgressChanged(progress: Float)
    }

}
