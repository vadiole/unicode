package vadiole.unicode.data.config

enum class Prototype(val key: String, val title: String, vararg val options: String) {
    PeekLinger("peekLinger", "Keyboard peek after lift", "Until next touch", "1.5 s"),
    FavoritesInSearch("favoritesInSearch", "Favorites in search", "Grid", "Named rows"),
    FavoriteStar("favoriteStar", "Favorite star", "Plain", "Gold"),
    CellHaptic("cellHaptic", "Keyboard cell haptic", "On lift", "On touch"),
    FillRelease("fillRelease", "Key press on lift", "Clears at once", "Fades 80 ms"),
    PreviewExit("previewExit", "Key preview on lift", "Fades 53 ms", "Stays 70 ms"),
    HoldPreview("holdPreview", "Key preview while holding", "Stays", "Hides"),
    FavoritesHint("favoritesHint", "Keyboard favorites hint", "Until first favorite", "Whenever empty"),
    SpaceHold("spaceHold", "Space hold for cursor", "500 ms", "300 ms", "750 ms"),
}
