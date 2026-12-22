package vadiole.unicode.ui.keyboard

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import vadiole.unicode.R
import vadiole.unicode.data.BlockList
import vadiole.unicode.ui.common.CollectionItemDecoration
import vadiole.unicode.ui.common.CollectionView
import vadiole.unicode.ui.common.cancelTouches
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.table.selector.BlockSelectorCell
import vadiole.unicode.ui.table.selector.LeadingBlock
import vadiole.unicode.ui.table.selector.withLeading

class KeyboardBlocksView(
    context: Context,
    private val onSelected: (section: Int) -> Unit,
) : CollectionView(context) {
    private var list = BlockList.EMPTY
    private val rowHeight = 48.dp(context)
    private val blocksLayoutManager = object : LinearLayoutManager(context) {
        override fun calculateExtraLayoutSpace(state: State, extraLayoutSpace: IntArray) {
            super.calculateExtraLayoutSpace(state, extraLayoutSpace)
            if (!keepsRowsUnderPadding) return
            extraLayoutSpace[0] = maxOf(extraLayoutSpace[0], paddingTop)
            extraLayoutSpace[1] = maxOf(extraLayoutSpace[1], paddingBottom)
        }
    }
    private val clickListener = OnClickListener { cell ->
        val position = getChildAdapterPosition(cell)
        if (position in list.blocks.indices) onSelected(position)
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

    fun show(blockList: BlockList, leading: List<LeadingBlock>, current: Int, viewportHeight: Int) {
        list = blockList.withLeading(leading)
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

    private companion object {
        const val CURRENT_RIPPLE_DELAY = 200L
    }
}
