package vadiole.unicode.ui.keyboard

class KeyboardSearchSizing(val resultRows: Int, val keyHeight: Int, val digitHeight: Int, val slack: Int, val height: Int) {
    companion object {
        const val LETTER_ROWS = 3
        const val DIGIT_SHARE = 0.75f

        fun fit(height: Int, fixed: Int, rowHeight: Int, keyHeight: Int, minKeyHeight: Int, maxKeyHeight: Int): KeyboardSearchSizing {
            val room = height - fixed
            var rows = 1
            while (room - (rows + 1) * rowHeight >= keysHeight(keyHeight)) rows++
            val key = ((room - rows * rowHeight) / (LETTER_ROWS + DIGIT_SHARE)).toInt().coerceIn(minKeyHeight, maxKeyHeight)
            val keys = keysHeight(key)
            val slack = (room - rows * rowHeight - keys).coerceAtLeast(0)
            return KeyboardSearchSizing(rows, key, digitHeight(key), slack, fixed + rows * rowHeight + keys + slack)
        }

        fun minHeight(fixed: Int, rowHeight: Int, minKeyHeight: Int): Int = fixed + rowHeight + keysHeight(minKeyHeight)

        private fun digitHeight(keyHeight: Int): Int = (keyHeight * DIGIT_SHARE).toInt()

        private fun keysHeight(keyHeight: Int): Int = LETTER_ROWS * keyHeight + digitHeight(keyHeight)
    }
}
