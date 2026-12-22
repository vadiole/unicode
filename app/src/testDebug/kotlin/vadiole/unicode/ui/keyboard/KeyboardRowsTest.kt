package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil
import kotlin.math.sqrt

class KeyboardRowsTest {
    private fun px(dp: Int, density: Float) = ceil(dp * density).toInt()

    private fun phone(widthPx: Int, heightDp: Int, density: Float): KeyboardRows {
        val width = minOf(widthPx, px(800, density))
        val spanCount = (width / px(45, density)).coerceIn(8, 16)
        val rowHeight = KeyboardRows.rowHeight(width, 2 * px(8, density), spanCount)
        return KeyboardRows.of(px(heightDp, density), px(104, density), rowHeight)
    }

    private val rows = KeyboardRows(auto = 4, max = 7, rowHeight = 100)

    @Test
    fun defaultTakesFortyPercentOnCommonPhones() {
        assertEquals(5, phone(1080, 914, 2.625f).auto)
        assertEquals(5, phone(1080, 852, 2.75f).auto)
        assertEquals(4, phone(1080, 780, 3f).auto)
    }

    @Test
    fun defaultGrowsToHoldThePanelsUpToTheMax() {
        assertEquals(3, KeyboardRows.of(screenHeight = 1200, chrome = 100, rowHeight = 100).auto)
        assertEquals(4, KeyboardRows.of(screenHeight = 1200, chrome = 100, rowHeight = 100, panelHeight = 450).auto)
        assertEquals(4, KeyboardRows.of(screenHeight = 1200, chrome = 100, rowHeight = 100, panelHeight = 500).auto)
        assertEquals(5, KeyboardRows.of(screenHeight = 1200, chrome = 100, rowHeight = 100, panelHeight = 501).auto)
        assertEquals(5, KeyboardRows.of(screenHeight = 1200, chrome = 100, rowHeight = 100, panelHeight = 900).auto)
        assertEquals(3, KeyboardRows.of(screenHeight = 1200, chrome = 100, rowHeight = 100, panelHeight = 300).auto)
    }

    @Test
    fun maxTakesAtMostEightRows() {
        assertEquals(8, phone(1080, 914, 2.625f).max)
        assertEquals(7, phone(1080, 852, 2.75f).max)
    }

    @Test
    fun landscapePhoneHasNothingToResize() {
        val landscape = phone(2400, 387, 2.625f)
        assertEquals(2, landscape.auto)
        assertEquals(2, landscape.max)
        assertFalse(landscape.canResize)
        assertTrue(phone(1080, 914, 2.625f).canResize)
    }

    @Test
    fun autoAndMaxStopAtTheirCaps() {
        val capped = KeyboardRows.of(screenHeight = 3000, chrome = 0, rowHeight = 100)
        assertEquals(6, capped.auto)
        assertEquals(8, capped.max)
        val short = KeyboardRows.of(screenHeight = 1400, chrome = 0, rowHeight = 100)
        assertEquals(5, short.auto)
        assertEquals(7, short.max)
    }

    @Test
    fun unmeasuredRowHeightKeepsTheMinimum() {
        val rows = KeyboardRows.of(screenHeight = 2400, chrome = 273, rowHeight = 0)
        assertEquals(2, rows.auto)
        assertEquals(2, rows.max)
    }

    @Test
    fun estimateStandsInUntilMeasured() {
        assertEquals(115, KeyboardRows.rowHeightOrEstimate(measured = 0, estimated = 115))
        assertEquals(112, KeyboardRows.rowHeightOrEstimate(measured = 112, estimated = 115))
    }

    @Test
    fun storedRowsAreClampedForDisplayOnly() {
        assertEquals(4, rows.rows(KeyboardRows.AUTO))
        assertEquals(7, rows.rows(8))
        assertEquals(2, rows.rows(1))
        assertEquals(5, rows.rows(5))
    }

    @Test
    fun recentsTakeOneRowOnShortKeyboards() {
        assertEquals(1, KeyboardRows.maxRecentRows(2))
        assertEquals(1, KeyboardRows.maxRecentRows(3))
        assertEquals(2, KeyboardRows.maxRecentRows(4))
        assertEquals(2, KeyboardRows.maxRecentRows(8))
    }

    @Test
    fun snapNeedsToPassTheMiddlePlusHysteresisGoingUp() {
        assertEquals(4, rows.snapTarget(4.55f, 4))
        assertEquals(4, rows.snapTarget(4.6f - 0.01f, 4))
        assertEquals(5, rows.snapTarget(4.61f, 4))
    }

    @Test
    fun snapNeedsToPassTheMiddleMinusHysteresisGoingDown() {
        assertEquals(5, rows.snapTarget(4.45f, 5))
        assertEquals(5, rows.snapTarget(4.41f, 5))
        assertEquals(4, rows.snapTarget(4.39f, 5))
    }

    @Test
    fun snapDoesNotFlipAroundTheMiddle() {
        assertEquals(4, rows.snapTarget(4.45f, 4))
        assertEquals(4, rows.snapTarget(4.55f, 4))
        assertEquals(5, rows.snapTarget(4.45f, 5))
        assertEquals(5, rows.snapTarget(4.55f, 5))
    }

    @Test
    fun fastDragJumpsSeveralRowsWithinBounds() {
        assertEquals(7, rows.snapTarget(6.8f, 3))
        assertEquals(2, rows.snapTarget(2.2f, 6))
        assertEquals(7, rows.snapTarget(9.4f, 4))
        assertEquals(2, rows.snapTarget(0.6f, 4))
    }

    @Test
    fun settleVelocityIgnoresAFlingAwayFromTheTarget() {
        assertEquals(0f, KeyboardRows.settleVelocity(4.3f, 4f, 5f, 700f), 0f)
        assertEquals(0f, KeyboardRows.settleVelocity(4.6f, 5f, -5f, 700f), 0f)
        assertEquals(0f, KeyboardRows.settleVelocity(4f, 4f, 5f, 700f), 0f)
    }

    @Test
    fun settleVelocityNeverCarriesThePastTheRow() {
        val clamped = KeyboardRows.settleVelocity(4.4f, 4f, -50f, 700f)
        assertEquals(-sqrt(700f) * 0.4f, clamped, 0.0001f)
        assertEquals(1.5f, KeyboardRows.settleVelocity(4.6f, 5f, 1.5f, 700f), 0f)
    }

    @Test
    fun rubberBandApproachesHalfARow() {
        assertEquals(0f, KeyboardRows.rubberBand(0f), 0f)
        assertTrue(KeyboardRows.rubberBand(1f) in 0.3f..0.5f)
        assertTrue(KeyboardRows.rubberBand(100f) < 0.5f)
        assertTrue(KeyboardRows.rubberBand(100f) > KeyboardRows.rubberBand(1f))
        assertEquals(-KeyboardRows.rubberBand(2f), KeyboardRows.rubberBand(-2f), 0f)
    }

    @Test
    fun inflateIsTheSpaceAboveTheLiveRows() {
        assertEquals(50f, rows.inflate(7f), 0f)
        assertEquals(350f, rows.inflate(4f), 0f)
        assertEquals(0f, rows.inflate(7.5f), 0f)
    }

    @Test
    fun touchLiftOnlyRaisesTheTouchableTop() {
        assertEquals(0f, rows.touchLift(3.2f, 4), 0f)
        assertEquals(0f, rows.touchLift(4f, 4), 0f)
        assertEquals(150f, rows.touchLift(5.5f, 4), 0.001f)
        assertEquals(300f + KeyboardRows.rubberBand(0.4f) * 100f, rows.touchLift(7f + KeyboardRows.rubberBand(0.4f), 4), 0.001f)
        for (live in listOf(0.5f, 2f, 4f, 6.9f, 7.49f)) assertTrue(rows.touchLift(live, 4) >= 0f)
    }

    @Test
    fun restingRevealMatchesTheInsetTop() {
        val keys = 140
        val tableGroup = 44 + (rows.max * 100 + 50) + keys
        for (committed in rows.min..rows.max) {
            val reveal = rows.revealHeight(tableGroup, committed.toFloat())
            assertEquals(44 + committed * 100 + keys, reveal)
            assertEquals(tableGroup - reveal, rows.insetOffset(tableGroup, tableGroup, committed))
        }
    }

    @Test
    fun tallerPanelKeepsTheInsetOnTheCommittedTop() {
        val tableGroup = 44 + 750 + 140
        val stage = tableGroup + 200
        assertEquals(200 + 350, rows.insetOffset(stage, tableGroup, 4))
    }

    @Test
    fun landingOnAutomaticStoresAutomatic() {
        assertEquals(KeyboardRows.AUTO, rows.stored(4))
        assertEquals(5, rows.stored(5))
        assertEquals(2, rows.stored(2))
    }

    @Test
    fun dragPastTheBoundsResistsWithinHalfARow() {
        assertEquals(5.3f, rows.soften(5.3f), 0f)
        assertEquals(7f, rows.soften(7f), 0f)
        assertEquals(2f, rows.soften(2f), 0f)
        assertTrue(rows.soften(8f) in 7f..7.5f)
        assertTrue(rows.soften(20f) < 7.5f)
        assertTrue(rows.soften(20f) > rows.soften(8f))
        assertTrue(rows.soften(1f) in 1.5f..2f)
        assertTrue(rows.soften(-10f) > 1.5f)
        assertTrue(rows.inflate(rows.soften(100f)) > 0f)
    }

    @Test
    fun liveClipAndInflateFillTheStretchedGrid() {
        assertEquals(750, rows.stretchedHeight())
        for (live in listOf(2f, 3.4f, 4f, 6.75f, 7.3f)) {
            assertEquals(rows.stretchedHeight().toFloat(), rows.inflate(live) + rows.clipBottom(live), 0.5f)
        }
    }
}
