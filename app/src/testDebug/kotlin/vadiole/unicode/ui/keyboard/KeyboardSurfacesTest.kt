package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vadiole.unicode.data.config.Prototype
import vadiole.unicode.ui.keyboard.KeyboardSurfaces.BORDER
import vadiole.unicode.ui.keyboard.KeyboardSurfaces.CLIP
import vadiole.unicode.ui.keyboard.KeyboardSurfaces.EDGE_ONLY
import vadiole.unicode.ui.keyboard.KeyboardSurfaces.FADE
import vadiole.unicode.ui.keyboard.KeyboardSurfaces.FILL
import vadiole.unicode.ui.keyboard.KeyboardSurfaces.FROSTED
import vadiole.unicode.ui.keyboard.KeyboardSurfaces.SAME_AS_APP
import vadiole.unicode.ui.keyboard.KeyboardSurfaces.SHADE
import vadiole.unicode.ui.keyboard.KeyboardSurfaces.TONAL

class KeyboardSurfacesTest {

    private fun picks(vararg pairs: Pair<Prototype, Int>): (Prototype) -> Int {
        val map = mapOf(*pairs)
        return { map[it] ?: 0 }
    }

    @Test
    fun tonalSurfaceKeepsEveryKeyEdge() {
        assertEquals(FILL, KeyboardSurfaces.effectiveKeyEdge(TONAL, FILL))
        assertEquals(SHADE, KeyboardSurfaces.effectiveKeyEdge(TONAL, SHADE))
        assertEquals(BORDER, KeyboardSurfaces.effectiveKeyEdge(TONAL, BORDER))
    }

    @Test
    fun appSurfacesDrawBorderedKeysUnlessShadeWasPicked() {
        for (surface in intArrayOf(EDGE_ONLY, SAME_AS_APP)) {
            assertEquals(BORDER, KeyboardSurfaces.effectiveKeyEdge(surface, FILL))
            assertEquals(SHADE, KeyboardSurfaces.effectiveKeyEdge(surface, SHADE))
            assertEquals(BORDER, KeyboardSurfaces.effectiveKeyEdge(surface, BORDER))
        }
    }

    @Test
    fun frostedDrawsAsFadeBelowApi31() {
        assertEquals(FADE, KeyboardSurfaces.effectiveHeaderEdge(FROSTED, 23))
        assertEquals(FADE, KeyboardSurfaces.effectiveHeaderEdge(FROSTED, 30))
        assertEquals(FROSTED, KeyboardSurfaces.effectiveHeaderEdge(FROSTED, 31))
        assertEquals(CLIP, KeyboardSurfaces.effectiveHeaderEdge(CLIP, 23))
    }

    @Test
    fun keyEdgeChipShowsBorderWhileFillCannotRender() {
        val picked = picks(Prototype.KeyboardSurface to EDGE_ONLY, Prototype.KeyEdge to FILL)
        assertEquals(BORDER, KeyboardSurfaces.forcedOption(Prototype.KeyEdge, picked, 34))
        assertFalse(KeyboardSurfaces.isOptionAvailable(Prototype.KeyEdge, FILL, picked, 34))
        assertTrue(KeyboardSurfaces.isOptionAvailable(Prototype.KeyEdge, SHADE, picked, 34))
        assertTrue(KeyboardSurfaces.isOptionAvailable(Prototype.KeyEdge, BORDER, picked, 34))
    }

    @Test
    fun keyEdgeChipIsFreeOnTheTonalSurface() {
        val picked = picks(Prototype.KeyEdge to FILL)
        assertNull(KeyboardSurfaces.forcedOption(Prototype.KeyEdge, picked, 34))
        assertTrue(KeyboardSurfaces.isOptionAvailable(Prototype.KeyEdge, FILL, picked, 34))
    }

    @Test
    fun shadeStaysPickedOnAppSurfaces() {
        val picked = picks(Prototype.KeyboardSurface to SAME_AS_APP, Prototype.KeyEdge to SHADE)
        assertNull(KeyboardSurfaces.forcedOption(Prototype.KeyEdge, picked, 34))
    }

    @Test
    fun storedFrostedShowsFadeAndIsUnavailableBelowApi31() {
        val picked = picks(Prototype.HeaderEdge to FROSTED)
        assertEquals(FADE, KeyboardSurfaces.forcedOption(Prototype.HeaderEdge, picked, 30))
        assertFalse(KeyboardSurfaces.isOptionAvailable(Prototype.HeaderEdge, FROSTED, picked, 30))
    }

    @Test
    fun frostedIsFreeFromApi31() {
        val picked = picks(Prototype.HeaderEdge to FROSTED)
        assertNull(KeyboardSurfaces.forcedOption(Prototype.HeaderEdge, picked, 31))
        assertTrue(KeyboardSurfaces.isOptionAvailable(Prototype.HeaderEdge, FROSTED, picked, 31))
    }

    @Test
    fun underHeaderEdgesStayAvailable() {
        val picked = picks(Prototype.HeaderEdge to CLIP)
        assertNull(KeyboardSurfaces.forcedOption(Prototype.HeaderEdge, picked, 23))
        assertTrue(KeyboardSurfaces.isOptionAvailable(Prototype.HeaderEdge, FADE, picked, 23))
        assertTrue(KeyboardSurfaces.isOptionAvailable(Prototype.HeaderEdge, CLIP, picked, 23))
    }

    @Test
    fun touchExplorationShowsClipForEveryHeaderEdge() {
        for (edge in intArrayOf(FADE, FROSTED)) {
            assertEquals(CLIP, KeyboardSurfaces.forcedOption(Prototype.HeaderEdge, picks(Prototype.HeaderEdge to edge), 34, touchExploring = true))
        }
        assertNull(KeyboardSurfaces.forcedOption(Prototype.HeaderEdge, picks(Prototype.HeaderEdge to CLIP), 34, touchExploring = true))
        assertNull(KeyboardSurfaces.forcedOption(Prototype.KeyEdge, picks(), 34, touchExploring = true))
    }

    @Test
    fun otherPrototypesAreNeverConstrained() {
        val picked = picks(Prototype.KeyboardSurface to SAME_AS_APP, Prototype.KeyCorners to 3)
        assertNull(KeyboardSurfaces.forcedOption(Prototype.KeyCorners, picked, 23))
        assertNull(KeyboardSurfaces.forcedOption(Prototype.KeyboardSurface, picked, 23))
        assertTrue(KeyboardSurfaces.isOptionAvailable(Prototype.KeyCorners, 0, picked, 23))
    }
}
