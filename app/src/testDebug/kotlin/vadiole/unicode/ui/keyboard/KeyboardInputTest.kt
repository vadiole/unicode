package vadiole.unicode.ui.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardInputTest {

    @Test
    fun enterIsNewLineWithoutAction() {
        assertNull(enterAction(EditorInfo.IME_ACTION_UNSPECIFIED, 0, false))
        assertNull(enterAction(EditorInfo.IME_ACTION_NONE, 0, false))
        assertNull(enterAction(EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_ENTER_ACTION, 0, false))
        assertNull(enterAction(EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_ENTER_ACTION, 7, true))
    }

    @Test
    fun aPickedLineBreakBreaksTheLineOnlyInMultiLineTextFields() {
        assertTrue(isMultiLine(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE))
        assertTrue(isMultiLine(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES))
        assertFalse(isMultiLine(InputType.TYPE_CLASS_TEXT))
        assertFalse(isMultiLine(InputType.TYPE_TEXT_FLAG_MULTI_LINE))
        assertFalse(isMultiLine(InputType.TYPE_NULL))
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
    fun enterIconShowsFieldAction() {
        assertEquals(EnterIcon.FORWARD, enterIcon(EditorInfo.IME_ACTION_SEARCH))
        assertEquals(EnterIcon.FORWARD, enterIcon(EditorInfo.IME_ACTION_GO))
        assertEquals(EnterIcon.FORWARD, enterIcon(EditorInfo.IME_ACTION_NEXT))
        assertEquals(EnterIcon.SEND, enterIcon(EditorInfo.IME_ACTION_SEND))
        assertEquals(EnterIcon.BACK, enterIcon(EditorInfo.IME_ACTION_PREVIOUS))
        assertEquals(EnterIcon.DONE, enterIcon(EditorInfo.IME_ACTION_DONE))
    }

    @Test
    fun enterIconIsNewLineWithoutKnownAction() {
        assertEquals(EnterIcon.ENTER, enterIcon(null))
        assertEquals(EnterIcon.ENTER, enterIcon(99))
        assertEquals(EnterIcon.ENTER, enterIcon(enterAction(EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_ENTER_ACTION, 0, false)))
    }

    @Test
    fun enterIconFollowsLabelledActionId() {
        assertEquals(EnterIcon.DONE, enterIcon(enterAction(EditorInfo.IME_ACTION_SEND, EditorInfo.IME_ACTION_DONE, true)))
        assertEquals(EnterIcon.ENTER, enterIcon(enterAction(EditorInfo.IME_ACTION_SEND, 100, true)))
    }

    @Test
    fun lineBreaksAreEnter() {
        assertTrue(isLineBreak(0x0A))
        assertTrue(isLineBreak(0x0D))
        assertFalse(isLineBreak(0x09))
        assertFalse(isLineBreak(0x2028))
        assertFalse(isLineBreak(0x85))
    }

    @Test
    fun passwordFieldsAreText() {
        assertTrue(isPassword(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        assertTrue(isPassword(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD))
        assertTrue(isPassword(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS))
        assertTrue(isPassword(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
    }

    @Test
    fun otherFieldsAreNotPasswords() {
        assertFalse(isPassword(InputType.TYPE_CLASS_TEXT))
        assertFalse(isPassword(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        assertFalse(isPassword(InputType.TYPE_CLASS_NUMBER))
        assertFalse(isPassword(InputType.TYPE_CLASS_PHONE or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
        assertFalse(isPassword(InputType.TYPE_NULL))
    }

    @Test
    fun textFieldsTakeSymbols() {
        assertTrue(takesSymbols(InputType.TYPE_NULL))
        assertTrue(takesSymbols(InputType.TYPE_CLASS_TEXT))
        assertTrue(takesSymbols(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        assertTrue(takesSymbols(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_MULTI_LINE))
        assertTrue(takesSymbols(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE))
    }

    @Test
    fun numberPhoneAndDateFieldsDontTakeSymbols() {
        assertFalse(takesSymbols(InputType.TYPE_CLASS_NUMBER))
        assertFalse(takesSymbols(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED))
        assertFalse(takesSymbols(InputType.TYPE_CLASS_PHONE))
        assertFalse(takesSymbols(InputType.TYPE_CLASS_DATETIME))
        assertFalse(takesSymbols(InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_TIME))
    }

    @Test
    fun passwordFieldsDontTakeSymbols() {
        assertFalse(takesSymbols(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        assertFalse(takesSymbols(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD))
        assertFalse(takesSymbols(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS))
        assertFalse(takesSymbols(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
    }

    @Test
    fun spokenNameIsLowercaseEnglish() {
        assertEquals("no-break space", spokenName("NO-BREAK SPACE", "NBSP"))
        assertEquals("zero width joiner", spokenName("ZERO WIDTH JOINER", "ZWJ"))
    }

    @Test
    fun spokenNameSpellsLabelWithoutName() {
        assertEquals("Z W J", spokenName(null, "ZWJ"))
        assertEquals("V S 1 6", spokenName("", "VS16"))
        assertEquals("3 / M S P", spokenName(" ", "3/MSP"))
    }
}
