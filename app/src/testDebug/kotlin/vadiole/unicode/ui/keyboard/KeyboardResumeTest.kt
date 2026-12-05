package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vadiole.unicode.ui.keyboard.KeyboardResume.Companion.PLACE_ALWAYS
import vadiole.unicode.ui.keyboard.KeyboardResume.Companion.PLACE_RECENT
import vadiole.unicode.ui.keyboard.KeyboardResume.Companion.PLACE_TOP
import vadiole.unicode.ui.keyboard.KeyboardResume.Companion.WINDOW

class KeyboardResumeTest {
    private val savedAt = 1_000_000L

    private fun resume(packageName: String? = "chat", anchor: Int = 0x2211) =
        KeyboardResume(anchor, offset = -30, spanCount = 8, rowHeight = 120, packageName = packageName, at = savedAt, stylesOpen = false)

    @Test
    fun samePackageInsideTheWindowMatches() {
        assertTrue(resume().matches("chat", savedAt, PLACE_RECENT))
        assertTrue(resume().matches("chat", savedAt + WINDOW - 1, PLACE_RECENT))
    }

    @Test
    fun anotherPackageNeverMatches() {
        assertFalse(resume().matches("mail", savedAt + 1, PLACE_RECENT))
        assertFalse(resume().matches("mail", savedAt + 1, PLACE_ALWAYS))
        assertFalse(resume().matches(null, savedAt + 1, PLACE_ALWAYS))
        assertFalse(resume(packageName = null).matches(null, savedAt + 1, PLACE_ALWAYS))
    }

    @Test
    fun pastTheWindowOnlyAlwaysMatches() {
        assertFalse(resume().matches("chat", savedAt + WINDOW, PLACE_RECENT))
        assertTrue(resume().matches("chat", savedAt + 30 * WINDOW, PLACE_ALWAYS))
    }

    @Test
    fun topNeverMatches() {
        assertFalse(resume().matches("chat", savedAt, PLACE_TOP))
    }

    @Test
    fun clockGoingBackwardsDoesNotMatch() {
        assertFalse(resume().matches("chat", savedAt - 1, PLACE_RECENT))
        assertFalse(resume().matches("chat", savedAt - 1, PLACE_ALWAYS))
    }

    @Test
    fun offsetIsDroppedOnASpanOrRowHeightMismatch() {
        assertEquals(-30, resume().offsetFor(spanCount = 8, rowHeight = 120))
        assertEquals(0, resume().offsetFor(spanCount = 12, rowHeight = 120))
        assertEquals(0, resume().offsetFor(spanCount = 8, rowHeight = 96))
    }

    @Test
    fun topRowsCarryNoAnchor() {
        assertTrue(resume().hasAnchor)
        assertFalse(resume(anchor = KeyboardResume.NO_ANCHOR).hasAnchor)
    }
}
