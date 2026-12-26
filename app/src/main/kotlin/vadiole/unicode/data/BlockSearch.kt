package vadiole.unicode.data

import vadiole.unicode.search.SearchTokens

class BlockSearch(private val blocks: Array<Block>) {
    class Result(val positions: IntArray, val tokens: Array<String>)

    private val names = Array(blocks.size) { words(blocks[it].name) }
    private val aliases = Array(blocks.size) { words(BlockAliases.of(blocks[it].name, family = false)) }
    private val familyAliases = Array(blocks.size) { words(BlockAliases.of(blocks[it].name, family = true)) }

    fun search(query: String): Result? {
        val text = query.trim()
        if (text.isEmpty()) return null
        val tokens = words(text)
        val bands = IntArray(blocks.size) { if (tokens.isEmpty()) NONE else band(it, tokens) }
        val code = if (tokens.isEmpty()) Code(text.codePointAt(0), isCertain = true) else codePoint(text)
        if (code != null) {
            val holder = blocks.indexOfFirst { code.value in it.start..it.end }
            if (holder >= 0 && (code.isCertain || bands[holder] == NONE)) bands[holder] = if (code.isCertain) HOLDER else GUESSED_HOLDER
        }
        var count = 0
        val positions = IntArray(bands.count { it != NONE })
        for (band in HOLDER..GUESSED_HOLDER) {
            for (index in bands.indices) if (bands[index] == band) positions[count++] = index
        }
        return Result(positions, tokens)
    }

    private fun band(index: Int, tokens: Array<String>): Int {
        val name = names[index]
        var band = if (name.isNotEmpty() && name[0].startsWith(tokens[0])) NAME_START else WORD_START
        var next = 0
        for (token in tokens) {
            var word = next
            while (word < name.size && !name[word].startsWith(token)) word++
            val tokenBand = when {
                word < name.size -> WORD_START
                token.length >= MIN_ALIAS && aliases[index].any { it.startsWith(token) } -> ALIAS
                token.length >= MIN_ALIAS && familyAliases[index].any { it.startsWith(token) } -> FAMILY_ALIAS
                token.length >= MIN_INSIDE && name.any { it.contains(token) } -> INSIDE
                else -> return NONE
            }
            if (tokenBand == WORD_START) next = word + 1 else band = maxOf(band, tokenBand)
        }
        return band
    }

    private class Code(val value: Int, val isCertain: Boolean)

    private fun codePoint(text: String): Code? {
        val first = text.codePointAt(0)
        val firstEnd = Character.charCount(first)
        var rest = firstEnd
        while (rest < text.length) {
            val codePoint = text.codePointAt(rest)
            if (SearchTokens.typeOf(codePoint) != SearchTokens.MARK) break
            rest += Character.charCount(codePoint)
        }
        val isPlain = first < 0x80 && SearchTokens.typeOf(first) == SearchTokens.WORD
        if (rest == text.length && !isPlain) return Code(first, isCertain = true)

        val isPrefixed = text.startsWith("u+", ignoreCase = true) || text.startsWith("0x", ignoreCase = true)
        val digits = if (isPrefixed) text.substring(2) else text
        val minDigits = if (isPrefixed) 1 else MIN_BARE_DIGITS
        if (digits.length !in minDigits..MAX_DIGITS || digits.any { Character.digit(it, 16) < 0 || it.code >= 0x80 }) return null
        val value = digits.toInt(16)
        if (value > Character.MAX_CODE_POINT) return null
        return Code(value, isPrefixed || digits.any { it in '0'..'9' })
    }

    companion object {
        private const val NONE = -1
        private const val HOLDER = 0
        private const val NAME_START = 1
        private const val WORD_START = 2
        private const val ALIAS = 3
        private const val FAMILY_ALIAS = 4
        private const val INSIDE = 5
        private const val GUESSED_HOLDER = 6
        private const val MIN_ALIAS = 2
        private const val MIN_INSIDE = 3
        private const val MIN_BARE_DIGITS = 4
        private const val MAX_DIGITS = 6

        fun words(text: String): Array<String> {
            val words = ArrayList<String>()
            val word = StringBuilder()
            var index = 0
            while (index < text.length) {
                val codePoint = text.codePointAt(index)
                index += Character.charCount(codePoint)
                when (SearchTokens.typeOf(codePoint)) {
                    SearchTokens.WORD -> {
                        val folded = SearchTokens.fold(codePoint)
                        word.appendCodePoint(folded and SearchTokens.FIRST_MASK)
                        if (folded ushr SearchTokens.SECOND_SHIFT != 0) word.appendCodePoint(folded ushr SearchTokens.SECOND_SHIFT)
                    }
                    SearchTokens.MARK -> Unit
                    else -> if (word.isNotEmpty()) {
                        words.add(word.toString())
                        word.setLength(0)
                    }
                }
            }
            if (word.isNotEmpty()) words.add(word.toString())
            return words.toTypedArray()
        }
    }
}
