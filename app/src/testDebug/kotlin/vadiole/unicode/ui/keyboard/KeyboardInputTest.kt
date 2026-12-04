package vadiole.unicode.ui.keyboard

import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardInputTest {

    @Test
    fun backspaceRemovesOneCodePoint() {
        assertEquals(0, lastCodePointLength(""))
        assertEquals(1, lastCodePointLength("a"))
        assertEquals(1, lastCodePointLength("ab"))
        assertEquals(2, lastCodePointLength("😀"))
        assertEquals(2, lastCodePointLength("a😀".takeLast(2)))
        assertEquals(1, lastCodePointLength("❤️"))
        assertEquals(1, lastCodePointLength("👍‍"))
        assertEquals(2, lastCodePointLength("🏽"))
    }

    @Test
    fun backspaceTreatsLoneSurrogatesAsOneUnit() {
        assertEquals(1, lastCodePointLength("\uDE00"))
        assertEquals(1, lastCodePointLength("a\uDE00"))
        assertEquals(1, lastCodePointLength("\uD83D"))
        assertEquals(1, lastCodePointLength("\uDE00\uD83D"))
    }

    @Test
    fun enterIsNewLineWithoutAction() {
        assertNull(enterAction(EditorInfo.IME_ACTION_UNSPECIFIED, 0, false))
        assertNull(enterAction(EditorInfo.IME_ACTION_NONE, 0, false))
        assertNull(enterAction(EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_ENTER_ACTION, 0, false))
        assertNull(enterAction(EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_ENTER_ACTION, 7, true))
    }

    @Test
    fun enterPerformsFieldAction() {
        assertEquals(EditorInfo.IME_ACTION_SEARCH, enterAction(EditorInfo.IME_ACTION_SEARCH, 0, false))
        assertEquals(EditorInfo.IME_ACTION_SEND, enterAction(EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI, 0, false))
        assertEquals(EditorInfo.IME_ACTION_DONE, enterAction(EditorInfo.IME_ACTION_DONE, 0, true))
        assertEquals(EditorInfo.IME_ACTION_GO, enterAction(EditorInfo.IME_ACTION_GO, 99, false))
    }

    @Test
    fun enterPrefersLabelledActionId() {
        assertEquals(99, enterAction(EditorInfo.IME_ACTION_DONE, 99, true))
        assertEquals(99, enterAction(EditorInfo.IME_ACTION_UNSPECIFIED, 99, true))
    }

    @Test
    fun lineBreaksAreEnter() {
        assertTrue(isLineBreak(0x0A))
        assertTrue(isLineBreak(0x0D))
        assertFalse(isLineBreak(0x09))
        assertFalse(isLineBreak(0x2028))
        assertFalse(isLineBreak(0x85))
    }
}
