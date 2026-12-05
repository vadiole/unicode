package vadiole.unicode.data.config

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FavoriteTextTest {
    private fun text(vararg codePoints: Int) = String(codePoints, 0, codePoints.size)

    private val names = mapOf(
        0x1F44B to "WAVING HAND SIGN",
        0x1F3FD to "EMOJI MODIFIER FITZPATRICK TYPE-4",
        0x1F1FA to "REGIONAL INDICATOR SYMBOL LETTER U",
        0x1F1E6 to "REGIONAL INDICATOR SYMBOL LETTER A",
        0x65 to "LATIN SMALL LETTER E",
        0x301 to "COMBINING ACUTE ACCENT",
        0x2764 to "HEAVY BLACK HEART",
        0x1F469 to "WOMAN",
        0x1F4BB to "PERSONAL COMPUTER",
    )

    @Test
    fun codePointsSplitSurrogatePairs() {
        assertArrayEquals(intArrayOf(0x1F44B, 0x1F3FD), FavoriteText.codePoints(text(0x1F44B, 0x1F3FD)))
        assertArrayEquals(intArrayOf(0x65, 0x301), FavoriteText.codePoints("é"))
    }

    @Test
    fun codesListEveryCodePointIncludingJoinersAndSelectors() {
        assertEquals("U+1F469 U+200D U+1F4BB", FavoriteText.codes(text(0x1F469, 0x200D, 0x1F4BB)))
        assertEquals("U+2764 U+FE0F", FavoriteText.codes(text(0x2764, 0xFE0F)))
        assertEquals("U+0065 U+0301", FavoriteText.codes("é"))
    }

    @Test
    fun theShortCodeShowsTheFirstVisiblePartAndCountsTheRest() {
        assertEquals("U+1F469 +1", FavoriteText.shortCode(text(0x1F469, 0x200D, 0x1F4BB)))
        assertEquals("U+1F468 +3", FavoriteText.shortCode(text(0x1F468, 0x200D, 0x1F469, 0x200D, 0x1F467, 0x200D, 0x1F466)))
        assertEquals("U+2764", FavoriteText.shortCode(text(0x2764, 0xFE0F)))
        assertEquals("U+1F1FA +1", FavoriteText.shortCode(text(0x1F1FA, 0x1F1F8)))
        assertEquals("U+200D", FavoriteText.shortCode(text(0x200D)))
    }

    @Test
    fun theNameJoinsTheVisiblePartsAndSkipsJoinersAndSelectors() {
        assertEquals("WAVING HAND SIGN + EMOJI MODIFIER FITZPATRICK TYPE-4", FavoriteText.name(text(0x1F44B, 0x1F3FD), names::get))
        assertEquals("WOMAN + PERSONAL COMPUTER", FavoriteText.name(text(0x1F469, 0x200D, 0x1F4BB), names::get))
        assertEquals("HEAVY BLACK HEART", FavoriteText.name(text(0x2764, 0xFE0F), names::get))
        assertEquals("LATIN SMALL LETTER E + COMBINING ACUTE ACCENT", FavoriteText.name("é", names::get))
    }

    @Test
    fun theNameWaitsForEveryPartToHaveOne() {
        assertNull(FavoriteText.name(text(0x1F1FA, 0x1F1F8), names::get))
    }
}
