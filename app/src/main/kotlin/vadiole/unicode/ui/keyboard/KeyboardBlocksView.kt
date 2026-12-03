package vadiole.unicode.ui.keyboard

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import vadiole.unicode.data.Block
import vadiole.unicode.data.BlockList
import vadiole.unicode.ui.common.CollectionItemDecoration
import vadiole.unicode.ui.common.CollectionView
import vadiole.unicode.ui.common.cancelTouches
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.table.selector.BlockSelectorCell

class KeyboardBlocksView(
    context: Context,
    private val onSelected: (Block) -> Unit,
) : CollectionView(context) {
    private var list = BlockList.EMPTY
    private val rowHeight = 48.dp(context)
    private val blocksLayoutManager = LinearLayoutManager(context)
    private val clickListener = OnClickListener { cell ->
        val position = getChildAdapterPosition(cell)
        if (position in list.blocks.indices) onSelected(list.blocks[position])
    }

    var isInteractive = false
        set(value) {
            if (field && !value) cancelTouches()
            field = value
        }
    private var currentPosition = -1
    private var pressedCell: BlockSelectorCell? = null
    private val pressCurrent = Runnable {
        releasePressed()
        val cell = blocksLayoutManager.findViewByPosition(currentPosition) as? BlockSelectorCell ?: return@Runnable
        cell.background.setHotspot(cell.iconCenterX, cell.height / 2f)
        cell.isPressed = true
        pressedCell = cell
        post(releaseCurrent)
    }
    private val releaseCurrent = Runnable { releasePressed() }

    private val blocksAdapter = object : Adapter() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Cell {
            return Cell(BlockSelectorCell(context).apply { setOnClickListener(clickListener) })
        }

        override fun onBindViewHolder(holder: Cell, position: Int) {
            (holder.itemView as BlockSelectorCell).bind(list.blocks[position].name, list, position)
        }

        override fun getItemCount() = list.blocks.size
    }

    init {
        layoutManager = blocksLayoutManager
        adapter = blocksAdapter
        addItemDecoration(CollectionItemDecoration(leftPadding = BlockSelectorCell.textStart(context).toFloat()))
    }

    fun show(blockList: BlockList, recents: Recents?, current: Block?, viewportHeight: Int) {
        list = if (recents == null) blockList else withRecents(blockList, recents)
        blocksAdapter.notifyDataSetChanged()
        val index = if (current == null) 0 else list.blocks.indexOf(current)
        if (index >= 0) blocksLayoutManager.scrollToPositionWithOffset(index, maxOf(0, (viewportHeight - rowHeight) / 2))
        cancelCurrent()
        currentPosition = index
        if (index >= 0) postDelayed(pressCurrent, CURRENT_RIPPLE_DELAY)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        (isInteractive || event.actionMasked == MotionEvent.ACTION_CANCEL) && super.dispatchTouchEvent(event)

    private fun releasePressed() {
        pressedCell?.isPressed = false
        pressedCell = null
    }

    private fun cancelCurrent() {
        removeCallbacks(pressCurrent)
        removeCallbacks(releaseCurrent)
        releasePressed()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) cancelCurrent()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) cancelCurrent()
    }

    override fun onDetachedFromWindow() {
        cancelCurrent()
        super.onDetachedFromWindow()
    }

    private fun withRecents(blockList: BlockList, recents: Recents): BlockList {
        val recentIcons = recents.icons
        val slots = BlockList.ICON_SLOTS
        val shown = if (recentIcons.size >= slots) slots else minOf(1, recentIcons.size)
        val icons = IntArray(slots + blockList.icons.size)
        val iconFlags = ByteArray(slots + blockList.iconFlags.size)
        for (index in 0 until shown) {
            icons[index] = recentIcons[index]
            if (isMark(recentIcons[index])) iconFlags[index] = BlockList.FLAG_MARK.toByte()
        }
        blockList.icons.copyInto(icons, slots)
        blockList.iconFlags.copyInto(iconFlags, slots)
        val types = ByteArray(1 + blockList.types.size)
        types[0] = BlockList.TYPE_SYMBOL.toByte()
        blockList.types.copyInto(types, 1)
        val labels = arrayOfNulls<String>(1 + blockList.labels.size)
        labels[0] = recents.label
        blockList.labels.copyInto(labels, 1)
        val blocks = arrayOf(Block(RECENTS_ID, -1, -1, recents.title)) + blockList.blocks
        return BlockList(blocks, icons, iconFlags, types, labels)
    }

    private fun isMark(codePoint: Int) = when (Character.getType(codePoint).toByte()) {
        Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
        else -> false
    }

    class Recents(val title: String, val icons: IntArray, val label: String?)

    companion object {
        const val RECENTS_ID = -1
        private const val CURRENT_RIPPLE_DELAY = 200L
    }
}
