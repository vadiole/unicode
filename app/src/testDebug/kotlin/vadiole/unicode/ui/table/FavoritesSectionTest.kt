package vadiole.unicode.ui.table

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import vadiole.unicode.ui.keyboard.SequenceCells

class FavoritesSectionTest {
    private val chars = IntArray(1000) { it * 2 }

    private fun section(size: Int) = FavoritesSection.of(IntArray(size) { 5000 + it }) { true }

    private fun forEachGrid(action: (FavoritesSection, Int) -> Unit) {
        for (columns in intArrayOf(4, 8, 32, 64)) {
            for (size in intArrayOf(0, 1, columns - 1, columns, columns + 1, 200)) action(section(size), columns)
        }
    }

    @Test
    fun cellsKeepTheirOrderAndDropHiddenFavorites() {
        val sequence = SequenceCells.FIRST
        val section = FavoritesSection.of(intArrayOf(9, 3, sequence, 7)) { SequenceCells.isSequence(it) || it != 3 }
        assertArrayEquals(intArrayOf(9, sequence, 7), section.cells)
    }

    @Test
    fun nothingShownIsTheEmptySection() {
        assertSame(FavoritesSection.EMPTY, FavoritesSection.of(intArrayOf(9, 3)) { false })
        assertSame(FavoritesSection.EMPTY, FavoritesSection.of(IntArray(0)) { true })
    }

    @Test
    fun theSectionTakesWholeRows() {
        assertEquals(0, section(0).lead(8))
        assertEquals(1, section(1).lead(8))
        assertEquals(1, section(8).lead(8))
        assertEquals(2, section(9).lead(8))
        assertEquals(50, section(200).lead(4))
        assertEquals(2 + 125, section(9).rowCount(8, chars.size))
    }

    @Test
    fun withoutFavoritesEveryResultIsPlainDivision() {
        for (columns in intArrayOf(4, 8, 32, 64)) {
            val section = FavoritesSection.EMPTY
            assertEquals((chars.size + columns - 1) / columns, section.rowCount(columns, chars.size))
            for (index in chars.indices) {
                assertEquals(index / columns, section.rowOf(index, columns))
                assertEquals(index, section.position(index, columns))
                assertEquals(index, section.anchorAt(index / columns, index % columns, columns, chars.size))
            }
        }
    }

    @Test
    fun everyCellRoundTripsThroughItsAnchor() = forEachGrid { section, columns ->
        val anchors = (-section.cells.size until 0) + chars.indices
        for (anchor in anchors) {
            val row = section.rowOf(anchor, columns)
            val position = section.position(anchor, columns)
            assertEquals(row, position / columns)
            assertEquals(anchor, section.anchorAt(row, position % columns, columns, chars.size))
        }
    }

    @Test
    fun blankCellsStandForTheLastCellBeforeThem() {
        val section = section(9)
        assertEquals(-9, section.anchorAt(1, 0, 8, chars.size))
        assertEquals(-9, section.anchorAt(1, 7, 8, chars.size))
        assertEquals(chars.lastIndex, section.anchorAt(section.rowCount(64, chars.size) - 1, 63, 64, chars.size))
    }

    @Test
    fun theCharactersKeepTheirColumns() = forEachGrid { section, columns ->
        for (index in chars.indices) assertEquals(index % columns, section.position(index, columns) % columns)
    }

    @Test
    fun aSavedPlaceComesBackToItsRow() = forEachGrid { section, columns ->
        for (row in 0 until section.rowCount(columns, chars.size)) {
            assertEquals(row, section.rowOfSavedPlace(section.savedPlace(row, columns, chars), columns, chars))
        }
    }

    @Test
    fun theTopIsSavedAsTheTop() {
        assertEquals(FavoritesSection.TOP, section(9).savedPlace(0, 8, chars))
        assertEquals(FavoritesSection.TOP, FavoritesSection.EMPTY.savedPlace(0, 8, chars))
        assertEquals(0, section(9).savedPlace(2, 8, chars))
        assertEquals(0, FavoritesSection.EMPTY.rowOfSavedPlace(0, 8, chars))
    }

    @Test
    fun aPlaceSavedByAnOlderVersionKeepsItsCharacter() {
        assertEquals(10, FavoritesSection.EMPTY.rowOfSavedPlace(160, 8, chars))
        assertEquals(12, section(9).rowOfSavedPlace(160, 8, chars))
        assertEquals(21, section(1).rowOfSavedPlace(160, 4, chars))
        assertEquals(124, FavoritesSection.EMPTY.rowOfSavedPlace(100000, 8, chars))
    }

    @Test
    fun aPlaceInTheSectionFollowsItsFavorite() {
        val place = section(40).savedPlace(3, 8, chars)
        assertEquals(6, section(40).rowOfSavedPlace(place, 4, chars))
        assertEquals(1, section(10).rowOfSavedPlace(place, 8, chars))
        assertEquals(0, FavoritesSection.EMPTY.rowOfSavedPlace(place, 8, chars))
    }

    @Test
    fun rowsAreTheSameOnlyWithTheSameCells() {
        val old = FavoritesSection.of(intArrayOf(1, 2, 3, 4, 5)) { true }
        val added = FavoritesSection.of(intArrayOf(1, 2, 3, 4, 5, 6)) { true }
        val moved = FavoritesSection.of(intArrayOf(2, 1, 3, 4, 5)) { true }
        assertTrue(old.hasSameRow(added, 0, 4))
        assertFalse(old.hasSameRow(added, 1, 4))
        assertFalse(old.hasSameRow(moved, 0, 4))
        assertTrue(old.hasSameRow(moved, 1, 4))
    }

    private fun keep(row: Int, offset: Int, oldLead: Int, newLead: Int, rowHeight: Int = 100, staysAtTop: Boolean = false) =
        FavoritesSection.keepPlace(TablePlace(row, offset), oldLead, newLead, rowHeight, 1000, staysAtTop)

    @Test
    fun charactersOnScreenStayWhenTheSectionChanges() {
        assertEquals(TablePlace(41, -30), keep(40, -30, 1, 2))
        assertEquals(TablePlace(1, 0), keep(0, 0, 0, 1))
        assertEquals(TablePlace(2, 100), keep(0, 0, 1, 2))
        assertEquals(TablePlace(1, 170), keep(0, -30, 2, 1))
        assertEquals(TablePlace(0, 70), keep(0, -30, 1, 0))
    }

    @Test
    fun aScreenFullOfFavoritesKeepsItsRow() {
        assertEquals(TablePlace(5, -10), keep(5, -10, 20, 21))
        assertEquals(TablePlace(2, -10), keep(5, -10, 20, 3))
        assertEquals(TablePlace(0, 0), keep(5, -10, 20, 0))
    }

    @Test
    fun beforeTheFirstLayoutOnlyTheRowIsMapped() {
        assertEquals(TablePlace(41, -30), keep(40, -30, 1, 2, rowHeight = 0))
        assertEquals(TablePlace(1, 0), keep(1, 0, 2, 3, rowHeight = 0))
        assertEquals(TablePlace(0, 0), keep(1, -30, 2, 0, rowHeight = 0))
    }

    @Test
    fun theSwitchKeepsATableAtItsTopThere() {
        assertEquals(TablePlace(0, 0), keep(0, 0, 0, 1, staysAtTop = true))
        assertEquals(TablePlace(0, 0), keep(0, 0, 1, 0, staysAtTop = true))
        assertEquals(TablePlace(1, -30), keep(0, -30, 0, 1, staysAtTop = true))
        assertEquals(TablePlace(9, 0), keep(8, 0, 0, 1, staysAtTop = true))
    }
}
