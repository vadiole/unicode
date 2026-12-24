package vadiole.unicode.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Test
import vadiole.unicode.ui.keyboard.KeyboardLessons.Companion.HOLD
import vadiole.unicode.ui.keyboard.KeyboardLessons.Companion.ROLL
import vadiole.unicode.ui.keyboard.KeyboardLessons.Companion.SLIDE
import vadiole.unicode.ui.keyboard.KeyboardLessons.Companion.SPACE
import vadiole.unicode.ui.keyboard.KeyboardLessons.Companion.STAR
import vadiole.unicode.ui.keyboard.KeyboardLessons.Companion.STYLES

class LessonOrderTest {
    private fun upNext(bits: Int, talkBack: Boolean = false, skipped: Int = 0) =
        LessonOrder.upNext({ bits and it != 0 }, talkBack, skipped)

    @Test
    fun noneDoneStartsWithHoldAndSlide() {
        assertEquals(listOf(HOLD, SLIDE), upNext(0))
    }

    @Test
    fun holdDoneMovesUpByOne() {
        assertEquals(listOf(SLIDE, STAR), upNext(HOLD))
    }

    @Test
    fun outOfOrderLessonIsSkipped() {
        assertEquals(listOf(HOLD, STAR), upNext(SLIDE))
        assertEquals(listOf(HOLD, SLIDE), upNext(SPACE))
    }

    @Test
    fun lastLessonShowsAlone() {
        assertEquals(listOf(SPACE), upNext(HOLD or SLIDE or STAR or STYLES or ROLL))
    }

    @Test
    fun allDoneIsEmpty() {
        assertEquals(emptyList<Int>(), upNext(HOLD or SLIDE or STAR or STYLES or ROLL or SPACE))
    }

    @Test
    fun lessonsOfFeaturesThatAreOffAreSkipped() {
        assertEquals(listOf(SLIDE, STYLES), upNext(HOLD, skipped = STAR))
        assertEquals(listOf(ROLL), upNext(HOLD or SLIDE or STYLES, skipped = STAR or SPACE))
        assertEquals(listOf(STYLES), upNext(0, talkBack = true, skipped = STAR))
        assertEquals(emptyList<Int>(), upNext(STYLES, talkBack = true, skipped = STAR))
    }

    @Test
    fun talkBackKeepsStarAndStyles() {
        assertEquals(listOf(STAR, STYLES), upNext(0, talkBack = true))
        assertEquals(listOf(STYLES), upNext(STAR or HOLD, talkBack = true))
        assertEquals(emptyList<Int>(), upNext(STAR or STYLES, talkBack = true))
    }
}
