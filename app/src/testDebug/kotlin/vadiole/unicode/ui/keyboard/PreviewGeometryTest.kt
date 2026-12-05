package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewGeometryTest {
    private val compact = PreviewGeometry.spec(PreviewGeometry.COMPACT)

    @Test
    fun compactIsTheSmallestAndBeforeKeepsTheOldBubble() {
        val small = PreviewGeometry.spec(PreviewGeometry.SMALL)
        val large = PreviewGeometry.spec(PreviewGeometry.LARGE)
        assertTrue(compact.minWidth < small.minWidth && small.minWidth < large.minWidth)
        assertTrue(compact.maxHeight < small.maxHeight && small.maxHeight < large.maxHeight)
        assertEquals(60f, large.minWidth, 0f)
        assertEquals(68f, large.minHeight, 0f)
    }

    @Test
    fun anUnknownOptionFallsBackToARealSpec() {
        assertEquals(compact, PreviewGeometry.spec(-1))
        assertEquals(PreviewGeometry.spec(PreviewGeometry.LARGE), PreviewGeometry.spec(9))
    }

    @Test
    fun aSmallGlyphGetsTheFloor() {
        assertEquals(compact.minWidth, PreviewGeometry.side(2f, compact.padding, compact.minWidth, compact.maxWidth), 0f)
        assertEquals(compact.minHeight, PreviewGeometry.side(0f, compact.padding, compact.minHeight, compact.maxHeight), 0f)
    }

    @Test
    fun aWideGlyphGrowsTheBubbleUpToTheCap() {
        assertEquals(50f + compact.padding * 2f, PreviewGeometry.side(50f, compact.padding, compact.minWidth, compact.maxWidth), 0f)
        assertEquals(compact.maxWidth, PreviewGeometry.side(500f, compact.padding, compact.minWidth, compact.maxWidth), 0f)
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
        assertEquals(1f, PreviewGeometry.growth(compact, 0f), 0f)
        assertEquals(1f, PreviewGeometry.growth(compact, 18f), 0f)
        assertEquals(36f * compact.zoom / compact.glyph, PreviewGeometry.growth(compact, 36f), 0.0001f)
    }

    @Test
    fun theBaselineKeepsTheInkInsideThePadding() {
        assertEquals(30f, PreviewGeometry.baseline(top = -10f, bottom = 0f, height = 50f, padding = 8f, metricsBaseline = 30f), 0f)
        assertEquals(28f, PreviewGeometry.baseline(top = -20f, bottom = 0f, height = 50f, padding = 8f, metricsBaseline = 20f), 0f)
        assertEquals(32f, PreviewGeometry.baseline(top = -2f, bottom = 10f, height = 50f, padding = 8f, metricsBaseline = 40f), 0f)
        assertEquals(45f, PreviewGeometry.baseline(top = -40f, bottom = 0f, height = 50f, padding = 8f, metricsBaseline = 10f), 0f)
    }
}
