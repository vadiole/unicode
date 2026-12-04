package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vadiole.unicode.ui.keyboard.LetterStylesController.Shift

class LetterStylesControllerTest {

    private class FakeOutput : LetterStylesController.Output {
        val committed = StringBuilder()
        var caps = false
        var time = 1_000L
        var enters = 0
        var deletes = 0

        override fun compose(text: String) = true
        override fun finish() = Unit
        override fun commit(text: String): Boolean {
            committed.append(text)
            return true
        }

        override fun deleteBefore() {
            deletes++
        }

        override fun enter() {
            enters++
        }

        override fun capsMode() = caps
        override fun beginBatch() = Unit
        override fun endBatch() = Unit
        override fun now() = time
    }

    private val output = FakeOutput()
    private val controller = LetterStylesController(output, DOUBLE_TAP).apply { setStyle(LetterStyle.PLAIN, LetterStyle.PLAIN.base) }

    private fun tapShift(after: Long = 1_000L) {
        output.time += after
        controller.shiftDown()
        controller.shiftUp()
    }

    private fun tap(char: Char) {
        controller.keyDown(char)
        controller.key(char)
    }

    private fun typed() = output.committed.toString()

    @Test
    fun tapTogglesShift() {
        tapShift()
        assertEquals(Shift.ONCE, controller.shift)
        tapShift()
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun doubleTapFromOffLocks() {
        tapShift()
        tapShift(after = 100)
        assertEquals(Shift.LOCKED, controller.shift)
        tap('a')
        tap('b')
        assertEquals("AB", typed())
        assertEquals(Shift.LOCKED, controller.shift)
    }

    @Test
    fun slowSecondTapDoesNotLock() {
        tapShift()
        tapShift(after = DOUBLE_TAP + 1)
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun twoQuickTapsFromAutomaticCapitalsLock() {
        output.caps = true
        controller.open()
        assertEquals(Shift.ONCE, controller.shift)
        tapShift()
        assertEquals(Shift.OFF, controller.shift)
        tapShift(after = 100)
        assertEquals(Shift.LOCKED, controller.shift)
    }

    @Test
    fun tapAndQuickTapFromLockedGiveOnce() {
        tapShift()
        tapShift(after = 100)
        tapShift(after = DOUBLE_TAP + 1)
        assertEquals(Shift.OFF, controller.shift)
        tapShift(after = 100)
        assertEquals(Shift.ONCE, controller.shift)
    }

    @Test
    fun quickThirdTapUnlocks() {
        tapShift()
        tapShift(after = 100)
        tapShift(after = 100)
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun shiftLetterQuickShiftDoesNotLock() {
        tapShift()
        output.time += 50
        tap('a')
        tapShift(after = 50)
        assertEquals("A", typed())
        assertEquals(Shift.ONCE, controller.shift)
    }

    @Test
    fun holdFromOffTypesCapitalsAndReturnsOff() {
        controller.shiftDown()
        tap('n')
        tap('a')
        controller.shiftUp()
        assertEquals("NA", typed())
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun holdFromAutomaticOnceTypesCapitalsAndReturnsOff() {
        output.caps = true
        controller.open()
        controller.shiftDown()
        for (c in "nasa") tap(c)
        controller.shiftUp()
        assertEquals("NASA", typed())
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun holdFromLockedStaysLocked() {
        tapShift()
        tapShift(after = 100)
        output.time += 1_000
        controller.shiftDown()
        tap('o')
        tap('k')
        controller.shiftUp()
        tap('x')
        assertEquals("OKX", typed())
        assertEquals(Shift.LOCKED, controller.shift)
    }

    @Test
    fun holdWithoutTypingKeepsTheTapResult() {
        controller.shiftDown()
        controller.shiftUp()
        assertEquals(Shift.ONCE, controller.shift)
    }

    @Test
    fun overlappedChordFromOffTypesACapital() {
        controller.shiftDown()
        controller.keyDown('a')
        controller.shiftUp()
        controller.key('a')
        tap('b')
        assertEquals("Ab", typed())
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun overlappedChordFromLockedStaysLocked() {
        tapShift()
        tapShift(after = 100)
        output.time += 1_000
        controller.shiftDown()
        controller.keyDown('a')
        controller.shiftUp()
        controller.key('a')
        assertEquals("A", typed())
        assertEquals(Shift.LOCKED, controller.shift)
    }

    @Test
    fun releasingShiftKeepsTheCaseOfALetterAlreadyDown() {
        tapShift()
        controller.keyDown('a')
        tapShift()
        controller.key('a')
        assertEquals("A", typed())
    }

    @Test
    fun rolledLettersUseUpOnce() {
        tapShift()
        controller.keyDown('h')
        controller.key('h')
        controller.keyDown('e')
        controller.key('e')
        assertEquals("He", typed())
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun letterCapturedDuringHoldDoesNotUseUpOnce() {
        controller.shiftDown()
        assertTrue(controller.isShiftHeld)
        tap('a')
        assertEquals(Shift.ONCE, controller.shift)
        tap('b')
        controller.shiftUp()
        tap('c')
        assertEquals("ABc", typed())
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun digitsAndPunctuationNeverUseUpOnce() {
        tapShift()
        tap('1')
        tap(',')
        controller.space()
        controller.delete()
        tap('a')
        assertEquals("1, A", typed())
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun singleCaseStyleTurnsShiftOff() {
        tapShift()
        tapShift(after = 100)
        controller.setStyle(LetterStyle.SQUARED, LetterStyle.SQUARED.base)
        assertEquals(Shift.OFF, controller.shift)
        assertFalse(controller.showsCapitals)
    }

    @Test
    fun shiftUpInSingleCaseStyleDoesNotRelock() {
        tapShift()
        tapShift(after = 100)
        output.time += 1_000
        controller.shiftDown()
        tap('a')
        controller.setStyle(LetterStyle.SUBSCRIPT, LetterStyle.SUBSCRIPT.base)
        controller.shiftUp()
        assertEquals(Shift.OFF, controller.shift)
        assertFalse(controller.isShiftHeld)
        tap('a')
        assertEquals("Aₐ", typed())
    }

    @Test
    fun accessibilityClickTogglesShift() {
        controller.shiftAccessibilityClick()
        assertEquals(Shift.ONCE, controller.shift)
        assertFalse(controller.isShiftHeld)
        controller.shiftAccessibilityClick()
        assertEquals(Shift.OFF, controller.shift)
        controller.lockShift()
        controller.shiftAccessibilityClick()
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun accessibilityClicksNeverCountAsDoubleTap() {
        tapShift()
        output.time += 100
        controller.shiftAccessibilityClick()
        tapShift(after = 100)
        assertEquals(Shift.ONCE, controller.shift)
    }

    @Test
    fun accessibilityClickOnLetterInOnceTypesCapitalAndTurnsShiftOff() {
        controller.shiftAccessibilityClick()
        controller.keyAccessibility('q')
        controller.keyAccessibility('q')
        assertEquals("Qq", typed())
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun automaticCapitalsAfterSpaceAndEnter() {
        tap('a')
        output.caps = true
        controller.space()
        assertEquals(Shift.ONCE, controller.shift)
        tap('b')
        assertEquals(Shift.OFF, controller.shift)
        controller.enterKey()
        assertEquals(1, output.enters)
        assertEquals(Shift.ONCE, controller.shift)
        output.caps = false
        controller.space()
        assertEquals(Shift.ONCE, controller.shift)
    }

    @Test
    fun automaticCapitalsKeepLockAndSkipSingleCase() {
        output.caps = true
        controller.lockShift()
        controller.space()
        assertEquals(Shift.LOCKED, controller.shift)
        controller.setStyle(LetterStyle.NEGATIVE_CIRCLED, LetterStyle.NEGATIVE_CIRCLED.base)
        controller.open()
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun keysTypeTheStyle() {
        controller.setStyle(LetterStyle.FRAKTUR, LetterStyle.FRAKTUR.base)
        tapShift()
        tap('h')
        tap('i')
        tap('1')
        controller.space()
        assertEquals("ℌ𝔦" + "1 ", typed())
        controller.setStyle(LetterStyle.FULLWIDTH, LetterStyle.FULLWIDTH.base)
        controller.space()
        tap('.')
        assertTrue(typed().endsWith("　．"))
    }

    @Test
    fun tableEditsPassThrough() {
        assertTrue(controller.commitText("→"))
        controller.deleteBefore()
        controller.enter()
        assertEquals("→", typed())
        assertEquals(1, output.deletes)
        assertEquals(1, output.enters)
        assertEquals(Shift.OFF, controller.shift)
    }

    private companion object {
        const val DOUBLE_TAP = 300L
    }
}
