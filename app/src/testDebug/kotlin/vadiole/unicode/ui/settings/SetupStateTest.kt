package vadiole.unicode.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class SetupStateTest {
    @Test
    fun turnedOffInAndroidIsAlwaysOff() {
        for (selected in listOf(false, true)) {
            for (used in listOf(false, true)) assertEquals(SetupState.Off, SetupState.of(enabled = false, selected, used))
        }
    }

    @Test
    fun enabledButNeverSelectedOrUsedIsOn() {
        assertEquals(SetupState.On, SetupState.of(enabled = true, selected = false, used = false))
    }

    @Test
    fun selectingMakesItReady() {
        assertEquals(SetupState.Ready, SetupState.of(enabled = true, selected = true, used = false))
    }

    @Test
    fun readyStaysAfterSwitchingAway() {
        assertEquals(SetupState.Ready, SetupState.of(enabled = true, selected = false, used = true))
    }
}
