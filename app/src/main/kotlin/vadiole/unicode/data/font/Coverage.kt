package vadiole.unicode.data.font

class Coverage(private val bounds: IntArray) {
    val rangeCount: Int
        get() = bounds.size / 2

    fun first(range: Int) = bounds[range * 2]

    fun last(range: Int) = bounds[range * 2 + 1]

    fun contains(codePoint: Int): Boolean {
        var low = 0
        var high = rangeCount - 1
        while (low <= high) {
            val middle = (low + high) ushr 1
            when {
                codePoint < first(middle) -> high = middle - 1
                codePoint > last(middle) -> low = middle + 1
                else -> return true
            }
        }
        return false
    }

    fun sample(limit: Int): IntArray {
        val step = maxOf(1, (rangeCount + limit - 1) / limit)
        return IntArray((rangeCount + step - 1) / step) { first(it * step) }
    }

    class Builder {
        private var bounds = IntArray(256)
        private var size = 0

        fun add(first: Int, last: Int = first) {
            if (first > last) return
            if (size > 0 && first <= bounds[size - 1]) throw UnreadableFontException("unsorted characters")
            if (size > 0 && first == bounds[size - 1] + 1) {
                bounds[size - 1] = last
                return
            }
            if (size == bounds.size) bounds = bounds.copyOf(size * 2)
            bounds[size++] = first
            bounds[size++] = last
        }

        fun build() = Coverage(bounds.copyOf(size))
    }
}
