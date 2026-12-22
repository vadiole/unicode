package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test
import vadiole.unicode.ui.keyboard.KeyboardResume.Companion.NO_ANCHOR

class RestoredPlaceTest {
    private val restored = 0x2200
    private val live = 0x41

    private fun place() = RestoredPlace().apply { restore(restored, offset = -30) }

    @Test
    fun nothingRestoredReadsTheGrid() {
        val place = RestoredPlace()
        assertEquals(live, place.anchorOr(live))
        assertEquals(-12, place.offsetOr(-12))
    }

    @Test
    fun hiddenGridKeepsTheRestoredPlace() {
        val place = place()
        place.onGridLayout(isShown = false, firstVisibleRow = 5)
        assertEquals(restored, place.anchorOr(live))
        assertEquals(-30, place.offsetOr(0))
    }

    @Test
    fun gridWithoutRowsKeepsTheRestoredPlace() {
        val place = place()
        place.onGridLayout(isShown = true, firstVisibleRow = -1)
        assertEquals(restored, place.anchorOr(NO_ANCHOR))
    }

    @Test
    fun firstShownLayoutHandsOverToTheGrid() {
        val place = place()
        place.onGridLayout(isShown = true, firstVisibleRow = 0)
        assertEquals(live, place.anchorOr(live))
        assertEquals(-12, place.offsetOr(-12))
        place.onGridLayout(isShown = false, firstVisibleRow = -1)
        assertEquals(live, place.anchorOr(live))
    }

    @Test
    fun restoringTheTopKeepsNoAnchor() {
        val place = RestoredPlace().apply { restore(NO_ANCHOR, offset = 0) }
        assertEquals(NO_ANCHOR, place.anchorOr(live))
    }
}
