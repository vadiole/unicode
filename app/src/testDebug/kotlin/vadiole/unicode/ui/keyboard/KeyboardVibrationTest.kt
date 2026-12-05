package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardVibrationTest {

    @Test
    fun theDefaultIsAQuarterOfAClick() {
        assertEquals(0.25f, KeyboardVibration.defaultStrength(0), 0f)
    }

    @Test
    fun everyDefaultSitsInsideTheSliderRange() {
        for (option in 0 until KeyboardVibration.SYSTEM) {
            val strength = KeyboardVibration.defaultStrength(option)
            assertTrue(strength in KeyboardVibration.MIN_STRENGTH..KeyboardVibration.MAX_STRENGTH)
        }
    }

    @Test
    fun anUnknownOptionStillGivesAStrength() {
        assertEquals(KeyboardVibration.defaultStrength(0), KeyboardVibration.defaultStrength(-1), 0f)
        assertEquals(KeyboardVibration.defaultStrength(2), KeyboardVibration.defaultStrength(9), 0f)
    }
}
