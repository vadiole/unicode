package vadiole.unicode.ui.common

import org.junit.Assert.assertArrayEquals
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

    @Test
    fun `the leading fade appears only once the first item passes the start`() {
        assertEquals(0f, underlapAlpha(8f, 8f, 16f))
        assertEquals(0f, underlapAlpha(8f, 20f, 16f))
        assertEquals(0.5f, underlapAlpha(8f, 0f, 16f), 1e-4f)
        assertEquals(1f, underlapAlpha(8f, -40f, 16f))
        assertEquals(0f, underlapAlpha(8f, -40f, 0f))
    }

    @Test
    fun `mirrored stops keep each alpha at the same distance from the opaque edge`() {
        assertArrayEquals(floatArrayOf(0f, 0.25f, 0.6f, 1f), mirroredStops(floatArrayOf(0f, 0.4f, 0.75f, 1f)), 1e-6f)
    }

    @Test
    fun `the blur rises on the reference ease-in-out curve`() {
        for (i in 0..20) {
            val u = i / 20f
            val x = bezier(u, 0.37f, 0.63f)
            assertEquals(bezier(u, 0f, 1f), blurEase(x), 2e-3f)
        }
        assertEquals(0f, blurEase(-1f))
        assertEquals(1f, blurEase(2f), 1e-6f)
    }

    private fun bezier(u: Float, p1: Float, p2: Float): Float {
        val v = 1f - u
        return 3f * v * v * u * p1 + 3f * v * u * u * p2 + u * u * u
    }
}
