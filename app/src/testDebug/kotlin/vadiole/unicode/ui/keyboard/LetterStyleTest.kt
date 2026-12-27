package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LetterStyleTest {

    private fun cp(style: LetterStyle, char: Char) = style.base[char.code]

    @Test
    fun twentyTwoStylesWithStableIds() {
        assertEquals(22, LetterStyle.entries.size)
        assertEquals(LetterStyle.entries.size, LetterStyle.entries.map { it.id }.toSet().size)
        assertEquals(LetterStyle.BOLD, LetterStyle.DEFAULT)
        assertEquals(LetterStyle.DOUBLE_STRUCK, LetterStyle.of("double_struck"))
        assertEquals(null, LetterStyle.of("alphabet"))
        assertEquals(LetterStyle.UPSIDE_DOWN, LetterStyle.entries.last())
        assertEquals(listOf(LetterStyle.UPSIDE_DOWN), LetterStyle.entries.filter { it.isReversed })
    }

    @Test
    fun upsideDownTurnsLettersDigitsAndPunctuation() {
        val map = LetterStyle.UPSIDE_DOWN.base
        assertEquals("ɐqɔpǝɟƃɥᴉɾʞlɯuodbɹsʇnʌʍxʎz", LetterStyles.render("abcdefghijklmnopqrstuvwxyz", map))
        assertEquals("ꓯꓭꓛꓷꓱꓞꓨHIꓩꓘꓶWNOꓒΌꓤSꓕꓵꓥMX⅄Z", LetterStyles.render("ABCDEFGHIJKLMNOPQRSTUVWXYZ", map))
        assertEquals("0ƖᄅƐㄣϛ9ㄥ86", LetterStyles.render("0123456789", map))
        assertEquals("'˙,-¿¡/|⅋ ", LetterStyles.render(",.'-?!/|& ", map))
        for (pair in listOf("bq", "dp", "nu", "MW", "69", ",'")) {
            assertEquals(pair, pair[1].code, cp(LetterStyle.UPSIDE_DOWN, pair[0]))
            assertEquals(pair, pair[0].code, cp(LetterStyle.UPSIDE_DOWN, pair[1]))
        }
        for (codePoint in map) {
            val direction = Character.getDirectionality(codePoint)
            assertTrue(Integer.toHexString(codePoint), direction != Character.DIRECTIONALITY_RIGHT_TO_LEFT && direction != Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC)
        }
    }

    @Test
    fun reversedRenderRunsBackwards() {
        val map = LetterStyle.UPSIDE_DOWN.base
        assertEquals("ollǝɥ", LetterStyles.render("hello", map, reversed = true))
        assertEquals("¡plɹoʍ 'ollǝH", LetterStyles.render("Hello, world!", map, reversed = true))
        assertEquals(LetterStyles.render("hello", map), LetterStyles.render("hello", map, reversed = false))
        assertEquals(styled("b", LetterStyle.BOLD) + styled("a", LetterStyle.BOLD), LetterStyles.render("ab", LetterStyle.BOLD.base, reversed = true))
    }

    @Test
    fun restyleReversedTurnsTheWholeSelectionAround() {
        val map = LetterStyle.UPSIDE_DOWN.base
        assertEquals("ollǝɥ", LetterStyles.restyle("hello", map, reversed = true))
        assertEquals("ɐ \uD83D\uDC4B \u00E9 ǝ\u0301", LetterStyles.restyle("e\u0301 \u00E9 \uD83D\uDC4B a", map, reversed = true))
        assertEquals("qɐ", LetterStyles.restyle(styled("ab", LetterStyle.BOLD), map, reversed = true))
        assertEquals(null, LetterStyles.restyle("oxo", map, reversed = true))
        assertEquals("ɐ\nq", LetterStyles.restyle("b\na", map, reversed = true))
        assertEquals("(ᴉɥ) [ʞo] „ou„ ‾", LetterStyles.restyle("_ \"no\" [ok] (hi)", map, reversed = true))
        assertEquals("ooz", LetterStyles.restyle("zoo", map, reversed = true))
    }

    @Test
    fun restyleReversedTwiceGivesTheTextBack() {
        val map = LetterStyle.UPSIDE_DOWN.base
        for (text in listOf("bad", "Hello, (World) 42!", "Quick \"brown\" fox_jumps & 6 < 9?", "MW pd un", "caf\u00E9 \uD83D\uDC4B")) {
            val turned = LetterStyles.restyle(text, map, reversed = true)
            assertEquals(text, text, LetterStyles.restyle(turned!!, map, reversed = true))
        }
        assertEquals("pɐq", LetterStyles.restyle("bad", map, reversed = true))
    }

    @Test
    fun restyleReversedKeepsOuterSpaceClustersAndTextWithoutTurnedLetters() {
        val map = LetterStyle.UPSIDE_DOWN.base
        assertEquals(" ollǝɥ \n", LetterStyles.restyle(" hello \n", map, reversed = true))
        assertEquals(null, LetterStyles.restyle("Привіт", map, reversed = true))
        assertEquals(null, LetterStyles.restyle("  ", map, reversed = true))
        assertEquals(null, LetterStyles.restyle("(\u4F60\u597D)", map, reversed = true))
        assertEquals("\uC6D4\u1105\u0196", LetterStyles.restyle("12\uC6D4", map, reversed = true))
        assertEquals("\uD83D\uDC4B\uD83C\uDFFD ᴉɥ", LetterStyles.restyle("hi \uD83D\uDC4B\uD83C\uDFFD", map, reversed = true))
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        assertEquals("$family ᴉɥ", LetterStyles.restyle("hi $family", map, reversed = true))
    }

    @Test
    fun otherStylesLeaveTurnedSignsPeopleTypeOnTheirOwn() {
        assertEquals("\uD835\uDC00 \u214B \uD835\uDC01 \u2144", LetterStyles.restyle("A \u214B B \u2144", LetterStyle.BOLD.base))
        assertEquals(null, LetterStyles.restyle("\u214B \u2144", LetterStyle.PLAIN.base))
    }

    @Test
    fun mathStylesMapLettersAndDigitsFromTheirStarts() {
        val starts = mapOf(
            LetterStyle.BOLD to intArrayOf(0x1D400, 0x1D41A, 0x1D7CE),
            LetterStyle.ITALIC to intArrayOf(0x1D434, 0x1D44E, 0),
            LetterStyle.BOLD_ITALIC to intArrayOf(0x1D468, 0x1D482, 0),
            LetterStyle.SANS to intArrayOf(0x1D5A0, 0x1D5BA, 0x1D7E2),
            LetterStyle.SANS_BOLD to intArrayOf(0x1D5D4, 0x1D5EE, 0x1D7EC),
            LetterStyle.SANS_ITALIC to intArrayOf(0x1D608, 0x1D622, 0),
            LetterStyle.SANS_BOLD_ITALIC to intArrayOf(0x1D63C, 0x1D656, 0),
            LetterStyle.MONOSPACE to intArrayOf(0x1D670, 0x1D68A, 0x1D7F6),
            LetterStyle.DOUBLE_STRUCK to intArrayOf(0x1D538, 0x1D552, 0x1D7D8),
            LetterStyle.SCRIPT to intArrayOf(0x1D49C, 0x1D4B6, 0),
            LetterStyle.BOLD_SCRIPT to intArrayOf(0x1D4D0, 0x1D4EA, 0),
            LetterStyle.FRAKTUR to intArrayOf(0x1D504, 0x1D51E, 0),
            LetterStyle.BOLD_FRAKTUR to intArrayOf(0x1D56C, 0x1D586, 0),
            LetterStyle.FULLWIDTH to intArrayOf(0xFF21, 0xFF41, 0xFF10),
            LetterStyle.CIRCLED to intArrayOf(0x24B6, 0x24D0, 0),
        )
        for ((style, start) in starts) {
            for (i in 0 until 26) {
                val capital = 'A' + i
                val small = 'a' + i
                if (PATCHES[style]?.containsKey(capital) != true) assertEquals("$style $capital", start[0] + i, cp(style, capital))
                if (PATCHES[style]?.containsKey(small) != true) assertEquals("$style $small", start[1] + i, cp(style, small))
            }
            if (style == LetterStyle.CIRCLED) continue
            for (i in 0 until 10) assertEquals("$style $i", if (start[2] == 0) 0 else start[2] + i, cp(style, '0' + i))
        }
    }

    @Test
    fun letterlikePatches() {
        for ((style, patches) in PATCHES) {
            for ((char, codePoint) in patches) assertEquals("$style $char", codePoint, cp(style, char))
        }
    }

    @Test
    fun plainIsIdentity() {
        for (c in 0 until LetterStyles.SIZE) {
            val char = c.toChar()
            if (char.isLetterOrDigit() || char == ' ' || char in LetterStyles.PUNCTUATION) assertEquals(c, cp(LetterStyle.PLAIN, char))
        }
    }

    @Test
    fun enclosedDigits() {
        assertEquals(0x24EA, cp(LetterStyle.CIRCLED, '0'))
        for (i in 1..9) assertEquals(0x2460 + i - 1, cp(LetterStyle.CIRCLED, '0' + i))
        assertEquals(0x24FF, cp(LetterStyle.NEGATIVE_CIRCLED, '0'))
        for (i in 1..9) assertEquals(0x2776 + i - 1, cp(LetterStyle.NEGATIVE_CIRCLED, '0' + i))
        for (i in 0..9) assertEquals(0, cp(LetterStyle.SQUARED, '0' + i))
    }

    @Test
    fun smallCapitals() {
        val expected = intArrayOf(
            0x1D00, 0x0299, 0x1D04, 0x1D05, 0x1D07, 0xA730, 0x0262, 0x029C, 0x026A, 0x1D0A, 0x1D0B, 0x029F, 0x1D0D,
            0x0274, 0x1D0F, 0x1D18, 0xA7AF, 0x0280, 0xA731, 0x1D1B, 0x1D1C, 0x1D20, 0x1D21, 0, 0x028F, 0x1D22,
        )
        for (i in 0 until 26) {
            assertEquals(expected[i], cp(LetterStyle.SMALL_CAPS, 'a' + i))
            assertEquals('A'.code + i, cp(LetterStyle.SMALL_CAPS, 'A' + i))
        }
        assertTrue(LetterStyles.isHole('x', LetterStyle.SMALL_CAPS.base))
        assertFalse(LetterStyles.isHole('X', LetterStyle.SMALL_CAPS.base))
        for (i in 0..9) assertEquals(0, cp(LetterStyle.SMALL_CAPS, '0' + i))
    }

    @Test
    fun superscript() {
        val small = intArrayOf(
            0x1D43, 0x1D47, 0x1D9C, 0x1D48, 0x1D49, 0x1DA0, 0x1D4D, 0x02B0, 0x2071, 0x02B2, 0x1D4F, 0x02E1, 0x1D50,
            0x207F, 0x1D52, 0x1D56, 0x107A5, 0x02B3, 0x02E2, 0x1D57, 0x1D58, 0x1D5B, 0x02B7, 0x02E3, 0x02B8, 0x1DBB,
        )
        val capitals = mapOf(
            'A' to 0x1D2C, 'B' to 0x1D2E, 'D' to 0x1D30, 'E' to 0x1D31, 'G' to 0x1D33, 'H' to 0x1D34, 'I' to 0x1D35,
            'J' to 0x1D36, 'K' to 0x1D37, 'L' to 0x1D38, 'M' to 0x1D39, 'N' to 0x1D3A, 'O' to 0x1D3C, 'P' to 0x1D3E,
            'R' to 0x1D3F, 'T' to 0x1D40, 'U' to 0x1D41, 'V' to 0x2C7D, 'W' to 0x1D42,
        )
        for (i in 0 until 26) {
            assertEquals(small[i], cp(LetterStyle.SUPERSCRIPT, 'a' + i))
            assertEquals(capitals['A' + i] ?: small[i], cp(LetterStyle.SUPERSCRIPT, 'A' + i))
        }
        for (char in "CFQSXYZ") assertEquals(cp(LetterStyle.SUPERSCRIPT, char.lowercaseChar()), cp(LetterStyle.SUPERSCRIPT, char))
        val digits = intArrayOf(0x2070, 0x00B9, 0x00B2, 0x00B3, 0x2074, 0x2075, 0x2076, 0x2077, 0x2078, 0x2079)
        for (i in 0..9) assertEquals(digits[i], cp(LetterStyle.SUPERSCRIPT, '0' + i))
    }

    @Test
    fun subscript() {
        val small = mapOf(
            'a' to 0x2090, 'e' to 0x2091, 'h' to 0x2095, 'i' to 0x1D62, 'j' to 0x2C7C, 'k' to 0x2096, 'l' to 0x2097,
            'm' to 0x2098, 'n' to 0x2099, 'o' to 0x2092, 'p' to 0x209A, 'r' to 0x1D63, 's' to 0x209B, 't' to 0x209C,
            'u' to 0x1D64, 'v' to 0x1D65, 'x' to 0x2093,
        )
        for (char in 'a'..'z') {
            assertEquals("$char", small[char] ?: 0, cp(LetterStyle.SUBSCRIPT, char))
            assertEquals(small[char] == null, LetterStyles.isHole(char, LetterStyle.SUBSCRIPT.base))
        }
        for (i in 0..9) assertEquals(0x2080 + i, cp(LetterStyle.SUBSCRIPT, '0' + i))
    }

    @Test
    fun singleCaseStylesMapBothCasesTheSame() {
        for (style in LetterStyle.entries.filter { !it.hasCase }) {
            for (i in 0 until 26) assertEquals("$style", cp(style, 'a' + i), cp(style, 'A' + i))
        }
        assertEquals(0x1F150, cp(LetterStyle.NEGATIVE_CIRCLED, 'a'))
        assertEquals(0x1F130, cp(LetterStyle.SQUARED, 'z') - 25)
        assertEquals(CaseMode.LOWER_ONLY, LetterStyle.SUBSCRIPT.caseMode)
    }

    @Test
    fun noReservedCodePointIsEmitted() {
        for (style in LetterStyle.entries) {
            for (codePoint in style.base) assertFalse("$style ${Integer.toHexString(codePoint)}", codePoint in RESERVED)
        }
    }

    @Test
    fun formsAreDistinctWithinAStyle() {
        for (style in LetterStyle.entries) {
            val seen = HashMap<Int, Char>()
            for (c in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789") {
                val codePoint = cp(style, c)
                if (codePoint == 0) continue
                if (!style.hasCase && c.isUpperCase()) continue
                if (style == LetterStyle.SUPERSCRIPT && c in "CFQSXYZ") continue
                val previous = seen.put(codePoint, c)
                assertEquals("$style $c and $previous", null, previous)
            }
        }
    }

    @Test
    fun punctuationAndSpace() {
        val fullwidth = mapOf(
            ',' to 0xFF0C, '.' to 0xFF0E, '\'' to 0xFF07, '-' to 0xFF0D, '?' to 0xFF1F, '!' to 0xFF01,
            '/' to 0xFF0F, '|' to 0xFF5C, '&' to 0xFF06, ' ' to 0x3000,
        )
        for ((char, codePoint) in fullwidth) assertEquals("$char", codePoint, cp(LetterStyle.FULLWIDTH, char))
        for (style in LetterStyle.entries.filter { it != LetterStyle.FULLWIDTH && it != LetterStyle.UPSIDE_DOWN }) {
            for (char in fullwidth.keys) assertEquals("$style $char", char.code, cp(style, char))
        }
        for (style in LetterStyle.entries) {
            for (char in fullwidth.keys) assertFalse(LetterStyles.isHole(char, style.base))
        }
        assertEquals("／｜＆　", LetterStyles.render("/|& ", LetterStyle.FULLWIDTH.base))
    }

    @Test
    fun renderKeepsHolesPlainAndOneCodePointPerSourceChar() {
        assertEquals("ℎ1", LetterStyles.render("h1", LetterStyle.ITALIC.base))
        assertEquals("x", LetterStyles.render('x', LetterStyle.SMALL_CAPS.base))
        val source = "Jean-Luc & Anna 2026!"
        for (style in LetterStyle.entries) {
            val rendered = LetterStyles.render(source, style.base)
            assertEquals("$style", source.length, rendered.codePointCount(0, rendered.length))
        }
    }

    @Test
    fun resolveTurnsUnshownPointsIntoHoles() {
        val base = LetterStyle.SMALL_CAPS.base
        val shown = base.filter { it != 0 && it != 0xA7AF }.sorted().toIntArray()
        val resolved = LetterStyles.resolve(LetterStyle.SMALL_CAPS, shown)
        assertEquals(0, resolved['q'.code])
        assertTrue(LetterStyles.isHole('q', resolved))
        assertEquals('Q'.code, resolved['Q'.code])
        assertEquals(0x1D00, resolved['a'.code])
        assertEquals(0xA7AF, base['q'.code])
        assertTrue(LetterStyles.resolve(LetterStyle.BOLD, null).contentEquals(LetterStyle.BOLD.base))
        val nothing = LetterStyles.resolve(LetterStyle.FULLWIDTH, IntArray(0))
        assertEquals(' '.code, LetterStyles.codePoint(' ', nothing))
        assertEquals(0, nothing['a'.code])
        assertEquals(0, nothing[','.code])
    }

    @Test
    fun everyStyleIsOfferedWhenEverythingIsShown() {
        val all = LetterStyle.entries.flatMap { style -> style.base.filter { it != 0 } }.distinct().sorted().toIntArray()
        for (style in LetterStyle.entries) {
            assertTrue("$style", LetterStyles.isOffered(style, null))
            assertTrue("$style", LetterStyles.isOffered(style, all))
        }
    }

    @Test
    fun missingLettersHideAStyle() {
        val all = LetterStyle.entries.flatMap { style -> style.base.filter { it != 0 } }.distinct().sorted().toIntArray()
        for (style in LetterStyle.entries.filter { it != LetterStyle.PLAIN }) {
            val letters = (if (style.caseMode == CaseMode.UPPER_ONLY) "BCDE" else "bcde").map { cp(style, it) }
            val three = all.filter { it !in letters.drop(1) }.toIntArray()
            val four = all.filter { it !in letters }.toIntArray()
            if (style == LetterStyle.SUBSCRIPT) {
                val subscriptLetters = "ehij".map { cp(style, it) }
                assertTrue(LetterStyles.isOffered(style, all.filter { it !in subscriptLetters.drop(1) }.toIntArray()))
                assertFalse(LetterStyles.isOffered(style, all.filter { it !in subscriptLetters }.toIntArray()))
                continue
            }
            assertTrue("$style", LetterStyles.isOffered(style, three))
            assertFalse("$style", LetterStyles.isOffered(style, four))
        }
        val noSample = all.filter { it != cp(LetterStyle.BOLD, 'A') }.toIntArray()
        assertFalse(LetterStyles.isOffered(LetterStyle.BOLD, noSample))
        assertTrue(LetterStyles.isOffered(LetterStyle.PLAIN, IntArray(0)))
    }

    @Test
    fun unicodeNamesMatchTheStyle() {
        for (style in LetterStyle.entries.filter { it != LetterStyle.UPSIDE_DOWN }) {
            for (char in "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789") {
                val codePoint = cp(style, char)
                if (codePoint == 0 || codePoint == char.code || !Character.isDefined(codePoint)) continue
                val expected = expectedName(style, char) ?: continue
                assertEquals("$style $char", expected, Character.getName(codePoint))
            }
        }
    }

    private fun expectedName(style: LetterStyle, char: Char): String? {
        val letter = char.uppercaseChar()
        val isCapital = char.isUpperCase()
        if (char.isDigit()) {
            val digit = DIGITS[char - '0']
            return when (style) {
                LetterStyle.FULLWIDTH -> "FULLWIDTH DIGIT $digit"
                LetterStyle.SUPERSCRIPT -> "SUPERSCRIPT $digit"
                LetterStyle.SUBSCRIPT -> "SUBSCRIPT $digit"
                LetterStyle.CIRCLED -> "CIRCLED DIGIT $digit"
                LetterStyle.NEGATIVE_CIRCLED -> if (char == '0') "NEGATIVE CIRCLED DIGIT ZERO" else "DINGBAT NEGATIVE CIRCLED DIGIT $digit"
                else -> "MATHEMATICAL ${MATH_NAMES.getValue(style)} DIGIT $digit"
            }
        }
        PATCH_NAMES[style]?.get(char)?.let { return it }
        val case = if (isCapital) "CAPITAL" else "SMALL"
        return when (style) {
            LetterStyle.FULLWIDTH -> "FULLWIDTH LATIN $case LETTER $letter"
            LetterStyle.CIRCLED -> "CIRCLED LATIN $case LETTER $letter"
            LetterStyle.NEGATIVE_CIRCLED -> "NEGATIVE CIRCLED LATIN CAPITAL LETTER $letter"
            LetterStyle.SQUARED -> "SQUARED LATIN CAPITAL LETTER $letter"
            LetterStyle.SMALL_CAPS -> "LATIN LETTER SMALL CAPITAL $letter"
            LetterStyle.SUBSCRIPT -> "LATIN SUBSCRIPT SMALL LETTER $letter"
            LetterStyle.SUPERSCRIPT -> when {
                isCapital && cp(style, char) != cp(style, char.lowercaseChar()) -> "MODIFIER LETTER CAPITAL $letter"
                letter == 'I' || letter == 'N' -> "SUPERSCRIPT LATIN SMALL LETTER $letter"
                else -> "MODIFIER LETTER SMALL $letter"
            }

            else -> "MATHEMATICAL ${MATH_NAMES.getValue(style)} $case $letter"
        }
    }

    private companion object {
        val DIGITS = arrayOf("ZERO", "ONE", "TWO", "THREE", "FOUR", "FIVE", "SIX", "SEVEN", "EIGHT", "NINE")
        val MATH_NAMES = mapOf(
            LetterStyle.BOLD to "BOLD",
            LetterStyle.ITALIC to "ITALIC",
            LetterStyle.BOLD_ITALIC to "BOLD ITALIC",
            LetterStyle.SANS to "SANS-SERIF",
            LetterStyle.SANS_BOLD to "SANS-SERIF BOLD",
            LetterStyle.SANS_ITALIC to "SANS-SERIF ITALIC",
            LetterStyle.SANS_BOLD_ITALIC to "SANS-SERIF BOLD ITALIC",
            LetterStyle.MONOSPACE to "MONOSPACE",
            LetterStyle.DOUBLE_STRUCK to "DOUBLE-STRUCK",
            LetterStyle.SCRIPT to "SCRIPT",
            LetterStyle.BOLD_SCRIPT to "BOLD SCRIPT",
            LetterStyle.FRAKTUR to "FRAKTUR",
            LetterStyle.BOLD_FRAKTUR to "BOLD FRAKTUR",
        )
        val PATCHES = mapOf(
            LetterStyle.ITALIC to mapOf('h' to 0x210E),
            LetterStyle.DOUBLE_STRUCK to mapOf(
                'C' to 0x2102, 'H' to 0x210D, 'N' to 0x2115, 'P' to 0x2119, 'Q' to 0x211A, 'R' to 0x211D, 'Z' to 0x2124,
            ),
            LetterStyle.SCRIPT to mapOf(
                'B' to 0x212C, 'E' to 0x2130, 'F' to 0x2131, 'H' to 0x210B, 'I' to 0x2110, 'L' to 0x2112, 'M' to 0x2133,
                'R' to 0x211B, 'e' to 0x212F, 'g' to 0x210A, 'o' to 0x2134,
            ),
            LetterStyle.FRAKTUR to mapOf('C' to 0x212D, 'H' to 0x210C, 'I' to 0x2111, 'R' to 0x211C, 'Z' to 0x2128),
        )
        val PATCH_NAMES = mapOf(
            LetterStyle.ITALIC to mapOf('h' to "PLANCK CONSTANT"),
            LetterStyle.DOUBLE_STRUCK to PATCHES.getValue(LetterStyle.DOUBLE_STRUCK).mapValues { "DOUBLE-STRUCK CAPITAL ${it.key}" },
            LetterStyle.SCRIPT to PATCHES.getValue(LetterStyle.SCRIPT).mapValues {
                if (it.key.isUpperCase()) "SCRIPT CAPITAL ${it.key}" else "SCRIPT SMALL ${it.key.uppercaseChar()}"
            },
            LetterStyle.FRAKTUR to PATCHES.getValue(LetterStyle.FRAKTUR).mapValues { "BLACK-LETTER CAPITAL ${it.key}" },
        )
        val RESERVED = setOf(
            0x1D455, 0x1D49D, 0x1D4A0, 0x1D4A1, 0x1D4A3, 0x1D4A4, 0x1D4A7, 0x1D4A8, 0x1D4AD, 0x1D4BA, 0x1D4BC, 0x1D4C4,
            0x1D506, 0x1D50B, 0x1D50C, 0x1D515, 0x1D51D, 0x1D53A, 0x1D53F, 0x1D545, 0x1D547, 0x1D548, 0x1D549, 0x1D551,
        )
    }

    private fun styled(text: String, style: LetterStyle) = LetterStyles.render(text, style.base)

    @Test
    fun restyleTurnsPlainTextIntoTheStyle() {
        assertEquals(styled("Hello, World 42", LetterStyle.BOLD), LetterStyles.restyle("Hello, World 42", LetterStyle.BOLD.base))
    }

    @Test
    fun restyleMovesStyledTextToAnotherStyleAndBackToPlain() {
        for (from in LetterStyle.entries) {
            if (from in setOf(LetterStyle.SMALL_CAPS, LetterStyle.SUPERSCRIPT, LetterStyle.SUBSCRIPT, LetterStyle.FULLWIDTH, LetterStyle.UPSIDE_DOWN)) continue
            val text = if (from.caseMode == CaseMode.UPPER_ONLY) "QUICK BROWN FOX" else "Quick Brown fox"
            val source = styled(text, from)
            assertEquals(from.id, styled(text, LetterStyle.MONOSPACE), LetterStyles.restyle(source, LetterStyle.MONOSPACE.base) ?: source)
            if (from != LetterStyle.PLAIN) assertEquals(from.id, text, LetterStyles.restyle(source, LetterStyle.PLAIN.base))
        }
    }

    @Test
    fun restyleKeepsTheCaseASingleCaseStyleHas() {
        assertEquals("ABC", LetterStyles.restyle(styled("abc", LetterStyle.SQUARED), LetterStyle.PLAIN.base))
        assertEquals("abc", LetterStyles.restyle(styled("abc", LetterStyle.CIRCLED), LetterStyle.PLAIN.base))
    }

    @Test
    fun restyleLeavesCharactersPeopleTypeOnTheirOwn() {
        assertEquals(styled("10", LetterStyle.BOLD) + "\u00B2 " + styled("m", LetterStyle.BOLD), LetterStyles.restyle("10\u00B2 m", LetterStyle.BOLD.base))
        for (text in listOf("H\u2082O", "\u2460\u2461", "\u4F60\u597D\uFF0C\u4E16\u754C\uFF01", "\uFF21\uFF11", "x\u207F", "\u026A\u0280")) {
            assertEquals(text, null, LetterStyles.restyle(text.filter { it.code >= 128 }, LetterStyle.BOLD.base))
        }
    }

    @Test
    fun restyleLeavesOtherCharactersAndReportsNoChange() {
        assertEquals(null, LetterStyles.restyle("Привіт 👋 — ok", LetterStyle.PLAIN.base))
        assertEquals("Привіт 👋 — " + styled("ok", LetterStyle.ITALIC), LetterStyles.restyle("Привіт 👋 — ok", LetterStyle.ITALIC.base))
        assertEquals(null, LetterStyles.restyle(styled("same", LetterStyle.BOLD), LetterStyle.BOLD.base))
    }

    @Test
    fun restyleFallsBackToThePlainLetterWhereTheStyleHasNone() {
        val map = LetterStyle.SUBSCRIPT.base
        assertEquals(styled("a", LetterStyle.SUBSCRIPT) + "b", LetterStyles.restyle(styled("ab", LetterStyle.BOLD), map))
    }
}
