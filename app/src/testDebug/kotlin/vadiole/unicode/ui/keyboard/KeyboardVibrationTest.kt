package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardVibrationTest {

    @Test
    fun theDefaultIsAQuarterOfAClick() {
        assertEquals(0.25f, KeyboardVibration.DEFAULT_STRENGTH, 0f)
    }

    @Test
    fun theDefaultSitsInsideTheSliderRange() {
        assertTrue(KeyboardVibration.DEFAULT_STRENGTH in KeyboardVibration.MIN_STRENGTH..KeyboardVibration.MAX_STRENGTH)
    }

    @Test
    fun theNoteNamesTheAndroidSettingThatMutesTheKeyboard() {
        assertEquals(KeyboardVibration.SystemMute.TOUCH_FEEDBACK, KeyboardVibration.systemMute(true, isTouchFeedbackOn = false, isKeyboardVibrationOn = false))
        assertEquals(KeyboardVibration.SystemMute.KEYBOARD_VIBRATION, KeyboardVibration.systemMute(true, isTouchFeedbackOn = true, isKeyboardVibrationOn = false))
        assertNull(KeyboardVibration.systemMute(true, isTouchFeedbackOn = true, isKeyboardVibrationOn = true))
    }

    @Test
    fun noNoteExplainsAMuteThePersonChose() {
        assertNull(KeyboardVibration.systemMute(false, isTouchFeedbackOn = false, isKeyboardVibrationOn = false))
    }
}
