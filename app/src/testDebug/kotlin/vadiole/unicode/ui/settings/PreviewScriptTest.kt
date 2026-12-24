package vadiole.unicode.ui.settings

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vadiole.unicode.ui.settings.PreviewScript.ALMOST_EQUAL
import vadiole.unicode.ui.settings.PreviewScript.ARROW
import vadiole.unicode.ui.settings.PreviewScript.NONE
import vadiole.unicode.ui.settings.PreviewScript.NOT_EQUAL
import vadiole.unicode.ui.settings.PreviewScript.SEND
import vadiole.unicode.ui.settings.PreviewScript.SPAN
import vadiole.unicode.ui.settings.PreviewScript.STAR

class PreviewScriptTest {
    private fun targets(density: Float, rtlSend: Boolean = false): PreviewScript.Targets {
        val cell = (360f - 16f) / SPAN
        val rowTop = 120f + 44f
        return PreviewScript.Targets().apply {
            this.density = density
            x[ARROW] = 8f + cell * (PreviewScript.ROW_1.indexOf(PreviewScript.CODE_POINTS[ARROW]) + 0.5f)
            y[ARROW] = rowTop + cell / 2f
            x[NOT_EQUAL] = 8f + cell * (PreviewScript.ROW_2.indexOf(PreviewScript.CODE_POINTS[NOT_EQUAL]) + 0.5f)
            y[NOT_EQUAL] = rowTop + cell * 1.5f
            x[ALMOST_EQUAL] = 8f + cell * (PreviewScript.ROW_2.indexOf(PreviewScript.CODE_POINTS[ALMOST_EQUAL]) + 0.5f)
            y[ALMOST_EQUAL] = y[NOT_EQUAL]
            x[STAR] = 360f - 22f
            y[STAR] = 120f + 22f
            x[SEND] = if (rtlSend) 32f else 328f
            y[SEND] = 92f
            for (i in 0 until PreviewScript.TARGETS) {
                x[i] *= density
                y[i] *= density
            }
        }
    }

    private fun forEachLayout(block: (PreviewScript.Targets) -> Unit) {
        for (density in floatArrayOf(1f, 2.625f, 3.5f)) {
            block(targets(density))
            block(targets(density, rtlSend = true))
        }
    }

    @Test
    fun rowsHoldTheScriptedCharactersClearOfTheBackspaceColumn() {
        assertEquals(SPAN, PreviewScript.ROW_1.size)
        assertEquals(SPAN, PreviewScript.ROW_2.size)
        val arrow = PreviewScript.ROW_1.indexOf(0x2192)
        val notEqual = PreviewScript.ROW_2.indexOf(0x2260)
        val almostEqual = PreviewScript.ROW_2.indexOf(0x2248)
        for (index in intArrayOf(arrow, notEqual, almostEqual)) assertTrue(index in 0 until SPAN - 1)
        assertEquals(1, almostEqual - notEqual)
    }

    @Test
    fun sendPressStartsOnlyAfterTheAlmostEqualRelease() {
        forEachLayout { targets ->
            val frame = PreviewScript.Frame()
            var released = false
            for (ms in 5550 until PreviewScript.DURATION.toInt()) {
                PreviewScript.frame(ms.toFloat(), false, targets, frame)
                val atSend = abs(frame.dotX - targets.x[SEND]) < 0.5f && abs(frame.dotY - targets.y[SEND]) < 0.5f
                if (frame.pressed == 0f) released = true
                if (atSend && frame.pressed > 0f) {
                    assertTrue("send pressed at $ms before release", released)
                    return@forEachLayout
                }
            }
            throw AssertionError("send never pressed")
        }
    }

    @Test
    fun sendEmptiesTheFieldAndSettlesTheBubbleBeforeTheHold() {
        val frame = PreviewScript.Frame()
        PreviewScript.frame(PreviewScript.SEND_AT - 1f, false, targets(1f), frame)
        assertEquals(2, PreviewScript.BEATS[frame.beat].field)
        assertEquals(0f, frame.sendAlpha, 0f)
        assertEquals(1f, frame.sendFill, 0f)
        val settled = PreviewScript.SEND_AT + PreviewScript.RISE
        for (ms in settled.toInt() until PreviewScript.DURATION.toInt()) {
            PreviewScript.frame(ms.toFloat(), false, targets(1f), frame)
            assertEquals(0, PreviewScript.BEATS[frame.beat].field)
            assertEquals(1f, frame.sendProgress, 0f)
            assertEquals(1f, frame.sendAlpha, 0f)
            assertEquals(0.4f, frame.sendFill, 1e-6f)
        }
        assertTrue(settled <= 6500f)
    }

    @Test
    fun dotIsGoneBeforeThePassEnds() {
        val frame = PreviewScript.Frame()
        PreviewScript.frame(PreviewScript.DURATION - 1f, false, targets(1f), frame)
        assertEquals(0f, frame.dotAlpha, 0f)
        PreviewScript.frame(0f, false, targets(1f), frame)
        assertEquals(0f, frame.sendProgress, 0f)
        assertEquals(0f, frame.sendAlpha, 0f)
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
        val targets = targets(1f)
        var filled = PreviewScript.BEATS.last().starFilled
        for (ms in 0 until PreviewScript.DURATION.toInt()) {
            PreviewScript.frame(ms.toFloat(), false, targets, frame)
            val starFilled = PreviewScript.BEATS[frame.beat].starFilled
            if (filled && !starFilled) assertEquals("star unfills at $ms while shown", 0f, frame.starAlpha, 0f)
            filled = starFilled
        }
    }

    @Test
    fun withoutFavoritesTheFingerRestsInsteadOfVisitingTheStar() {
        forEachLayout { targets ->
            targets.hasStar = false
            val frame = PreviewScript.Frame()
            for (ms in 0 until PreviewScript.DURATION.toInt()) {
                PreviewScript.frame(ms.toFloat(), false, targets, frame)
                assertEquals(0f, frame.starAlpha, 0f)
                if (ms !in 2700..5300) continue
                assertEquals(targets.x[ALMOST_EQUAL], frame.dotX, 0.5f)
                assertEquals(targets.y[ALMOST_EQUAL], frame.dotY, 0.5f)
                if (ms in 3500 until 5300) assertEquals(0f, frame.pressed, 0f)
            }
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
        PreviewScript.frame(PreviewScript.STILL_T, true, targets(1f), frame)
        val beat = PreviewScript.BEATS[frame.beat]
        assertEquals(0f, frame.dotAlpha, 0f)
        assertEquals(1, beat.field)
        assertEquals(ALMOST_EQUAL, beat.mark)
        assertTrue(beat.ring)
        assertEquals(ALMOST_EQUAL, beat.peek)
        assertTrue(!beat.starFilled)
        assertEquals(0f, frame.sendAlpha, 0f)
        assertEquals(1f, frame.sendFill, 0f)
    }
}
