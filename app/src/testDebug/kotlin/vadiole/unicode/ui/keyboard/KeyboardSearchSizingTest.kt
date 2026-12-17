package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardSearchSizingTest {
    private fun fit(height: Int, rowHeight: Int = 48) =
        KeyboardSearchSizing.fit(height, fixed = 101, rowHeight = rowHeight, keyHeight = 52, minKeyHeight = 34, maxKeyHeight = 60)

    private fun keys(sizing: KeyboardSearchSizing) = 3 * sizing.keyHeight + sizing.digitHeight

    @Test
    fun thePanelTakesExactlyTheHeightItIsGiven() {
        for (height in 300..700) {
            val sizing = fit(height)
            assertEquals(height, sizing.height)
            assertEquals(height, 101 + 48 * sizing.resultRows + keys(sizing) + sizing.slack)
        }
    }

    @Test
    fun theDefaultKeyboardKeepsOneResultRowAndFillsTheKeys() {
        val sizing = fit(338)
        assertEquals(1, sizing.resultRows)
        assertEquals(50, sizing.keyHeight)
        assertEquals(37, sizing.digitHeight)
    }

    @Test
    fun resultRowsComeOnlyOnceKeysReachTheirSize() {
        assertEquals(1, fit(101 + 2 * 48 + 3 * 52 + 39 - 1).resultRows)
        assertEquals(2, fit(101 + 2 * 48 + 3 * 52 + 39).resultRows)
        assertEquals(52, fit(101 + 2 * 48 + 3 * 52 + 39).keyHeight)
    }

    @Test
    fun keysStopGrowingAtTheMaximumAndTheRestIsSlack() {
        val sizing = fit(101 + 48 + 3 * 60 + 45 + 10)
        assertEquals(1, sizing.resultRows)
        assertEquals(60, sizing.keyHeight)
        assertEquals(10, sizing.slack)
        assertTrue(sizing.slack < 48)
    }

    @Test
    fun aShortKeyboardGrowsThePanelOnlyToItsMinimum() {
        val sizing = fit(200)
        assertEquals(1, sizing.resultRows)
        assertEquals(34, sizing.keyHeight)
        assertEquals(KeyboardSearchSizing.minHeight(101, 48, 34), sizing.height)
        assertEquals(0, sizing.slack)
    }

    @Test
    fun largeTextShrinksKeysBeforeGrowingThePanel() {
        val sizing = fit(338, rowHeight = 80)
        assertEquals(1, sizing.resultRows)
        assertEquals(338, sizing.height)
        assertTrue(sizing.keyHeight in 34 until 50)
    }
}
