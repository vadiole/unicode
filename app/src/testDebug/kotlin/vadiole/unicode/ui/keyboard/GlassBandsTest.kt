package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class GlassBandsTest {

    @Test
    fun `a peek turns the header glass solid`() {
        assertEquals(0.55f, GlassBands.headerLevel(0.55f, 0f), 1e-6f)
        assertEquals(0.775f, GlassBands.headerLevel(0.55f, 0.5f), 1e-6f)
        assertEquals(1f, GlassBands.headerLevel(0.55f, 1f), 1e-6f)
        assertEquals(1f, GlassBands.headerLevel(0.55f, 2f), 1e-6f)
    }

    @Test
    fun `inner ramps meet the clear area with no step`() {
        assertEquals(0f, GlassBands.RISING.first())
        assertEquals(1f, GlassBands.RISING.last())
        assertEquals(1f, GlassBands.FALLING.first())
        assertEquals(0f, GlassBands.FALLING.last())
        assertEquals(GlassBands.RISING[1], GlassBands.FALLING[GlassBands.FALLING.lastIndex - 1], 1e-6f)
    }

    @Test
    fun `the tint over the blur starts clear at the grid and is full at the outer edge`() {
        assertEquals(0f, GlassBands.EASE_RISING.first(), 1e-6f)
        assertEquals(1f, GlassBands.EASE_RISING.last(), 1e-6f)
        assertEquals(1f, GlassBands.EASE_FALLING.first(), 1e-6f)
        assertEquals(0f, GlassBands.EASE_FALLING.last(), 1e-6f)
        for (i in 1 until GlassBands.EASE_RISING.size) assert(GlassBands.EASE_RISING[i] > GlassBands.EASE_RISING[i - 1])
    }

    @Test
    fun `outer fades turn solid early so rows don't peek past the keyboard edges`() {
        assertEquals(0f, GlassBands.OUTER_RISING.first(), 1e-6f)
        assertEquals(1f, GlassBands.OUTER_RISING.last(), 1e-6f)
        assertEquals(1f, GlassBands.OUTER_FALLING.first(), 1e-6f)
        assertEquals(0f, GlassBands.OUTER_FALLING.last(), 1e-6f)
        assert(GlassBands.OUTER_RISING[2] >= 0.75f)
        assert(GlassBands.OUTER_FALLING[GlassBands.OUTER_FALLING.lastIndex - 2] >= 0.75f)
    }
}
