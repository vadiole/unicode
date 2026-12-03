package vadiole.unicode.ui.keyboard

import android.content.Context
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import vadiole.unicode.data.Block
import vadiole.unicode.data.BlockList
import vadiole.unicode.data.CodePointArray
import vadiole.unicode.ui.common.CollectionItemDecoration
import vadiole.unicode.ui.common.CollectionView
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.table.selector.BlockSelectorCell

class KeyboardBlocksView(
    context: Context,
    private val onSelected: (Block) -> Unit,
) : CollectionView(context) {
    private var list = BlockList.EMPTY
    private val rowHeight = 48.dp(context)
    private val blocksLayoutManager = LinearLayoutManager(context)

    private val blocksAdapter = object : Adapter() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Cell(BlockSelectorCell(context))

        override fun onBindViewHolder(holder: Cell, position: Int) {
            val block = list.blocks[position]
            val cell = holder.itemView as BlockSelectorCell
            cell.bind(block.name, list, position)
            cell.setOnClickListener { onSelected(block) }
        }

        override fun getItemCount() = list.blocks.size
    }

    init {
        layoutManager = blocksLayoutManager
        adapter = blocksAdapter
        addItemDecoration(CollectionItemDecoration(leftPadding = BlockSelectorCell.textStart(context).toFloat()))
    }

    fun show(blockList: BlockList, recents: CodePointArray, recentsTitle: String, current: Block?, viewportHeight: Int) {
        list = if (recents.isEmpty()) blockList else withRecents(blockList, recents, recentsTitle)
        blocksAdapter.notifyDataSetChanged()
        val index = if (current == null) 0 else list.blocks.indexOf(current)
        if (index >= 0) blocksLayoutManager.scrollToPositionWithOffset(index, maxOf(0, (viewportHeight - rowHeight) / 2))
    }

    private fun withRecents(blockList: BlockList, recents: CodePointArray, title: String): BlockList {
        val slots = BlockList.ICON_SLOTS
        val icons = IntArray(slots + blockList.icons.size)
        val shown = if (recents.size >= slots) slots else 1
        recents.storage.copyInto(icons, 0, 0, shown)
        blockList.icons.copyInto(icons, slots)
        val iconFlags = ByteArray(slots + blockList.iconFlags.size)
        blockList.iconFlags.copyInto(iconFlags, slots)
        val types = ByteArray(1 + blockList.types.size)
        types[0] = BlockList.TYPE_SYMBOL.toByte()
        blockList.types.copyInto(types, 1)
        val labels = arrayOfNulls<String>(1 + blockList.labels.size)
        blockList.labels.copyInto(labels, 1)
        val blocks = arrayOf(Block(RECENTS_ID, -1, -1, title)) + blockList.blocks
        return BlockList(blocks, icons, iconFlags, types, labels)
    }

    companion object {
        const val RECENTS_ID = -1
    }
}
