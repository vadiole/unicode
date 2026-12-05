package vadiole.unicode.ui.table.dock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LandingFadeTest {

    @Test
    fun dockNeverFades() {
        for (p in floatArrayOf(-0.2f, 0f, 0.5f, 0.85f, FLY_LANDING, 1f, 1.1f)) {
            assertEquals(1f, landingFade(p, fadeOutFrom = 1f), 0f)
        }
    }

    @Test
    fun opaqueUntilFadeStarts() {
        for (p in floatArrayOf(-0.3f, 0f, 0.5f, 0.85f)) {
            assertEquals(1f, landingFade(p, fadeOutFrom = 0.85f), 0f)
        }
    }

    @Test
    fun reachesZeroOnTheReleaseFrameAndStaysThere() {
        assertEquals(0f, landingFade(FLY_LANDING, fadeOutFrom = 0.85f), 0f)
        assertEquals(0f, landingFade(1f, fadeOutFrom = 0.85f), 0f)
        assertEquals(0f, landingFade(1.2f, fadeOutFrom = 0.85f), 0f)
    }

    @Test
    fun fadesMonotonicallyInBetween() {
        var previous = 1f
        var p = 0.85f
        while (p <= FLY_LANDING) {
            val alpha = landingFade(p, fadeOutFrom = 0.85f)
            assertTrue(alpha in 0f..1f)
            assertTrue(alpha <= previous)
            previous = alpha
            p += 0.005f
        }
        assertEquals(0.5f, landingFade((0.85f + FLY_LANDING) / 2f, fadeOutFrom = 0.85f), 1e-4f)
    }
}
