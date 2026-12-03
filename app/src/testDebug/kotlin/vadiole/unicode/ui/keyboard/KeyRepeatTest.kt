package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyRepeatTest {

    @Test
    fun startsAfterFourHundredMillisAndTicksEveryFifty() {
        assertEquals(400L, KeyRepeat.START)
        assertEquals(50L, KeyRepeat.INTERVAL)
    }

    @Test
    fun deletesOnePerTickForTheFirstTwentyTicks() {
        for (tick in 0 until 20) assertEquals(1, KeyRepeat.count(tick))
    }

    @Test
    fun deletesTwoPerTickAfterTwentyTicks() {
        assertEquals(2, KeyRepeat.count(20))
        assertEquals(2, KeyRepeat.count(500))
    }

    @Test
    fun aOneSecondHoldDeletesThirteen() {
        val ticks = ((1000L - KeyRepeat.START) / KeyRepeat.INTERVAL).toInt()
        val deleted = 1 + (0 until ticks).sumOf { KeyRepeat.count(it) }
        assertEquals(13, deleted)
    }
}
