package vadiole.unicode.ui.keyboard

internal class SequenceCells {
    private val ids = HashMap<String, Int>()
    private val texts = ArrayList<String>()

    fun cells(entries: List<String>): IntArray = IntArray(entries.size) { index ->
        val text = entries[index]
        val codePoint = text.codePointAt(0)
        if (Character.charCount(codePoint) == text.length) codePoint else idOf(text)
    }

    fun idOf(text: String): Int = ids.getOrPut(text) {
        texts += text
        FIRST + texts.lastIndex
    }

    fun textOf(cell: Int): String? = if (isSequence(cell)) texts.getOrNull(cell - FIRST) else null

    companion object {
        const val FIRST = 0x110000

        fun isSequence(cell: Int): Boolean = cell >= FIRST
    }
}
