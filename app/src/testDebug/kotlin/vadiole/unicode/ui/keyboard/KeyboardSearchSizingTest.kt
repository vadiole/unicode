package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardSearchSizingTest {
    private fun fit(budget: Int, rowHeight: Int = 48) =
        KeyboardSearchSizing.fit(budget, fixed = 112, rowHeight = rowHeight, keyRows = 4, keyHeight = 42, minKeyHeight = 34)

    @Test
    fun roomyScreenKeepsEverything() {
        val sizing = fit(400)
        assertEquals(2, sizing.resultRows)
        assertEquals(42, sizing.keyHeight)
    }

    @Test
    fun resultRowsGoBeforeKeysShrink() {
        val sizing = fit(112 + 2 * 48 + 4 * 42 - 1)
        assertEquals(1, sizing.resultRows)
        assertEquals(42, sizing.keyHeight)
    }

    @Test
    fun keysShrinkAfterRowsAreGone() {
        val sizing = fit(112 + 48 + 4 * 38)
        assertEquals(1, sizing.resultRows)
        assertEquals(38, sizing.keyHeight)
    }

    @Test
    fun keysNeverGoBelowTheMinimum() {
        val sizing = fit(100)
        assertEquals(1, sizing.resultRows)
        assertEquals(34, sizing.keyHeight)
    }

    @Test
    fun largeTextDropsARowFirst() {
        val sizing = fit(400, rowHeight = 80)
        assertEquals(1, sizing.resultRows)
        assertEquals(42, sizing.keyHeight)
    }

    @Test
    fun aTallerPanelGainsWholeRows() {
        val sizing = fit(400)
        assertEquals(2, sizing.rowsIn(2 * 48, 48))
        assertEquals(2, sizing.rowsIn(3 * 48 - 1, 48))
        assertEquals(3, sizing.rowsIn(3 * 48, 48))
    }

    @Test
    fun aShorterAreaKeepsTheFittedRows() {
        val sizing = fit(112 + 48 + 4 * 42)
        assertEquals(1, sizing.rowsIn(10, 48))
        assertEquals(1, sizing.rowsIn(200, 0))
    }
}
