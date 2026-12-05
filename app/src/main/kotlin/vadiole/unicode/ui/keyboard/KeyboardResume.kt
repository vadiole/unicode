package vadiole.unicode.ui.keyboard

class KeyboardResume(
    val anchor: Int,
    private val offset: Int,
    private val spanCount: Int,
    private val rowHeight: Int,
    private val packageName: String?,
    private val at: Long,
    val stylesOpen: Boolean,
) {
    val hasAnchor: Boolean get() = anchor != NO_ANCHOR

    fun matches(packageName: String?, now: Long, place: Int): Boolean {
        if (packageName == null || packageName != this.packageName || now < at) return false
        return when (place) {
            PLACE_RECENT -> now - at < WINDOW
            PLACE_ALWAYS -> true
            else -> false
        }
    }

    fun offsetFor(spanCount: Int, rowHeight: Int): Int = if (spanCount == this.spanCount && rowHeight == this.rowHeight) offset else 0

    companion object {
        const val NO_ANCHOR = -1
        const val WINDOW = 5 * 60 * 1000L
        const val PLACE_RECENT = 0
        const val PLACE_TOP = 1
        const val PLACE_ALWAYS = 2
    }
}
