package vadiole.unicode.ui.settings

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vadiole.unicode.ui.settings.PreviewScript.ALMOST_EQUAL
import vadiole.unicode.ui.settings.PreviewScript.ARROW
import vadiole.unicode.ui.settings.PreviewScript.NONE
import vadiole.unicode.ui.settings.PreviewScript.NOT_EQUAL
import vadiole.unicode.ui.settings.PreviewScript.STAR

class PreviewScriptTest {
    private fun targets(span: Int, width: Float): PreviewScript.Targets {
        val rows = arrayOf(PreviewScript.fit(PreviewScript.ROW_1, span), PreviewScript.fit(PreviewScript.ROW_2, span))
        val cell = width / span
        val rowTop = 8f + 44f + 44f
        return PreviewScript.Targets().apply {
            density = 1f
            x[ARROW] = cell * (rows[0].indexOf(PreviewScript.CODE_POINTS[ARROW]) + 0.5f)
            y[ARROW] = rowTop + cell / 2f
            x[NOT_EQUAL] = cell * (rows[1].indexOf(PreviewScript.CODE_POINTS[NOT_EQUAL]) + 0.5f)
            y[NOT_EQUAL] = rowTop + cell * 1.5f
            x[ALMOST_EQUAL] = cell * (rows[1].indexOf(PreviewScript.CODE_POINTS[ALMOST_EQUAL]) + 0.5f)
            y[ALMOST_EQUAL] = y[NOT_EQUAL]
            x[STAR] = width - 22f
            y[STAR] = 8f + 44f + 22f
        }
    }

    private fun forEachLayout(block: (PreviewScript.Targets) -> Unit) {
        for (width in floatArrayOf(328f, 568f)) {
            for (span in PreviewScript.MIN_SPAN..PreviewScript.MAX_SPAN) block(targets(span, width))
        }
    }

    @Test
    fun fittedRowsKeepTheScriptedCharacters() {
        for (span in PreviewScript.MIN_SPAN..PreviewScript.MAX_SPAN) {
            val first = PreviewScript.fit(PreviewScript.ROW_1, span)
            val second = PreviewScript.fit(PreviewScript.ROW_2, span)
            assertEquals(span, first.size)
            assertEquals(span, second.size)
            assertTrue(0x2192 in first)
            for (kept in intArrayOf(0x2260, 0x2248, 0x2605)) assertTrue(kept in second)
            assertEquals(1, second.indexOf(0x2248) - second.indexOf(0x2260))
        }
    }

    @Test
    fun marksPeeksAndFillsWaitForTheDot() {
        forEachLayout { targets ->
            val frame = PreviewScript.Frame()
            for ((index, beat) in PreviewScript.BEATS.withIndex()) {
                val target = when {
                    beat.starFilled && !PreviewScript.BEATS[maxOf(index - 1, 0)].starFilled -> STAR
                    beat.peek != NONE -> beat.peek
                    else -> beat.mark
                }
                if (target == NONE) continue
                PreviewScript.frame(beat.at, false, targets, frame)
                assertTrue("dot reaches $target by ${beat.at}", abs(frame.dotX - targets.x[target]) < 0.5f)
                assertTrue("dot reaches $target by ${beat.at}", abs(frame.dotY - targets.y[target]) < 0.5f)
            }
        }
    }

    @Test
    fun starStaysFilledUntilItFadesOut() {
        val frame = PreviewScript.Frame()
        val targets = targets(9, 379f)
        var filled = PreviewScript.BEATS.last().starFilled
        for (ms in 0 until PreviewScript.DURATION.toInt()) {
            PreviewScript.frame(ms.toFloat(), false, targets, frame)
            val starFilled = PreviewScript.BEATS[frame.beat].starFilled
            if (filled && !starFilled) assertEquals("star unfills at $ms while shown", 0f, frame.starAlpha, 0f)
            filled = starFilled
        }
    }

    @Test
    fun dotMovesWhilePressedOnlyDuringTheSlide() {
        forEachLayout { targets ->
            val frame = PreviewScript.Frame()
            PreviewScript.frame(0f, false, targets, frame)
            var lastX = frame.dotX
            var lastY = frame.dotY
            for (ms in 1 until PreviewScript.DURATION.toInt()) {
                PreviewScript.frame(ms.toFloat(), false, targets, frame)
                val moved = frame.dotX != lastX || frame.dotY != lastY
                if (moved && frame.pressed > 0f) {
                    assertTrue("pressed travel at $ms", ms > PreviewScript.SLIDE_START && ms <= 2700)
                }
                lastX = frame.dotX
                lastY = frame.dotY
            }
        }
    }

    @Test
    fun travelStaysInItsClamp() {
        assertEquals(PreviewScript.TRAVEL_MIN, PreviewScript.travel(0f, 1f), 0f)
        assertEquals(PreviewScript.TRAVEL_MAX, PreviewScript.travel(10_000f, 3f), 0f)
    }

    @Test
    fun stillFrameShowsTheLingeringPeekWithoutTheDot() {
        val frame = PreviewScript.Frame()
        PreviewScript.frame(PreviewScript.STILL_T, true, targets(9, 379f), frame)
        val beat = PreviewScript.BEATS[frame.beat]
        assertEquals(0f, frame.dotAlpha, 0f)
        assertEquals(1, beat.field)
        assertEquals(ALMOST_EQUAL, beat.mark)
        assertTrue(beat.ring)
        assertEquals(ALMOST_EQUAL, beat.peek)
        assertTrue(!beat.starFilled)
    }
}
