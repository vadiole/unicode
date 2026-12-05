package vadiole.unicode.data.config

import java.util.Locale

object FavoriteText {
    private const val ZERO_WIDTH_JOINER = 0x200D
    private const val NAME_SEPARATOR = " + "

    fun codePoints(text: String): IntArray {
        val result = IntArray(text.codePointCount(0, text.length))
        var offset = 0
        for (index in result.indices) {
            result[index] = text.codePointAt(offset)
            offset += Character.charCount(result[index])
        }
        return result
    }

    fun codes(text: String): String = codePoints(text).joinToString(" ") { code(it) }

    fun code(codePoint: Int): String = "U+" + Integer.toHexString(codePoint).uppercase(Locale.ROOT).padStart(4, '0')

    fun shortCode(text: String): String {
        val named = namedCodePoints(text)
        val first = code(named.firstOrNull() ?: text.codePointAt(0))
        return if (named.size > 1) "$first +${named.size - 1}" else first
    }

    fun namedCodePoints(text: String): List<Int> = codePoints(text).filter(::isNamed)

    fun name(text: String, nameOf: (Int) -> String?): String? {
        val parts = namedCodePoints(text).map { nameOf(it) ?: return null }
        return parts.joinToString(NAME_SEPARATOR)
    }

    private fun isNamed(codePoint: Int): Boolean = codePoint != ZERO_WIDTH_JOINER && codePoint !in 0xFE00..0xFE0F && codePoint !in 0xE0100..0xE01EF
}
