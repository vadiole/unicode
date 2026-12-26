package vadiole.unicode.ui.table

import android.annotation.SuppressLint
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
import java.util.Locale
import vadiole.unicode.BuildConfig
import vadiole.unicode.R
import vadiole.unicode.UnicodeApp.Companion.favoriteRepository
import vadiole.unicode.UnicodeApp.Companion.userConfig
import vadiole.unicode.data.Block
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.CodePointArray
import vadiole.unicode.data.SearchResult
import vadiole.unicode.data.binarySearch
import vadiole.unicode.data.config.FavoriteRepository
import vadiole.unicode.data.config.FavoriteToggle
import vadiole.unicode.data.font.CharFaces
import vadiole.unicode.ui.common.CHAR_LETTER_SPACING
import vadiole.unicode.ui.common.CollectionView
import vadiole.unicode.ui.common.Screen
import vadiole.unicode.ui.common.SearchBar
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.DotsLoader
import vadiole.unicode.ui.common.TitleRoll
import vadiole.unicode.ui.common.TopBar
import vadiole.unicode.ui.common.animatorsEnabled
import vadiole.unicode.ui.common.announceStatus
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fadeOutLoader
import vadiole.unicode.ui.common.isLandscape
import vadiole.unicode.ui.common.isRtl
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
import vadiole.unicode.ui.common.wrapBidi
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
import vadiole.unicode.ui.table.selector.LeadingBlock
import vadiole.unicode.ui.table.selector.withLeading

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
    private var characterScale = userConfig.tableCharacterScale
    private var enlargeSmallChars = userConfig.enlargeSmallChars
    private var topInset = 0
    private var navigationInset = 0
    private var leftInset = 0
    private var rightInset = 0
    private var imeInset = 0
    private var windowIme = 0
    private var isImeForPicker = false
    private val statusBarPaint = Paint().apply {
        style = Paint.Style.FILL
    }
    private val blockSelectorDelegate = object : BlockSelectorView.Delegate {
        override fun onBlockSelected(block: Block) {
            popup?.dismiss()
            zoom.finishNow()
            if (block.id == LeadingBlock.FAVORITES_ID) glideTo(0, null, block.name) else glideTo(grid.rowOf(tableController.getPosition(block), spanCount), block, block.name)
        }
    }
    private var glideBlock: Block? = null
    private val glideListener = object : TableView.GlideListener {
        override fun onGlide(progress: Float) = topBar.setTitleSlide(progress)

        override fun onGlideEnd(landed: Boolean) {
            val block = glideBlock
            glideBlock = null
            topBar.endTitleSlide()
            if (landed) pin(block)
            refreshPosition()
        }
    }
    private val charCellDelegate = object : CharRow.Delegate {
        override fun onClick(codePoint: CodePoint, source: View, centerX: Float, centerY: Float, glyphSize: Float) {
            val sequence = grid.textOf(codePoint.value)
            when {
                isDockEnabled -> flyToDock(codePoint, source, centerX, centerY, glyphSize)
                sequence != null -> copyText(sequence)
                userConfig.tapCopies -> copyItem(codePoint)
                else -> delegate.onShowDetails(codePoint)
            }
        }

        override fun onLongClick(codePoint: CodePoint) {
            val sequence = grid.textOf(codePoint.value)
            if (sequence == null && (isDockEnabled || userConfig.tapCopies)) {
                delegate.onShowDetails(codePoint, held = true)
            } else {
                copyText(sequence ?: codePoint.char)
            }
        }

        override fun favoriteState(codePoint: CodePoint, source: View) = when {
            !isFavoritesEnabled -> CharRow.FavoriteState.NONE
            isInFavorites(source) -> CharRow.FavoriteState.ON_QUIET
            favoriteRepository.contains(codePoint) -> CharRow.FavoriteState.ON
            else -> CharRow.FavoriteState.OFF
        }

        override fun onToggleFavorite(codePoint: CodePoint, source: View): FavoriteToggle {
            val index = if (isInFavorites(source)) grid.section.cells.indexOf(codePoint.value) else -1
            val result = favoriteRepository.toggle(grid.textOf(codePoint.value) ?: codePoint.char)
            if (result == FavoriteToggle.ADDED) favoriteRepository.taught = true
            if (index >= 0 && result == FavoriteToggle.REMOVED) focusFavorite(index, source as CharRow)
            return result
        }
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
    private val grid = TableGrid(tableController, context.getString(R.string.favorites_title))
    private val favoritesListener = FavoriteRepository.Listener { refreshFavorites() }
    private var isFavoritesInTable = userConfig.favoritesInTable
    private var pinnedBlock: Block? = null
    private var pinnedRow = NO_ROW
    private var pinnedColumns = 0
    private val blockDividers = BlockDividers(context).apply { isEnabled = userConfig.blockDividersEnabled }
    private val tableAdapter: TableAdapter = object : TableAdapter() {
        override fun getItemCount(): Int = grid.rowCount(spanCount)
        override fun getBlock(position: Int) = currentBlock(position / spanCount)
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CollectionView.Cell {
            val charCell = CharRow(context, ladder.defaultColumns, charCellDelegate, maxColumns = ladder.maxColumns, dividers = blockDividers)
            ViewCompat.setAccessibilityDelegate(charCell, rowAccessibility)
            return CollectionView.Cell(charCell)
        }

        override fun onBindViewHolder(holder: CollectionView.Cell, position: Int) {
            val cell = holder.itemView as CharRow
            cell.characterScale = characterScale
            cell.enlargeSmallChars = enlargeSmallChars
            cell.setColumns(spanCount)
            val size = grid.fillChars(position, spanCount, cell.chars)
            cell.bind(size, grid, adoptFrom = if (zoom.isRevealPending) zoomOverlay.adoptRowFor(position, spanCount) else null)
            cell.bindDividers(grid, position)
        }

        override fun onBindViewHolder(holder: CollectionView.Cell, position: Int, payloads: List<Any>) {
            if (payloads.isEmpty()) onBindViewHolder(holder, position) else (holder.itemView as CharRow).bindDividers(grid, position)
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
                delegate.onShowDetails(codePoint, held = true)
            } else {
                copyText(codePoint.char)
            }
        }
    }
    private var boundRecents = false
    private var isShowingRecents = false
    private var pendingRecentsScroll = false
    private var recents: Array<SearchResult> = emptyArray()
    private val recentsHeaderCount: Int
        get() = if (searchAtTop && recents.isNotEmpty()) 1 else 0
    private val onMoreResults: (Int) -> Unit = { updateSearchResults() }
    private val searchAdapter = object : CollectionView.Adapter() {
        override fun getItemViewType(position: Int): Int {
            return if (isShowingRecents && position < recentsHeaderCount) VIEW_TYPE_HEADER else VIEW_TYPE_RESULT
        }

        override fun getItemCount(): Int {
            return if (isShowingRecents) recentsHeaderCount + recents.size else searchController.resultCount
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CollectionView.Cell {
            val view = if (viewType == VIEW_TYPE_HEADER) SearchHeaderCell(context) else SearchResultCell(context, searchResultCellDelegate)
            return CollectionView.Cell(view)
        }

        override fun onBindViewHolder(holder: CollectionView.Cell, position: Int) {
            if (holder.itemViewType == VIEW_TYPE_HEADER) {
                (holder.itemView as SearchHeaderCell).setText(R.string.search_recents)
                return
            }
            val view = holder.itemView as SearchResultCell
            if (isShowingRecents) {
                val result = recents[position - recentsHeaderCount]
                view.bind(result, tableController.abbreviations, null, tableController.faceFor(result.codePoint.char))
            } else {
                val result = searchController.result(position)
                view.bind(result, tableController.abbreviations, searchController.queryTokens, tableController.faceFor(result.codePoint.char))
                bindMatch(view, result, position)
                searchController.loadMore(position, onMoreResults)
            }
        }
    }

    private fun notifyRecentsChanged(old: Array<SearchResult>, new: Array<SearchResult>) {
        val header = if (searchAtTop) 1 else 0
        val common = minOf(old.size, new.size)
        var changedStart = -1
        for (index in 0..common) {
            val changed = index < common && old[index].codePoint != new[index].codePoint
            if (changed && changedStart < 0) changedStart = index
            if (!changed && changedStart >= 0) {
                searchAdapter.notifyItemRangeChanged(header + changedStart, index - changedStart)
                changedStart = -1
            }
        }
        val oldCount = if (old.isEmpty()) 0 else header + old.size
        val newCount = if (new.isEmpty()) 0 else header + new.size
        if (newCount > oldCount) searchAdapter.notifyItemRangeInserted(oldCount, newCount - oldCount)
        if (oldCount > newCount) searchAdapter.notifyItemRangeRemoved(newCount, oldCount - newCount)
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
    private var popupFavorites = FavoritesSection.EMPTY
    private val blankLabels = BlankLabelCache()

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
    private var rollBlocks: Array<Block> = emptyArray()
    private var rollLead = 0
    private val titleRollDelegate = object : TitleRoll.Delegate {
        override fun canRoll(byTouch: Boolean): Boolean =
            tableController.blocks.isNotEmpty() && !searchBar.isExpanded() && popup?.isShowing != true

        override fun sectionCount(): Int = lead() + tableController.blocks.size

        override fun startIndex(): Int {
            val block = tableView.currentBlock() ?: return 0
            if (block.id == LeadingBlock.FAVORITES_ID) return 0
            return rollLead + maxOf(0, rollBlocks.indexOfFirst { it.id == block.id })
        }

        override fun nameAt(index: Int): String = if (index < rollLead) grid.favoritesBlock.name else rollBlocks[index - rollLead].name

        override fun onRollStart(): Int {
            zoom.finishNow()
            tableView.finishGlide()
            tableView.stopScroll()
            rollBlocks = tableController.blocks
            rollLead = lead()
            return rollLead + rollBlocks.size
        }

        override fun onRollCommit(index: Int) {
            if (index < rollLead) {
                jumpTo(0, null)
                tableViewDelegate.onBlockChanged(grid.favoritesBlock.name)
                return
            }
            val block = rollBlocks.getOrNull(index - rollLead) ?: return
            jumpTo(grid.rowOf(tableController.getPosition(block), spanCount), block)
            tableViewDelegate.onBlockChanged(block.name)
        }

        override fun onRollLand(index: Int) = Unit

        private fun lead() = if (grid.section.isEmpty) 0 else 1
    }
    private val searchDelegate = object : SearchBar.Delegate {
        override fun onExpanded() {
            if (isImeForPicker) {
                isImeForPicker = false
                imeInset = windowIme
                updateContentInsets()
                if (!isImeAnimationRunning) applyKeyboardLift(imeInset)
            }
            showSearch()
        }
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
            if (isGliding()) return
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
        override val grid: TableGrid
            get() = this@TableScreen.grid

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
            refreshPosition()
            updateZoomActions()
            if (announce) tableView.announceStatus(resources.getQuantityString(R.plurals.table_columns, spanCount).format(Locale.ROOT, spanCount))
        }
    }
    private val zoomOverlay = ZoomOverlay(context, ladder, tableView, zoomHost, blockDividers)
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
    private var fontPlace = FavoritesSection.TOP
    private var fontPlaceOffset = 0
    private var fontPlaceRow = -1
    private var fontPlaceRowOffset = 0
    private var fontPlaceColumns = 0
    private var searchProgress = 0f
    private val fastScrollDelegate = object : FastScrollView.Delegate {
        override fun onFastScrollStart() {
            zoom.finishNow()
            tableView.finishGlide()
            pinnedBlock = null
        }

        override fun onFastScroll(progress: Float, precisionLevel: Int) {
            tableView.scrollToProgress(linearProgress(progress), precisionLevel)
        }

        override fun getBlockName(progress: Float): String? {
            val itemCount = tableAdapter.itemCount
            if (itemCount <= 0) return null
            val row = (itemCount * linearProgress(progress)).toInt().coerceIn(0, itemCount - 1)
            return grid.blockAt(row, spanCount)?.name
        }

        override fun precisionProgress(anchor: Float, delta: Float) = tableController.scrollScale?.offset(anchor, delta) ?: (anchor + delta)
    }
    private fun linearProgress(progress: Float) = tableController.scrollScale?.toLinear(progress) ?: progress

    private fun loadBlocks() = tableController.loadBlocks(tasks) {
        pinnedBlock = null
        refreshPosition()
        isTableScrollable = true
        updateFastScrollers()
        popup?.dismiss()
        popup = null
        refreshDividers()
    }

    private fun refreshDividers() {
        tableAdapter.notifyItemRangeChanged(0, tableAdapter.itemCount, blockDividers)
        zoomOverlay.refreshDividers()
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
    private val searchResultView = SearchResultView(context, searchAdapter, searchResultViewDelegate)
    private val noResultsView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_BODY)
        typeface = fontRegular
        setTextColor(this@TableScreen.context.getColor(R.color.windowTextSecondary))
        gravity = Gravity.CENTER
        visibility = GONE
    }
    private val fastScrollGestureRouter = FastScrollGestureRouter(this)
    private var isImeAnimationRunning = false

    init {
        applyZoomEnabled()
        topBar.setFavoritesShown(isFavoritesEnabled)
        topBar.setBlockPickerEnabled(userConfig.blockPickerEnabled)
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
            windowIme = insets.ime.bottom
            if (windowIme > 0 && popup?.isOpen == true) isImeForPicker = true
            if (windowIme == 0 && !isImeAnimationRunning) isImeForPicker = false
            imeInset = if (isImeForPicker) 0 else windowIme
            if (windowIme == 0 || !isImeAnimationRunning) fitPickerToKeyboard()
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
                    if (isImeAnimationRunning) applyKeyboardLift(if (isImeForPicker) 0 else insets.ime.bottom)
                    return insets
                }

                override fun onEnd(animation: WindowInsetsAnimationCompat) {
                    if (animation.typeMask and WindowInsetsCompat.Type.ime() != 0) {
                        isImeAnimationRunning = false
                        if (windowIme == 0) isImeForPicker = false
                        fitPickerToKeyboard()
                        applyKeyboardLift(imeInset)
                    }
                }
            }
        )
        addView(rootContainer, frameParams(matchParent, matchParent))
        topBar.rollDelegate = titleRollDelegate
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
        } else if (loadCache()) {
            resetRows()
            prepareZoom()
            restorePlace(userConfig.tableScrollCodePoint, userConfig.tableScrollOffset)
            if (tableController.needsRevalidation()) tableController.awaitSearch(tasks) { reloadChars(background = true) }
        } else {
            val scrollCodePoint = userConfig.tableScrollCodePoint
            loader.visibility = VISIBLE
            isTableScrollable = false
            updateFastScrollers()
            val loaderShownAt = SystemClock.uptimeMillis()
            tableController.loadPreview(tasks, scrollCodePoint) {
                updateDockFaces()
                resetRows()
                prepareZoom()
                restorePlace(scrollCodePoint, userConfig.tableScrollOffset)
                hideLoader(loaderShownAt)
                tableController.loadChars(tasks) { result ->
                    if (result == TableController.LoadResult.ABORTED) return@loadChars
                    zoom.finishNow()
                    resetRows()
                    loadBlocks()
                }
            }
        }
    }

    private fun loadCache(): Boolean {
        val isLoaded = tableController.loadCache()
        updateDockFaces()
        return isLoaded
    }

    private fun updateDockFaces() = dockView.setFaces(if (tableController.faces == null) null else tableController::faceFor)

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

    private fun currentPlace(chars: CodePointArray = tableController.tableChars) =
        grid.section.savedPlace(tableView.firstVisibleRow, spanCount, chars.storage)

    private fun restorePlace(place: Int, offset: Int) {
        if (place == FavoritesSection.TOP) return
        val row = grid.section.rowOfSavedPlace(place, spanCount, tableController.tableChars.storage)
        tableView.scrollToPositionTop(row, if (row == 0) 0 else offset)
    }

    private fun composeSection(): FavoritesSection {
        if (!isFavoritesEnabled || !isFavoritesInTable) return FavoritesSection.EMPTY
        return grid.composeSection(favoriteRepository.entries(), userConfig.showUnsupportedChars)
    }

    private fun resetRows() {
        grid.section = composeSection()
        tableAdapter.notifyDataSetChanged()
    }

    private fun refreshFavorites(staysAtTop: Boolean = false) {
        val old = grid.section
        val new = composeSection()
        if (new.cells.contentEquals(old.cells)) return
        zoom.finishNow()
        val columns = spanCount
        val place = TablePlace(tableView.firstVisibleRow, tableView.firstVisibleRowOffset)
        val oldLead = old.lead(columns)
        val newLead = new.lead(columns)
        grid.section = new
        zoomStepColumns = 0
        if (newLead > oldLead) tableAdapter.notifyItemRangeInserted(oldLead, newLead - oldLead)
        if (newLead < oldLead) tableAdapter.notifyItemRangeRemoved(newLead, oldLead - newLead)
        for (row in 0 until minOf(oldLead, newLead)) {
            if (!new.hasSameRow(old, row, columns)) tableAdapter.notifyItemChanged(row)
        }
        if (newLead == oldLead) return
        tableAdapter.notifyItemRangeChanged(0, newLead + 1, blockDividers)
        if (place.row >= 0) {
            val visibleHeight = tableView.height - tableView.paddingTop - tableView.paddingBottom
            val kept = FavoritesSection.keepPlace(place, oldLead, newLead, tableView.rowWidth / columns, visibleHeight, staysAtTop)
            tableView.scrollToPositionTop(kept.row, kept.offset)
        }
        tableView.doOnNextLayout { refreshPosition() }
    }

    private fun refreshPosition() {
        tableViewDelegate.onBlockChanged(tableView.currentBlock()?.name)
        tableViewDelegate.onScrollProgressChanged(tableView.getScrollProgress())
    }

    private fun isInFavorites(row: View) = tableView.getChildAdapterPosition(row) in 0 until grid.lead(spanCount)

    private fun focusFavorite(index: Int, source: CharRow) {
        tableView.doOnPreDraw {
            val section = grid.section
            val cell = if (section.isEmpty) 0 else minOf(index, section.cells.size - 1)
            val row = if (section.isEmpty) tableView.firstVisibleRow else cell / spanCount
            val target = tableView.rowAt(row) ?: return@doOnPreDraw
            source.clearCellFocus()
            target.focusCell(cell % spanCount)
        }
    }

    private fun currentBlock(row: Int): Block? {
        val pinned = pinnedBlock ?: return grid.blockAt(row, spanCount)
        if (pinnedColumns == spanCount && (pinnedRow == NO_ROW || row - grid.lead(spanCount) == pinnedRow)) return pinned
        pinnedBlock = null
        return grid.blockAt(row, spanCount)
    }

    private fun jumpTo(row: Int, block: Block?) {
        pinnedBlock = block
        pinnedRow = NO_ROW
        pinnedColumns = spanCount
        tableView.scrollToPositionTop(row)
        tableView.doOnNextLayout {
            if (pinnedBlock === block) pinnedRow = tableView.firstVisibleRow - grid.lead(spanCount)
            refreshPosition()
        }
    }

    private fun isGliding() = tableView.isGliding

    private fun glideTo(row: Int, block: Block?, name: String) {
        pinnedBlock = null
        val direction = tableView.glideTo(row, glideListener)
        if (direction == 0) {
            jumpTo(row, block)
            tableViewDelegate.onBlockChanged(name)
            return
        }
        glideBlock = block
        topBar.slideTitle(name, direction)
    }

    private fun pin(block: Block?) {
        pinnedBlock = block
        pinnedColumns = spanCount
        pinnedRow = tableView.firstVisibleRow - grid.lead(spanCount)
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
        refreshFavorites(staysAtTop = true)
    }

    fun setFavoritesInTable(enabled: Boolean) {
        isFavoritesInTable = enabled
        refreshFavorites(staysAtTop = true)
    }

    fun setBlockPickerEnabled(enabled: Boolean) {
        topBar.setBlockPickerEnabled(enabled)
        if (enabled) return
        popup?.dismiss()
        popup = null
    }

    fun setBlockDividersEnabled(enabled: Boolean) {
        zoom.finishNow()
        blockDividers.isEnabled = enabled
        refreshDividers()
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
        tableView.finishGlide()
        if (tableView.firstVisibleRow >= 0 && tableController.tableChars.isNotEmpty()) {
            userConfig.tableScrollCodePoint = currentPlace()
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
            Toast.makeText(context, context.getString(R.string.toast_copied_to_clipboard, context.wrapBidi(preview)), Toast.LENGTH_SHORT).show()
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
        liftMessage()
    }

    private fun applyKeyboardLift(ime: Int) {
        keyboardLiftIme = ime
        bottomContainer.translationY = tipCollapseOffset - (ime - navigationInset).coerceAtLeast(0)
        liftMessage()
    }

    private fun liftMessage() {
        val target = (imeInset - navigationInset).coerceAtLeast(0)
        val current = (keyboardLiftIme - navigationInset).coerceAtLeast(0)
        noResultsView.translationY = (target - current) / 2f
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
        resultsLayer.visibility = if (p <= 0f) INVISIBLE else VISIBLE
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
        if (row < 0 || tableController.tableChars.isEmpty()) {
            zoomHost.commitColumns(columns, 0, 0)
            return
        }
        val rowOffset = tableView.firstVisibleRowOffset
        if (row != zoomStepRow || rowOffset != zoomStepRowOffset || spanCount != zoomStepColumns) {
            zoomStepAnchor = grid.anchorAt(row, 0, spanCount)
            zoomStepOffset = rowOffset.toFloat() * spanCount
        }
        zoomHost.commitColumns(columns, grid.rowOf(zoomStepAnchor, columns), (zoomStepOffset / columns).toInt())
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
        tableView.finishGlide()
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
        if (event.action == KeyEvent.ACTION_DOWN) {
            tableView.finishGlide()
            zoom.stepAtCenter(direction, announce = false)
        }
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        return fastScrollGestureRouter.onTouchEvent(event) || super.onTouchEvent(event)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        favoriteRepository.addListener(favoritesListener)
        refreshFavorites()
    }

    override fun onDetachedFromWindow() {
        favoriteRepository.removeListener(favoritesListener)
        searchController.cancel()
        fastScrollGestureRouter.cancel()
        super.onDetachedFromWindow()
    }

    private fun leadingBlocks(section: FavoritesSection): List<LeadingBlock> {
        if (section.isEmpty) return emptyList()
        return listOf(LeadingBlock.of(LeadingBlock.FAVORITES_ID, grid.favoritesBlock.name, section.cells, blankLabels.of(tableController.abbreviations)) {
            grid.textOf(it) == null
        })
    }

    @SuppressLint("RtlHardcoded")
    private fun showBlockSelector() {
        val blockList = tableController.blockList
        if (blockList.blocks.isEmpty()) return

        val favorites = grid.section
        val hasSearch = userConfig.blockSearchEnabled
        if ((popupFavorites !== favorites || popup?.hasSearch != hasSearch) && popup?.isShowing != true) popup = null
        val popup = popup ?: run {
            val blockSelectorView = BlockSelectorView(context, blockList.withLeading(leadingBlocks(favorites)), blockSelectorDelegate, tableController.faces)
            BlockSelectorPopup(blockSelectorView, hasSearch, wrapContent, wrapContent).also {
                it.setOnDismissListener { setMainScrollerHidden(false) }
                this.popup = it
                popupFavorites = favorites
            }
        }

        zoom.finishNow()
        setMainScrollerHidden(true)
        if (popup.isShowing) {
            popup.reopen()
            return
        }
        tableView.stopScroll()
        val currentId = tableView.currentBlock()?.id
        popup.resetSearch()
        popup.view.showCurrent(popup.view.blocks.indexOfFirst { it.id == currentId })
        val popupWidth = popup.view.calculateWidth()
        val isRtl = isRtl
        val start = if (topBar.centerTitle) {
            (topBar.width - popupWidth) / 2
        } else {
            minOf(topBar.titleStart - 8.dp(context), topBar.width - (if (isRtl) leftInset else rightInset) - popupWidth)
        }
        val xOffset = if (isRtl) topBar.width - start - popup.windowWidth else start
        val yOffset = (-8).dp(context)
        popup.setAnchorX(if (topBar.centerTitle) Float.NaN else 0f)
        popup.showAsDropDown(topBar, xOffset, yOffset, LEFT or TOP)
    }

    private fun fitPickerToKeyboard() {
        val popup = popup ?: return
        val location = IntArray(2)
        getLocationOnScreen(location)
        popup.setKeyboardTop(if (isImeForPicker && windowIme > 0) location[1] + height - windowIme else Int.MAX_VALUE)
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
        val sequence = grid.textOf(codePoint.value)
        dockController.add(sequence ?: codePoint.char)
        dockView.setText(dockController.text, popFrom = start)
        updateDockTip(animate = true)
        playHaptic(frequentTick)
        if (sequence == null) delegate.onItemAdded(codePoint)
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
        val sequence = grid.textOf(codePoint.value)
        val text = sequence ?: codePoint.char
        dockController.add(text)
        dockView.setText(dockController.text, hiddenFrom = start)
        val slotRight = dockView.textWidth
        val abbreviation = tableController.abbreviations[codePoint]
        overlay.launch(
            label = abbreviation ?: text,
            isAbbreviation = abbreviation != null,
            face = tableController.faceFor(text),
            source = source,
            centerX = centerX,
            centerY = centerY,
            glyphSize = glyphSize,
            slotLeft = slotLeft,
            slotRight = slotRight,
            end = dockController.length,
            key = text,
        )
        updateDockTip(animate = true)
        if (overlay === flyOverlay) playHaptic(frequentTick)
        if (sequence == null) delegate.onItemAdded(codePoint)
    }

    fun reloadChars(background: Boolean = false) {
        val chars = tableController.tableChars
        tableController.loadChars(tasks, background) { result ->
            if (result != TableController.LoadResult.CHANGED) return@loadChars
            zoom.finishNow()
            pinnedBlock = null
            val place = currentPlace(chars)
            val offset = tableView.firstVisibleRowOffset
            resetRows()
            restorePlace(place, offset)
            loadBlocks()
        }
    }

    fun applyFonts(faces: CharFaces?, isPreview: Boolean, onApplied: () -> Unit) {
        tableController.loadFaces(tasks, faces) {
            zoom.finishNow()
            cancelFlights()
            keepFontPlace()
            val section = grid.section
            pinnedBlock = null
            resetRows()
            val isChanged = tableController.tableChars.storage !== tableController.replacedChars.storage
            if (isChanged || !grid.section.cells.contentEquals(section.cells)) restoreFontPlace()
            popup?.dismiss()
            popup = null
            updateDockFaces()
            refreshSearch()
            if (!isPreview && !tableController.isCurrent()) loadBlocks()
            onApplied()
        }
    }

    private fun keepFontPlace() {
        val isMoved = tableView.firstVisibleRow != fontPlaceRow || tableView.firstVisibleRowOffset != fontPlaceRowOffset || spanCount != fontPlaceColumns
        if (!isMoved) return
        fontPlace = currentPlace(tableController.replacedChars)
        fontPlaceOffset = tableView.firstVisibleRowOffset
    }

    private fun restoreFontPlace() {
        restorePlace(fontPlace, fontPlaceOffset)
        rememberFontPlace()
        tableView.doOnNextLayout { rememberFontPlace() }
    }

    private fun rememberFontPlace() {
        fontPlaceRow = tableView.firstVisibleRow
        fontPlaceRowOffset = tableView.firstVisibleRowOffset
        fontPlaceColumns = spanCount
    }

    private fun refreshSearch() {
        if (!searchBar.isExpanded()) return
        if (isShowingRecents) searchController.loadRecents(tasks) { updateSearchResults() } else runSearch(searchBar.query)
        searchAdapter.notifyDataSetChanged()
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
        val old = recents
        recents = searchController.emptySearch.recents
        topBar.setSearchRecents(!searchAtTop && isShowingRecents && recents.isNotEmpty())
        if (boundRecents && isShowingRecents) notifyRecentsChanged(old, recents) else searchAdapter.notifyDataSetChanged()
        boundRecents = isShowingRecents
        updateMessage()
    }

    private fun updateMessage() {
        val isEmpty = if (isShowingRecents) {
            recents.isEmpty() && searchController.emptySearch !== SearchController.EmptySearch.EMPTY
        } else {
            searchController.resultCount == 0
        }
        if (isEmpty) noResultsView.setText(if (isShowingRecents) R.string.keyboard_search_empty else R.string.search_no_results)
        noResultsView.visibility = if (isEmpty) VISIBLE else GONE
    }

    private fun showSearch() {
        noResultsView.visibility = GONE
        isShowingRecents = true
        pendingRecentsScroll = false
        topBar.setSearchShown(!searchAtTop)
        boundRecents = false
        searchController.reset()
        updateSearchResults()
        searchResultView.scrollToPosition(0)
        delegate.onSearchShown()
        searchController.loadRecents(tasks) { updateSearchResults() }
    }

    private fun hideSearchInternal() {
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
        pinnedBlock = null
        tableView.scrollToPositionInCenter(grid.rowOf(position, spanCount), position % spanCount)
        tableView.doOnNextLayout { refreshPosition() }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, measuredWidth.toFloat(), topInset.toFloat(), statusBarPaint)
    }

    private companion object {
        const val NO_ROW = Int.MIN_VALUE
        const val VIEW_TYPE_RESULT = 0
        const val VIEW_TYPE_HEADER = 1
        const val DEBUG_LOADER = "debug.loader"
    }

    interface Delegate {
        fun onShowDetails(codePoint: CodePoint, held: Boolean = false)

        fun onItemAdded(codePoint: CodePoint)

        fun onSearchShown()

        fun onSearchHidden()

        fun onSettingsClick()

        fun onShowFavorites()
    }
}
