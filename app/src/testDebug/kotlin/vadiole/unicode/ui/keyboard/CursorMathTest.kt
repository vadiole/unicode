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
    fun theAnchorTrailsTheFingerByAtMostFourSteps() {
        assertEquals(60f, CursorMath.anchor(0f, 100f, 10f), 0f)
        assertEquals(140f, CursorMath.anchor(200f, 100f, 10f), 0f)
        assertEquals(95f, CursorMath.anchor(95f, 100f, 10f), 0f)
    }

    @Test
    fun aResultTellsAnEdgeFromWaiting() {
        assertEquals(1, CursorMath.sent(1))
        assertFalse(CursorMath.hitEdge(1))
        assertEquals(0, CursorMath.sent(CursorMath.edge(0)))
        assertTrue(CursorMath.hitEdge(CursorMath.edge(0)))
        assertEquals(3, CursorMath.sent(CursorMath.edge(3)))
        assertTrue(CursorMath.hitEdge(CursorMath.edge(3)))
    }

    @Test
    fun forwardStopsWhenNothingFollowsTheCursor() {
        assertFalse(CursorMath.allows(forward = true, after = "", start = 5, end = 5))
        assertTrue(CursorMath.allows(forward = true, after = "a", start = 5, end = 5))
    }

    @Test
    fun forwardAtTheEndStillCollapsesASelection() {
        assertTrue(CursorMath.allows(forward = true, after = "", start = 2, end = 5))
    }

    @Test
    fun forwardIsUnguardedWhenTheFieldCantBeRead() {
        assertTrue(CursorMath.allows(forward = true, after = null, start = 5, end = 5))
    }

    @Test
    fun backwardStopsAtTheStart() {
        assertFalse(CursorMath.allows(forward = false, after = "a", start = 0, end = 0))
        assertTrue(CursorMath.allows(forward = false, after = "a", start = 1, end = 1))
    }

    @Test
    fun backwardFromASelectionAtTheStartCollapsesIt() {
        assertTrue(CursorMath.allows(forward = false, after = "a", start = 0, end = 4))
    }

    @Test
    fun backwardIsUnguardedWhenTheSelectionIsUnknown() {
        assertTrue(CursorMath.allows(forward = false, after = null, start = -1, end = -1))
    }

    @Test
    fun aStepWaitsForTheSelectionItCaused() {
        val gate = CursorGate(settle = 150L)
        assertTrue(gate.canSend(0L))
        gate.onSent(2, 2, 0L)
        assertFalse(gate.canSend(10L))
        gate.onSelection(0, 0)
        assertTrue(gate.canSend(20L))
    }

    @Test
    fun anUpdateWithTheSameSelectionDoesntConfirmAStep() {
        val gate = CursorGate(settle = 150L)
        gate.onSent(4, 4, 0L)
        gate.onSelection(4, 4)
        assertFalse(gate.canSend(10L))
    }

    @Test
    fun aStepTheFieldNeverReportsStopsBlockingAfterTheSettleTime() {
        val gate = CursorGate(settle = 150L)
        gate.onSent(4, 4, 0L)
        assertFalse(gate.canSend(150L))
        assertTrue(gate.canSend(151L))
    }

    @Test
    fun anUnknownSelectionNeverWaits() {
        val gate = CursorGate(settle = 150L)
        gate.onSent(-1, -1, 0L)
        assertTrue(gate.canSend(1L))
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

    @Test
    fun typedTextSetsTheDirectionFromItsLastStrongCharacter() {
        assertFalse(CursorMath.endsRtl("שלום abc 😀", current = true))
        assertTrue(CursorMath.endsRtl("abc שלום!", current = false))
        assertFalse(CursorMath.endsRtl("\uD835\uDC00", current = true))
        assertTrue(CursorMath.endsRtl("😀 ", current = true))
    }
}
