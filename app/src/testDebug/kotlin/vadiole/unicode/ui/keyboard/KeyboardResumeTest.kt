package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vadiole.unicode.ui.keyboard.KeyboardResume.Companion.WINDOW

class KeyboardResumeTest {
    private val savedAt = 1_000_000L

    private fun resume(packageName: String? = "chat", anchor: Int = 0x2211) =
        KeyboardResume(anchor, offset = -30, spanCount = 8, rowHeight = 120, packageName = packageName, at = savedAt, stylesOpen = false)

    @Test
    fun samePackageInsideTheWindowMatches() {
        assertTrue(resume().matches("chat", savedAt))
        assertTrue(resume().matches("chat", savedAt + WINDOW - 1))
    }

    @Test
    fun anotherPackageNeverMatches() {
        assertFalse(resume().matches("mail", savedAt + 1))
        assertFalse(resume().matches(null, savedAt + 1))
        assertFalse(resume(packageName = null).matches(null, savedAt + 1))
    }

    @Test
    fun pastTheWindowDoesNotMatch() {
        assertFalse(resume().matches("chat", savedAt + WINDOW))
    }

    @Test
    fun clockGoingBackwardsDoesNotMatch() {
        assertFalse(resume().matches("chat", savedAt - 1))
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
