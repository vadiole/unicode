package vadiole.unicode.ui.keyboard

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import vadiole.unicode.R
import vadiole.unicode.data.BlockList
import vadiole.unicode.ui.common.CollectionItemDecoration
import vadiole.unicode.ui.common.CollectionView
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.table.selector.BlockSelectorCell
import vadiole.unicode.ui.table.selector.CurrentBlockRipple
import vadiole.unicode.ui.table.selector.LeadingBlock
import vadiole.unicode.ui.table.selector.withLeading

class KeyboardBlocksView(
    context: Context,
    private val onSelected: (section: Int) -> Unit,
) : CollectionView(context) {
    private var list = BlockList.EMPTY
    private val rowHeight = 48.dp(context)
    private val blocksLayoutManager = LinearLayoutManager(context)
    private var current = -1
    private val clickListener = OnClickListener { cell ->
        val position = getChildAdapterPosition(cell)
        if (position in list.blocks.indices) onSelected(position)
    }

    private val currentRipple = CurrentBlockRipple(this)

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
        addItemDecoration(CollectionItemDecoration(startPadding = BlockSelectorCell.textStart(context).toFloat()))
        ViewCompat.setAccessibilityPaneTitle(this, context.getString(R.string.table_choose_block))
    }

    fun show(blockList: BlockList, leading: List<LeadingBlock>, current: Int, viewportHeight: Int) {
        stopScroll()
        list = blockList.withLeading(leading)
        blocksAdapter.notifyDataSetChanged()
        val index = if (current in list.blocks.indices) current else -1
        this.current = index
        if (index >= 0) blocksLayoutManager.scrollToPositionWithOffset(index, maxOf(0, (viewportHeight - rowHeight) / 2))
        currentRipple.cancel()
        if (index >= 0) currentRipple.schedule(index)
    }

    fun currentCell(): View? = blocksLayoutManager.findViewByPosition(current)

    override fun shouldDelayChildPressedState() = false

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) currentRipple.cancel()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) currentRipple.cancel()
    }

    override fun onDetachedFromWindow() {
        currentRipple.cancel()
        super.onDetachedFromWindow()
    }
}
