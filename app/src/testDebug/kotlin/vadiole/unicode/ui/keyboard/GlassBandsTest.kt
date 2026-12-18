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
}
