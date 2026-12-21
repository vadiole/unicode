package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TypedStackTest {

    @Test
    fun oneCommitThenBackspaceDeletesIt() {
        val stack = TypedStack()
        stack.typed(1, 5)
        stack.onSelection(6, 6)
        assertTrue(stack.deleted())
        assertFalse(stack.deleted())
    }

    @Test
    fun surrogatePairCountsAsOneCommit() {
        val stack = TypedStack()
        stack.typed(2, 0)
        stack.onSelection(2, 2)
        assertTrue(stack.deleted())
        stack.onSelection(0, 0)
        assertTrue(stack.isEmpty)
        stack.typed(1, -1)
        stack.onSelection(1, 1)
        assertFalse(stack.isEmpty)
    }

    @Test
    fun lateUpdatesAfterFastCommitsKeepTheStack() {
        val stack = TypedStack()
        stack.typed(1, 3)
        stack.typed(1, 3)
        stack.onSelection(4, 4)
        stack.onSelection(5, 5)
        assertTrue(stack.deleted())
        assertTrue(stack.deleted())
        assertFalse(stack.deleted())
    }

    @Test
    fun coalescedUpdateMatchesTheLastCommit() {
        val stack = TypedStack()
        stack.typed(1, 3)
        stack.typed(2, 3)
        stack.onSelection(6, 6)
        stack.onSelection(6, 6)
        assertTrue(stack.deleted())
        assertTrue(stack.deleted())
    }

    @Test
    fun nextCommitContinuesFromExpectedEndNotStaleCursor() {
        val stack = TypedStack()
        stack.typed(1, 3)
        stack.typed(1, 3)
        stack.onSelection(4, 4)
        stack.onSelection(5, 5)
        stack.deleted()
        stack.typed(1, 5)
        stack.onSelection(4, 4)
        stack.onSelection(5, 5)
        assertTrue(stack.deleted())
        assertTrue(stack.deleted())
        assertFalse(stack.deleted())
    }

    @Test
    fun cursorMoveClears() {
        val stack = TypedStack()
        stack.typed(1, 3)
        stack.onSelection(4, 4)
        stack.onSelection(1, 1)
        assertTrue(stack.isEmpty)
        stack.onSelection(4, 4)
        assertFalse(stack.deleted())
    }

    @Test
    fun moveAwayBeforeLateUpdateClears() {
        val stack = TypedStack()
        stack.typed(1, 3)
        stack.onSelection(0, 0)
        stack.onSelection(4, 4)
        assertFalse(stack.deleted())
    }

    @Test
    fun selectionClears() {
        val stack = TypedStack()
        stack.typed(1, 3)
        stack.onSelection(4, 4)
        stack.onSelection(3, 4)
        assertFalse(stack.deleted())
    }

    @Test
    fun repeatedUpdateAtExpectedEndKeepsTheStack() {
        val stack = TypedStack()
        stack.typed(1, 3)
        stack.onSelection(4, 4)
        stack.onSelection(4, 4)
        assertTrue(stack.deleted())
    }

    @Test
    fun backspaceAfterClearFallsBack() {
        val stack = TypedStack()
        stack.typed(1, 3)
        stack.clear()
        assertFalse(stack.deleted())
        stack.typed(1, 9)
        stack.onSelection(10, 10)
        assertTrue(stack.deleted())
    }

    @Test
    fun unknownCursorTracksNothing() {
        val stack = TypedStack()
        stack.typed(1, -1)
        assertFalse(stack.deleted())
    }

    @Test
    fun deletingPastStackFallsBackButKeepsCursor() {
        val stack = TypedStack()
        stack.typed(1, 3)
        stack.onSelection(4, 4)
        assertTrue(stack.deleted())
        assertFalse(stack.deleted())
        stack.typed(1, 99)
        stack.onSelection(3, 3)
        stack.onSelection(4, 4)
        assertTrue(stack.deleted())
    }

    @Test
    fun aCommitTheFieldNeverConfirmedDisarmsTheStack() {
        val stack = TypedStack()
        stack.typed(1, 3)
        assertFalse(stack.deleted())
        assertTrue(stack.isEmpty)
    }

    @Test
    fun aRejectedCommitAfterConfirmedOnesDisarmsTheStack() {
        val stack = TypedStack()
        stack.typed(1, 3)
        stack.onSelection(4, 4)
        stack.typed(1, 4)
        assertFalse(stack.deleted())
        assertTrue(stack.isEmpty)
        stack.onSelection(5, 5)
        assertFalse(stack.deleted())
    }

    @Test
    fun repeatedBackspacesKeepDeletingBeforeTheirUpdatesArrive() {
        val stack = TypedStack()
        stack.typed(1, 3)
        stack.typed(1, 3)
        stack.onSelection(5, 5)
        assertTrue(stack.deleted())
        assertTrue(stack.deleted())
        assertFalse(stack.deleted())
    }

    @Test
    fun keepsOnlyTheNewestCommitsWhenFull() {
        val stack = TypedStack()
        repeat(100) {
            stack.typed(1, 0)
            stack.onSelection(it + 1, it + 1)
        }
        var count = 0
        while (stack.deleted()) count++
        assertEquals(64, count)
    }
}
