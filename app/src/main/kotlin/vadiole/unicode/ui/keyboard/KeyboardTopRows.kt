package vadiole.unicode.ui.keyboard

fun interface CodePointFilter {
    fun isShown(codePoint: Int): Boolean
}

object KeyboardTopRows {
    class Result(val favorites: IntArray, val recents: IntArray, val isSuggested: Boolean)

    fun compose(
        favorites: IntArray,
        recents: IntArray,
        starters: IntArray,
        filter: CodePointFilter,
        recentLimit: Int,
        recentsEnabled: Boolean,
    ): Result {
        val shownFavorites = filter(favorites, filter, null, favorites.size)
        val sortedFavorites = favorites.copyOf().apply { sort() }
        val shownRecents = filter(recents, filter, sortedFavorites, recentLimit)
        if (shownFavorites.isEmpty() && shownRecents.isEmpty() && recentsEnabled) {
            return Result(shownFavorites, filter(starters, filter, null, recentLimit), isSuggested = true)
        }
        return Result(shownFavorites, shownRecents, isSuggested = false)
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
