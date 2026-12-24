package vadiole.unicode.ui.table

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.Gravity.LEFT
import android.view.Gravity.TOP
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.recyclerview.widget.RecyclerView
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener
import androidx.core.view.ViewCompat.setWindowInsetsAnimationCallback
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnNextLayout
import androidx.core.view.doOnPreDraw
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import vadiole.unicode.BuildConfig
import vadiole.unicode.R
import vadiole.unicode.UnicodeApp.Companion.favoriteRepository
import vadiole.unicode.UnicodeApp.Companion.userConfig
import vadiole.unicode.data.Block
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.CodePointArray
import vadiole.unicode.data.gridRow
import vadiole.unicode.data.SearchResult
import vadiole.unicode.data.binarySearch
import vadiole.unicode.data.config.FavoriteRepository
import vadiole.unicode.data.config.FavoriteToggle
import vadiole.unicode.data.lowerBound
import vadiole.unicode.ui.common.CHAR_LETTER_SPACING
import vadiole.unicode.ui.common.CollectionItemDecoration
import vadiole.unicode.ui.common.CollectionView
import vadiole.unicode.ui.common.Screen
import vadiole.unicode.ui.common.SearchBar
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.DotsLoader
import vadiole.unicode.ui.common.TopBar
import vadiole.unicode.ui.common.animatorsEnabled
import vadiole.unicode.ui.common.announceStatus
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fadeOutLoader
import vadiole.unicode.ui.common.isLandscape
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.frequentTick
import vadiole.unicode.ui.common.frequentTickInterval
import vadiole.unicode.ui.common.ime
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.navigationBars
import vadiole.unicode.ui.common.playHaptic
import vadiole.unicode.ui.common.systemBarsAndCutout
import vadiole.unicode.ui.common.statusBars
import vadiole.unicode.ui.common.toClipboard
import vadiole.unicode.ui.common.wrapContent
import vadiole.unicode.ui.common.hideKeyboard
import vadiole.unicode.ui.keyboard.BlankLabelCache
import vadiole.unicode.ui.table.dock.DockController
import vadiole.unicode.ui.table.dock.DockView
import vadiole.unicode.ui.table.dock.FlyOverlay
import vadiole.unicode.ui.table.search.SearchController
import vadiole.unicode.ui.table.search.SearchHighlighter
import vadiole.unicode.ui.table.search.SearchHeaderCell
import vadiole.unicode.ui.table.search.SearchResultCell
import vadiole.unicode.ui.table.search.SearchResultView
import vadiole.unicode.ui.table.selector.BlockSelectorPopup
import vadiole.unicode.ui.table.selector.BlockSelectorView

class TableScreen(
    context: Context,
    private val tableController: TableController,
    private val searchController: SearchController,
    private val dockController: DockController,
    private val delegate: Delegate,
) : Screen(context) {
    private val ladder = ZoomLadder(resources.configuration.isLandscape)
    private val spanCount: Int
        get() = tableView.spanCount
    private val favoriteColumns: Int
        get() = ladder.defaultColumns
    private var characterScale = userConfig.tableCharacterScale
    private var enlargeSmallChars = userConfig.enlargeSmallChars
    private var topInset = 0
    private var navigationInset = 0
    private var leftInset = 0
    private var rightInset = 0
    private var imeInset = 0
    private val statusBarPaint = Paint().apply {
        style = Paint.Style.FILL
    }
    private val blockSelectorDelegate = object : BlockSelectorView.Delegate {
        override fun onBlockSelected(block: Block) {
            popup?.dismiss()
            zoom.finishNow()
            val start = tableController.getPosition(block)
            val end = tableController.tableChars.storage.lowerBound(block.end + 1)
            val firstFullRow = (start + spanCount - 1) / spanCount
            tableView.scrollToPositionTop(if (firstFullRow * spanCount < end) firstFullRow else start / spanCount)
        }
    }
    private val charCellDelegate = object : CharRow.Delegate {
        override fun onClick(codePoint: CodePoint, source: View, centerX: Float, centerY: Float, glyphSize: Float) {
            when {
                isDockEnabled -> flyToDock(codePoint, source, centerX, centerY, glyphSize)
                userConfig.tapCopies -> copyItem(codePoint)
                else -> delegate.onShowDetails(codePoint)
            }
        }

        override fun onLongClick(codePoint: CodePoint) {
            if (isDockEnabled || userConfig.tapCopies) delegate.onShowDetails(codePoint) else copyText(codePoint.char)
        }

        override fun favoriteState(codePoint: CodePoint, source: View) = when {
            !isFavoritesEnabled -> CharRow.FavoriteState.NONE
            favoriteRepository.contains(codePoint) -> CharRow.FavoriteState.ON
            else -> CharRow.FavoriteState.OFF
        }

        override fun onToggleFavorite(codePoint: CodePoint, source: View) =
            favoriteRepository.toggle(codePoint.char).also { if (it == FavoriteToggle.ADDED) favoriteRepository.taught = true }
    }
    private val rowAccessibility = object : AccessibilityDelegateCompat() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            if (canZoomIn) info.addAction(AccessibilityActionCompat(R.id.action_table_zoom_in, context.getString(R.string.table_zoom_in)))
            if (canZoomOut) info.addAction(AccessibilityActionCompat(R.id.action_table_zoom_out, context.getString(R.string.table_zoom_out)))
        }

        override fun performAccessibilityAction(host: View, action: Int, args: Bundle?) =
            performZoomAction(action) || super.performAccessibilityAction(host, action, args)
    }
    private val tableAdapter: TableAdapter = object : TableAdapter() {
        override fun getItemCount(): Int = (tableController.tableChars.size + spanCount - 1) / spanCount
        override fun getBlock(position: Int) = tableController.getBlock(position)
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CollectionView.Cell {
            val charCell = CharRow(context, ladder.defaultColumns, charCellDelegate, maxColumns = ladder.maxColumns)
            ViewCompat.setAccessibilityDelegate(charCell, rowAccessibility)
            return CollectionView.Cell(charCell)
        }

        override fun onBindViewHolder(holder: CollectionView.Cell, position: Int) {
            val cell = holder.itemView as CharRow
            cell.characterScale = characterScale
            cell.enlargeSmallChars = enlargeSmallChars
            cell.setColumns(spanCount)
            val size = tableController.fillChars(position, spanCount, cell.chars)
            cell.bind(size, tableController, adoptFrom = if (zoom.isRevealPending) zoomOverlay.adoptRowFor(position, spanCount) else null)
        }

        override fun onViewRecycled(holder: CollectionView.Cell) {
            (holder.itemView as CharRow).releaseSprites()
        }
    }
    private val searchResultCellDelegate = object : SearchResultCell.Delegate {
        override fun onClick(codePoint: CodePoint, source: View, centerX: Float, centerY: Float, glyphSize: Float) {
            when {
                isDockEnabled -> flyToDock(codePoint, source, centerX, centerY, glyphSize)
                userConfig.tapCopies -> copyItem(codePoint)
                else -> {
                    hideKeyboard()
                    delegate.onShowDetails(codePoint)
                }
            }
        }

        override fun onLongClick(codePoint: CodePoint) {
            if (isDockEnabled || userConfig.tapCopies) {
                hideKeyboard()
                delegate.onShowDetails(codePoint)
            } else {
                copyText(codePoint.char)
            }
        }
    }
    private val favoritesRowDelegate: CharRow.Delegate = object : CharRow.Delegate {
        override fun onClick(codePoint: CodePoint, source: View, centerX: Float, centerY: Float, glyphSize: Float) =
            searchResultCellDelegate.onClick(codePoint, source, centerX, centerY, glyphSize)

        override fun onLongClick(codePoint: CodePoint) = searchResultCellDelegate.onLongClick(codePoint)

        override fun favoriteState(codePoint: CodePoint, source: View) = CharRow.FavoriteState.ON_QUIET

        override fun onToggleFavorite(codePoint: CodePoint, source: View): FavoriteToggle {
            val row = source as CharRow
            pendingFocusSource = row
            pendingFocusPosition = searchResultView.getChildLayoutPosition(row)
            pendingFocusColumn = maxOf(0, row.indexOf(codePoint))
            return favoriteRepository.toggle(codePoint.char).also { if (it == FavoriteToggle.NONE) clearPendingFocus() }
        }
    }
    private val favoritesListener = FavoriteRepository.Listener { reloadRecentsInPlace() }
    private var isSharpeningFavorites = false
    private val sharpenFavorites = Runnable { sharpenNextFavoritesRow() }
    private val favoritesSharpened = Runnable {
        isSharpeningFavorites = false
        scheduleSharpenFavorites()
    }
    private var boundRecents = false
    private var isShowingRecents = false
    private var pendingRecentsScroll = false
    private var emptySearch = SearchController.EmptySearch.EMPTY
    private var favoritesExpanded = false
    private var favoritesTruncated = false
    private var favoriteRows: Array<CodePointArray> = emptyArray()
    private val favoriteLabels = BlankLabelCache()
    private val showAllFavorites = OnClickListener { expandFavorites() }
    private val editFavorites = OnClickListener {
        hideKeyboard()
        delegate.onShowFavorites()
    }
    private var pendingFocusSource: CharRow? = null
    private var pendingFocusPosition = -1
    private var pendingFocusColumn = 0
    private val favoriteItems: Int
        get() = favoriteRows.size
    private val favoritesItemCount: Int
        get() = if (favoriteItems == 0) 0 else favoriteItems + 1
    private val recentsHeaderCount: Int
        get() = if (emptySearch.recents.isNotEmpty() && (searchAtTop || favoriteItems > 0)) 1 else 0
    private val areRecentsDisplayed: Boolean
        get() = isShowingRecents && emptySearch.recents.isNotEmpty()
    private val onMoreResults: (Int) -> Unit = { updateSearchResults() }
    private val searchAdapter = object : CollectionView.Adapter() {
        override fun getItemViewType(position: Int): Int {
            if (!isShowingRecents) return VIEW_TYPE_RESULT
            val favorites = favoritesItemCount
            return when {
                position == 0 && favorites > 0 -> VIEW_TYPE_HEADER
                position < favorites -> VIEW_TYPE_FAVORITES
                position == favorites && recentsHeaderCount > 0 -> VIEW_TYPE_HEADER
                else -> VIEW_TYPE_RESULT
            }
        }

        override fun getItemCount(): Int {
            if (!isShowingRecents) return searchController.resultCount
            return favoritesItemCount + recentsHeaderCount + emptySearch.recents.size
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CollectionView.Cell {
            val view = when (viewType) {
                VIEW_TYPE_HEADER -> SearchHeaderCell(context)
                VIEW_TYPE_FAVORITES -> CharRow(context, favoriteColumns, favoritesRowDelegate).apply {
                    layoutParams = RecyclerView.LayoutParams(matchParent, wrapContent).apply {
                        leftMargin = 8.dp(context)
                        rightMargin = 8.dp(context)
                    }
                }
                else -> SearchResultCell(context, searchResultCellDelegate)
            }
            return CollectionView.Cell(view)
        }

        override fun onBindViewHolder(holder: CollectionView.Cell, position: Int) {
            when (holder.itemViewType) {
                VIEW_TYPE_HEADER -> {
                    val header = holder.itemView as SearchHeaderCell
                    if (position == 0 && favoriteItems > 0) {
                        header.setText(R.string.favorites_title)
                        if (favoritesTruncated) {
                            header.setAction(R.string.favorites_show_all, R.string.favorites_show_all_description, showAllFavorites)
                        } else {
                            header.setAction(R.string.favorites_edit, R.string.favorites_edit_description, editFavorites)
                        }
                    } else {
                        header.setText(R.string.search_recents)
                        header.clearAction()
                    }
                }
                VIEW_TYPE_FAVORITES -> {
                    val row = holder.itemView as CharRow
                    row.characterScale = characterScale
                    row.enlargeSmallChars = enlargeSmallChars
                    row.bind(favoriteRows[position - 1], favoriteLabels.of(tableController.abbreviations))
                    scheduleSharpenFavorites()
                }
                else -> {
                    val view = holder.itemView as SearchResultCell
                    if (isShowingRecents) {
                        val index = position - favoritesItemCount - recentsHeaderCount
                        view.bind(emptySearch.recents[index], tableController.abbreviations, null)
                    } else {
                        val result = searchController.result(position)
                        view.bind(result, tableController.abbreviations, searchController.queryTokens)
                        bindMatch(view, result, position)
                        searchController.loadMore(position, onMoreResults)
                    }
                }
            }
        }

        override fun onViewRecycled(holder: CollectionView.Cell) {
            if (holder.itemViewType == VIEW_TYPE_FAVORITES) (holder.itemView as CharRow).releaseSprites()
        }
    }
    private val searchDividerSkip = CollectionItemDecoration.DividerSkip { position ->
        isShowingRecents && favoriteItems > 0 && position in 0 until searchAdapter.itemCount &&
            when (searchAdapter.getItemViewType(position)) {
                VIEW_TYPE_HEADER -> true
                VIEW_TYPE_FAVORITES -> position < favoriteRows.size
                else -> false
            }
    }

    private fun scheduleSharpenFavorites() {
        searchResultView.removeCallbacks(sharpenFavorites)
        searchResultView.postOnAnimation(sharpenFavorites)
    }

    private fun sharpenNextFavoritesRow() {
        if (isSharpeningFavorites || resultsLayer.visibility != VISIBLE || windowVisibility != VISIBLE) return
        if (searchResultView.scrollState != RecyclerView.SCROLL_STATE_IDLE) return
        for (index in 0 until searchResultView.childCount) {
            val row = searchResultView.getChildAt(index) as? CharRow ?: continue
            if (!row.hasEmojiSprites || row.spriteTextSize == row.charSize) continue
            if (row.bottom <= 0 || row.top >= searchResultView.height) continue
            isSharpeningFavorites = true
            row.sharpenEmoji(row.charSize, tableView.emojiSharpener, favoritesSharpened)
            return
        }
    }

    private fun releaseFavoritesSprites() {
        searchResultView.removeCallbacks(sharpenFavorites)
        for (index in 0 until searchResultView.childCount) {
            val row = searchResultView.getChildAt(index) as? CharRow ?: continue
            row.releaseSprites()
            row.invalidate()
        }
    }

    private fun restoreFavoritesSprites() {
        for (index in 0 until searchResultView.childCount) {
            (searchResultView.getChildAt(index) as? CharRow)?.restoreSprites()
        }
        scheduleSharpenFavorites()
    }

    private class EmptySearchItems(
        val rows: Array<CodePointArray>,
        val truncated: Boolean,
        val recents: Array<SearchResult>,
        val favorites: Int,
        val recentsHeader: Int,
    ) {
        val count: Int
            get() = favorites + recentsHeader + recents.size

        fun isSame(position: Int, other: EmptySearchItems): Boolean {
            if (position < favorites || position < other.favorites) {
                if (position >= favorites || position >= other.favorites) return false
                if (position == 0) return truncated == other.truncated
                val index = position - 1
                return rows.getOrNull(index)?.storage.contentEquals(other.rows.getOrNull(index)?.storage)
            }
            val offset = position - favorites
            val otherOffset = position - other.favorites
            if (offset < recentsHeader || otherOffset < other.recentsHeader) {
                return offset < recentsHeader && otherOffset < other.recentsHeader
            }
            return recents[offset - recentsHeader].codePoint == other.recents[otherOffset - other.recentsHeader].codePoint
        }
    }

    private fun emptySearchItems() = EmptySearchItems(
        favoriteRows, favoritesTruncated, emptySearch.recents, favoritesItemCount, recentsHeaderCount,
    )

    private fun notifyEmptySearchChanged(old: EmptySearchItems, new: EmptySearchItems) {
        val common = minOf(old.count, new.count)
        var changedStart = -1
        for (position in 0..common) {
            val changed = position < common && !old.isSame(position, new)
            if (changed && changedStart < 0) changedStart = position
            if (!changed && changedStart >= 0) {
                searchAdapter.notifyItemRangeChanged(changedStart, position - changedStart)
                changedStart = -1
            }
        }
        if (new.count > old.count) searchAdapter.notifyItemRangeInserted(old.count, new.count - old.count)
        if (old.count > new.count) searchAdapter.notifyItemRangeRemoved(new.count, old.count - new.count)
    }

    private fun syncEmptySearch() {
        val next = searchController.emptySearch
        if (next === emptySearch) return
        emptySearch = next
        chunkFavorites()
    }

    private fun chunkFavorites() {
        val favorites = emptySearch.favorites
        val total = (favorites.size + favoriteColumns - 1) / favoriteColumns
        favoritesTruncated = !favoritesExpanded && total > COLLAPSED_FAVORITE_ROWS
        favoriteRows = Array(if (favoritesTruncated) COLLAPSED_FAVORITE_ROWS else total) { row -> favorites.gridRow(row, favoriteColumns) }
    }

    private fun expandFavorites() {
        if (!isShowingRecents || !favoritesTruncated) return
        val before = favoriteItems
        favoritesExpanded = true
        chunkFavorites()
        searchAdapter.notifyItemChanged(0)
        searchAdapter.notifyItemRangeInserted(1 + before, favoriteItems - before)
    }

    private fun clearPendingFocus() {
        pendingFocusSource = null
        pendingFocusPosition = -1
    }

    private fun keepPendingFocus() {
        val source = pendingFocusSource
        val position = pendingFocusPosition
        val column = pendingFocusColumn
        clearPendingFocus()
        if (source == null || position < 1 || !isShowingRecents || favoriteRows.isEmpty()) return
        searchResultView.doOnPreDraw {
            val targetPosition = minOf(position, favoriteRows.size)
            val row = searchResultView.findViewHolderForLayoutPosition(targetPosition)?.itemView as? CharRow ?: return@doOnPreDraw
            if (row.cellCount == 0) return@doOnPreDraw
            val targetColumn = if (targetPosition < position) row.cellCount - 1 else minOf(column, row.cellCount - 1)
            if (row !== source) source.clearCellFocus()
            row.focusCell(targetColumn)
        }
    }

    private fun bindMatch(view: SearchResultCell, result: SearchResult, index: Int) {
        if (!searchController.hasMatch(index)) return
        val match = searchController.match(index, matchHighlighter)
        if (match != null) {
            view.bindMatch(match.ifEmpty { null })
            return
        }
        searchController.loadMatch(tasks, index, matchHighlighter) { loaded ->
            if (view.result === result && loaded.isNotEmpty()) view.bindMatch(loaded)
        }
    }

    private val matchHighlighter = SearchHighlighter(context.getColor(R.color.searchMatchHighlight))

    private var popup: BlockSelectorPopup? = null

    private val rootContainer = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        isMotionEventSplittingEnabled = false
    }
    private val contentContainer = FrameLayout(context).apply {
        isMotionEventSplittingEnabled = false
    }
    private val tableLayer = FrameLayout(context).apply {
        isMotionEventSplittingEnabled = false
    }
    private val loader = FrameLayout(context).apply {
        setBackgroundColor(context.getColor(R.color.layer0))
        isClickable = true
        visibility = GONE
        addView(DotsLoader(context), frameParams(wrapContent, wrapContent, gravity = Gravity.CENTER))
    }
    private val tableDim = View(context).apply {
        setBackgroundColor(context.getColor(R.color.dialogDim))
        alpha = 0f
        visibility = GONE
    }
    private val resultsLayer = FrameLayout(context).apply {
        setBackgroundColor(context.getColor(R.color.layer0))
        visibility = INVISIBLE
        alpha = 0f
    }

    private val topBar: TopBar = TopBar(
        context = context,
        title = context.getString(R.string.app_name),
        centerTitle = userConfig.centerTitle,
        onTitleClick = { showBlockSelector() },
        onSettingsClick = { delegate.onSettingsClick() },
        onFavoritesClick = { delegate.onShowFavorites() },
    )
    private val searchDelegate = object : SearchBar.Delegate {
        override fun onExpanded() = showSearch()
        override fun onCollapsed() = hideSearchInternal()
        override fun onTextChanged(query: String) = runSearch(query)
        override fun onAnimationRunning(progress: Float) = applySearchProgress(progress)
    }
    private val topBarHeight = 48.dp(context)
    private val searchBarHeight = SearchBar.barHeight(context)
    private var searchAtTop = userConfig.searchAtTop
    private var isSearchEnabled = userConfig.searchEnabled
    private var isFavoritesEnabled = userConfig.favoritesEnabled
    private var searchBar = SearchBar(context, searchDelegate, atTop = searchAtTop)
    private val dockDelegate: DockView.Delegate = object : DockView.Delegate {
        override fun onBackspace() {
            cancelFlights()
            if (dockController.backspace()) {
                dockView.setText(dockController.text)
                updateDockTip(animate = true)
            }
        }

        override fun onClear() {
            cancelFlights()
            if (dockController.clear()) {
                dockView.setText(dockController.text)
                updateDockTip(animate = true)
            }
        }

        override fun onCopyAll() {
            val text = dockController.text
            if (text.isEmpty()) return
            copyText(text)
            dockController.markCopied()
            updateDockTip(animate = true)
        }

        override fun onRestore(): Boolean {
            if (!dockController.restore()) return false
            dockView.setText(dockController.text, popFrom = 0)
            updateDockTip(animate = true)
            return true
        }

        override fun onTipCollapse(offset: Float) {
            tipCollapseOffset = offset
            applyKeyboardLift(keyboardLiftIme)
        }

        override fun onTipCollapsed() {
            tipCollapseOffset = 0f
            applyKeyboardLift(keyboardLiftIme)
            updateContentInsets()
        }
    }
    private val dockView: DockView = DockView(context, dockDelegate)
    private var isDockEnabled = true
    private var tipCollapseOffset = 0f
    private val flyOverlayDelegate = object : FlyOverlay.Delegate {
        override fun getSlotCenter(slotLeft: Float, slotRight: Float, out: FloatArray) =
            dockView.getSlotCenter(slotLeft, slotRight, out)

        override fun onLanded(end: Int, key: String) {
            dockView.reveal(end)
            val now = SystemClock.uptimeMillis()
            if (now - lastLandingHaptic >= frequentTickInterval) {
                lastLandingHaptic = now
                playHaptic(frequentTick)
            }
        }
    }
    private val flyOverlay = FlyOverlay(context, flyOverlayDelegate, endGlyphSize = DockView.glyphSize(context), fadeOutFrom = 1f)
    val sheetFlyOverlay = FlyOverlay(
        context,
        flyOverlayDelegate,
        endGlyphSize = DockView.glyphSize(context),
        fadeOutFrom = 1f,
        letterSpacing = CHAR_LETTER_SPACING,
    )
    private var lastLandingHaptic = 0L
    private var keyboardLiftIme = 0
    private val bottomContainer = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
    }
    private var fastScrollView: FastScrollView
    private var searchFastScrollView: FastScrollView
    private var isFastScrollEnabled = userConfig.fastScrollEnabled
    private var isTableScrollable = true
    private var areResultsScrollable = false
    private val tableViewDelegate = object : TableView.Delegate {
        override fun onBlockChanged(name: String?) {
            topBar.setTitle(name ?: context.getString(R.string.app_name))
        }

        override fun onScrollProgressChanged(progress: Float) {
            fastScrollView.setScrollProgress(tableController.scrollScale?.toThumb(progress) ?: progress)
        }
    }
    private val tableView: TableView = TableView(context, tableAdapter, ladder.defaultColumns, tableViewDelegate, ladder.maxColumns).apply {
        spanCount = ladder.steps[ladder.index(userConfig.tableZoomStep)]
        isMotionEventSplittingEnabled = false
        addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
            override fun onChildViewAttachedToWindow(view: View) {
                (view as CharRow).characterScale = characterScale
                view.enlargeSmallChars = enlargeSmallChars
            }

            override fun onChildViewDetachedFromWindow(view: View) = Unit
        })
    }
    private val zoomHost = object : TableZoom.Host {
        override val totalChars: Int
            get() = tableController.tableChars.size

        override val characterScale: Float
            get() = this@TableScreen.characterScale

        override val enlargeSmallChars: Boolean
            get() = this@TableScreen.enlargeSmallChars

        override fun canZoom(): Boolean {
            return tableController.tableChars.size > 0 &&
                loader.visibility != VISIBLE &&
                !searchBar.isExpanded() &&
                searchProgress == 0f &&
                tableView.width > 0 &&
                tableView.childCount > 0
        }

        override fun commitColumns(columns: Int, anchorRow: Int, rowTopOffset: Int) {
            if (columns != spanCount) {
                tableView.spanCount = columns
                userConfig.tableZoomStep = ladder.step(ladder.indexOf(columns))
                tableAdapter.notifyDataSetChanged()
            }
            tableView.scrollToPositionTop(anchorRow, rowTopOffset)
        }

        override fun onZoomFinished(announce: Boolean) {
            tableViewDelegate.onBlockChanged(tableView.currentBlock()?.name)
            tableViewDelegate.onScrollProgressChanged(tableView.getScrollProgress())
            updateZoomActions()
            if (announce) tableView.announceStatus(resources.getQuantityString(R.plurals.table_columns, spanCount, spanCount))
        }
    }
    private val zoomOverlay = ZoomOverlay(context, ladder, tableController, tableView, zoomHost)
    private val zoom: TableZoom = TableZoom(tableView, zoomOverlay, ladder, zoomHost)
    private var isZoomEnabled = userConfig.tableZoomEnabled
    private val canZoomIn: Boolean
        get() = isZoomEnabled && zoom.canStepIn
    private val canZoomOut: Boolean
        get() = isZoomEnabled && zoom.canStepOut
    private var zoomStepRow = -1
    private var zoomStepRowOffset = 0
    private var zoomStepColumns = 0
    private var zoomStepAnchor = 0
    private var zoomStepOffset = 0f
    private var searchProgress = 0f
    private val fastScrollDelegate = object : FastScrollView.Delegate {
        override fun onFastScrollStart() = zoom.finishNow()

        override fun onFastScroll(progress: Float, precisionLevel: Int) {
            tableView.scrollToProgress(linearProgress(progress), precisionLevel)
        }

        override fun getBlockName(progress: Float): String? {
            val itemCount = tableAdapter.itemCount
            if (itemCount <= 0) return null
            val position = (itemCount * linearProgress(progress)).toInt().coerceIn(0, itemCount - 1)
            return tableController.getBlock(position * spanCount)?.name
        }

        override fun precisionProgress(anchor: Float, delta: Float) = tableController.scrollScale?.offset(anchor, delta) ?: (anchor + delta)
    }
    private fun linearProgress(progress: Float) = tableController.scrollScale?.toLinear(progress) ?: progress

    private fun loadBlocks() = tableController.loadBlocks(tasks) {
        tableViewDelegate.onBlockChanged(tableView.currentBlock()?.name)
        tableViewDelegate.onScrollProgressChanged(tableView.getScrollProgress())
        isTableScrollable = true
        updateFastScrollers()
        popup = null
    }

    private val searchFastScrollDelegate = object : FastScrollView.Delegate {
        override fun onFastScrollStart() {
            searchResultView.stopScroll()
            hideKeyboard()
        }

        override fun onFastScroll(progress: Float, precisionLevel: Int) {
            searchResultView.scrollToProgress(progress)
        }
    }
    private val searchResultViewDelegate: SearchResultView.Delegate = object : SearchResultView.Delegate {
        override fun onStartScrolling() {
            hideKeyboard()
        }

        override fun onScrollProgressChanged(progress: Float, canScroll: Boolean) {
            searchFastScrollView.setScrollProgress(progress)
            areResultsScrollable = canScroll
            updateFastScrollers()
        }
    }
    private val searchResultView = SearchResultView(context, searchAdapter, searchResultViewDelegate, searchDividerSkip).apply {
        recycledViewPool.setMaxRecycledViews(VIEW_TYPE_FAVORITES, 8)
        addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) scheduleSharpenFavorites()
            }
        })
    }
    private val noResultsView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_BODY)
        typeface = fontRegular
        setTextColor(this@TableScreen.context.getColor(R.color.windowTextSecondary))
        gravity = Gravity.CENTER
        text = context.getString(R.string.search_no_results)
        visibility = GONE
    }
    private val fastScrollGestureRouter = FastScrollGestureRouter(this)
    private var isImeAnimationRunning = false

    init {
        applyZoomEnabled()
        topBar.setFavoritesShown(isFavoritesEnabled)
        fastScrollView = FastScrollView(context, fastScrollDelegate)
        searchFastScrollView = FastScrollView(context, searchFastScrollDelegate)
        updateFastScrollers()
        clipChildren = false
        clipToPadding = true
        isFocusableInTouchMode = true
        statusBarPaint.color = context.getColor(R.color.layer1)
        setWillNotDraw(false)
        setOnApplyWindowInsetsListener(this) { _, insets ->
            val statusBarInset = insets.statusBars.top
            if (paddingTop != statusBarInset) setPadding(0, statusBarInset, 0, 0)
            topInset = statusBarInset
            navigationInset = insets.navigationBars.bottom
            leftInset = insets.systemBarsAndCutout.left
            rightInset = insets.systemBarsAndCutout.right
            topBar.setInsets(leftInset, rightInset)
            imeInset = insets.ime.bottom
            updateContentInsets()
            if (!isImeAnimationRunning) applyKeyboardLift(imeInset)
            insets
        }
        setWindowInsetsAnimationCallback(
            this,
            object : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
                override fun onPrepare(animation: WindowInsetsAnimationCompat) {
                    if (animation.typeMask and WindowInsetsCompat.Type.ime() != 0) {
                        isImeAnimationRunning = true
                    }
                }

                override fun onProgress(
                    insets: WindowInsetsCompat,
                    runningAnimations: MutableList<WindowInsetsAnimationCompat>
                ): WindowInsetsCompat {
                    if (isImeAnimationRunning) applyKeyboardLift(insets.ime.bottom)
                    return insets
                }

                override fun onEnd(animation: WindowInsetsAnimationCompat) {
                    if (animation.typeMask and WindowInsetsCompat.Type.ime() != 0) {
                        isImeAnimationRunning = false
                        applyKeyboardLift(imeInset)
                    }
                }
            }
        )
        addView(rootContainer, frameParams(matchParent, matchParent))
        rootContainer.addView(topBar, linearParams(matchParent, topBarHeight))
        rootContainer.addView(contentContainer, linearParams(matchParent, 0, weight = 1f))
        contentContainer.addView(tableLayer, frameParams(matchParent, matchParent))
        contentContainer.addView(resultsLayer, frameParams(matchParent, matchParent))
        tableLayer.addView(tableView, frameParams(matchParent, matchParent))
        tableLayer.addView(zoomOverlay, frameParams(matchParent, matchParent))
        tableLayer.addView(fastScrollView, frameParams(matchParent, matchParent))
        tableLayer.addView(tableDim, frameParams(matchParent, matchParent))
        tableLayer.addView(loader, frameParams(matchParent, matchParent))
        resultsLayer.addView(searchResultView, frameParams(matchParent, matchParent))
        resultsLayer.addView(noResultsView, frameParams(matchParent, matchParent))
        resultsLayer.addView(searchFastScrollView, frameParams(matchParent, matchParent))
        addView(bottomContainer, frameParams(matchParent, wrapContent, gravity = Gravity.BOTTOM))
        bottomContainer.addView(dockView, linearParams(matchParent, wrapContent))
        attachSearchBar()
        addView(flyOverlay, frameParams(matchParent, matchParent))
        dockView.setText(dockController.text)
        dockView.scrollPosition = userConfig.dockScroll
        updateDockTip(animate = false)
        updateContentInsets()
        if (BuildConfig.DEBUG && (context as? Activity)?.intent?.getBooleanExtra(DEBUG_LOADER, false) == true) {
            loader.visibility = VISIBLE
        } else if (tableController.loadCache()) {
            tableAdapter.notifyDataSetChanged()
            prepareZoom()
            scrollToCodePoint(userConfig.tableScrollCodePoint, userConfig.tableScrollOffset)
            if (tableController.needsRevalidation()) tableController.awaitSearch(tasks) { reloadChars(background = true) }
        } else {
            val scrollCodePoint = userConfig.tableScrollCodePoint
            loader.visibility = VISIBLE
            isTableScrollable = false
            updateFastScrollers()
            val loaderShownAt = SystemClock.uptimeMillis()
            tableController.loadPreview(tasks, scrollCodePoint) {
                tableAdapter.notifyDataSetChanged()
                prepareZoom()
                scrollToCodePoint(scrollCodePoint, userConfig.tableScrollOffset)
                hideLoader(loaderShownAt)
                tableController.loadChars(tasks) { result ->
                    if (result == TableController.LoadResult.ABORTED) return@loadChars
                    zoom.finishNow()
                    tableAdapter.notifyDataSetChanged()
                    loadBlocks()
                }
            }
        }
    }

    private fun updateFastScrollers() {
        fastScrollView.visibility = scrollerVisibility(isTableScrollable)
        searchFastScrollView.visibility = scrollerVisibility(areResultsScrollable)
    }

    private fun scrollerVisibility(isScrollable: Boolean) = when {
        !isFastScrollEnabled -> GONE
        isScrollable -> VISIBLE
        else -> INVISIBLE
    }

    private fun prepareZoom() {
        if (isZoomEnabled) zoomOverlay.scheduleRows()
    }

    private fun applyZoomEnabled() {
        tableView.zoom = if (isZoomEnabled) zoom else null
        updateZoomActions()
    }

    private fun hideLoader(shownAt: Long) = loader.fadeOutLoader(shownAt) { loader.visibility = GONE }

    private fun firstVisibleCodePoint(chars: CodePointArray = tableController.tableChars): Int {
        val row = tableView.firstVisibleRow
        val index = row * spanCount
        return if (row > 0 && index < chars.size) chars[index].value else -1
    }

    private fun scrollToCodePoint(codePoint: Int, offset: Int) {
        if (codePoint <= 0) return
        val position = tableController.tableChars.storage.lowerBound(codePoint)
        tableView.scrollToPositionTop(position / spanCount, offset)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        val scroller = if (searchBar.isExpanded()) searchFastScrollView else fastScrollView
        return fastScrollGestureRouter.onInterceptTouchEvent(event, scroller)
    }

    fun setSearchAtTop(atTop: Boolean) {
        if (searchAtTop == atTop) return
        zoom.finishNow()
        hideSearch()
        (searchBar.parent as ViewGroup).removeView(searchBar)
        searchAtTop = atTop
        searchAdapter.notifyDataSetChanged()
        searchBar = SearchBar(context, searchDelegate, atTop = atTop)
        attachSearchBar()
        applySearchProgress(0f)
        updateSearchInsets()
    }

    fun setFavoritesEnabled(enabled: Boolean) {
        isFavoritesEnabled = enabled
        topBar.setFavoritesShown(enabled)
    }

    fun setFastScrollEnabled(enabled: Boolean) {
        isFastScrollEnabled = enabled
        updateFastScrollers()
    }

    fun setTableZoomEnabled(enabled: Boolean) {
        if (isZoomEnabled == enabled) return
        zoom.finishNow(forceReveal = true)
        isZoomEnabled = enabled
        applyZoomEnabled()
        prepareZoom()
    }

    fun setSearchEnabled(enabled: Boolean) {
        if (isSearchEnabled == enabled) return
        hideSearch()
        isSearchEnabled = enabled
        searchBar.visibility = if (enabled) VISIBLE else GONE
        updateSearchInsets()
    }

    private fun updateSearchInsets() {
        val isAtStart = !tableView.canScrollVertically(-1)
        val isAtEnd = !tableView.canScrollVertically(1)
        updateContentInsets()
        if (tableView.childCount == 0) return
        if (isAtStart) tableView.scrollToPositionTop(0) else if (isAtEnd) tableView.scrollToPositionTop(tableAdapter.itemCount - 1)
    }

    private fun attachSearchBar() {
        searchBar.visibility = if (isSearchEnabled) VISIBLE else GONE
        if (searchAtTop) {
            contentContainer.addView(searchBar, frameParams(matchParent, searchBarHeight, gravity = TOP))
        } else {
            bottomContainer.addView(searchBar, 0, linearParams(matchParent, searchBarHeight))
        }
        contentContainer.updateLayoutParams<LinearLayout.LayoutParams> {
            bottomMargin = if (searchAtTop) -topBarHeight else 0
        }
    }

    fun favoritesTarget(out: IntArray): Boolean = topBar.favoritesCenterInWindow(out)

    fun favoritesRect(out: Rect): Boolean = topBar.favoritesRectInWindow(out)

    fun favoritesIcon(): Drawable = topBar.favoritesIcon()

    fun onFavoriteLanded(center: IntArray): Boolean {
        if (!topBar.favoritesCenterInWindow(center)) return false
        topBar.popFavorites()
        playHaptic(frequentTick)
        return true
    }

    fun favoriteTick() {
        playHaptic(frequentTick)
    }

    fun setDockEnabled(enabled: Boolean) {
        if (isDockEnabled == enabled) return
        zoom.finishNow()
        isDockEnabled = enabled
        cancelFlights()
        dockView.visibility = if (enabled) VISIBLE else GONE
        updateContentInsets()
    }

    fun saveState() {
        zoom.finishNow(forceReveal = true)
        if (tableView.firstVisibleRow >= 0 && tableController.tableChars.isNotEmpty()) {
            userConfig.tableScrollCodePoint = firstVisibleCodePoint()
            userConfig.tableScrollOffset = tableView.firstVisibleRowOffset
        }
        userConfig.dockScroll = dockView.scrollPosition
    }

    private fun copyItem(codePoint: CodePoint) {
        copyText(codePoint.char)
        delegate.onItemAdded(codePoint)
    }

    private fun copyText(text: String) {
        context.toClipboard("Unicode", text)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            val preview = if (text.length > 24) text.take(if (text[23].isHighSurrogate()) 23 else 24) + "…" else text
            Toast.makeText(context, context.getString(R.string.toast_copied_to_clipboard, preview), Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateContentInsets() {
        zoom.finishNow()
        val dockChrome = if (isDockEnabled) dockView.chromeHeight else 0
        val bottomPadding = if (isDockEnabled) 0 else navigationInset
        if (bottomContainer.paddingBottom != bottomPadding) bottomContainer.setPadding(0, 0, 0, bottomPadding)
        val dockHeight = dockChrome + navigationInset
        val searchHeight = if (isSearchEnabled) searchBarHeight else 0
        val chromeBottom = dockHeight + if (searchAtTop) 0 else searchHeight
        val tableBottom = chromeBottom + if (searchAtTop) topBarHeight else 0
        val contentTop = if (searchAtTop) searchHeight else 0
        val keyboardLift = (imeInset - navigationInset).coerceAtLeast(0)
        dockView.setInsets(leftInset, rightInset, navigationInset)
        val searchParams = searchBar.layoutParams as MarginLayoutParams
        if (searchParams.leftMargin != leftInset || searchParams.rightMargin != rightInset) {
            searchBar.updateLayoutParams<MarginLayoutParams> {
                leftMargin = leftInset
                rightMargin = rightInset
            }
        }
        val tablePadding = 8.dp(context)
        tableView.updatePadding(left = tablePadding + leftInset, top = contentTop, right = tablePadding + rightInset, bottom = tableBottom)
        fastScrollView.setPadding(leftInset, contentTop, rightInset, tableBottom)
        val resultsBottom = chromeBottom + keyboardLift
        searchResultView.keyboardInset = keyboardLift
        searchResultView.updatePadding(left = leftInset, top = contentTop, right = rightInset, bottom = resultsBottom)
        val centerInset = maxOf(leftInset, rightInset)
        noResultsView.setPadding(centerInset, contentTop, centerInset, resultsBottom)
        searchFastScrollView.setPadding(leftInset, contentTop, rightInset, resultsBottom)
    }

    private fun applyKeyboardLift(ime: Int) {
        keyboardLiftIme = ime
        bottomContainer.translationY = tipCollapseOffset - (ime - navigationInset).coerceAtLeast(0)
    }

    private fun updateDockTip(animate: Boolean) {
        val tip = if (!dockController.usedCopy && dockController.length > 0) DockView.Tip.Copy else DockView.Tip.Hidden
        val previousHeight = dockView.chromeHeight
        dockView.setTip(tip, animate)
        if (dockView.chromeHeight != previousHeight) updateContentInsets()
    }

    private fun applySearchProgress(p: Float) {
        if (p > 0f) zoom.finishNow()
        searchProgress = p
        applyTopSearchProgress(if (searchAtTop) p else 0f)
        val scaleProgress = if (searchAtTop) 0f else p
        val tableScale = 1f - 0.08f * scaleProgress
        tableLayer.scaleX = tableScale
        tableLayer.scaleY = tableScale
        tableDim.alpha = 0.2f * p
        tableDim.visibility = if (p > 0f) VISIBLE else GONE
        val resultsScale = if (searchAtTop) 1f else 1.08f - 0.08f * p
        resultsLayer.scaleX = resultsScale
        resultsLayer.scaleY = resultsScale
        resultsLayer.alpha = (p / 0.6f).coerceIn(0f, 1f)
        val isSettled = p <= 0f || p >= 1f
        val layerType = if (isSettled) LAYER_TYPE_NONE else LAYER_TYPE_HARDWARE
        if (resultsLayer.layerType != layerType) resultsLayer.setLayerType(layerType, null)
        if (tableLayer.layerType != layerType) tableLayer.setLayerType(layerType, null)
        tableLayer.visibility = if (p >= 1f) INVISIBLE else VISIBLE
        val resultsVisibility = if (p <= 0f) INVISIBLE else VISIBLE
        if (resultsLayer.visibility != resultsVisibility) {
            resultsLayer.visibility = resultsVisibility
            if (resultsVisibility == INVISIBLE) releaseFavoritesSprites()
        }
    }

    private fun applyTopSearchProgress(p: Float) {
        val offset = -topBarHeight * p
        topBar.translationY = offset
        topBar.setContentAlpha(1f - p)
        topBar.visibility = if (p >= 1f) INVISIBLE else VISIBLE
        topBar.importantForAccessibility = if (searchAtTop && searchBar.isExpanded()) {
            IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        } else {
            IMPORTANT_FOR_ACCESSIBILITY_AUTO
        }
        contentContainer.translationY = offset
    }

    private fun updateZoomActions() {
        setZoomAction(R.id.action_table_zoom_in, R.string.table_zoom_in, canZoomIn)
        setZoomAction(R.id.action_table_zoom_out, R.string.table_zoom_out, canZoomOut)
    }

    fun setZoomStep(step: Int) {
        val columns = ladder.steps[ladder.index(step)]
        zoom.finishNow(forceReveal = true)
        userConfig.tableZoomStep = step
        if (columns == spanCount) return
        val row = tableView.firstVisibleRow
        val chars = tableController.tableChars
        if (row < 0 || chars.isEmpty()) {
            zoomHost.commitColumns(columns, 0, 0)
            return
        }
        val rowOffset = tableView.firstVisibleRowOffset
        if (row != zoomStepRow || rowOffset != zoomStepRowOffset || spanCount != zoomStepColumns) {
            zoomStepAnchor = minOf(row * spanCount, chars.size - 1)
            zoomStepOffset = rowOffset.toFloat() * spanCount
        }
        zoomHost.commitColumns(columns, zoomStepAnchor / columns, (zoomStepOffset / columns).toInt())
        rememberZoomStepPlace()
        tableView.doOnNextLayout { rememberZoomStepPlace() }
        zoomHost.onZoomFinished(announce = false)
    }

    private fun rememberZoomStepPlace() {
        zoomStepColumns = spanCount
        zoomStepRow = tableView.firstVisibleRow
        zoomStepRowOffset = tableView.firstVisibleRowOffset
    }

    private fun setZoomAction(id: Int, label: Int, enabled: Boolean) {
        if (enabled) {
            ViewCompat.replaceAccessibilityAction(tableView, AccessibilityActionCompat(id, null), context.getString(label)) { _, _ -> performZoomAction(id) }
        } else {
            ViewCompat.removeAccessibilityAction(tableView, id)
        }
    }

    private fun performZoomAction(action: Int): Boolean {
        val direction = when (action) {
            R.id.action_table_zoom_in -> -1
            R.id.action_table_zoom_out -> 1
            else -> return false
        }
        zoom.stepAtCenter(direction, announce = true)
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        return onZoomKey(event) || super.dispatchKeyEvent(event)
    }

    fun onZoomKey(event: KeyEvent): Boolean {
        if (!isZoomEnabled || !event.isCtrlPressed || searchBar.isExpanded()) return false
        val direction = when (event.keyCode) {
            KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_NUMPAD_ADD -> -1
            KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> 1
            KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> 0
            else -> return false
        }
        if (event.action == KeyEvent.ACTION_DOWN) zoom.stepAtCenter(direction, announce = false)
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        return fastScrollGestureRouter.onTouchEvent(event) || super.onTouchEvent(event)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        favoriteRepository.addListener(favoritesListener)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (resultsLayer.visibility != VISIBLE) return
        if (visibility == VISIBLE) {
            restoreFavoritesSprites()
        } else {
            releaseFavoritesSprites()
            EmojiGlyphs.clearFree()
        }
    }

    override fun onDetachedFromWindow() {
        favoriteRepository.removeListener(favoritesListener)
        searchController.cancel()
        fastScrollGestureRouter.cancel()
        searchResultView.removeCallbacks(sharpenFavorites)
        isSharpeningFavorites = false
        super.onDetachedFromWindow()
    }

    private fun showBlockSelector() {
        val blockList = tableController.blockList
        if (blockList.blocks.isEmpty()) return

        val popup = popup ?: run {
            val blockSelectorView = BlockSelectorView(context, blockList, blockSelectorDelegate)
            BlockSelectorPopup(blockSelectorView, wrapContent, wrapContent).also {
                it.setOnDismissListener { setMainScrollerHidden(false) }
                this.popup = it
            }
        }

        zoom.finishNow()
        setMainScrollerHidden(true)
        if (popup.isShowing) {
            popup.reopen()
            return
        }
        tableView.stopScroll()
        popup.view.showCurrent(popup.view.blocks.indexOf(tableView.currentBlock()))
        val popupWidth = popup.view.calculateWidth()
        val xOffset = if (topBar.centerTitle) {
            (topBar.width - popupWidth) / 2
        } else {
            minOf(topBar.titleStart - 8.dp(context), topBar.width - rightInset - popupWidth)
        }
        val yOffset = (-8).dp(context)
        popup.setAnchorX(if (topBar.centerTitle) Float.NaN else 0f)
        popup.showAsDropDown(topBar, xOffset, yOffset, LEFT or TOP)
    }

    private fun setMainScrollerHidden(hidden: Boolean) {
        val alpha = if (hidden) 0f else 1f
        fastScrollView.animate().cancel()
        searchFastScrollView.animate().cancel()
        if (animatorsEnabled) {
            fastScrollView.animate().alpha(alpha).setDuration(150).start()
            searchFastScrollView.animate().alpha(alpha).setDuration(150).start()
        } else {
            fastScrollView.alpha = alpha
            searchFastScrollView.alpha = alpha
        }
    }

    fun addToDock(codePoint: CodePoint) {
        val start = dockController.length
        dockController.add(codePoint)
        dockView.setText(dockController.text, popFrom = start)
        updateDockTip(animate = true)
        playHaptic(frequentTick)
        delegate.onItemAdded(codePoint)
    }

    fun flyToDockFromSheet(codePoint: CodePoint, source: View, centerX: Float, centerY: Float, glyphSize: Float) =
        flyToDock(codePoint, source, centerX, centerY, glyphSize, sheetFlyOverlay)

    fun dismissSheetFlight() {
        if (sheetFlyOverlay.dismiss { true }) dockView.reveal(dockController.length)
    }

    private fun cancelFlights() {
        flyOverlay.cancelAll()
        sheetFlyOverlay.cancelAll()
    }

    private fun flyToDock(
        codePoint: CodePoint,
        source: View,
        centerX: Float,
        centerY: Float,
        glyphSize: Float,
        overlay: FlyOverlay = flyOverlay,
    ) {
        if (!animatorsEnabled) {
            addToDock(codePoint)
            return
        }
        val start = dockController.length
        val slotLeft = dockView.textWidth
        dockController.add(codePoint)
        dockView.setText(dockController.text, hiddenFrom = start)
        val slotRight = dockView.textWidth
        val abbreviation = tableController.abbreviations[codePoint]
        overlay.launch(
            label = abbreviation ?: codePoint.char,
            isAbbreviation = abbreviation != null,
            source = source,
            centerX = centerX,
            centerY = centerY,
            glyphSize = glyphSize,
            slotLeft = slotLeft,
            slotRight = slotRight,
            end = dockController.length,
            key = codePoint.char,
        )
        updateDockTip(animate = true)
        if (overlay === flyOverlay) playHaptic(frequentTick)
        delegate.onItemAdded(codePoint)
    }

    fun reloadChars(background: Boolean = false) {
        val chars = tableController.tableChars
        tableController.loadChars(tasks, background) { result ->
            if (result != TableController.LoadResult.CHANGED) return@loadChars
            zoom.finishNow()
            val topCodePoint = firstVisibleCodePoint(chars)
            val topOffset = tableView.firstVisibleRowOffset
            tableAdapter.notifyDataSetChanged()
            scrollToCodePoint(topCodePoint, topOffset)
            loadBlocks()
        }
    }

    fun isSearchVisible(): Boolean = searchBar.isExpanded()

    fun startSearchBack() = searchBar.startScrub()

    fun progressSearchBack(progress: Float) = searchBar.scrub(1f - 0.15f * progress)

    fun cancelSearchBack() = searchBar.cancelScrub()

    fun hideSearch(): Boolean {
        if (!searchBar.isExpanded()) return false
        searchBar.collapse()
        return true
    }

    private fun updateSearchResults() {
        val inPlace = boundRecents && isShowingRecents
        val old = if (inPlace) emptySearchItems() else null
        syncEmptySearch()
        topBar.setSearchRecents(!searchAtTop && areRecentsDisplayed && favoriteItems == 0)
        if (old != null) notifyEmptySearchChanged(old, emptySearchItems()) else searchAdapter.notifyDataSetChanged()
        boundRecents = isShowingRecents
        noResultsView.visibility = if (!isShowingRecents && searchController.resultCount == 0) VISIBLE else GONE
        if (pendingFocusSource != null) keepPendingFocus()
    }

    private fun showSearch() {
        noResultsView.visibility = GONE
        isShowingRecents = true
        pendingRecentsScroll = false
        topBar.setSearchShown(!searchAtTop)
        favoritesExpanded = false
        boundRecents = false
        searchController.reset()
        updateSearchResults()
        searchResultView.scrollToPosition(0)
        delegate.onSearchShown()
        searchController.loadRecents(tasks) { updateSearchResults() }
    }

    private fun hideSearchInternal() {
        clearPendingFocus()
        favoritesExpanded = false
        topBar.setSearchShown(false)
        searchController.cancel()
        searchResultView.stopScroll()
        delegate.onSearchHidden()
    }

    fun setCharacterScale(value: Float) {
        zoom.finishNow()
        characterScale = value
        forEachRow { it.characterScale = value }
        tableView.onCharacterScaleChanged()
    }

    fun setCharacterScaleAdjusting(adjusting: Boolean) {
        tableView.setScaleAdjusting(adjusting)
    }

    fun setEnlargeSmallChars(enabled: Boolean) {
        zoom.finishNow()
        enlargeSmallChars = enabled
        forEachRow { it.enlargeSmallChars = enabled }
    }

    private inline fun forEachRow(action: (CharRow) -> Unit) {
        for (index in 0 until tableView.childCount) {
            action(tableView.getChildAt(index) as CharRow)
        }
    }

    fun refreshRecents() = reloadRecentsInPlace()

    private fun reloadRecentsInPlace() {
        if (!searchBar.isExpanded() || !isShowingRecents && !pendingRecentsScroll || searchBar.query.isNotEmpty()) return
        searchController.loadRecents(tasks) { showRecents() }
    }

    private fun showRecents() {
        isShowingRecents = true
        if (pendingRecentsScroll) {
            pendingRecentsScroll = false
            searchResultView.scrollToPosition(0)
        }
        updateSearchResults()
    }

    private fun runSearch(query: String) {
        if (!searchBar.isExpanded()) return
        if (query.isEmpty()) {
            searchController.cancel()
            searchResultView.stopScroll()
            pendingRecentsScroll = true
            searchController.loadRecents(tasks) { showRecents() }
        } else {
            pendingRecentsScroll = false
            clearPendingFocus()
            searchController.search(query) {
                isShowingRecents = false
                searchResultView.stopScroll()
                searchResultView.scrollToPosition(0)
                updateSearchResults()
            }
        }
    }

    fun scrollToChar(codePoint: CodePoint) {
        zoom.finishNow()
        val position = tableController.tableChars.binarySearch(codePoint)
        if (position < 0) return
        tableView.scrollToPositionInCenter(position / spanCount, position % spanCount)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, measuredWidth.toFloat(), topInset.toFloat(), statusBarPaint)
    }

    private companion object {
        const val VIEW_TYPE_RESULT = 0
        const val VIEW_TYPE_HEADER = 1
        const val VIEW_TYPE_FAVORITES = 2
        const val COLLAPSED_FAVORITE_ROWS = 3
        const val DEBUG_LOADER = "debug.loader"
    }

    interface Delegate {
        fun onShowDetails(codePoint: CodePoint)

        fun onItemAdded(codePoint: CodePoint)

        fun onSearchShown()

        fun onSearchHidden()

        fun onSettingsClick()

        fun onShowFavorites()
    }
}
