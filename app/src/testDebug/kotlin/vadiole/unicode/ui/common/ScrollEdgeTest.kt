package vadiole.unicode.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

class ScrollEdgeTest {
    private val ramp = 10f

    @Test
    fun `a row resting on the edge or wholly on one side is not shaded`() {
        assertEquals(0f, straddleAlpha(60f, 100f, 100f, ramp))
        assertEquals(0f, straddleAlpha(100f, 140f, 100f, ramp))
        assertEquals(0f, straddleAlpha(20f, 60f, 100f, ramp))
    }

    @Test
    fun `a row arriving or leaving ramps from zero`() {
        assertEquals(0.2f, straddleAlpha(98f, 138f, 100f, ramp), 1e-4f)
        assertEquals(0.2f, straddleAlpha(62f, 102f, 100f, ramp), 1e-4f)
        assertEquals(0.5f, straddleAlpha(95f, 135f, 100f, ramp), 1e-4f)
    }

    @Test
    fun `a row cut deep on both sides is fully shaded`() {
        assertEquals(1f, straddleAlpha(80f, 120f, 100f, ramp))
        assertEquals(1f, straddleAlpha(70f, 110f, 100f, ramp))
    }

    @Test
    fun `a zero ramp never shades`() {
        assertEquals(0f, straddleAlpha(80f, 120f, 100f, 0f))
    }
}
