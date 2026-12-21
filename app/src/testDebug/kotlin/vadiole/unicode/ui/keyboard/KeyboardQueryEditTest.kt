package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardQueryEditTest {
    private fun reopened(query: String = "arrow") = KeyboardQueryEdit(MAX).apply {
        open()
        set(query)
        close()
        reset()
        open()
    }

    @Test
    fun firstOpenStartsEmptyWithCaret() {
        val edit = KeyboardQueryEdit(MAX).apply { open() }
        assertEquals("", edit.text)
        assertFalse(edit.isReplacing)
    }

    @Test
    fun reopenRestoresTheQuerySelected() {
        val edit = reopened()
        assertEquals("arrow", edit.text)
        assertTrue(edit.isReplacing)
    }

    @Test
    fun emptyQueryReopensWithCaret() {
        val edit = reopened("")
        assertEquals("", edit.text)
        assertFalse(edit.isReplacing)
    }

    @Test
    fun forgetStartsTheNextOpenEmpty() {
        val edit = reopened()
        edit.close()
        edit.forget()
        edit.reset()
        edit.open()
        assertEquals("", edit.text)
        assertFalse(edit.isReplacing)
    }

    @Test
    fun aRebuiltKeyboardReopensTheCarriedQuerySelected() {
        val edit = KeyboardQueryEdit(MAX).apply {
            remember("arrow")
            open()
        }
        assertEquals("arrow", edit.text)
        assertTrue(edit.isReplacing)
    }

    @Test
    fun letterReplacesTheSelectedQuery() {
        val edit = reopened()
        assertTrue(edit.type("l"))
        assertEquals("l", edit.text)
        assertFalse(edit.isReplacing)
        edit.type("e")
        assertEquals("le", edit.text)
    }

    @Test
    fun spaceDropsTheSelectionAndAppends() {
        val edit = reopened()
        assertTrue(edit.type(" "))
        assertEquals("arrow ", edit.text)
        assertFalse(edit.isReplacing)
    }

    @Test
    fun spaceAfterSpaceOnlyDropsTheSelection() {
        val edit = reopened("arrow ")
        assertTrue(edit.type(" "))
        assertEquals("arrow ", edit.text)
        assertFalse(edit.isReplacing)
        assertFalse(edit.type(" "))
    }

    @Test
    fun firstBackspaceClearsAndItsRepeatDeletesNothing() {
        val edit = reopened()
        assertTrue(edit.delete(isRepeat = false))
        assertEquals("", edit.text)
        assertFalse(edit.isReplacing)
        assertFalse(edit.delete(isRepeat = true))
        assertFalse(edit.delete(isRepeat = true))
        assertEquals("", edit.text)
    }

    @Test
    fun nextBackspacePressDeletesAgain() {
        val edit = reopened()
        edit.delete(isRepeat = false)
        edit.type("ab")
        assertFalse(edit.delete(isRepeat = true))
        assertEquals("ab", edit.text)
        assertTrue(edit.delete(isRepeat = false))
        assertEquals("a", edit.text)
        assertTrue(edit.delete(isRepeat = true))
        assertEquals("", edit.text)
    }

    @Test
    fun backspaceWithCaretDeletesOneCharacter() {
        val edit = reopened()
        assertTrue(edit.placeCaret())
        assertTrue(edit.delete(isRepeat = false))
        assertEquals("arro", edit.text)
        assertTrue(edit.delete(isRepeat = true))
        assertEquals("arr", edit.text)
    }

    @Test
    fun placeCaretKeepsTheTextAndChangesOnce() {
        val edit = reopened()
        assertTrue(edit.placeCaret())
        assertEquals("arrow", edit.text)
        assertFalse(edit.isReplacing)
        assertFalse(edit.placeCaret())
    }

    @Test
    fun setTextDropsTheSelection() {
        val edit = reopened()
        edit.set("")
        assertEquals("", edit.text)
        assertFalse(edit.isReplacing)
    }

    @Test
    fun typingStopsAtTheLimit() {
        val edit = KeyboardQueryEdit(3).apply { open() }
        edit.type("abc")
        assertFalse(edit.type("d"))
        assertFalse(edit.type(" "))
        assertEquals("abc", edit.text)
    }

    @Test
    fun replacementIsCutToTheLimit() {
        val edit = KeyboardQueryEdit(3).apply {
            open()
            set("abc")
            close()
            reset()
            open()
        }
        edit.type("wxyz")
        assertEquals("wxy", edit.text)
    }

    @Test
    fun leadingSpaceIsIgnored() {
        val edit = KeyboardQueryEdit(MAX).apply { open() }
        assertFalse(edit.type(" "))
        assertEquals("", edit.text)
    }

    @Test
    fun resetKeepsTheMemory() {
        val edit = reopened()
        edit.type("x")
        edit.close()
        edit.reset()
        assertEquals("", edit.text)
        edit.open()
        assertEquals("x", edit.text)
        assertTrue(edit.isReplacing)
    }

    private companion object {
        const val MAX = 48
    }
}
