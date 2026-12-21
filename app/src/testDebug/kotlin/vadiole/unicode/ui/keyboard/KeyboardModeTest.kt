package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyboardModeTest {

    @Test
    fun tappingAKeyFromTheGridOpensItsMode() {
        assertEquals(Panel.SEARCH, KeyboardMode.toggle(null, Panel.SEARCH))
        assertEquals(Panel.STYLES, KeyboardMode.toggle(null, Panel.STYLES))
    }

    @Test
    fun tappingTheSelectedKeyReturnsToTheGrid() {
        assertNull(KeyboardMode.toggle(Panel.SEARCH, Panel.SEARCH))
        assertNull(KeyboardMode.toggle(Panel.STYLES, Panel.STYLES))
    }

    @Test
    fun tappingTheOtherKeySwapsModesDirectly() {
        assertEquals(Panel.STYLES, KeyboardMode.toggle(Panel.SEARCH, Panel.STYLES))
        assertEquals(Panel.SEARCH, KeyboardMode.toggle(Panel.STYLES, Panel.SEARCH))
    }
}
