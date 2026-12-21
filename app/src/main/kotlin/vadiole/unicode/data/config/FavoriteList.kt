package vadiole.unicode.data.config

class FavoriteList private constructor(private var items: Array<String>) {
    private var codePoints: IntArray = singleCodePoints(items)
    private var sorted: IntArray = codePoints.copyOf().apply { sort() }
    private var lastRemovedText: String? = null
    private var lastRemovedIndex = -1

    val size: Int
        get() = items.size

    constructor() : this(emptyArray())

    fun entries(): List<String> = items.toList()

    fun codePoints(): IntArray = codePoints

    fun sortedCodePoints(): IntArray = sorted

    fun contains(codePoint: Int): Boolean = sorted.binarySearch(codePoint) >= 0

    fun indexOf(text: String): Int = items.indexOf(text)

    fun add(text: String): Int {
        val index = if (text == lastRemovedText) lastRemovedIndex.coerceAtMost(items.size) else items.size
        return insertAt(text, index)
    }

    fun insert(text: String, index: Int): Int = insertAt(text, index.coerceIn(0, items.size))

    fun remove(text: String): Int {
        val index = items.indexOf(text)
        if (index < 0) return -1
        publish(Array(items.size - 1) { if (it < index) items[it] else items[it + 1] })
        lastRemovedText = text
        lastRemovedIndex = index
        return index
    }

    fun move(from: Int, to: Int): Boolean {
        if (from !in items.indices || to !in items.indices) throw IndexOutOfBoundsException("move($from, $to) in $size")
        if (from == to) return false
        val next = items.copyOf()
        val moved = next[from]
        if (from < to) System.arraycopy(next, from + 1, next, from, to - from) else System.arraycopy(next, to, next, to + 1, from - to)
        next[to] = moved
        publish(next)
        clearLastRemoved()
        return true
    }

    fun encode(): String = buildString {
        items.forEachIndexed { index, text ->
            if (index > 0) append(ENTRY_SEPARATOR)
            var offset = 0
            while (offset < text.length) {
                val codePoint = text.codePointAt(offset)
                if (offset > 0) append(CODE_POINT_SEPARATOR)
                append(codePoint)
                offset += Character.charCount(codePoint)
            }
        }
    }

    private fun insertAt(text: String, index: Int): Int {
        require(text.isNotEmpty())
        if (items.contains(text)) return ALREADY
        if (items.size >= MAX) return FULL
        publish(Array(items.size + 1) { if (it < index) items[it] else if (it == index) text else items[it - 1] })
        clearLastRemoved()
        return index
    }

    private fun publish(next: Array<String>) {
        val nextCodePoints = singleCodePoints(next)
        items = next
        codePoints = nextCodePoints
        sorted = nextCodePoints.copyOf().apply { sort() }
    }

    private fun clearLastRemoved() {
        lastRemovedText = null
        lastRemovedIndex = -1
    }

    class Decoded(val list: FavoriteList, val dropped: Int)

    companion object {
        const val MAX = 200
        const val ALREADY = -1
        const val FULL = -2
        private const val ENTRY_SEPARATOR = ','
        private const val CODE_POINT_SEPARATOR = '+'

        fun decode(raw: String?): Decoded {
            if (raw.isNullOrEmpty()) return Decoded(FavoriteList(), 0)
            val entries = LinkedHashSet<String>()
            var dropped = 0
            for (part in raw.split(ENTRY_SEPARATOR)) {
                val text = parseEntry(part)
                if (text == null || entries.size >= MAX || !entries.add(text)) dropped++
            }
            return Decoded(FavoriteList(entries.toTypedArray()), dropped)
        }

        fun keepRemoved(entries: List<String>, shown: List<String>, removed: Set<String>): List<String> {
            val live = entries.toHashSet()
            val kept = removed.filterTo(HashSet()) { it !in live }
            if (kept.isEmpty()) return entries
            val after = HashMap<String?, ArrayList<String>>()
            var anchor: String? = null
            for (text in shown) {
                if (text in kept) after.getOrPut(anchor) { ArrayList() }.add(text) else if (text in live) anchor = text
            }
            val result = ArrayList<String>(entries.size + kept.size)
            after[null]?.let(result::addAll)
            for (text in entries) {
                result.add(text)
                after[text]?.let(result::addAll)
            }
            return result
        }

        private fun parseEntry(part: String): String? {
            if (part.isEmpty()) return null
            val builder = StringBuilder()
            for (value in part.split(CODE_POINT_SEPARATOR)) {
                val codePoint = value.toIntOrNull() ?: return null
                if (!Character.isValidCodePoint(codePoint)) return null
                builder.appendCodePoint(codePoint)
            }
            return builder.toString()
        }

        private fun singleCodePoints(items: Array<String>): IntArray {
            var count = 0
            for (text in items) if (isSingle(text)) count++
            val result = IntArray(count)
            var index = 0
            for (text in items) if (isSingle(text)) result[index++] = text.codePointAt(0)
            return result
        }

        private fun isSingle(text: String) = text.isNotEmpty() && Character.charCount(text.codePointAt(0)) == text.length
    }
}
