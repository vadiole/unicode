package vadiole.unicode.ui.keyboard

class KeyboardSearchSizing(val resultRows: Int, val keyHeight: Int, val digitHeight: Int, val slack: Int, val height: Int) {
    companion object {
        const val LETTER_ROWS = 3
        const val DIGIT_SHARE = 0.75f
        const val SEARCH_ROWS = 2
        const val SEARCH_MAX_ROWS = 3
        const val PEEK_COLUMN = 0.5f

        fun fit(height: Int, fixed: Int, rowHeight: Int, rows: IntRange, keyHeight: Int, minKeyHeight: Int, maxKeyHeight: Int): KeyboardSearchSizing {
            val room = height - fixed
            var count = rows.first
            while (count < rows.last && room - (count + 1) * rowHeight >= keysHeight(keyHeight)) count++
            val key = ((room - count * rowHeight) / (LETTER_ROWS + DIGIT_SHARE)).toInt().coerceIn(minKeyHeight, maxKeyHeight)
            val keys = keysHeight(key)
            val slack = (room - count * rowHeight - keys).coerceAtLeast(0)
            return KeyboardSearchSizing(count, key, digitHeight(key), slack, fixed + count * rowHeight + keys + slack)
        }

        fun minHeight(fixed: Int, rowHeight: Int, rows: Int, minKeyHeight: Int): Int = fixed + rows * rowHeight + keysHeight(minKeyHeight)

        fun searchRows(maxHeight: Int, fixed: Int, rowHeight: Int, minKeyHeight: Int): IntRange {
            val first = if (minHeight(fixed, rowHeight, SEARCH_ROWS, minKeyHeight) <= maxHeight) SEARCH_ROWS else 1
            return first..SEARCH_MAX_ROWS
        }

        fun cellSize(gridCell: Int, columns: Int): Int = (gridCell * columns / (columns + PEEK_COLUMN)).toInt()

        private fun digitHeight(keyHeight: Int): Int = (keyHeight * DIGIT_SHARE).toInt()

        private fun keysHeight(keyHeight: Int): Int = LETTER_ROWS * keyHeight + digitHeight(keyHeight)
    }
}
