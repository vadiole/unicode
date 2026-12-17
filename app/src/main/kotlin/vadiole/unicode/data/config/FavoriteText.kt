package vadiole.unicode.data.config

import java.util.Locale

object FavoriteText {
    private const val ZERO_WIDTH_JOINER = 0x200D
    private const val NAME_SEPARATOR = " + "
    private const val FLAG_PREFIX = "FLAG: "
    private const val REGIONAL_INDICATOR_A = 0x1F1E6
    private const val REGIONAL_INDICATOR_Z = 0x1F1FF
    private const val WAVING_BLACK_FLAG = 0x1F3F4
    private const val TAG_BASE = 0xE0000
    private const val CANCEL_TAG = 0xE007F
    private val subdivisions = mapOf("GB-ENG" to "ENGLAND", "GB-SCT" to "SCOTLAND", "GB-WLS" to "WALES")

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
        flagName(text)?.let { return it }
        val parts = namedCodePoints(text).map { nameOf(it) ?: return null }
        return parts.joinToString(NAME_SEPARATOR)
    }

    fun flagName(text: String): String? {
        val codePoints = codePoints(text)
        val region = regionOf(codePoints) ?: subdivisionOf(codePoints) ?: return null
        return FLAG_PREFIX + (placeName(region) ?: region)
    }

    private fun regionOf(codePoints: IntArray): String? {
        if (codePoints.size != 2 || codePoints.any { it !in REGIONAL_INDICATOR_A..REGIONAL_INDICATOR_Z }) return null
        return String(CharArray(2) { 'A' + (codePoints[it] - REGIONAL_INDICATOR_A) })
    }

    private fun subdivisionOf(codePoints: IntArray): String? {
        if (codePoints.size < 5 || codePoints.first() != WAVING_BLACK_FLAG || codePoints.last() != CANCEL_TAG) return null
        val tag = StringBuilder()
        for (index in 1 until codePoints.lastIndex) {
            val char = (codePoints[index] - TAG_BASE).toChar()
            if (char !in 'a'..'z' && char !in '0'..'9') return null
            tag.append(char.uppercaseChar())
        }
        return tag.insert(2, '-').toString()
    }

    private fun placeName(code: String): String? {
        subdivisions[code]?.let { return it }
        if (code.length != 2) return null
        val country = Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.ENGLISH)
        return country.takeIf { it.isNotEmpty() && it != code }?.uppercase(Locale.ROOT)
    }

    private fun isNamed(codePoint: Int): Boolean =
        codePoint != ZERO_WIDTH_JOINER && codePoint !in 0xFE00..0xFE0F && codePoint !in 0xE0020..0xE007F && codePoint !in 0xE0100..0xE01EF
}
