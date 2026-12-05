package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrostedHeaderTest {

    @Test
    fun plateProfileStaysOpaqueUnderTheTextThenFollowsTheFade() {
        assertArrayEquals(floatArrayOf(0f, 0.5f, 0.7f, 0.875f, 1f), bandProfile(22f, 44f), 1e-4f)
        assertEquals(PROFILE_ALPHAS.size, bandProfile(34f, 44f).size)
        assertEquals(1f, PROFILE_ALPHAS[0])
        assertEquals(1f, PROFILE_ALPHAS[1])
        assertEquals(0f, PROFILE_ALPHAS.last())
    }

    @Test
    fun plateProfileClampsToTheBand() {
        assertArrayEquals(floatArrayOf(0f, 1f, 1f, 1f, 1f), bandProfile(60f, 44f), 1e-4f)
        assertArrayEquals(floatArrayOf(0f, 0f, 0.4f, 0.75f, 1f), bandProfile(-4f, 44f), 1e-4f)
        assertArrayEquals(floatArrayOf(0f, 1f, 1f, 1f, 1f), bandProfile(10f, 0f), 1e-4f)
    }

    @Test
    fun platesMergeOnlyWhenTheirFeathersOverlap() {
        assertFalse(platesMerge(leadingEnd = 200f, trailingStart = 300f, feather = 24f))
        assertFalse(platesMerge(leadingEnd = 252f, trailingStart = 300f, feather = 24f))
        assertTrue(platesMerge(leadingEnd = 253f, trailingStart = 300f, feather = 24f))
        assertTrue(platesMerge(leadingEnd = 400f, trailingStart = 300f, feather = 24f))
    }
}
