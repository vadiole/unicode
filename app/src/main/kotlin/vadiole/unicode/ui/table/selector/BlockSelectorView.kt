package vadiole.unicode.ui.table.selector

import android.content.Context
import android.view.ViewGroup
import android.view.animation.AlphaAnimation
import android.view.animation.Animation
import android.view.animation.AnimationSet
import android.view.animation.LayoutAnimationController
import android.view.animation.ScaleAnimation
import androidx.recyclerview.widget.LinearLayoutManager
import vadiole.unicode.R
import vadiole.unicode.data.Block
import vadiole.unicode.data.BlockList
import vadiole.unicode.data.BlockSearch
import vadiole.unicode.data.font.CharFaces
import vadiole.unicode.ui.common.CollectionItemDecoration
import vadiole.unicode.ui.common.CollectionView
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.exactly
import vadiole.unicode.ui.common.isLanguageRtl
import vadiole.unicode.ui.common.strongEaseOut
import vadiole.unicode.ui.table.search.SearchHighlighter

class BlockSelectorView(
    context: Context,
    blockList: BlockList,
    private val delegate: Delegate,
    private val faces: CharFaces? = null,
) : CollectionView(context) {
    interface Delegate {
        fun onBlockSelected(block: Block)
    }

    val blocks = blockList.blocks
    private val iconList = blockList
    private val floatingInset = BlockSelectorGeometry.FLOATING_INSET_DP.dp(context)
    private val topMargin = (
        BlockSelectorGeometry.ARROW_HEIGHT_DP.dp(context) -
            BlockSelectorGeometry.ARROW_OVERLAP_DP.dp(context)
        ).toInt()
    private val blockSelectorLayoutManager = LinearLayoutManager(context).apply {
        orientation = LinearLayoutManager.VERTICAL
    }

    private val adapter = object : Adapter() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Cell(BlockSelectorCell(context))

        override fun onBindViewHolder(holder: Cell, position: Int) {
            val index = shown[position]
            val block = blocks[index]
            val cell = holder.itemView as BlockSelectorCell
            cell.bind(highlighter.highlight(block.name, tokens), iconList, index, faces)
            cell.setOnClickListener {
                delegate.onBlockSelected(block)
            }
        }

        override fun getItemCount() = shown.size
    }
    private val everyBlock = IntArray(blocks.size) { it }
    private var shown = everyBlock
    private var tokens: Array<String>? = null
    private val highlighter = SearchHighlighter(context.getColor(R.color.searchMatchHighlight))
    private val search by lazy(LazyThreadSafetyMode.NONE) { BlockSearch(blocks) }
    private var current = NO_POSITION
    private var isListStale = false
    private val isFiltered: Boolean
        get() = tokens != null
    val isEmpty: Boolean
        get() = shown.isEmpty()
    var heightLimit = Int.MAX_VALUE
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }
    val minHeight: Int
        get() = paddingTop + paddingBottom + MIN_ROWS_DP.dp(context)

    var onScrollProgressChanged: ((Float, Boolean) -> Unit)? = null
    private val divider = CollectionItemDecoration(startPadding = BlockSelectorCell.textStart(context).toFloat())
    private val measuringCell = BlockSelectorCell(context)
    private val rowHeights = IntArray(blocks.size)
    private var rowWidth = 0
    private var viewportHeight = 0
    private var maxScrollPosition = 0f
    private val currentRipple = CurrentBlockRipple(this)

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        currentRipple.cancel()
    }

    init {
        recycledViewPool.setMaxRecycledViews(0, 32)
        layoutManager = blockSelectorLayoutManager
        setItemViewCacheSize(8)
        setAdapter(adapter)
        addItemDecoration(divider)
        setHeaderHeight(topMargin + floatingInset.toInt())
        layoutAnimation = LayoutAnimationController(
            AnimationSet(true).apply {
                interpolator = strongEaseOut
                addAnimation(
                    ScaleAnimation(
                        0.95f, 1f, 0.95f, 1f, Animation.RELATIVE_TO_SELF, if (context.isLanguageRtl) 0.9f else 0.1f, Animation.RELATIVE_TO_SELF, 0.5f
                    ).apply {
                        duration = 300
                    }
                )
                addAnimation(
                    AlphaAnimation(
                        0.7f, 1f
                    ).apply {
                        duration = 300
                    }
                )
            },
        ).apply {
            delay = 0.04f
        }
        adapter.notifyDataSetChanged()
    }

    fun setHeaderHeight(height: Int) {
        if (paddingTop == height) return
        setPadding(
            floatingInset.toInt(),
            height,
            floatingInset.toInt(),
            BlockSelectorGeometry.CONTENT_VERTICAL_PADDING_DP.dp(context) + floatingInset.toInt()
        )
    }

    fun filter(query: String) {
        val result = search.search(query)
        val wasFiltered = isFiltered
        shown = result?.positions ?: everyBlock
        tokens = result?.tokens
        currentRipple.cancel()
        stopScroll()
        viewportHeight = 0
        isListStale = true
        adapter.notifyDataSetChanged()
        val current = current
        if (result == null && current >= 0) {
            val viewport = height - paddingTop - paddingBottom
            blockSelectorLayoutManager.scrollToPositionWithOffset(current, (viewport - rowHeight(current)) / 2)
        } else {
            blockSelectorLayoutManager.scrollToPositionWithOffset(0, 0)
        }
        if (wasFiltered != isFiltered) requestLayout()
    }

    fun selectFirst() {
        if (isFiltered && shown.isNotEmpty()) delegate.onBlockSelected(blocks[shown[0]])
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val widthMeasureSpec = exactly(calculateWidth())
        val height = calculateHeight().coerceAtMost(heightLimit).coerceAtLeast(paddingTop + paddingBottom)
        val heightMeasureSpec = MeasureSpec.makeMeasureSpec(height, if (isFiltered) MeasureSpec.EXACTLY else MeasureSpec.AT_MOST)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        isListStale = false
        updateScrollProgress()
    }

    override fun onScrolled(dx: Int, dy: Int) {
        updateScrollProgress()
    }

    private fun updateScrollProgress() {
        updateScrollRange()
        val position = blockSelectorLayoutManager.findFirstVisibleItemPosition()
        val view = blockSelectorLayoutManager.findViewByPosition(position)
        val progress = if (maxScrollPosition > 0f && view != null) {
            val hiddenFraction = (paddingTop - blockSelectorLayoutManager.getDecoratedTop(view)).toFloat() / view.height
            ((position + hiddenFraction) / maxScrollPosition).coerceIn(0f, 1f)
        } else 0f
        onScrollProgressChanged?.invoke(progress, maxScrollPosition > 0f)
    }

    private fun updateScrollRange() {
        val width = width - paddingLeft - paddingRight
        val height = height - paddingTop - paddingBottom
        if (width <= 0 || height <= 0 || (rowWidth == width && viewportHeight == height)) return
        if (rowWidth != width) rowHeights.fill(0)
        rowWidth = width
        viewportHeight = height
        var remaining = height
        maxScrollPosition = 0f
        for (position in shown.indices.reversed()) {
            val rowHeight = rowHeight(position)
            if (remaining < rowHeight) {
                maxScrollPosition = position + 1f - remaining.toFloat() / rowHeight
                break
            }
            remaining -= rowHeight
        }
    }

    private fun rowHeight(position: Int): Int {
        val index = shown[position]
        if (rowHeights[index] == 0) {
            measuringCell.text = blocks[index].name
            measuringCell.measure(exactly(rowWidth), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            rowHeights[index] = measuringCell.measuredHeight
        }
        return rowHeights[index]
    }

    fun scrollToProgress(progress: Float) {
        updateScrollRange()
        if (maxScrollPosition <= 0f) return
        val target = maxScrollPosition * progress.coerceIn(0f, 1f)
        val position = target.toInt().coerceAtMost(shown.lastIndex)
        val offset = ((target - position) * rowHeight(position)).toInt()
        blockSelectorLayoutManager.scrollToPositionWithOffset(position, -offset)
    }

    fun showCurrent(position: Int) {
        currentRipple.cancel()
        current = position
        if (position < 0) return
        if (rowWidth == 0) rowWidth = calculateWidth() - paddingLeft - paddingRight
        val viewport = (if (height > 0) height else calculateHeight()) - paddingTop - paddingBottom
        if (isListStale || !isRowVisible(position, viewport)) {
            blockSelectorLayoutManager.scrollToPositionWithOffset(position, (viewport - rowHeight(position)) / 2)
        }
        currentRipple.schedule(position)
    }

    private fun isRowVisible(position: Int, viewport: Int): Boolean {
        if (height > 0) {
            val view = blockSelectorLayoutManager.findViewByPosition(position) ?: return false
            return view.top >= paddingTop && view.bottom <= paddingTop + viewport
        }
        var bottom = 0
        for (row in 0..position) {
            bottom += rowHeight(row)
            if (bottom > viewport) return false
        }
        return true
    }

    fun calculateWidth(): Int {
        val displayWidth = context.resources.displayMetrics.widthPixels
        return 500.dp(context).coerceAtMost((displayWidth * .95f).toInt())
    }

    fun calculateHeight(): Int {
        val displayHeight = context.resources.displayMetrics.heightPixels
        return (700 - 64).dp(context).coerceAtMost((displayHeight * .75f).toInt())
    }

    private companion object {
        const val MIN_ROWS_DP = 104
    }
}
