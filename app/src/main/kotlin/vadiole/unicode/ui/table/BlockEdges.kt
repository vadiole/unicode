package vadiole.unicode.ui.table

import vadiole.unicode.data.lowerBound

class BlockEdges {
    var titles = BlockTitles.EMPTY
        private set
    var startMask = 0L
        private set
    var lastBlock = NONE
        private set
    var nextReach = 0
        private set
    var nextStart = NONE
        private set
    var carriedStart = NONE
        private set
    var carriedBlock = NONE
        private set
    var carriedReach = 0
        private set
    val isEmpty: Boolean
        get() = startMask == 0L && nextStart == NONE && carriedStart == NONE
    val lastStart: Int
        get() = 63 - java.lang.Long.numberOfLeadingZeros(startMask)

    fun isStart(column: Int) = startMask ushr column and 1L != 0L

    fun clear() {
        startMask = 0L
        lastBlock = NONE
        nextReach = 0
        nextStart = NONE
        carriedStart = NONE
        carriedBlock = NONE
        carriedReach = 0
    }

    fun updateSection(titles: BlockTitles, row: Int, rowCount: Int) {
        clear()
        this.titles = titles
        if (row == 0) startMask = 1L
        if (row == rowCount - 1) nextStart = 0
    }

    fun update(titles: BlockTitles, chars: IntArray, row: Int, columns: Int, namesFirst: Boolean) {
        clear()
        this.titles = titles
        val from = row * columns
        val to = minOf(from + columns, chars.size)
        if (titles.size == 0 || from >= to) return
        var position = if (namesFirst) from else maxOf(from, 1)
        var block = if (position == 0) NONE else titles.lastStartedAt(chars[position - 1])
        if (from > 0 && block >= 0) findCarried(chars, from, columns, block)
        val nextTo = minOf(to + columns, chars.size)
        while (position < nextTo && block + 1 < titles.size && chars[nextTo - 1] >= titles.starts[block + 1]) {
            while (chars[position] < titles.starts[block + 1]) position++
            while (block + 1 < titles.size && titles.starts[block + 1] <= chars[position]) block++
            if (chars[position] <= titles.ends[block]) {
                if (position >= to) {
                    nextStart = position - to
                    break
                }
                startMask = startMask or (1L shl position - from)
                lastBlock = block
            }
            position++
        }
        if (lastBlock != NONE) nextReach = reach(chars, from + columns, columns, lastBlock)
    }

    private fun findCarried(chars: IntArray, from: Int, columns: Int, block: Int) {
        val previous = maxOf(from - columns, 1)
        val blockStart = titles.starts[block]
        if (chars[previous - 1] >= blockStart) return
        val start = chars.lowerBound(blockStart, previous, from)
        if (chars[start] > titles.ends[block]) return
        carriedStart = start - (from - columns)
        carriedBlock = block
        carriedReach = reach(chars, from, columns, block)
    }

    private fun reach(chars: IntArray, from: Int, columns: Int, block: Int): Int =
        if (from >= chars.size) 0 else chars.lowerBound(titles.ends[block] + 1, from, minOf(from + columns, chars.size)) - from

    companion object {
        const val NONE = -1
    }
}
