package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SequenceCellsTest {
    private fun text(vararg codePoints: Int) = String(codePoints, 0, codePoints.size)

    private val flag = text(0x1F1FA, 0x1F1E6)
    private val wave = text(0x1F44B, 0x1F3FD)

    @Test
    fun singleCodePointsStayThemselvesInOrder() {
        val cells = SequenceCells().cells(listOf("a", text(0x1F600), "—"))
        assertArrayEquals(intArrayOf(0x61, 0x1F600, 0x2014), cells)
    }

    @Test
    fun aSequenceGetsACellPastTheLastCodePointThatTypesItsText() {
        val sequences = SequenceCells()
        val cells = sequences.cells(listOf("a", flag, "b", "é"))
        assertEquals(0x61, cells[0])
        assertEquals(0x62, cells[2])
        assertTrue(SequenceCells.isSequence(cells[1]))
        assertTrue(SequenceCells.isSequence(cells[3]))
        assertTrue(cells[1] > Character.MAX_CODE_POINT)
        assertEquals(flag, sequences.textOf(cells[1]))
        assertEquals("é", sequences.textOf(cells[3]))
    }

    @Test
    fun aSequenceKeepsItsCellWhenTheListAroundItChanges() {
        val sequences = SequenceCells()
        val before = sequences.cells(listOf(flag, wave))
        val after = sequences.cells(listOf(wave))
        assertEquals(before[1], after[0])
        assertArrayEquals(before, sequences.cells(listOf(flag, wave)))
    }

    @Test
    fun aCodePointIsNeverASequence() {
        val sequences = SequenceCells()
        assertFalse(SequenceCells.isSequence(Character.MAX_CODE_POINT))
        assertNull(sequences.textOf(0x61))
        assertNull(sequences.textOf(SequenceCells.FIRST))
    }
}
