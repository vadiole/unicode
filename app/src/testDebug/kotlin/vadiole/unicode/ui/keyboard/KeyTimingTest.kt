package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyTimingTest {

    @Test
    fun thePeekLookupStartsBeforeTheHold() {
        assertEquals(200L, KeyTiming.PEEK_PREFETCH)
        assertTrue(KeyTiming.PEEK_PREFETCH < KeyTiming.holdFor(400))
    }

    @Test
    fun repeatStartsAfterFourHundredMillisAndTicksEveryFifty() {
        assertEquals(400L, KeyTiming.REPEAT_START)
        assertEquals(50L, KeyTiming.REPEAT_INTERVAL)
    }

    @Test
    fun deletesOnePerTickForTheFirstTwentyTicks() {
        for (tick in 0 until 20) assertEquals(1, KeyTiming.repeatCount(tick))
    }

    @Test
    fun deletesTwoPerTickAfterTwentyTicks() {
        assertEquals(2, KeyTiming.repeatCount(20))
        assertEquals(2, KeyTiming.repeatCount(500))
    }

    @Test
    fun aOneSecondHoldDeletesThirteen() {
        val ticks = ((1000L - KeyTiming.REPEAT_START) / KeyTiming.REPEAT_INTERVAL).toInt()
        val deleted = 1 + (0 until ticks).sumOf { KeyTiming.repeatCount(it) }
        assertEquals(13, deleted)
    }

    @Test
    fun holdIsThreeHundredMillisForTheShortAndDefaultSystemDelays() {
        assertEquals(300L, KeyTiming.holdFor(400))
        assertEquals(300L, KeyTiming.holdFor(500))
    }

    @Test
    fun holdFollowsTheSystemWhenTouchAndHoldIsSetLonger() {
        assertEquals(1000L, KeyTiming.holdFor(1000))
        assertEquals(1500L, KeyTiming.holdFor(1500))
    }

    @Test
    fun cellHoldWaitsForTheSystemTouchAndHold() {
        assertEquals(400L, KeyTiming.cellHoldFor(400))
        assertEquals(500L, KeyTiming.cellHoldFor(500))
        assertEquals(1500L, KeyTiming.cellHoldFor(1500))
    }

    @Test
    fun cellHoldIsNeverShorterThanTheKeyHold() {
        assertEquals(300L, KeyTiming.cellHoldFor(200))
        assertTrue(KeyTiming.PEEK_PREFETCH < KeyTiming.cellHoldFor(200))
    }

    @Test
    fun previewStaysAtLeastFiftyMillisAndExitsInFiftyThree() {
        assertEquals(50L, KeyTiming.PREVIEW_MIN_VISIBLE)
        assertEquals(53L, KeyTiming.PREVIEW_EXIT)
    }

    @Test
    fun spaceHoldIsFiveHundredMillis() {
        assertEquals(500L, KeyTiming.spaceHold(400))
    }

    @Test
    fun spaceHoldWaitsForALongerSystemTouchAndHold() {
        assertEquals(1000L, KeyTiming.spaceHold(1000))
    }
}
