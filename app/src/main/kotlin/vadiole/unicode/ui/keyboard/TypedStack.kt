package vadiole.unicode.ui.keyboard

internal class TypedStack {
    private val lengths = IntArray(CAPACITY)
    private var size = 0
    private var end = UNKNOWN
    private val pending = IntArray(CAPACITY)
    private val pendingTyped = BooleanArray(CAPACITY)
    private var pendingHead = 0
    private var pendingSize = 0
    private var unconfirmed = 0

    val isEmpty: Boolean
        get() = size == 0

    fun clear() {
        size = 0
        end = UNKNOWN
        pendingHead = 0
        pendingSize = 0
        unconfirmed = 0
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
        expect(start + length, typed = true)
    }

    fun deleted(): Boolean {
        if (size == 0) return false
        if (unconfirmed > 0) {
            clear()
            return false
        }
        expect(end - lengths[--size], typed = false)
        return true
    }

    fun onSelection(start: Int, end: Int) {
        if (start == end) {
            for (i in 0 until pendingSize) {
                if (pending[(pendingHead + i) % CAPACITY] != start) continue
                for (j in 0..i) if (pendingTyped[(pendingHead + j) % CAPACITY]) unconfirmed--
                pendingHead = (pendingHead + i + 1) % CAPACITY
                pendingSize -= i + 1
                return
            }
            if (start == this.end) return
        }
        clear()
    }

    private fun expect(position: Int, typed: Boolean) {
        if (pendingSize == CAPACITY) {
            clear()
            return
        }
        end = position
        val slot = (pendingHead + pendingSize) % CAPACITY
        pending[slot] = position
        pendingTyped[slot] = typed
        pendingSize++
        if (typed) unconfirmed++
    }

    private companion object {
        const val CAPACITY = 64
        const val UNKNOWN = -1
    }
}
