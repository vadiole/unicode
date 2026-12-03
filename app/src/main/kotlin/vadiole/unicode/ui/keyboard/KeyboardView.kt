package vadiole.unicode.ui.keyboard

import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import vadiole.unicode.R
import vadiole.unicode.data.Block
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.CodePointArray
import vadiole.unicode.ui.common.CollectionView
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.isLandscape
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.maxContentWidth
import vadiole.unicode.ui.table.CharRow
import vadiole.unicode.ui.table.TableAdapter
import vadiole.unicode.ui.table.TableController
import vadiole.unicode.ui.table.TableView

class KeyboardView(
    context: Context,
    private val tableController: TableController,
    private val delegate: Delegate,
) : LinearLayout(context), CoroutineScope {
    override val coroutineContext = SupervisorJob() + Dispatchers.Main.immediate

    private val isLandscape = resources.configuration.isLandscape
    private val spanCount = if (isLandscape) 16 else 8
    private val visibleRows = if (isLandscape) 2 else 4
    private var recents = CodePointArray(0)
    private var recentRows = 0

    private val rowDelegate = object : CharRow.Delegate {
        override fun onClick(codePoint: CodePoint, source: View, centerX: Float, centerY: Float, glyphSize: Float) {
            source.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            delegate.onChar(codePoint)
        }

        override fun onLongClick(codePoint: CodePoint) = Unit
    }

    private val adapter = object : TableAdapter() {
        override fun getItemCount(): Int = recentRows + (tableController.totalChars + spanCount - 1) / spanCount

        override fun getBlock(position: Int): Block? {
            val tablePosition = position - recentRows * spanCount
            return if (tablePosition < 0) null else tableController.getBlock(tablePosition)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CollectionView.Cell {
            val row = CharRow(context, spanCount, rowDelegate)
            row.layoutParams = LayoutParams(matchParent, 0)
            return CollectionView.Cell(row)
        }

        override fun onBindViewHolder(holder: CollectionView.Cell, position: Int) {
            val row = holder.itemView as CharRow
            if (position < recentRows) {
                val from = position * spanCount
                val to = minOf(recents.size, from + spanCount)
                row.bind(CodePointArray(recents.storage.copyOfRange(from, to)), tableController.abbreviations)
            } else {
                row.bind(tableController.getChars(position - recentRows, spanCount), tableController.abbreviations)
            }
        }
    }

    private val tableDelegate = object : TableView.Delegate {
        override fun onBlockChanged(name: String?) = Unit
        override fun onScrollProgressChanged(progress: Float) = Unit
    }

    private val tableView = TableView(context, adapter, spanCount, tableDelegate)

    private val keys = LinearLayout(context).apply {
        orientation = HORIZONTAL
        val gap = 6.dp(context)
        val keyHeight = 46.dp(context)
        val squareWidth = 52.dp(context)
        setPadding(8.dp(context), gap, 8.dp(context), 8.dp(context))
        addView(
            KeyView(
                context,
                icon = context.getDrawable(R.drawable.ic_keyboard),
                onPress = { delegate.onPreviousKeyboard() },
                onHold = { delegate.onKeyboardPicker() },
            ).apply { contentDescription = context.getString(R.string.keyboard_previous) },
            linearParams(squareWidth, keyHeight),
        )
        addView(
            KeyView(context, label = context.getString(R.string.keyboard_space), onPress = { delegate.onSpace() }),
            linearParams(0, keyHeight, weight = 1f, marginLeft = gap, marginRight = gap),
        )
        addView(
            KeyView(context, icon = context.getDrawable(R.drawable.ic_backspace), repeats = true, onPress = { delegate.onDelete() })
                .apply { contentDescription = context.getString(R.string.keyboard_delete) },
            linearParams(squareWidth, keyHeight, marginRight = gap),
        )
        addView(
            KeyView(context, icon = context.getDrawable(R.drawable.ic_enter), onPress = { delegate.onEnter() })
                .apply { contentDescription = context.getString(R.string.keyboard_enter) },
            linearParams(squareWidth, keyHeight),
        )
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(context.getColor(R.color.layer0))
        tableView.setPadding(8.dp(context), 4.dp(context), 8.dp(context), 0)
        addView(tableView, linearParams(matchParent, 0))
        addView(keys, linearParams(matchParent, LayoutParams.WRAP_CONTENT))
        if (!tableController.loadCache()) {
            launch {
                tableController.loadChars()
                adapter.notifyDataSetChanged()
            }
        }
    }

    fun show(recents: CodePointArray) {
        val shown = minOf(recents.size, spanCount * MAX_RECENT_ROWS)
        this.recents = CodePointArray(recents.storage.copyOf(shown))
        recentRows = (shown + spanCount - 1) / spanCount
        adapter.notifyDataSetChanged()
        tableView.scrollToPositionTop(0)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val side = maxOf(0, (width - maxContentWidth(context)) / 2)
        if (paddingLeft != side) setPadding(side, 0, side, 0)
        val rowHeight = (width - side * 2 - tableView.paddingLeft - tableView.paddingRight) / spanCount
        val tableHeight = rowHeight * visibleRows + tableView.paddingTop
        val params = tableView.layoutParams
        if (params.height != tableHeight) {
            params.height = tableHeight
            tableView.layoutParams = params
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cancel()
    }

    interface Delegate {
        fun onChar(codePoint: CodePoint)
        fun onSpace()
        fun onDelete()
        fun onEnter()
        fun onPreviousKeyboard()
        fun onKeyboardPicker()
    }

    private companion object {
        const val MAX_RECENT_ROWS = 2
    }
}
