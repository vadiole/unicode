package vadiole.unicode.ui.keyboard

class KeyboardSearchSizing(val resultRows: Int, val keyHeight: Int) {
    fun rowsIn(height: Int, rowHeight: Int): Int = if (rowHeight <= 0) resultRows else maxOf(resultRows, height / rowHeight)

    companion object {
        const val MAX_RESULT_ROWS = 2

        fun fit(budget: Int, fixed: Int, rowHeight: Int, keyRows: Int, keyHeight: Int, minKeyHeight: Int): KeyboardSearchSizing {
            var rows = MAX_RESULT_ROWS
            while (rows > 1 && fixed + rows * rowHeight + keyRows * keyHeight > budget) rows--
            val room = (budget - fixed - rows * rowHeight) / keyRows
            return KeyboardSearchSizing(rows, room.coerceIn(minKeyHeight, keyHeight))
        }
    }
}
