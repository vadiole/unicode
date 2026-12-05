package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardStartersTest {
    private val fallback = KeyboardStarters.of(KeyboardStarters.FALLBACK_QUOTES, null)

    private fun quotes(of: IntArray) = of.copyOfRange(3, of.indexOf(0x00A0))

    @Test
    fun fallbackKeepsTodaysOrderWithEnglishQuotes() {
        assertArrayEquals(intArrayOf(0x2014, 0x2013, 0x2026, 0x201C, 0x201D, 0x2018, 0x2019, 0x00A0), fallback.copyOf(8))
        assertEquals(23, fallback.size)
    }

    @Test
    fun germanGetsLowQuotesAndTheEuroAfterDegree() {
        val de = KeyboardStarters.of(arrayOf("„", "“", "‚", "‘"), "€")
        assertArrayEquals(intArrayOf(0x201E, 0x201C, 0x201A, 0x2018), quotes(de))
        assertEquals(0x20AC, de[de.indexOf(0x00B0) + 1])
        assertEquals(24, de.size)
    }

    @Test
    fun frenchGetsGuillemets() {
        val fr = KeyboardStarters.of(arrayOf("«", "»", "“", "”"), "€")
        assertArrayEquals(intArrayOf(0x00AB, 0x00BB, 0x201C, 0x201D), quotes(fr))
    }

    @Test
    fun swedishRepeatedQuotesGiveTwoCells() {
        val sv = KeyboardStarters.of(arrayOf("”", "”", "’", "’"), null)
        assertArrayEquals(intArrayOf(0x201D, 0x2019), quotes(sv))
    }

    @Test
    fun asciiAndMultiCharacterQuotesAreDropped() {
        val plain = KeyboardStarters.of(arrayOf("\"", "\"", "'", "‘‘"), null)
        assertArrayEquals(IntArray(0), quotes(plain))
    }

    @Test
    fun multiLetterAndAsciiCurrenciesGetNoCell() {
        for (symbol in arrayOf("zł", "kr", "$", "US$", "")) {
            assertArrayEquals(symbol, fallback, KeyboardStarters.of(KeyboardStarters.FALLBACK_QUOTES, symbol))
        }
    }

    @Test
    fun noCurrencyGetsNoCell() {
        assertArrayEquals(fallback, KeyboardStarters.of(KeyboardStarters.FALLBACK_QUOTES, null))
    }

    @Test
    fun aCurrencyAlreadyAmongTheStartersIsNotRepeated() {
        val starters = KeyboardStarters.of(KeyboardStarters.FALLBACK_QUOTES, "×")
        assertArrayEquals(fallback, starters)
    }

    @Test
    fun supplementaryQuotesAndCurrencyCountAsOneCodePoint() {
        val starters = KeyboardStarters.of(arrayOf("🗨"), "₹")
        assertArrayEquals(intArrayOf(0x1F5E8), quotes(starters))
        assertEquals(0x20B9, starters[starters.indexOf(0x00B0) + 1])
    }
}
