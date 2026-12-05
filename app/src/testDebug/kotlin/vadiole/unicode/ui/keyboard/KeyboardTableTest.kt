package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardTableTest {
    private val full = ((0x00..0x24) + (0x7D..0xA2) + listOf(0x2190, 0x2192)).toIntArray()

    private fun visible(storage: IntArray) = storage.filter { !Character.isISOControl(it) }.toIntArray()

    private fun shown(table: KeyboardTable) = IntArray(table.size) { table.storage[table.tableIndex(it)] }

    private fun assertRoundTrips(table: KeyboardTable) {
        for (index in 0 until table.size) assertEquals(index, table.keyboardIndex(table.tableIndex(index)))
    }

    @Test
    fun fullTableStartsAtSpaceAndSkipsDelAndC1() {
        val table = KeyboardTable.of(full, hidesControls = true)
        assertArrayEquals(visible(full), shown(table))
        assertEquals(0x20, full[table.tableIndex(0)])
        assertEquals(0x00A0, full[table.tableIndex(visible(full).indexOf(0x00A0))])
        assertRoundTrips(table)
    }

    @Test
    fun tableWithoutC0StartsAtItsFirstEntry() {
        val storage = full.filter { it >= 0x20 }.toIntArray()
        val table = KeyboardTable.of(storage, hidesControls = true)
        assertArrayEquals(visible(storage), shown(table))
        assertRoundTrips(table)
    }

    @Test
    fun previewEndingInsideBasicLatinHasNoGap() {
        val storage = (0x00..0x40).toList().toIntArray()
        val table = KeyboardTable.of(storage, hidesControls = true)
        assertEquals(0x21, table.size)
        assertArrayEquals(visible(storage), shown(table))
        assertRoundTrips(table)
    }

    @Test
    fun tableWithoutLatin1EndsTheGapAtItsNextEntry() {
        val storage = ((0x00..0x7F) + (0x80..0x9F) + listOf(0x2190)).toIntArray()
        val table = KeyboardTable.of(storage, hidesControls = true)
        assertArrayEquals(visible(storage), shown(table))
        assertEquals(0x2190, storage[table.tableIndex(table.size - 1)])
        assertRoundTrips(table)
    }

    @Test
    fun hiddenIndicesMapToTheNextShownOne() {
        val table = KeyboardTable.of(full, hidesControls = true)
        assertEquals(0, table.keyboardIndex(0))
        assertEquals(0, table.keyboardIndex(full.indexOf(0x1F)))
        val tilde = table.keyboardIndex(full.indexOf(0x7E))
        assertEquals(tilde + 1, table.keyboardIndex(full.indexOf(0x7F)))
        assertEquals(tilde + 1, table.keyboardIndex(full.indexOf(0x85)))
        assertEquals(0x00A0, full[table.tableIndex(tilde + 1)])
    }

    @Test
    fun shownControlsAreTheIdentity() {
        val table = KeyboardTable.of(full, hidesControls = false)
        assertEquals(full.size, table.size)
        for (index in full.indices) {
            assertEquals(index, table.tableIndex(index))
            assertEquals(index, table.keyboardIndex(index))
        }
    }

    @Test
    fun onlyControlsLeaveNothing() {
        val table = KeyboardTable.of((0x00..0x1F).toList().toIntArray(), hidesControls = true)
        assertEquals(0, table.size)
        assertEquals(0, table.row(0, 8).size)
    }

    @Test
    fun rowsGetTheirOwnArraysAndTheLastIsShort() {
        val table = KeyboardTable.of(full, hidesControls = true)
        val spanCount = 8
        val rows = (table.size + spanCount - 1) / spanCount
        val joined = (0 until rows).flatMap { table.row(it, spanCount).toList() }.toIntArray()
        assertArrayEquals(visible(full), joined)
        assertEquals(table.size - (rows - 1) * spanCount, table.row(rows - 1, spanCount).size)
        assertFalse(table.row(0, spanCount) === table.row(0, spanCount))
        assertEquals(0, table.row(rows, spanCount).size)
    }

    @Test
    fun rowStraddlingTheGapJoinsTildeAndNoBreakSpace() {
        val table = KeyboardTable.of(full, hidesControls = true)
        assertEquals(6, table.keyboardIndex(full.indexOf(0x7E)))
        assertArrayEquals(intArrayOf(0x7E, 0xA0), table.row(3, 2))
    }

    @Test
    fun rebuildsOnlyForAnotherStorageOrFlag() {
        val table = KeyboardTable.of(full, hidesControls = true)
        assertTrue(table.isFor(full, hidesControls = true))
        assertFalse(table.isFor(full, hidesControls = false))
        assertFalse(table.isFor(full.copyOf(), hidesControls = true))
    }
}
