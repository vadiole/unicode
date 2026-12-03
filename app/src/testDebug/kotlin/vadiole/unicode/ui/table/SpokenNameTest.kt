package vadiole.unicode.ui.table

import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenNameTest {

    @Test
    fun readsTheNameInLowercase() {
        assertEquals("latin capital letter a", spokenName(0x41))
        assertEquals("grinning face", spokenName(0x1F600))
    }

    @Test
    fun readsControlCharactersByName() {
        assertEquals("null", spokenName(0x0))
    }

    @Test
    fun fallsBackToTheCodeWhenThereIsNoName() {
        assertEquals("U+10FFFF", spokenName(0x10FFFF))
        assertEquals("U+0378", spokenName(0x378))
    }
}
