package vadiole.unicode.ui.keyboard

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import vadiole.unicode.R
import vadiole.unicode.data.Block
import vadiole.unicode.data.BlockList
import vadiole.unicode.data.isMark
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
        ViewCompat.setAccessibilityPaneTitle(this, context.getString(R.string.table_choose_block))
    }

    fun show(blockList: BlockList, leading: List<Leading>, current: Int, viewportHeight: Int) {
        list = if (leading.isEmpty()) blockList else withLeading(blockList, leading)
        blocksAdapter.notifyDataSetChanged()
        val index = if (current in list.blocks.indices) current else -1
        if (index >= 0) blocksLayoutManager.scrollToPositionWithOffset(index, maxOf(0, (viewportHeight - rowHeight) / 2))
        cancelCurrent()
        currentPosition = index
        if (index >= 0) postDelayed(pressCurrent, CURRENT_RIPPLE_DELAY)
    }

    override fun shouldDelayChildPressedState() = false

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

    private fun withLeading(blockList: BlockList, leading: List<Leading>): BlockList {
        val slots = BlockList.ICON_SLOTS
        val count = leading.size
        val icons = IntArray(count * slots + blockList.icons.size)
        val iconFlags = ByteArray(count * slots + blockList.iconFlags.size)
        val types = ByteArray(count + blockList.types.size)
        val labels = arrayOfNulls<String>(count + blockList.labels.size)
        for (entry in 0 until count) {
            val item = leading[entry]
            val entryIcons = item.icons
            val shown = if (entryIcons.size >= slots) slots else minOf(1, entryIcons.size)
            for (index in 0 until shown) {
                icons[entry * slots + index] = entryIcons[index]
                if (isMark(entryIcons[index])) iconFlags[entry * slots + index] = BlockList.FLAG_MARK.toByte()
            }
            types[entry] = BlockList.TYPE_SYMBOL.toByte()
            labels[entry] = item.label
        }
        blockList.icons.copyInto(icons, count * slots)
        blockList.iconFlags.copyInto(iconFlags, count * slots)
        blockList.types.copyInto(types, count)
        blockList.labels.copyInto(labels, count)
        val blocks = Array(count) { Block(leading[it].id, -1, -1, leading[it].title) } + blockList.blocks
        return BlockList(blocks, icons, iconFlags, types, labels)
    }

    class Leading(val id: Int, val title: String, val icons: IntArray, val label: String?)

    companion object {
        const val RECENTS_ID = -1
        const val FAVORITES_ID = -2
        private const val CURRENT_RIPPLE_DELAY = 200L
    }
}
