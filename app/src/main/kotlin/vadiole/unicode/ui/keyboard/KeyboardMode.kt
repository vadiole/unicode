package vadiole.unicode.ui.keyboard

internal enum class Panel { SEARCH, STYLES }

internal object KeyboardMode {
    fun toggle(current: Panel?, tapped: Panel): Panel? = if (current == tapped) null else tapped
}
