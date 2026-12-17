package vadiole.unicode.ui.keyboard

fun interface CodePointFilter {
    fun isShown(codePoint: Int): Boolean
}

object KeyboardTopRows {
    const val HINT_DAYS = 5
    private const val DAY_MILLIS = 86_400_000L

    class Result(val favorites: IntArray, val recents: IntArray, val isSuggested: Boolean, val showsHint: Boolean)

    fun compose(
        favorites: IntArray,
        recents: IntArray,
        starters: IntArray,
        filter: CodePointFilter,
        recentsFilter: CodePointFilter,
        recentLimit: Int,
        recentsEnabled: Boolean,
        favoritesHint: Boolean,
    ): Result {
        val shownFavorites = filter(favorites, filter, null, favorites.size)
        val sortedFavorites = favorites.copyOf().apply { sort() }
        val shownRecents = filter(recents, recentsFilter, sortedFavorites, recentLimit)
        val showsHint = favoritesHint && shownFavorites.isEmpty()
        if (!recentsEnabled || shownRecents.size >= recentLimit) return Result(shownFavorites, shownRecents, isSuggested = false, showsHint)
        val excluded = (sortedFavorites + shownRecents).apply { sort() }
        val fill = filter(starters, filter, excluded, recentLimit - shownRecents.size)
        return Result(shownFavorites, shownRecents + fill, isSuggested = fill.isNotEmpty(), showsHint)
    }

    fun favoritesDividerRow(favorites: Int, favoriteRows: Int, topRows: Int, spanCount: Int, showsHint: Boolean): Int =
        if (showsHint || favorites == 0 || favoriteRows >= topRows || favorites % spanCount != 0) -1 else favoriteRows - 1

    fun teachesFavorites(taught: Boolean, hintDays: Int): Boolean = !taught && hintDays <= HINT_DAYS

    fun dayOf(time: Long, zoneOffset: Int): Long = (time + zoneOffset).floorDiv(DAY_MILLIS)

    fun shouldRefreshRecents(isStale: Boolean, topRowsShown: Boolean, isTouching: Boolean, isScrollIdle: Boolean): Boolean =
        isStale && !topRowsShown && !isTouching && isScrollIdle

    fun recentsFilter(shown: CodePointFilter) = CodePointFilter { codePoint -> !Character.isISOControl(codePoint) && shown.isShown(codePoint) }

    fun locate(codePoint: Int, favorites: IntArray, recents: IntArray, favoriteRows: Int, spanCount: Int): Int {
        val favorite = favorites.indexOf(codePoint)
        if (favorite >= 0) return favorite
        val recent = recents.indexOf(codePoint)
        return if (recent < 0) -1 else favoriteRows * spanCount + recent
    }

    private fun filter(codePoints: IntArray, filter: CodePointFilter, excluded: IntArray?, limit: Int): IntArray {
        val out = IntArray(minOf(codePoints.size, maxOf(0, limit)))
        var count = 0
        for (codePoint in codePoints) {
            if (count == out.size) break
            if (excluded != null && excluded.binarySearch(codePoint) >= 0) continue
            if (filter.isShown(codePoint)) out[count++] = codePoint
        }
        return if (count == out.size) out else out.copyOf(count)
    }
}
