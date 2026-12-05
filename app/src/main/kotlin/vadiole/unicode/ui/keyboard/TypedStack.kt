package vadiole.unicode.ui.keyboard

internal class TypedStack {
    private val lengths = IntArray(CAPACITY)
    private var size = 0
    private var end = UNKNOWN
    private val pending = IntArray(CAPACITY)
    private var pendingHead = 0
    private var pendingSize = 0

    val isEmpty: Boolean
        get() = size == 0

    fun clear() {
        size = 0
        end = UNKNOWN
        pendingHead = 0
        pendingSize = 0
    }

    fun typed(length: Int, cursor: Int) {
        val start = if (end != UNKNOWN) end else cursor
        if (start < 0) {
            clear()
            return
        }
        if (size == CAPACITY) {
            lengths.copyInto(lengths, 0, 1, CAPACITY)
            size--
        }
        lengths[size++] = length
        expect(start + length)
    }

    fun deleted(): Boolean {
        if (size == 0) return false
        expect(end - lengths[--size])
        return true
    }

    fun onSelection(start: Int, end: Int) {
        if (start == end) {
            for (i in 0 until pendingSize) {
                if (pending[(pendingHead + i) % CAPACITY] != start) continue
                pendingHead = (pendingHead + i + 1) % CAPACITY
                pendingSize -= i + 1
                return
            }
            if (start == this.end) return
        }
        clear()
    }

    private fun expect(position: Int) {
        if (pendingSize == CAPACITY) {
            clear()
            return
        }
        end = position
        pending[(pendingHead + pendingSize) % CAPACITY] = position
        pendingSize++
    }

    private companion object {
        const val CAPACITY = 64
        const val UNKNOWN = -1
    }
}
