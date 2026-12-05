package vadiole.unicode.ui.keyboard

import vadiole.unicode.data.lowerBound

class KeyboardTable private constructor(
    val storage: IntArray,
    val hidesControls: Boolean,
    private val lead: Int,
    private val gapStart: Int,
    private val gapSize: Int,
) {
    val size = storage.size - lead - gapSize

    fun tableIndex(index: Int): Int {
        val shifted = index + lead
        return if (shifted >= gapStart) shifted + gapSize else shifted
    }

    fun keyboardIndex(tableIndex: Int): Int = when {
        tableIndex < lead -> 0
        tableIndex < gapStart -> tableIndex - lead
        tableIndex < gapStart + gapSize -> gapStart - lead
        else -> tableIndex - lead - gapSize
    }

    fun row(row: Int, spanCount: Int): IntArray {
        val first = row * spanCount
        val out = IntArray(maxOf(0, minOf(spanCount, size - first)))
        for (column in out.indices) out[column] = storage[tableIndex(first + column)]
        return out
    }

    fun codePointAt(row: Int, spanCount: Int): Int {
        val index = row * spanCount
        return if (row < 0 || index >= size) KeyboardResume.NO_ANCHOR else storage[tableIndex(index)]
    }

    fun rowOf(codePoint: Int, spanCount: Int): Int = if (size == 0) 0 else minOf(keyboardIndex(storage.lowerBound(codePoint)), size - 1) / spanCount

    fun isFor(storage: IntArray, hidesControls: Boolean) = storage === this.storage && hidesControls == this.hidesControls

    companion object {
        private const val C0_END = 0x20
        private const val DEL = 0x7F
        private const val C1_END = 0xA0

        fun of(storage: IntArray, hidesControls: Boolean): KeyboardTable {
            if (!hidesControls) return KeyboardTable(storage, false, 0, storage.size, 0)
            val gapStart = storage.lowerBound(DEL)
            return KeyboardTable(storage, true, storage.lowerBound(C0_END), gapStart, storage.lowerBound(C1_END) - gapStart)
        }
    }
}
