package vadiole.unicode.ui.keyboard

import androidx.annotation.StringRes
import java.text.BreakIterator
import vadiole.unicode.R

enum class CaseMode { BOTH, UPPER_ONLY, LOWER_ONLY }

enum class LetterStyle(val id: String, val caseMode: CaseMode, @StringRes val title: Int) {
    PLAIN("plain", CaseMode.BOTH, R.string.letter_style_plain),
    BOLD("bold", CaseMode.BOTH, R.string.letter_style_bold),
    ITALIC("italic", CaseMode.BOTH, R.string.letter_style_italic),
    BOLD_ITALIC("bold_italic", CaseMode.BOTH, R.string.letter_style_bold_italic),
    SCRIPT("script", CaseMode.BOTH, R.string.letter_style_script),
    BOLD_SCRIPT("bold_script", CaseMode.BOTH, R.string.letter_style_bold_script),
    FRAKTUR("fraktur", CaseMode.BOTH, R.string.letter_style_fraktur),
    BOLD_FRAKTUR("bold_fraktur", CaseMode.BOTH, R.string.letter_style_bold_fraktur),
    DOUBLE_STRUCK("double_struck", CaseMode.BOTH, R.string.letter_style_double_struck),
    SMALL_CAPS("small_caps", CaseMode.BOTH, R.string.letter_style_small_caps),
    CIRCLED("circled", CaseMode.BOTH, R.string.letter_style_circled),
    NEGATIVE_CIRCLED("negative_circled", CaseMode.UPPER_ONLY, R.string.letter_style_negative_circled),
    SQUARED("squared", CaseMode.UPPER_ONLY, R.string.letter_style_squared),
    FULLWIDTH("fullwidth", CaseMode.BOTH, R.string.letter_style_fullwidth),
    SUPERSCRIPT("superscript", CaseMode.BOTH, R.string.letter_style_superscript),
    SUBSCRIPT("subscript", CaseMode.LOWER_ONLY, R.string.letter_style_subscript),
    SANS("sans", CaseMode.BOTH, R.string.letter_style_sans),
    SANS_BOLD("sans_bold", CaseMode.BOTH, R.string.letter_style_sans_bold),
    SANS_ITALIC("sans_italic", CaseMode.BOTH, R.string.letter_style_sans_italic),
    SANS_BOLD_ITALIC("sans_bold_italic", CaseMode.BOTH, R.string.letter_style_sans_bold_italic),
    MONOSPACE("monospace", CaseMode.BOTH, R.string.letter_style_monospace),
    UPSIDE_DOWN("upside_down", CaseMode.BOTH, R.string.letter_style_upside_down);

    val isReversed: Boolean
        get() = this == UPSIDE_DOWN

    val hasCase: Boolean
        get() = caseMode == CaseMode.BOTH

    val sample: Char
        get() = if (caseMode == CaseMode.LOWER_ONLY) 'a' else 'A'

    val base: IntArray by lazy(LazyThreadSafetyMode.NONE) { LetterStyles.build(this) }

    companion object {
        val DEFAULT = BOLD

        fun of(id: String): LetterStyle? = values().firstOrNull { it.id == id }
    }
}

object LetterStyles {
    const val SIZE = 128
    const val PUNCTUATION = ",.'-?!/|&"
    private const val FULLWIDTH_PUNCTUATION = "，．＇－？！／｜＆"
    private const val IDEOGRAPHIC_SPACE = 0x3000
    private const val MAX_MISSING_LETTERS = 3
    private const val MATH_START = 0x1D400
    private val LETTERLIKE = 0x2100..0x214F
    private val CIRCLED_LETTERS = 0x24B6..0x24E9
    private val ENCLOSED_LETTERS = 0x1F130..0x1F189

    private val SMALL_CAPS = intArrayOf(
        0x1D00, 0x0299, 0x1D04, 0x1D05, 0x1D07, 0xA730, 0x0262, 0x029C, 0x026A, 0x1D0A, 0x1D0B, 0x029F, 0x1D0D,
        0x0274, 0x1D0F, 0x1D18, 0xA7AF, 0x0280, 0xA731, 0x1D1B, 0x1D1C, 0x1D20, 0x1D21, 0, 0x028F, 0x1D22,
    )
    private val SUPERSCRIPT_SMALL = intArrayOf(
        0x1D43, 0x1D47, 0x1D9C, 0x1D48, 0x1D49, 0x1DA0, 0x1D4D, 0x02B0, 0x2071, 0x02B2, 0x1D4F, 0x02E1, 0x1D50,
        0x207F, 0x1D52, 0x1D56, 0x107A5, 0x02B3, 0x02E2, 0x1D57, 0x1D58, 0x1D5B, 0x02B7, 0x02E3, 0x02B8, 0x1DBB,
    )
    private val SUPERSCRIPT_CAPITAL = intArrayOf(
        0x1D2C, 0x1D2E, 0, 0x1D30, 0x1D31, 0, 0x1D33, 0x1D34, 0x1D35, 0x1D36, 0x1D37, 0x1D38, 0x1D39,
        0x1D3A, 0x1D3C, 0x1D3E, 0, 0x1D3F, 0, 0x1D40, 0x1D41, 0x2C7D, 0x1D42, 0, 0, 0,
    )
    private val SUPERSCRIPT_DIGITS = intArrayOf(0x2070, 0x00B9, 0x00B2, 0x00B3, 0x2074, 0x2075, 0x2076, 0x2077, 0x2078, 0x2079)
    private val SUBSCRIPT_SMALL = intArrayOf(
        0x2090, 0, 0, 0, 0x2091, 0, 0, 0x2095, 0x1D62, 0x2C7C, 0x2096, 0x2097, 0x2098,
        0x2099, 0x2092, 0x209A, 0, 0x1D63, 0x209B, 0x209C, 0x1D64, 0x1D65, 0, 0x2093, 0, 0,
    )

    private val UPSIDE_DOWN_SMALL = intArrayOf(
        0x0250, 'q'.code, 0x0254, 'p'.code, 0x01DD, 0x025F, 0x0183, 0x0265, 0x1D09, 0x027E, 0x029E, 'l'.code, 0x026F,
        'u'.code, 'o'.code, 'd'.code, 'b'.code, 0x0279, 's'.code, 0x0287, 'n'.code, 0x028C, 0x028D, 'x'.code, 0x028E, 'z'.code,
    )
    private val UPSIDE_DOWN_CAPITAL = intArrayOf(
        0xA4EF, 0xA4ED, 0xA4DB, 0xA4F7, 0xA4F1, 0xA4DE, 0xA4E8, 'H'.code, 'I'.code, 0xA4E9, 0xA4D8, 0xA4F6, 'W'.code,
        'N'.code, 'O'.code, 0xA4D2, 0x038C, 0xA4E4, 'S'.code, 0xA4D5, 0xA4F5, 0xA4E5, 'M'.code, 'X'.code, 0x2144, 'Z'.code,
    )
    private val UPSIDE_DOWN_DIGITS = intArrayOf('0'.code, 0x0196, 0x1105, 0x0190, 0x3123, 0x03DB, '9'.code, 0x3125, '8'.code, '6'.code)
    private const val UPSIDE_DOWN_PAIRS = "()[]{}<>"
    private const val ZERO_WIDTH_JOINER = 0x200D
    private val SKIN_TONES = 0x1F3FB..0x1F3FF
    private const val UPSIDE_DOWN_PUNCTUATION = "'\u02D9,-\u00BF\u00A1/|\u214B"

    internal fun build(style: LetterStyle): IntArray {
        val map = IntArray(SIZE)
        for (c in PUNCTUATION) map[c.code] = c.code
        map[' '.code] = ' '.code
        when (style) {
            LetterStyle.PLAIN -> {
                letters(map, 'A'.code, 'a'.code)
                digits(map, '0'.code)
            }

            LetterStyle.BOLD -> math(map, 0x1D400, 0x1D41A, 0x1D7CE)
            LetterStyle.ITALIC -> {
                math(map, 0x1D434, 0x1D44E, 0)
                map['h'.code] = 0x210E
            }

            LetterStyle.BOLD_ITALIC -> math(map, 0x1D468, 0x1D482, 0)
            LetterStyle.SANS -> math(map, 0x1D5A0, 0x1D5BA, 0x1D7E2)
            LetterStyle.SANS_BOLD -> math(map, 0x1D5D4, 0x1D5EE, 0x1D7EC)
            LetterStyle.SANS_ITALIC -> math(map, 0x1D608, 0x1D622, 0)
            LetterStyle.SANS_BOLD_ITALIC -> math(map, 0x1D63C, 0x1D656, 0)
            LetterStyle.MONOSPACE -> math(map, 0x1D670, 0x1D68A, 0x1D7F6)
            LetterStyle.DOUBLE_STRUCK -> {
                math(map, 0x1D538, 0x1D552, 0x1D7D8)
                patch(map, "CHNPQRZ", 0x2102, 0x210D, 0x2115, 0x2119, 0x211A, 0x211D, 0x2124)
            }

            LetterStyle.SCRIPT -> {
                math(map, 0x1D49C, 0x1D4B6, 0)
                patch(map, "BEFHILMRego", 0x212C, 0x2130, 0x2131, 0x210B, 0x2110, 0x2112, 0x2133, 0x211B, 0x212F, 0x210A, 0x2134)
            }

            LetterStyle.BOLD_SCRIPT -> math(map, 0x1D4D0, 0x1D4EA, 0)
            LetterStyle.FRAKTUR -> {
                math(map, 0x1D504, 0x1D51E, 0)
                patch(map, "CHIRZ", 0x212D, 0x210C, 0x2111, 0x211C, 0x2128)
            }

            LetterStyle.BOLD_FRAKTUR -> math(map, 0x1D56C, 0x1D586, 0)
            LetterStyle.SMALL_CAPS -> {
                for (i in 0 until 26) {
                    map['A'.code + i] = 'A'.code + i
                    map['a'.code + i] = SMALL_CAPS[i]
                }
            }

            LetterStyle.FULLWIDTH -> {
                math(map, 0xFF21, 0xFF41, 0xFF10)
                for (i in PUNCTUATION.indices) map[PUNCTUATION[i].code] = FULLWIDTH_PUNCTUATION[i].code
                map[' '.code] = IDEOGRAPHIC_SPACE
            }

            LetterStyle.SUPERSCRIPT -> {
                for (i in 0 until 26) {
                    map['a'.code + i] = SUPERSCRIPT_SMALL[i]
                    map['A'.code + i] = SUPERSCRIPT_CAPITAL[i].takeIf { it != 0 } ?: SUPERSCRIPT_SMALL[i]
                }
                for (i in 0 until 10) map['0'.code + i] = SUPERSCRIPT_DIGITS[i]
            }

            LetterStyle.SUBSCRIPT -> {
                for (i in 0 until 26) {
                    map['a'.code + i] = SUBSCRIPT_SMALL[i]
                    map['A'.code + i] = SUBSCRIPT_SMALL[i]
                }
                digits(map, 0x2080)
            }

            LetterStyle.CIRCLED -> {
                letters(map, 0x24B6, 0x24D0)
                map['0'.code] = 0x24EA
                for (i in 1 until 10) map['0'.code + i] = 0x2460 + i - 1
            }

            LetterStyle.NEGATIVE_CIRCLED -> {
                letters(map, 0x1F150, 0x1F150)
                map['0'.code] = 0x24FF
                for (i in 1 until 10) map['0'.code + i] = 0x2776 + i - 1
            }

            LetterStyle.SQUARED -> letters(map, 0x1F130, 0x1F130)
            LetterStyle.UPSIDE_DOWN -> {
                for (i in 0 until 26) {
                    map['a'.code + i] = UPSIDE_DOWN_SMALL[i]
                    map['A'.code + i] = UPSIDE_DOWN_CAPITAL[i]
                }
                for (i in 0 until 10) map['0'.code + i] = UPSIDE_DOWN_DIGITS[i]
                for (i in PUNCTUATION.indices) map[PUNCTUATION[i].code] = UPSIDE_DOWN_PUNCTUATION[i].code
                for (i in UPSIDE_DOWN_PAIRS.indices) map[UPSIDE_DOWN_PAIRS[i].code] = UPSIDE_DOWN_PAIRS[i xor 1].code
                map['"'.code] = 0x201E
                map['_'.code] = 0x203E
            }
        }
        return map
    }

    private fun math(map: IntArray, capital: Int, small: Int, digit: Int) {
        letters(map, capital, small)
        if (digit != 0) digits(map, digit)
    }

    private fun letters(map: IntArray, capital: Int, small: Int) {
        for (i in 0 until 26) {
            map['A'.code + i] = capital + i
            map['a'.code + i] = small + i
        }
    }

    private fun digits(map: IntArray, zero: Int) {
        for (i in 0 until 10) map['0'.code + i] = zero + i
    }

    private fun patch(map: IntArray, letters: String, vararg codePoints: Int) {
        for (i in letters.indices) map[letters[i].code] = codePoints[i]
    }

    fun resolve(style: LetterStyle, shown: IntArray?): IntArray {
        val map = style.base.copyOf()
        if (shown == null) return map
        for (c in 0 until SIZE) {
            val codePoint = map[c]
            if (codePoint != 0 && codePoint != c && shown.binarySearch(codePoint) < 0) map[c] = 0
        }
        return map
    }

    fun isOffered(style: LetterStyle, shown: IntArray?): Boolean {
        if (style == LetterStyle.PLAIN || shown == null) return true
        val base = style.base
        val sample = base[style.sample.code]
        if (sample == 0 || shown.binarySearch(sample) < 0) return false
        var missing = 0
        for (i in 0 until 26) {
            val small = 'a'.code + i
            val capital = 'A'.code + i
            if (style.caseMode != CaseMode.UPPER_ONLY && isMissing(base[small], small, shown)) missing++
            if (style.caseMode != CaseMode.LOWER_ONLY && base[capital] != base[small] && isMissing(base[capital], capital, shown)) missing++
            if (style.caseMode == CaseMode.UPPER_ONLY && isMissing(base[capital], capital, shown)) missing++
        }
        return missing <= MAX_MISSING_LETTERS
    }

    private fun isMissing(codePoint: Int, source: Int, shown: IntArray): Boolean =
        codePoint != 0 && codePoint != source && shown.binarySearch(codePoint) < 0

    fun codePoint(char: Char, map: IntArray): Int {
        val code = char.code
        if (code >= SIZE) return code
        val mapped = map[code]
        return if (mapped == 0) code else mapped
    }

    fun isHole(char: Char, map: IntArray): Boolean {
        val code = char.code
        return code < SIZE && map[code] == 0 && char.isLetterOrDigit()
    }

    fun render(source: CharSequence, map: IntArray): String {
        val builder = StringBuilder(source.length * 2)
        for (i in source.indices) builder.appendCodePoint(codePoint(source[i], map))
        return builder.toString()
    }

    fun render(source: CharSequence, map: IntArray, reversed: Boolean): String {
        if (!reversed) return render(source, map)
        var from = 0
        while (from < source.length && source[from] == ' ') from++
        var to = source.length
        while (to > from && source[to - 1] == ' ') to--
        val builder = StringBuilder(source.length * 2)
        for (i in 0 until from) builder.appendCodePoint(codePoint(source[i], map))
        for (i in to - 1 downTo from) builder.appendCodePoint(codePoint(source[i], map))
        for (i in to until source.length) builder.appendCodePoint(codePoint(source[i], map))
        return builder.toString()
    }

    private val uprightKeys: IntArray
    private val uprightChars: CharArray

    init {
        val base = LetterStyle.UPSIDE_DOWN.base
        val sources = (0 until SIZE).filter { base[it] >= SIZE }.sortedBy { base[it] }
        uprightKeys = IntArray(sources.size) { base[sources[it]] }
        uprightChars = CharArray(sources.size) { sources[it].toChar() }
    }

    private fun turned(codePoint: Int, map: IntArray): Int {
        if (codePoint < SIZE) return codePoint(codePoint.toChar(), map)
        val index = uprightKeys.binarySearch(codePoint)
        return if (index < 0) codePoint else uprightChars[index].code
    }

    private fun turns(codePoint: Int): Boolean =
        if (codePoint < SIZE) codePoint.toChar().isLetterOrDigit() else uprightKeys.binarySearch(codePoint) >= 0

    private fun staysWithPrevious(text: String, start: Int): Boolean {
        val codePoint = text.codePointAt(start)
        return codePoint == ZERO_WIDTH_JOINER || codePoint in SKIN_TONES || text.codePointBefore(start) == ZERO_WIDTH_JOINER
    }

    private fun turn(source: CharSequence, map: IntArray): String? {
        val text = source.toString()
        var from = 0
        while (from < text.length && text[from].isWhitespace()) from++
        var to = text.length
        while (to > from && text[to - 1].isWhitespace()) to--
        if (from == to) return null
        val breaks = BreakIterator.getCharacterInstance()
        breaks.setText(text.substring(from, to))
        val builder = StringBuilder(text.length * 2).append(text, 0, from)
        var turnsAny = false
        var end = to
        var start = breaks.last() + from
        while (start > from) {
            start = breaks.previous() + from
            if (start > from && staysWithPrevious(text, start)) continue
            var index = start
            while (index < end) {
                val codePoint = text.codePointAt(index)
                val plain = plain(codePoint)
                if (turns(plain)) turnsAny = true
                builder.appendCodePoint(turned(plain, map))
                index += Character.charCount(codePoint)
            }
            end = start
        }
        builder.append(text, to, text.length)
        if (!turnsAny) return null
        val result = builder.toString()
        return if (result == text) null else result
    }

    private val plainKeys: IntArray
    private val plainChars: CharArray

    init {
        val found = HashMap<Int, Char>()
        for (style in LetterStyle.values()) {
            if (style.isReversed) continue
            val base = style.base
            val prefersCapital = style.caseMode == CaseMode.UPPER_ONLY
            for (c in 0 until SIZE) {
                val codePoint = base[c]
                if (codePoint < SIZE || !isStyleOnly(codePoint)) continue
                val known = found[codePoint]
                if (known == null || c.toChar().isUpperCase() == prefersCapital && known.isUpperCase() != prefersCapital) found[codePoint] = c.toChar()
            }
        }
        plainKeys = found.keys.toIntArray().also { it.sort() }
        plainChars = CharArray(plainKeys.size) { found.getValue(plainKeys[it]) }
    }

    private fun isStyleOnly(codePoint: Int): Boolean =
        codePoint >= MATH_START || codePoint in LETTERLIKE || codePoint in CIRCLED_LETTERS || codePoint in ENCLOSED_LETTERS

    fun plain(codePoint: Int): Int {
        if (codePoint < SIZE) return codePoint
        val index = plainKeys.binarySearch(codePoint)
        return if (index < 0) codePoint else plainChars[index].code
    }

    fun restyle(source: CharSequence, map: IntArray, reversed: Boolean = false): String? {
        if (reversed) return turn(source, map)
        val builder = StringBuilder(source.length * 2)
        var index = 0
        var changed = false
        while (index < source.length) {
            val codePoint = Character.codePointAt(source, index)
            val plain = plain(codePoint)
            val styled = if (plain < SIZE) codePoint(plain.toChar(), map) else plain
            if (styled != codePoint) changed = true
            builder.appendCodePoint(styled)
            index += Character.charCount(codePoint)
        }
        return if (changed) builder.toString() else null
    }

    fun render(char: Char, map: IntArray): String {
        val codePoint = codePoint(char, map)
        return if (codePoint == char.code) char.toString() else String(Character.toChars(codePoint))
    }
}
