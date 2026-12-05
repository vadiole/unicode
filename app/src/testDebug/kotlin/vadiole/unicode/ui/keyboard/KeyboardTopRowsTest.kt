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
    ) = KeyboardTopRows.compose(favorites, recents, starters, filter, recentsFilter, recentLimit, recentsEnabled, favoritesHint)

    @Test
    fun withoutFavoritesRecentsShowAsToday() {
        val result = compose(recents = intArrayOf(3, 1, 2))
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
        val result = compose(favorites = intArrayOf(0x2605), recents = intArrayOf(0x2605, 1), filter = CodePointFilter { it != 0x2605 })
        assertArrayEquals(IntArray(0), result.favorites)
        assertArrayEquals(intArrayOf(1), result.recents)
        assertFalse(result.isSuggested)
    }

    @Test
    fun startersShowOnlyWhenBothAreEmptyAndRecentsAreOn() {
        val result = compose()
        assertArrayEquals(starters, result.recents)
        assertTrue(result.isSuggested)
    }

    @Test
    fun startersStayAwayWhenFavoritesShow() {
        val result = compose(favorites = intArrayOf(1))
        assertArrayEquals(IntArray(0), result.recents)
        assertFalse(result.isSuggested)
    }

    @Test
    fun startersStayAwayWhenRecentsShow() {
        val result = compose(recents = intArrayOf(1))
        assertArrayEquals(intArrayOf(1), result.recents)
        assertFalse(result.isSuggested)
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
        val result = compose(favorites = intArrayOf(0x09, 0x7F), recents = intArrayOf(0x0F, 0x41), recentsFilter = keyboardRecents)
        assertArrayEquals(intArrayOf(0x09, 0x7F), result.favorites)
        assertArrayEquals(intArrayOf(0x41), result.recents)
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
}
