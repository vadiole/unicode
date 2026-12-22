package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewGeometryTest {
    private val spec = PreviewGeometry.SPEC

    @Test
    fun theBubbleIsTheSmallSizeThatFitsUnderTheCeiling() {
        assertEquals(48f, spec.minWidth, 0f)
        assertEquals(54f, spec.minHeight, 0f)
        assertTrue(spec.minWidth < spec.maxWidth && spec.minHeight < spec.maxHeight)
        assertTrue(spec.maxHeight <= 80f)
    }

    @Test
    fun theCeilingRisesOverTheNameStripButStaysOnTheScreen() {
        assertEquals(-86, PreviewGeometry.ceiling(top = 0, reach = 86, reserve = 0, free = 40))
        assertEquals(-130, PreviewGeometry.ceiling(top = 0, reach = 86, reserve = 44, free = 500))
        assertEquals(-100, PreviewGeometry.ceiling(top = 0, reach = 86, reserve = 44, free = 100))
        assertEquals(-60, PreviewGeometry.ceiling(top = 40, reach = 86, reserve = 44, free = 100))
    }

    @Test
    fun aSmallGlyphGetsTheFloor() {
        assertEquals(spec.minWidth, PreviewGeometry.side(2f, spec.padding, spec.minWidth, spec.maxWidth), 0f)
        assertEquals(spec.minHeight, PreviewGeometry.side(0f, spec.padding, spec.minHeight, spec.maxHeight), 0f)
    }

    @Test
    fun aWideGlyphGrowsTheBubbleUpToTheCap() {
        assertEquals(50f + spec.padding * 2f, PreviewGeometry.side(50f, spec.padding, spec.minWidth, spec.maxWidth), 0f)
        assertEquals(spec.maxWidth, PreviewGeometry.side(500f, spec.padding, spec.minWidth, spec.maxWidth), 0f)
    }

    @Test
    fun inkPastTheCapShrinksToFitInsideThePadding() {
        assertEquals(1f, PreviewGeometry.fit(40f, 8f, 76f), 0f)
        val fit = PreviewGeometry.fit(120f, 8f, 76f)
        assertEquals(60f, 120f * fit, 0.001f)
        assertEquals(1f, PreviewGeometry.fit(0f, 8f, 76f), 0f)
    }

    @Test
    fun aGlyphGrowsOnlyWhenItsCellDrawsItLarger() {
        assertEquals(1f, PreviewGeometry.growth(spec, 0f), 0f)
        assertEquals(1f, PreviewGeometry.growth(spec, 18f), 0f)
        assertEquals(36f * spec.zoom / spec.glyph, PreviewGeometry.growth(spec, 36f), 0.0001f)
    }

    @Test
    fun theBaselineKeepsTheInkInsideThePadding() {
        assertEquals(30f, PreviewGeometry.baseline(top = -10f, bottom = 0f, height = 50f, padding = 8f, metricsBaseline = 30f), 0f)
        assertEquals(28f, PreviewGeometry.baseline(top = -20f, bottom = 0f, height = 50f, padding = 8f, metricsBaseline = 20f), 0f)
        assertEquals(32f, PreviewGeometry.baseline(top = -2f, bottom = 10f, height = 50f, padding = 8f, metricsBaseline = 40f), 0f)
        assertEquals(45f, PreviewGeometry.baseline(top = -40f, bottom = 0f, height = 50f, padding = 8f, metricsBaseline = 10f), 0f)
    }
}
