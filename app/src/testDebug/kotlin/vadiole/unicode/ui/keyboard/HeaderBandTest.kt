package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test
import vadiole.unicode.ui.keyboard.HeaderBandRouter.Companion.HORIZONTAL
import vadiole.unicode.ui.keyboard.HeaderBandRouter.Companion.STILL
import vadiole.unicode.ui.keyboard.HeaderBandRouter.Companion.VERTICAL

class HeaderBandTest {
    private val slop = 16

    @Test
    fun `movement within slop decides nothing`() {
        assertEquals(STILL, HeaderBandRouter.direction(0f, 0f, slop))
        assertEquals(STILL, HeaderBandRouter.direction(11f, 11f, slop))
        assertEquals(STILL, HeaderBandRouter.direction(0f, -16f, slop))
    }

    @Test
    fun `steeper than diagonal past slop rolls the title or scrolls the grid`() {
        assertEquals(VERTICAL, HeaderBandRouter.direction(3f, 17f, slop))
        assertEquals(VERTICAL, HeaderBandRouter.direction(-12f, -13f, slop))
    }

    @Test
    fun `sideways and exact diagonal move nothing`() {
        assertEquals(HORIZONTAL, HeaderBandRouter.direction(17f, 3f, slop))
        assertEquals(HORIZONTAL, HeaderBandRouter.direction(-12f, 12f, slop))
    }

    @Test
    fun `opaque end follows the header content inside its clamps`() {
        assertEquals(34f, GlassBands.opaqueEnd(34f, 28f, 40f))
        assertEquals(28f, GlassBands.opaqueEnd(20f, 28f, 40f))
        assertEquals(40f, GlassBands.opaqueEnd(43f, 28f, 40f))
        assertEquals(35f, GlassBands.opaqueEnd(34.2f, 28f, 40f))
    }
}
