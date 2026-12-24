package vadiole.unicode.ui.keyboard

internal enum class Panel(val hidesKeys: Boolean) {
    SEARCH(false),
    STYLES(false),
    MORE(true),
    BLOCKS(true),
}

internal object KeyboardMode {
    fun toggle(current: Panel?, tapped: Panel): Panel? = if (current == tapped) null else tapped
}
