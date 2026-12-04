package vadiole.unicode.ui.table

import android.content.Context
import android.view.ViewGroup
import vadiole.unicode.ui.common.exactly

class ZoomGridLayer(context: Context) : ViewGroup(context) {
    var count = 0
        private set
    var index = -1
        private set
    var originRow = 0
        private set
    var originTop = 0
        private set
    var rowHeight = 0
        private set
    var rowCount = 0
        private set
    var firstRow = 0
        private set
    var lastRow = -1
        private set
    var boundCount = 0
        private set
    var placedScale = 1f
    var placedX = 0f
    var placedY = 0f
    private var rowLeft = 0
    private var rowWidth = 0
    private var boundRow = IntArray(0)
    private var queueCursor = 0

    init {
        clipChildren = false
    }

    fun addRow(row: CharRow) {
        addViewInLayout(row, -1, generateDefaultLayoutParams(), true)
        if (boundRow.size < childCount) boundRow = boundRow.copyOf(childCount + 8).also { it.fill(-1, boundRow.size, it.size) }
    }

    fun assign(count: Int, index: Int, originRow: Int, originTop: Int, rowLeft: Int, rowWidth: Int, rowHeight: Int, rowCount: Int, bandHeight: Int) {
        val sameRows = count == this.count && rowHeight == this.rowHeight
        this.count = count
        this.index = index
        this.originRow = originRow
        this.originTop = originTop
        this.rowHeight = rowHeight
        this.rowCount = rowCount
        this.rowLeft = rowLeft
        this.rowWidth = rowWidth
        val above = if (originTop > 0) (originTop + rowHeight - 1) / rowHeight else -(-originTop / rowHeight)
        firstRow = (originRow - above).coerceAtLeast(0)
        val below = (bandHeight - originTop + rowHeight - 1) / rowHeight - 1
        lastRow = (originRow + below).coerceAtMost(rowCount - 1)
        queueCursor = 0
        boundCount = 0
        for (child in 0 until childCount) {
            val row = boundRow[child]
            if (row < 0) continue
            val view = getChildAt(child) as CharRow
            if (sameRows && row in firstRow..lastRow) {
                view.offsetTopAndBottom(rowTopLocal(row) - view.top)
                boundCount++
            } else {
                unbind(child, view)
            }
        }
    }

    fun fit(view: CharRow) {
        if (view.left == rowLeft && view.width == rowWidth && view.height == rowHeight && view.columns == count) return
        view.setColumns(count)
        view.measure(exactly(rowWidth), exactly(rowHeight))
        view.layout(rowLeft, view.top, rowLeft + rowWidth, view.top + rowHeight)
    }

    fun nextDeferredRow(): CharRow? {
        for (child in 0 until childCount) {
            if (boundRow[child] < 0) continue
            val view = getChildAt(child) as CharRow
            if (view.spritesDeferred) return view
        }
        return null
    }

    private fun unbind(child: Int, view: CharRow) {
        boundRow[child] = -1
        view.recycle()
        view.invalidate()
    }

    fun rowTopLocal(row: Int) = originTop + (row - originRow) * rowHeight

    fun childFor(row: Int) = getChildAt(row % childCount) as CharRow

    fun isBound(row: Int) = boundRow[row % childCount] == row

    fun boundRowAt(child: Int) = boundRow[child]

    fun markBound(row: Int) {
        val child = row % childCount
        if (boundRow[child] != row) boundCount++
        boundRow[child] = row
    }

    fun nextQueuedRow(): Int {
        val span = maxOf(originRow - firstRow, lastRow - originRow)
        while (true) {
            val cursor = queueCursor
            val offset = queueOffset(cursor)
            if (offset > span || -offset > span) return -1
            queueCursor++
            val row = originRow + offset
            if (row in firstRow..lastRow && !isBound(row)) return row
        }
    }

    fun release() {
        count = 0
        index = -1
        boundCount = 0
        lastRow = -1
        for (child in 0 until childCount) {
            val view = getChildAt(child) as CharRow
            if (boundRow[child] >= 0 || view.size > 0) unbind(child, view)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) = Unit

    companion object {
        fun queueOffset(step: Int) = if (step and 1 == 0) -(step shr 1) else (step + 1) shr 1
    }
}
