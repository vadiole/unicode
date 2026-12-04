package vadiole.unicode.ui.table.search

import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.SearchResult
import vadiole.unicode.data.UnicodeSearch
import vadiole.unicode.data.UnicodeStorage
import vadiole.unicode.data.config.FavoriteRepository
import vadiole.unicode.data.config.RecentRepository
import vadiole.unicode.search.SearchKind
import vadiole.unicode.search.SearchResults
import vadiole.unicode.data.worker

class SearchController(
    private val unicodeStorage: UnicodeStorage,
    private val recentRepository: RecentRepository,
    private val favoriteRepository: FavoriteRepository? = null,
) {
    class EmptySearch(val favorites: IntArray, val recents: Array<SearchResult>) {
        companion object {
            val EMPTY = EmptySearch(IntArray(0), emptyArray())
        }
    }

    private val search = unicodeStorage.search
    private val session = search.session()
    private var results = SearchResults.EMPTY
    var emptySearch = EmptySearch.EMPTY
        private set
    val queryTokens: Array<String>
        get() = results.tokens
    val resultCount: Int
        get() = results.codePoints.size
    private var canLoadMore = false
    private var matches = arrayOfNulls<CharSequence>(0)

    suspend fun loadRecents() {
        val codePoints = recentRepository.getRecents()
        val favorites = favoriteRepository?.codePoints() ?: EmptySearch.EMPTY.favorites
        val sortedFavorites = favoriteRepository?.sortedCodePoints() ?: EmptySearch.EMPTY.favorites
        emptySearch = worker {
            val data = unicodeStorage.data()
            val shownFavorites = IntArray(favorites.size)
            var shownCount = 0
            for (codePoint in favorites) {
                if (search.isShown(codePoint)) shownFavorites[shownCount++] = codePoint
            }
            val found = ArrayList<SearchResult>(codePoints.size)
            for (codePoint in codePoints) {
                val value = codePoint.value
                if (sortedFavorites.binarySearch(value) < 0 && search.isShown(value)) {
                    found.add(SearchResult(codePoint, data.name(value).orEmpty()))
                }
            }
            EmptySearch(shownFavorites.copyOf(shownCount), found.toTypedArray())
        }
    }

    fun search(query: String, onResults: () -> Unit) {
        canLoadMore = false
        search.search(session, query, UnicodeSearch.PAGE_SIZE) {
            canLoadMore = true
            show(it)
            onResults()
        }
    }

    fun loadMore(position: Int, onResults: (appendedFrom: Int) -> Unit) {
        if (!canLoadMore || results.codePoints.size == results.total || position < results.codePoints.size - LOAD_MORE_DISTANCE) return
        canLoadMore = false
        search.search(session, results.query, 0) {
            val previous = results
            show(it)
            onResults(if (extends(previous, it)) previous.codePoints.size else -1)
        }
    }

    fun cancel() {
        search.cancel(session)
        canLoadMore = false
    }

    fun reset() {
        cancel()
        emptySearch = EmptySearch.EMPTY
        results = SearchResults.EMPTY
        matches = arrayOfNulls(0)
    }

    private fun extends(previous: SearchResults, next: SearchResults) =
        next.search === previous.search && next.query == previous.query && next.codePoints.size >= previous.codePoints.size

    private fun show(next: SearchResults) {
        val known = if (extends(results, next)) matches.size else 0
        matches = matches.copyOf(known).copyOf(next.codePoints.size)
        results = next
    }

    fun hasMatch(position: Int): Boolean = results.kind(position) != SearchKind.NAME

    fun match(position: Int, highlighter: SearchHighlighter): CharSequence? {
        val cached = matches[position]
        if (cached != null || results.kind(position) == SearchKind.MEANING) return cached
        return resolveMatch(results, position, highlighter).also { matches[position] = it }
    }

    suspend fun loadMatch(position: Int, highlighter: SearchHighlighter): CharSequence {
        val current = results
        val text = worker { resolveMatch(current, position, highlighter) }
        if (current === results) matches[position] = text
        return text
    }

    private fun resolveMatch(current: SearchResults, position: Int, highlighter: SearchHighlighter): CharSequence {
        val text = current.match(position)?.text.orEmpty()
        if (text.equals(unicodeStorage.data().name(current.codePoints[position]), ignoreCase = true)) return ""
        return synchronized(highlighter) { highlighter.highlight(text, current.tokens) }
    }

    fun favoriteResult(codePoint: Int): SearchResult = SearchResult(CodePoint(codePoint), unicodeStorage.data().name(codePoint).orEmpty())

    fun result(position: Int): SearchResult {
        val codePoint = results.codePoints[position]
        val name = unicodeStorage.data().name(codePoint).orEmpty()
        return if (position < results.codeCount) {
            SearchResult(CodePoint(codePoint), name, results.codeLength, codePoint == results.codeExact)
        } else {
            SearchResult(CodePoint(codePoint), name)
        }
    }

    private companion object {
        const val LOAD_MORE_DISTANCE = 16
    }
}
