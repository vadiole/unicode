package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardSearchSizingTest {
    private val search = KeyboardSearchSizing.SEARCH_ROWS..KeyboardSearchSizing.SEARCH_MAX_ROWS
    private val styles = 1..Int.MAX_VALUE

    private fun fit(height: Int, rowHeight: Int = 48, rows: IntRange = styles) =
        KeyboardSearchSizing.fit(height, fixed = 101, rowHeight = rowHeight, rows = rows, keyHeight = 52, minKeyHeight = 34, maxKeyHeight = 60)

    private fun keys(sizing: KeyboardSearchSizing) = 3 * sizing.keyHeight + sizing.digitHeight

    @Test
    fun thePanelTakesExactlyTheHeightItIsGiven() {
        for (rows in listOf(styles, search)) {
            for (height in 360..700) {
                val sizing = fit(height, rowHeight = 44, rows = rows)
                assertEquals(height, sizing.height)
                assertEquals(height, 101 + 44 * sizing.resultRows + keys(sizing) + sizing.slack)
            }
        }
    }

    @Test
    fun theDefaultKeyboardKeepsOneStyleRowAndFillsTheKeys() {
        val sizing = fit(338)
        assertEquals(1, sizing.resultRows)
        assertEquals(50, sizing.keyHeight)
        assertEquals(37, sizing.digitHeight)
    }

    @Test
    fun searchFitsTwoGlyphRowsIntoTheDefaultKeyboardByShrinkingKeys() {
        val sizing = fit(338, rowHeight = 44, rows = search)
        assertEquals(2, sizing.resultRows)
        assertEquals(39, sizing.keyHeight)
        assertEquals(29, sizing.digitHeight)
        assertEquals(338, sizing.height)
    }

    @Test
    fun resultRowsComeOnlyOnceKeysReachTheirSize() {
        assertEquals(1, fit(101 + 2 * 48 + 3 * 52 + 39 - 1).resultRows)
        assertEquals(2, fit(101 + 2 * 48 + 3 * 52 + 39).resultRows)
        assertEquals(52, fit(101 + 2 * 48 + 3 * 52 + 39).keyHeight)
        assertEquals(2, fit(101 + 3 * 44 + 3 * 52 + 39 - 1, rowHeight = 44, rows = search).resultRows)
        assertEquals(3, fit(101 + 3 * 44 + 3 * 52 + 39, rowHeight = 44, rows = search).resultRows)
    }

    @Test
    fun searchStopsAtThreeRowsAndGivesTheRestToKeys() {
        val sizing = fit(600, rowHeight = 44, rows = search)
        assertEquals(3, sizing.resultRows)
        assertEquals(60, sizing.keyHeight)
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
        assertEquals(KeyboardSearchSizing.minHeight(101, 48, 1, 34), sizing.height)
        assertEquals(0, sizing.slack)
        val searchSizing = fit(200, rowHeight = 44, rows = search)
        assertEquals(2, searchSizing.resultRows)
        assertEquals(KeyboardSearchSizing.minHeight(101, 44, 2, 34), searchSizing.height)
    }

    @Test
    fun largeTextShrinksKeysBeforeGrowingThePanel() {
        val sizing = fit(338, rowHeight = 80)
        assertEquals(1, sizing.resultRows)
        assertEquals(338, sizing.height)
        assertTrue(sizing.keyHeight in 34 until 50)
    }

    @Test
    fun searchFallsBackToOneRowWhenTwoCannotFitTheTallestKeyboard() {
        val two = KeyboardSearchSizing.minHeight(101, 44, 2, 34)
        assertEquals(2..3, KeyboardSearchSizing.searchRows(two, 101, 44, 34))
        assertEquals(1..3, KeyboardSearchSizing.searchRows(two - 1, 101, 44, 34))
    }

    @Test
    fun searchCellsLeaveHalfAColumnPeekingPastTheEdge() {
        assertEquals(44, KeyboardSearchSizing.cellSize(47, 8))
        assertEquals(48, KeyboardSearchSizing.cellSize(52, 8))
    }
}
