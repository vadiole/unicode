package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BottomRowTest {

    @Test
    fun cornerCoversTheLastColumnAndTheEndPadding() {
        assertEquals(8 + 47, BottomRow.cornerWidth(width = 392, padding = 8, spanCount = 8))
    }

    @Test
    fun cornerStartsWhereTheLastColumnStarts() {
        for (width in 300..900) {
            for (span in 8..16) {
                val padding = 21
                val lastColumnStart = padding + (width - 2 * padding).toFloat() * (span - 1) / span
                val cornerStart = width - BottomRow.cornerWidth(width, padding, span)
                assertTrue(cornerStart <= lastColumnStart && lastColumnStart - cornerStart < 1f)
            }
        }
    }

    @Test
    fun cornerIsAKeyAndTheGridGapAboveTheBottomRow() {
        assertEquals(52, BottomRow.CORNER)
    }
}
