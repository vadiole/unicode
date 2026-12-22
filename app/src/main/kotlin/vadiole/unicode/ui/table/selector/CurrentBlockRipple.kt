package vadiole.unicode.ui.table.selector

import androidx.recyclerview.widget.RecyclerView

class CurrentBlockRipple(private val list: RecyclerView) {
    private var position = RecyclerView.NO_POSITION
    private var pressedCell: BlockSelectorCell? = null
    private val press = Runnable {
        releasePressed()
        val cell = list.layoutManager?.findViewByPosition(position) as? BlockSelectorCell ?: return@Runnable
        cell.background.setHotspot(cell.iconCenterX, cell.height / 2f)
        cell.isPressed = true
        pressedCell = cell
        list.post(release)
    }
    private val release = Runnable { releasePressed() }

    fun schedule(position: Int) {
        this.position = position
        list.postDelayed(press, DELAY)
    }

    fun cancel() {
        list.removeCallbacks(press)
        list.removeCallbacks(release)
        releasePressed()
    }

    private fun releasePressed() {
        pressedCell?.isPressed = false
        pressedCell = null
    }

    private companion object {
        const val DELAY = 200L
    }
}
