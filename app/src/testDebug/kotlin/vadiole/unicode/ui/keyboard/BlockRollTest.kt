package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vadiole.unicode.data.lowerBound
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class BlockRollTest {
    private val pixel = 1f / 32f

    private fun roll(count: Int = 10, start: Int = 0) = BlockRoll().apply { start(count, start) }

    private fun BlockRoll.slide(steps: Float, by: Float = pixel): Int {
        var commits = 0
        var left = steps
        while (abs(left) > 1e-6f) {
            val delta = if (left > 0f) minOf(by, left) else maxOf(-by, left)
            if (drag(delta)) commits++
            left -= delta
        }
        return commits
    }

    @Test
    fun aStepIsThirtyTwoDp() {
        assertEquals(32f, BlockRoll.STEP_DP, 0f)
    }

    @Test
    fun fingerUpMovesToTheNextSection() {
        assertEquals(1f, BlockRoll.steps(dy = -32f, stepHeight = 32f), 0f)
        assertEquals(-0.5f, BlockRoll.steps(dy = 16f, stepHeight = 32f), 0f)
    }

    @Test
    fun drumTracksTheFingerAtItsFace() {
        assertEquals(0f, BlockRoll.drumAngle(0f, stepHeight = 32f, radius = 22f), 0f)
        val angle = BlockRoll.drumAngle(0.01f, stepHeight = 32f, radius = 22f)
        assertEquals(0.32f, 22f * sin(angle), 1e-3f)
    }

    @Test
    fun drumHidesANameAQuarterTurnAway() {
        val quarter = (Math.PI / 2).toFloat()
        assertEquals(quarter, BlockRoll.drumAngle(2f, stepHeight = 32f, radius = 22f), 0f)
        assertEquals(-quarter, BlockRoll.drumAngle(-2f, stepHeight = 32f, radius = 22f), 0f)
        assertTrue(BlockRoll.drumAngle(1f, stepHeight = 32f, radius = 22f) < quarter)
    }

    @Test
    fun startIndexIsCoercedIntoRange() {
        assertEquals(0, roll(start = -1).index)
        assertEquals(9, roll(start = 12).index)
        assertEquals(0, roll(count = 0, start = 3).index)
    }

    @Test
    fun aCaughtSettleContinuesFromWhereTheTickerIs() {
        val roll = BlockRoll().apply { start(count = 10, startIndex = 3, shown = 2.7f) }
        assertEquals(3, roll.index)
        assertEquals(2.7f, roll.drawPosition, 1e-5f)
        assertEquals(0.3f, roll.distance, 1e-5f)
        assertFalse(roll.committedThisGesture)
    }

    @Test
    fun theFirstDragOfACaughtSettleCommitsFromTheShownPosition() {
        val roll = BlockRoll().apply { start(count = 10, startIndex = 3, shown = 2.7f) }
        assertFalse(roll.drag(0.25f))
        assertEquals(2.95f, roll.drawPosition, 1e-5f)
        assertFalse(roll.drag(-0.5f))
        assertTrue(roll.drag(-0.06f))
        assertEquals(2, roll.index)
    }

    @Test
    fun aCaughtSettlePastTheEndKeepsItsRubberBand() {
        val roll = BlockRoll().apply { start(count = 10, startIndex = 9, shown = 9.2f) }
        assertEquals(9f, roll.position, 0f)
        assertEquals(9.2f, roll.drawPosition, 1e-5f)
        assertEquals(9.25f, BlockRoll().apply { start(count = 10, startIndex = 9, shown = 11f) }.drawPosition, 1e-5f)
    }

    @Test
    fun oneCommitPerStepInBothDirections() {
        val roll = roll(start = 5)
        assertEquals(3, roll.slide(3f))
        assertEquals(8, roll.index)
        assertEquals(3, roll.slide(-3f))
        assertEquals(5, roll.index)
        assertTrue(roll.committedThisGesture)
    }

    @Test
    fun commitComesAtSixTenthsOfAStep() {
        val roll = roll()
        roll.slide(0.59375f)
        assertEquals(0, roll.index)
        assertTrue(roll.drag(pixel))
        assertEquals(1, roll.index)
    }

    @Test
    fun jitterAfterACommitCommitsNothing() {
        val roll = roll()
        roll.slide(0.625f)
        assertEquals(1, roll.index)
        repeat(20) {
            assertFalse(roll.drag(-0.15f))
            assertFalse(roll.drag(0.15f))
        }
        assertEquals(1, roll.index)
    }

    @Test
    fun jitterAtRestCommitsNothing() {
        val roll = roll(start = 4)
        repeat(20) {
            assertFalse(roll.drag(0.15f))
            assertFalse(roll.drag(-0.3f))
            assertFalse(roll.drag(0.15f))
        }
        assertFalse(roll.committedThisGesture)
    }

    @Test
    fun multiStepMoveCommitsOnceToTheFinalIndex() {
        val roll = roll()
        assertTrue(roll.drag(3.7f))
        assertEquals(4, roll.index)
        assertFalse(roll.drag(0.1f))
        assertTrue(roll.drag(-2.6f))
        assertEquals(1, roll.index)
    }

    @Test
    fun clampsAtBothEndsWithABoundedRubberBand() {
        val first = roll(count = 5, start = 0)
        assertFalse(first.drag(-3f))
        assertEquals(0f, first.position, 0f)
        assertEquals(-BlockRoll.MAX_EXCESS, first.excess, 0f)
        assertTrue(first.drawPosition >= -0.25f && first.drawPosition < 0f)

        val last = roll(count = 5, start = 4)
        assertFalse(last.drag(3f))
        assertEquals(4f, last.position, 0f)
        assertEquals(BlockRoll.MAX_EXCESS, last.excess, 0f)
        assertTrue(last.drawPosition - 4f in 0f..0.25f)
    }

    @Test
    fun rubberBandStaysUnderAQuarterStep() {
        assertEquals(0f, BlockRoll.rubberBand(0f), 0f)
        assertEquals(0.25f, BlockRoll.rubberBand(BlockRoll.MAX_EXCESS), 1e-6f)
        assertEquals(-BlockRoll.rubberBand(0.3f), BlockRoll.rubberBand(-0.3f), 0f)
        assertTrue(BlockRoll.rubberBand(0.1f) < BlockRoll.rubberBand(0.3f))
    }

    @Test
    fun reversingAtAnEndMovesTheDrawingAtOnceAndCommitsWithinOnePointOneSteps() {
        val roll = roll(count = 5, start = 4)
        roll.drag(2f)
        val pulled = roll.drawPosition
        assertFalse(roll.drag(-pixel))
        assertTrue(roll.drawPosition < pulled)

        var travel = pixel
        while (!roll.drag(-pixel)) travel += pixel
        travel += pixel
        assertTrue(travel <= 1.1f + pixel)
        assertEquals(3, roll.index)
    }

    @Test
    fun liftStaysOnTheCommittedSection() {
        val shy = roll()
        shy.slide(0.55f)
        assertEquals(0, shy.index)

        val stopped = roll()
        stopped.slide(0.625f)
        stopped.slide(-0.15f)
        assertEquals(1, stopped.index)
        stopped.land()
        assertEquals(1f, stopped.position, 0f)
        assertEquals(1f, stopped.drawPosition, 0f)
    }

    @Test
    fun tapIsAShortPullWithNoCommit() {
        val short = roll(start = 3)
        short.slide(0.4f)
        assertTrue(short.isTap())

        val long = roll(start = 3)
        long.slide(0.55f)
        assertFalse(long.isTap())

        val back = roll(start = 3)
        back.slide(0.75f)
        back.slide(-0.75f)
        assertEquals(3, back.index)
        assertFalse(back.isTap())
    }

    @Test
    fun longPullAgainstAnEndIsNotATap() {
        val roll = roll(count = 5, start = 0)
        roll.drag(-0.3f)
        assertTrue(roll.isTap())
        roll.drag(-0.3f)
        assertFalse(roll.isTap())
    }

    @Test
    fun countOfOneNeverCommits() {
        val roll = roll(count = 1)
        assertEquals(0, roll.slide(4f, by = 0.25f))
        assertEquals(0, roll.slide(-8f, by = 0.25f))
        assertEquals(0, roll.index)
        assertFalse(roll.committedThisGesture)
        assertEquals(-BlockRoll.MAX_EXCESS, roll.excess, 0f)
    }

    @Test
    fun settleVelocityKeepsOnlyThePullTowardTheSection() {
        val omega = sqrt(BlockRoll.SETTLE_STIFFNESS)
        val roll = roll()
        roll.slide(0.3125f)
        assertEquals(0f, roll.releaseVelocity(5f), 0f)
        assertEquals(-2f, roll.releaseVelocity(-2f), 0f)
        assertEquals(-omega * 0.3125f, roll.releaseVelocity(-40f), 1e-4f)
    }

    @Test
    fun settleVelocityFromTheRubberBandSpringsBack() {
        val roll = roll(count = 5, start = 4)
        roll.drag(1f)
        val shown = roll.drawPosition - 4f
        assertEquals(0f, roll.releaseVelocity(3f), 0f)
        assertEquals(-sqrt(BlockRoll.SETTLE_STIFFNESS) * shown, roll.releaseVelocity(-40f), 1e-4f)
    }

    @Test
    fun recentsAreASectionOnlyWhileTheyShowRows() {
        assertEquals(1, BlockRoll.leadingSections(topRows = 0, favoriteRows = 0, hasFavorites = true))
        assertEquals(1, BlockRoll.leadingSections(topRows = 2, favoriteRows = 2, hasFavorites = true))
        assertEquals(2, BlockRoll.leadingSections(topRows = 3, favoriteRows = 1, hasFavorites = true))
    }

    @Test
    fun withoutFavoritesTheRollStartsAtRecentsOrTheFirstBlock() {
        assertEquals(1, BlockRoll.leadingSections(topRows = 2, favoriteRows = 0, hasFavorites = false))
        assertEquals(0, BlockRoll.leadingSections(topRows = 0, favoriteRows = 0, hasFavorites = false))
        assertEquals(0, BlockRoll.rowOf(0, leading = 1, favoriteRows = 0, topRows = 2, blockStart = 0, spanCount = 9))
        assertEquals(4, BlockRoll.rowOf(1, leading = 1, favoriteRows = 0, topRows = 2, blockStart = 20, spanCount = 9))
        assertEquals(2, BlockRoll.rowOf(0, leading = 0, favoriteRows = 0, topRows = 0, blockStart = 20, spanCount = 9))
        assertEquals(1, BlockRoll.rowOf(1, leading = 0, favoriteRows = 0, topRows = 0, blockStart = 9, spanCount = 9))
        assertEquals(0, BlockRoll.shiftedSection(1, oldLeading = 1, newLeading = 0))
        assertEquals(3, BlockRoll.shiftedSection(2, oldLeading = 0, newLeading = 1))
    }

    @Test
    fun sectionsMapToTheRowsThePickerJumpsTo() {
        assertEquals(0, BlockRoll.rowOf(0, leading = 2, favoriteRows = 2, topRows = 4, blockStart = 0, spanCount = 9))
        assertEquals(2, BlockRoll.rowOf(1, leading = 2, favoriteRows = 2, topRows = 4, blockStart = 0, spanCount = 9))
        assertEquals(4, BlockRoll.rowOf(2, leading = 2, favoriteRows = 2, topRows = 4, blockStart = 8, spanCount = 9))
        assertEquals(5, BlockRoll.rowOf(2, leading = 2, favoriteRows = 2, topRows = 4, blockStart = 9, spanCount = 9))
        assertEquals(3, BlockRoll.rowOf(1, leading = 1, favoriteRows = 1, topRows = 1, blockStart = 20, spanCount = 9))
    }

    @Test
    fun aRecentsSectionAppearingShiftsOnlyTheBlocks() {
        assertEquals(0, BlockRoll.shiftedSection(0, oldLeading = 1, newLeading = 2))
        assertEquals(6, BlockRoll.shiftedSection(5, oldLeading = 1, newLeading = 2))
        assertEquals(1, BlockRoll.shiftedSection(1, oldLeading = 2, newLeading = 2))
        assertEquals(5, BlockRoll.shiftedSection(5, oldLeading = 2, newLeading = 2))
    }

    @Test
    fun landingIsMarkedOnlyForAShortBlockThatStartsMidRow() {
        assertEquals(4, BlockRoll.landingColumn(blockStart = 13, blockEnd = 16, spanCount = 9))
        assertEquals(-1, BlockRoll.landingColumn(blockStart = 18, blockEnd = 21, spanCount = 9))
        assertEquals(-1, BlockRoll.landingColumn(blockStart = 13, blockEnd = 22, spanCount = 9))
        assertEquals(-1, BlockRoll.landingColumn(blockStart = 13, blockEnd = 13, spanCount = 9))
        assertEquals(8, BlockRoll.landingColumn(blockStart = 17, blockEnd = 25, spanCount = 9))
    }

    @Test
    fun blocksLandThroughTheKeyboardTableWhenControlsAreHidden() {
        val storage = ((0x00..0xFF) + (0x2190..0x2192)).toIntArray()
        val table = KeyboardTable.of(storage)
        fun start(first: Int) = table.keyboardIndex(storage.lowerBound(first))
        fun end(last: Int) = table.keyboardIndex(storage.lowerBound(last + 1))
        assertEquals(0, start(0x00))
        assertEquals(0x7F - 0x20, start(0x80))
        assertEquals(table.storage.indexOf(0xA0), table.tableIndex(start(0x80)))
        assertEquals(-1, BlockRoll.landingColumn(start(0x80), end(0xFF), spanCount = 9))
        val arrows = start(0x2190)
        assertEquals(arrows % 9, BlockRoll.landingColumn(arrows, end(0x21FF), spanCount = 9))
        assertEquals(3, end(0x21FF) - arrows)
    }
}
