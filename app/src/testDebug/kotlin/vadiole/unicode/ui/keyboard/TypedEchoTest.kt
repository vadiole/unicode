package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TypedEchoTest {

    @Test
    fun echoesLabelledInvisibleCharacters() {
        assertTrue(TypedEcho.echoes(0xA0, "NBSP"))
        assertTrue(TypedEcho.echoes(0x200D, "ZWJ"))
        assertTrue(TypedEcho.echoes(0x09, "HT"))
        assertTrue(TypedEcho.echoes(0xFE0F, "VS16"))
    }

    @Test
    fun skipsSpaceLineBreaksAndUnlabelled() {
        assertFalse(TypedEcho.echoes(0x20, "SP"))
        assertFalse(TypedEcho.echoes(0x0A, "LF"))
        assertFalse(TypedEcho.echoes(0x0D, "CR"))
        assertFalse(TypedEcho.echoes(0x41, null))
    }

    @Test
    fun lookupCountsWithinWindowOfTap() {
        assertTrue(TypedEcho.isInTime(1000, 1000))
        assertTrue(TypedEcho.isInTime(1000, 1000 + TypedEcho.LOOKUP_WINDOW))
        assertFalse(TypedEcho.isInTime(1000, 1001 + TypedEcho.LOOKUP_WINDOW))
        assertFalse(TypedEcho.isInTime(1000, 999))
    }
}
