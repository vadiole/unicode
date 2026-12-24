package vadiole.unicode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashGuardTest {

    @Test
    fun visibleActivityMakesItAnAppCrash() {
        assertEquals(CrashKind.App, classifyCrash(isKeyboardAlive = true, isAppVisible = true, isKeyboardCrash = true))
        assertEquals(CrashKind.App, classifyCrash(isKeyboardAlive = false, isAppVisible = true, isKeyboardCrash = false))
    }

    @Test
    fun liveKeyboardWithoutActivityIsAKeyboardCrashOnlyWhenTheKeyboardCausedIt() {
        assertEquals(CrashKind.Keyboard, classifyCrash(isKeyboardAlive = true, isAppVisible = false, isKeyboardCrash = true))
        assertEquals(CrashKind.Background, classifyCrash(isKeyboardAlive = true, isAppVisible = false, isKeyboardCrash = false))
    }

    @Test
    fun nothingVisibleIsABackgroundCrash() {
        assertEquals(CrashKind.Background, classifyCrash(isKeyboardAlive = false, isAppVisible = false, isKeyboardCrash = false))
    }

    @Test
    fun aMainThreadCrashWhileTheKeyboardShowsIsTheKeyboards() {
        val error = crash("vadiole.unicode.data.UnicodeStorage")
        assertTrue(isKeyboardCrash(isMainThread = true, isKeyboardShowing = true, error = error))
        assertFalse(isKeyboardCrash(isMainThread = true, isKeyboardShowing = false, error = error))
        assertFalse(isKeyboardCrash(isMainThread = false, isKeyboardShowing = true, error = error))
    }

    @Test
    fun keyboardFramesAnywhereInTheCauseChainMakeItTheKeyboards() {
        val wrapped = RuntimeException(crash("vadiole.unicode.ui.keyboard.KeyboardView"))
        wrapped.stackTrace = crash("java.util.concurrent.ThreadPoolExecutor").stackTrace
        assertTrue(isKeyboardCrash(isMainThread = false, isKeyboardShowing = false, error = wrapped))
        assertFalse(isKeyboardCrash(isMainThread = false, isKeyboardShowing = false, error = crash("vadiole.unicode.search.SearchIndex")))
    }

    @Test
    fun aFailedKeyboardTaskIsTheKeyboardsWhileItIsHidden() {
        val failure = KeyboardFailure(crash("vadiole.unicode.data.UnicodeStorage"))
        assertTrue(isKeyboardCrash(isMainThread = true, isKeyboardShowing = false, error = failure))
        assertTrue(isKeyboardCrash(isMainThread = true, isKeyboardShowing = false, error = RuntimeException(failure)))
    }

    private fun crash(className: String) = IllegalStateException().apply {
        stackTrace = arrayOf(StackTraceElement(className, "run", "File.kt", 1))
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
