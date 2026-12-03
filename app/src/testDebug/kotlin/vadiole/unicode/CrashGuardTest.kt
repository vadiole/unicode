package vadiole.unicode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashGuardTest {

    @Test
    fun visibleActivityMakesItAnAppCrash() {
        assertEquals(CrashKind.App, classifyCrash(isKeyboardAlive = true, isActivityStarted = true))
        assertEquals(CrashKind.App, classifyCrash(isKeyboardAlive = false, isActivityStarted = true))
    }

    @Test
    fun liveKeyboardWithoutActivityIsAKeyboardCrash() {
        assertEquals(CrashKind.Keyboard, classifyCrash(isKeyboardAlive = true, isActivityStarted = false))
    }

    @Test
    fun nothingVisibleIsABackgroundCrash() {
        assertEquals(CrashKind.Background, classifyCrash(isKeyboardAlive = false, isActivityStarted = false))
    }

    @Test
    fun markerIsFreshWithinTheWindow() {
        val now = 1_000_000L
        assertTrue(isFreshCrash(now, now))
        assertTrue(isFreshCrash(now - FRESH_CRASH_MS + 1, now))
        assertFalse(isFreshCrash(now - FRESH_CRASH_MS, now))
        assertFalse(isFreshCrash(now - FRESH_CRASH_MS * 10, now))
    }

    @Test
    fun missingOrFutureMarkerIsNotFresh() {
        val now = 1_000_000L
        assertFalse(isFreshCrash(0, now))
        assertFalse(isFreshCrash(-1, now))
        assertFalse(isFreshCrash(now + 1, now))
    }
}
