package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardTopRowsTest {
    private val all = CodePointFilter { true }
    private val hidden = intArrayOf(0x2605, 0x2192)
    private val someHidden = CodePointFilter { it !in hidden }
    private val starters = intArrayOf(0x2014, 0x2013, 0x2026)

    private fun compose(
        favorites: IntArray = IntArray(0),
        recents: IntArray = IntArray(0),
        filter: CodePointFilter = all,
        recentsFilter: CodePointFilter = filter,
        recentLimit: Int = 16,
        recentsEnabled: Boolean = true,
        favoritesHint: Boolean = false,
        starters: IntArray = this.starters,
    ) = KeyboardTopRows.compose(favorites, recents, starters, filter, recentsFilter, recentLimit, recentsEnabled, favoritesHint)

    @Test
    fun aFullSectionOfRecentsKeepsTheirOrder() {
        val result = compose(recents = intArrayOf(3, 1, 2), recentLimit = 3)
        assertArrayEquals(IntArray(0), result.favorites)
        assertArrayEquals(intArrayOf(3, 1, 2), result.recents)
        assertFalse(result.isSuggested)
    }

    @Test
    fun favoritesKeepUserOrderWithNoCap() {
        val favorites = IntArray(40) { 100 - it }
        val result = compose(favorites = favorites, recentLimit = 8)
        assertArrayEquals(favorites, result.favorites)
    }

    @Test
    fun favoritesHiddenByTheFilterAreLeftOut() {
        val result = compose(favorites = intArrayOf(0x2605, 7, 0x2192, 5), filter = someHidden)
        assertArrayEquals(intArrayOf(7, 5), result.favorites)
    }

    @Test
    fun recentsLeaveOutFavoritesBeforeTheCap() {
        val result = compose(favorites = intArrayOf(2, 9), recents = intArrayOf(1, 2, 3, 4, 9, 5), recentLimit = 3)
        assertArrayEquals(intArrayOf(2, 9), result.favorites)
        assertArrayEquals(intArrayOf(1, 3, 4), result.recents)
    }

    @Test
    fun recentsLeaveOutHiddenBeforeTheCap() {
        val result = compose(recents = intArrayOf(0x2605, 1, 0x2192, 2, 3), filter = someHidden, recentLimit = 2)
        assertArrayEquals(intArrayOf(1, 2), result.recents)
    }

    @Test
    fun hiddenFavoriteIsStillLeftOutOfRecents() {
        val result = compose(favorites = intArrayOf(0x2605), recents = intArrayOf(0x2605, 1), filter = CodePointFilter { it != 0x2605 }, recentLimit = 1)
        assertArrayEquals(IntArray(0), result.favorites)
        assertArrayEquals(intArrayOf(1), result.recents)
        assertFalse(result.isSuggested)
    }

    @Test
    fun startersFillAnEmptySectionWhileRecentsAreOn() {
        val result = compose()
        assertArrayEquals(starters, result.recents)
        assertTrue(result.isSuggested)
    }

    @Test
    fun startersStayAwayWhenRecentsAreOff() {
        val result = compose(recentsEnabled = false)
        assertArrayEquals(IntArray(0), result.favorites)
        assertArrayEquals(IntArray(0), result.recents)
        assertFalse(result.isSuggested)
    }

    @Test
    fun startersShowWhenEveryFavoriteAndRecentIsHidden() {
        val result = compose(favorites = intArrayOf(0x2605), recents = intArrayOf(0x2192), filter = someHidden)
        assertArrayEquals(starters, result.recents)
        assertTrue(result.isSuggested)
    }

    @Test
    fun startersFollowTheFilterAndTheCap() {
        val result = compose(filter = CodePointFilter { it != 0x2013 }, recentLimit = 1)
        assertArrayEquals(intArrayOf(0x2014), result.recents)
        assertTrue(result.isSuggested)
    }

    @Test
    fun withoutStartersOnlyRecentsShow() {
        val result = compose(recents = intArrayOf(3, 1), starters = IntArray(0))
        assertArrayEquals(intArrayOf(3, 1), result.recents)
        assertFalse(result.isSuggested)
        val empty = compose(starters = IntArray(0))
        assertArrayEquals(IntArray(0), empty.recents)
        assertFalse(empty.isSuggested)
        assertFalse(empty.showsHint)
    }

    private val keyboardRecents = KeyboardTopRows.recentsFilter(someHidden)

    @Test
    fun recentsFilterRejectsC0DelAndC1AndKeepsTheShownFilter() {
        for (control in intArrayOf(0x00, 0x07, 0x0A, 0x1F, 0x7F, 0x85, 0x9F)) assertFalse(keyboardRecents.isShown(control))
        for (shown in intArrayOf(0x20, 0x7E, 0xA0, 0xAD, 0x200B)) assertTrue(keyboardRecents.isShown(shown))
        assertFalse(keyboardRecents.isShown(0x2605))
    }

    @Test
    fun staleControlRecentsAreDroppedBeforeTheCap() {
        val result = compose(recents = intArrayOf(0x0F, 0x41, 0x07, 0x85, 0x42, 0x43), recentsFilter = keyboardRecents, recentLimit = 2)
        assertArrayEquals(intArrayOf(0x41, 0x42), result.recents)
    }

    @Test
    fun onlyStaleControlRecentsLeaveSuggested() {
        val result = compose(recents = intArrayOf(0x07), recentsFilter = keyboardRecents)
        assertArrayEquals(starters, result.recents)
        assertTrue(result.isSuggested)
    }

    @Test
    fun starredControlsStayInFavorites() {
        val result = compose(favorites = intArrayOf(0x09, 0x7F), recents = intArrayOf(0x0F, 0x41), recentsFilter = keyboardRecents, recentLimit = 1)
        assertArrayEquals(intArrayOf(0x09, 0x7F), result.favorites)
        assertArrayEquals(intArrayOf(0x41), result.recents)
    }

    private val localeStarters = KeyboardStarters.of(KeyboardStarters.FALLBACK_QUOTES, null)
    private val twoRows = 2 * 8

    @Test
    fun anEmptySectionGetsTwoFullRowsOfStarters() {
        val result = compose(starters = localeStarters, recentLimit = twoRows)
        assertArrayEquals(localeStarters.copyOf(twoRows), result.recents)
        assertTrue(result.isSuggested)
    }

    @Test
    fun aRecentComesFirstThenTheStartersWithoutIt() {
        val dash = localeStarters[0]
        val result = compose(recents = intArrayOf(localeStarters[2], dash), starters = localeStarters, recentLimit = twoRows)
        assertEquals(twoRows, result.recents.size)
        assertArrayEquals(intArrayOf(localeStarters[2], dash), result.recents.copyOf(2))
        assertEquals(localeStarters[1], result.recents[2])
        assertEquals(1, result.recents.count { it == dash })
        assertTrue(result.isSuggested)
    }

    @Test
    fun favoritesKeepStartersOutAndTheFillStaysUnderThem() {
        val result = compose(favorites = intArrayOf(localeStarters[1], 0x41), starters = localeStarters, recentLimit = twoRows)
        assertArrayEquals(intArrayOf(localeStarters[1], 0x41), result.favorites)
        assertEquals(twoRows, result.recents.size)
        assertFalse(localeStarters[1] in result.recents)
        assertTrue(result.isSuggested)
    }

    @Test
    fun aFullSectionHasNoStartersAndReadsRecents() {
        val recents = IntArray(twoRows) { 0x41 + it }
        val result = compose(recents = recents, starters = localeStarters, recentLimit = twoRows)
        assertArrayEquals(recents, result.recents)
        assertFalse(result.isSuggested)
    }

    @Test
    fun oneRowLandscapeFillsOneRow() {
        val result = compose(recents = intArrayOf(0x41), starters = localeStarters, recentLimit = 8)
        assertArrayEquals(intArrayOf(0x41) + localeStarters.copyOf(7), result.recents)
        assertTrue(result.isSuggested)
    }

    @Test
    fun hiddenStartersAreSkippedAndTheNextOnesFillIn() {
        val result = compose(starters = localeStarters, filter = CodePointFilter { it != localeStarters[0] }, recentLimit = 8)
        assertArrayEquals(localeStarters.copyOfRange(1, 9), result.recents)
    }

    @Test
    fun aStaleBelRecentLeavesTwoFullRowsOfStarters() {
        val result = compose(recents = intArrayOf(0x07), recentsFilter = keyboardRecents, starters = localeStarters, recentLimit = twoRows)
        assertArrayEquals(localeStarters.copyOf(twoRows), result.recents)
        assertTrue(result.isSuggested)
    }

    @Test
    fun fillStaysAwayWhenRecentsAreOffAndSomeExist() {
        val result = compose(recents = intArrayOf(0x41), recentsEnabled = false, starters = localeStarters, recentLimit = twoRows)
        assertArrayEquals(intArrayOf(0x41), result.recents)
        assertFalse(result.isSuggested)
    }

    @Test
    fun recentsShowWithRecordingOffWhenTheyExist() {
        val result = compose(favorites = intArrayOf(1), recents = intArrayOf(2), recentsEnabled = false)
        assertArrayEquals(intArrayOf(1), result.favorites)
        assertArrayEquals(intArrayOf(2), result.recents)
        assertFalse(result.isSuggested)
    }

    @Test
    fun hintShowsWithoutFavoritesWhateverTheRecentsSetting() {
        assertTrue(compose(favoritesHint = true).showsHint)
        assertTrue(compose(favoritesHint = true, recentsEnabled = false).showsHint)
        assertTrue(compose(favoritesHint = true, recents = intArrayOf(1)).showsHint)
    }

    @Test
    fun hintKeepsSuggestedBelowIt() {
        val result = compose(favoritesHint = true)
        assertTrue(result.isSuggested)
        assertArrayEquals(starters, result.recents)
    }

    @Test
    fun hintGoesAwayWithTheFirstShownFavorite() {
        assertFalse(compose(favoritesHint = true, favorites = intArrayOf(1)).showsHint)
    }

    @Test
    fun hintShowsWhenEveryFavoriteIsHidden() {
        assertTrue(compose(favoritesHint = true, favorites = intArrayOf(0x2605), filter = someHidden).showsHint)
    }

    @Test
    fun hintStaysAwayWhenNotAsked() {
        assertFalse(compose().showsHint)
    }

    @Test
    fun hintTeachesUntilTheFirstFavoriteForFiveDaysOfOpens() {
        assertTrue(KeyboardTopRows.teachesFavorites(taught = false, hintDays = 0))
        assertTrue(KeyboardTopRows.teachesFavorites(taught = false, hintDays = KeyboardTopRows.HINT_DAYS))
        assertFalse(KeyboardTopRows.teachesFavorites(taught = false, hintDays = KeyboardTopRows.HINT_DAYS + 1))
        assertFalse(KeyboardTopRows.teachesFavorites(taught = true, hintDays = 1))
    }

    @Test
    fun hintDaysTurnAtLocalMidnight() {
        val hour = 3_600_000L
        val utcMidnight = 20_000 * 24 * hour
        assertEquals(20_000L, KeyboardTopRows.dayOf(utcMidnight, 0))
        assertEquals(19_999L, KeyboardTopRows.dayOf(utcMidnight - 1, 0))
        assertEquals(19_999L, KeyboardTopRows.dayOf(utcMidnight + hour, -2 * hour.toInt()))
        assertEquals(20_000L, KeyboardTopRows.dayOf(utcMidnight - hour, 2 * hour.toInt()))
        assertEquals(-1L, KeyboardTopRows.dayOf(-1, 0))
    }

    @Test
    fun staleRecentsRefreshOnlyOffScreenIdleAndUntouched() {
        assertTrue(KeyboardTopRows.shouldRefreshRecents(isStale = true, topRowsShown = false, isTouching = false, isScrollIdle = true))
        assertFalse(KeyboardTopRows.shouldRefreshRecents(isStale = false, topRowsShown = false, isTouching = false, isScrollIdle = true))
        assertFalse(KeyboardTopRows.shouldRefreshRecents(isStale = true, topRowsShown = true, isTouching = false, isScrollIdle = true))
        assertFalse(KeyboardTopRows.shouldRefreshRecents(isStale = true, topRowsShown = false, isTouching = true, isScrollIdle = true))
        assertFalse(KeyboardTopRows.shouldRefreshRecents(isStale = true, topRowsShown = false, isTouching = false, isScrollIdle = false))
    }

    @Test
    fun aFavoriteAddedWhileRecentsAreStaleKeepsTheirOrder() {
        val snapshot = intArrayOf(0x41, 0x42, 0x43, 0x44)
        val before = compose(recents = snapshot, starters = localeStarters, recentLimit = twoRows)
        val after = compose(favorites = intArrayOf(0x43), recents = snapshot, starters = localeStarters, recentLimit = twoRows)
        assertArrayEquals(intArrayOf(0x41, 0x42, 0x43, 0x44), before.recents.copyOf(4))
        assertArrayEquals(intArrayOf(0x41, 0x42, 0x44), after.recents.copyOf(3))
        assertArrayEquals(intArrayOf(0x43), after.favorites)
        assertEquals(twoRows, after.recents.size)
    }

    @Test
    fun aHeldFavoriteIsFoundInItsFavoritesCell() {
        assertEquals(9, KeyboardTopRows.locate(7, favorites = IntArray(10) { it - 2 }, recents = intArrayOf(7), favoriteRows = 2, spanCount = 8))
    }

    @Test
    fun aHeldRecentIsFoundBelowTheFavoritesRows() {
        assertEquals(2 * 8 + 3, KeyboardTopRows.locate(7, favorites = intArrayOf(1, 2), recents = intArrayOf(4, 5, 6, 7), favoriteRows = 2, spanCount = 8))
    }

    @Test
    fun aHeldRecentSitsBelowTheHintRow() {
        assertEquals(8 + 1, KeyboardTopRows.locate(7, favorites = IntArray(0), recents = intArrayOf(4, 7), favoriteRows = 1, spanCount = 8))
    }

    @Test
    fun aHeldCharacterThatLeftTheTopRowsIsNotFound() {
        assertEquals(-1, KeyboardTopRows.locate(7, favorites = intArrayOf(1), recents = intArrayOf(4), favoriteRows = 1, spanCount = 8))
    }

    @Test
    fun wholeRowsOfFavoritesGetALineBeforeTheNextSection() {
        assertEquals(1, KeyboardTopRows.favoritesDividerRow(favorites = 16, favoriteRows = 2, topRows = 3, spanCount = 8, showsHint = false))
    }

    @Test
    fun aPartialFavoritesRowNeedsNoLine() {
        assertEquals(-1, KeyboardTopRows.favoritesDividerRow(favorites = 11, favoriteRows = 2, topRows = 3, spanCount = 8, showsHint = false))
    }

    @Test
    fun favoritesWithNothingBelowLeaveTheLineToTheGrid() {
        assertEquals(-1, KeyboardTopRows.favoritesDividerRow(favorites = 8, favoriteRows = 1, topRows = 1, spanCount = 8, showsHint = false))
    }

    @Test
    fun theHintRowGetsNoExtraLine() {
        assertEquals(-1, KeyboardTopRows.favoritesDividerRow(favorites = 0, favoriteRows = 1, topRows = 2, spanCount = 8, showsHint = true))
    }
}
