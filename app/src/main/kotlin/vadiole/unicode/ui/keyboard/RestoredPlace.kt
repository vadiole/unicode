package vadiole.unicode.ui.keyboard

class RestoredPlace {
    private var anchor = KeyboardResume.NO_ANCHOR
    private var offset = 0
    private var isPending = false

    fun restore(anchor: Int, offset: Int) {
        this.anchor = anchor
        this.offset = offset
        isPending = true
    }

    fun onGridLayout(isShown: Boolean, firstVisibleRow: Int) {
        if (isShown && firstVisibleRow >= 0) isPending = false
    }

    fun anchorOr(live: Int): Int = if (isPending) anchor else live

    fun offsetOr(live: Int): Int = if (isPending) offset else live
}
