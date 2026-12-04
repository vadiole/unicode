package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CursorMathTest {

    @Test
    fun oneStepPerTenDipsAndLeftoverStaysBehind() {
        assertEquals(0, CursorMath.steps(9.9f, 10f))
        assertEquals(1, CursorMath.steps(19f, 10f))
        assertEquals(-2, CursorMath.steps(-25f, 10f))
    }

    @Test
    fun aFastMoveSendsAtMostFourSteps() {
        assertEquals(4, CursorMath.steps(200f, 10f))
        assertEquals(-4, CursorMath.steps(-200f, 10f))
    }

    @Test
    fun forwardStopsWhenNothingFollowsTheCursor() {
        assertFalse(CursorMath.allows(forward = true, after = "", start = 5, end = 5, pending = 0))
        assertTrue(CursorMath.allows(forward = true, after = "a", start = 5, end = 5, pending = 0))
    }

    @Test
    fun forwardAtTheEndStillCollapsesASelection() {
        assertTrue(CursorMath.allows(forward = true, after = "", start = 2, end = 5, pending = 0))
        assertFalse(CursorMath.allows(forward = true, after = "", start = 2, end = 5, pending = 1))
    }

    @Test
    fun forwardIsUnguardedWhenTheFieldCantBeRead() {
        assertTrue(CursorMath.allows(forward = true, after = null, start = 5, end = 5, pending = 0))
    }

    @Test
    fun backwardStopsAtTheStart() {
        assertFalse(CursorMath.allows(forward = false, after = "a", start = 0, end = 0, pending = 0))
        assertTrue(CursorMath.allows(forward = false, after = "a", start = 1, end = 1, pending = 0))
    }

    @Test
    fun backwardCountsStepsTheFieldHasntReportedYet() {
        assertTrue(CursorMath.allows(forward = false, after = "a", start = 2, end = 2, pending = 1))
        assertFalse(CursorMath.allows(forward = false, after = "a", start = 2, end = 2, pending = 2))
    }

    @Test
    fun backwardFromASelectionAtTheStartCollapsesOnceThenStops() {
        assertTrue(CursorMath.allows(forward = false, after = "a", start = 0, end = 4, pending = 0))
        assertFalse(CursorMath.allows(forward = false, after = "a", start = 0, end = 4, pending = 1))
    }

    @Test
    fun backwardIsUnguardedWhenTheSelectionIsUnknown() {
        assertTrue(CursorMath.allows(forward = false, after = null, start = -1, end = -1, pending = 3))
    }

    @Test
    fun directionFollowsTheStrongCharacterAfterTheCursor() {
        assertTrue(CursorMath.isRtl("ש", current = false))
        assertTrue(CursorMath.isRtl("ب", current = false))
        assertFalse(CursorMath.isRtl("a", current = true))
    }

    @Test
    fun neutralOrMissingTextKeepsTheDirection() {
        assertTrue(CursorMath.isRtl(" ", current = true))
        assertTrue(CursorMath.isRtl("5", current = true))
        assertFalse(CursorMath.isRtl("", current = false))
        assertTrue(CursorMath.isRtl(null, current = true))
    }
}
