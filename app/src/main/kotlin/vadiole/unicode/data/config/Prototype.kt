package vadiole.unicode.data.config

enum class Prototype(val key: String, val title: String, vararg val options: String) {
    PeekLinger("peekLinger", "Keyboard peek after lift", "Until next touch", "1.5 s"),
    FavoritesInSearch("favoritesInSearch", "Favorites in search", "Grid", "Named rows"),
    FavoriteStar("favoriteStar", "Favorite star", "Plain", "Gold"),
}
