package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IconMorphTest {

    @Test
    fun restsOnTheCurrentIcon() {
        val morph = IconMorph()
        assertEquals(1f, morph.inAlpha, EPSILON)
        assertEquals(0f, morph.outAlpha, EPSILON)
    }

    @Test
    fun halvesOverlapSoTheKeyIsNeverBlank() {
        val morph = IconMorph()
        assertEquals(IconMorph.Swap.PUSH, morph.retarget(toPrevious = false))
        assertEquals(1f, morph.outAlpha, EPSILON)
        assertEquals(0f, morph.inAlpha, EPSILON)
        for (step in 0..100) {
            morph.progress = step / 100f
            assertTrue(morph.inAlpha + morph.outAlpha > 0.3f)
        }
        morph.progress = 0.4f
        assertEquals(0f, morph.inAlpha, EPSILON)
        morph.progress = 0.6f
        assertEquals(0f, morph.outAlpha, EPSILON)
        morph.progress = 1f
        assertEquals(1f, morph.inAlpha, EPSILON)
    }

    @Test
    fun reversingKeepsBothLiveAlphas() {
        val morph = IconMorph()
        morph.retarget(toPrevious = false)
        morph.progress = 0.5f
        val incoming = morph.inAlpha
        val outgoing = morph.outAlpha
        assertEquals(IconMorph.Swap.REVERSE, morph.retarget(toPrevious = true))
        assertEquals(outgoing, morph.inAlpha, EPSILON)
        assertEquals(incoming, morph.outAlpha, EPSILON)
    }

    @Test
    fun aThirdIconFadesOutWhicheverIsMoreVisible() {
        val early = IconMorph()
        early.retarget(toPrevious = false)
        early.progress = 0.3f
        val leaving = early.outAlpha
        assertEquals(IconMorph.Swap.REPLACE, early.retarget(toPrevious = false))
        assertEquals(leaving, early.outAlpha, EPSILON)
        assertEquals(0f, early.inAlpha, EPSILON)

        val late = IconMorph()
        late.retarget(toPrevious = false)
        late.progress = 0.8f
        val arriving = late.inAlpha
        assertEquals(IconMorph.Swap.PUSH, late.retarget(toPrevious = false))
        assertEquals(arriving, late.outAlpha, EPSILON)
        assertEquals(0f, late.inAlpha, EPSILON)
    }

    @Test
    fun snapLandsOnTheCurrentIcon() {
        val morph = IconMorph()
        morph.retarget(toPrevious = false)
        morph.progress = 0.5f
        morph.snap()
        assertEquals(1f, morph.inAlpha, EPSILON)
        assertEquals(0f, morph.outAlpha, EPSILON)
    }

    @Test
    fun scaleFollowsAlpha() {
        assertEquals(0.8f, IconMorph.scale(0f), EPSILON)
        assertEquals(0.9f, IconMorph.scale(0.5f), EPSILON)
        assertEquals(1f, IconMorph.scale(1f), EPSILON)
    }

    private companion object {
        const val EPSILON = 1e-5f
    }
}
