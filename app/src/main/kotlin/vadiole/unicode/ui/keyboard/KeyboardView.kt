package vadiole.unicode.ui.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.annotation.RequiresApi
import androidx.core.view.ViewCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.RecyclerView
import vadiole.unicode.ui.common.DISABLED_ALPHA
import vadiole.unicode.ui.common.LiveStatus
import vadiole.unicode.ui.common.StatusHost
import vadiole.unicode.ui.common.fadeOutLoader
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import vadiole.unicode.BuildConfig
import vadiole.unicode.R
import vadiole.unicode.data.Block
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.CodePointArray
import vadiole.unicode.data.gridRow
import vadiole.unicode.data.CharObj
import vadiole.unicode.data.UnicodeStorage
import vadiole.unicode.data.lowerBound
import vadiole.unicode.data.config.FavoriteText
import vadiole.unicode.data.config.FavoriteRepository
import vadiole.unicode.data.config.FavoriteToggle
import vadiole.unicode.data.config.RecentRepository
import vadiole.unicode.data.config.UserConfig
import vadiole.unicode.ui.common.CollectionView
import vadiole.unicode.ui.common.DotsLoader
import vadiole.unicode.ui.common.IconButton
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.borderWidth
import vadiole.unicode.ui.common.cancelTouches
import vadiole.unicode.ui.common.EdgeBlur
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.underlapAlpha
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.hairline
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.showsLayoutBounds
import vadiole.unicode.ui.common.systemBarsAndCutout
import vadiole.unicode.ui.common.wrapContent
import vadiole.unicode.ui.table.CellText
import vadiole.unicode.ui.table.CharRow
import vadiole.unicode.ui.table.TableAdapter
import vadiole.unicode.ui.table.TableController
import vadiole.unicode.ui.table.TableView
import vadiole.unicode.ui.table.search.SearchController
import vadiole.unicode.ui.table.selector.LeadingBlock

class KeyboardView(
    context: Context,
    private val unicodeStorage: UnicodeStorage,
    private val userConfig: UserConfig,
    private val recentRepository: RecentRepository,
    private val favoriteRepository: FavoriteRepository,
    private val lessons: KeyboardLessons,
    private val tableController: TableController,
    private val stylesController: LetterStylesController,
    private val delegate: Delegate,
) : FrameLayout(context), CoroutineScope, StatusHost {
    override val coroutineContext = SupervisorJob() + Dispatchers.Main.immediate

    init {
        KeyboardSurfaces.load(context)
    }

    private var surfaceVersion = KeyboardSurfaces.version

    private val maxWidth = MAX_WIDTH.dp(context)
    private val spanCount = (minOf(resources.displayMetrics.widthPixels, maxWidth) / MIN_CELL.dp(context)).coerceIn(MIN_SPAN, MAX_SPAN)
    private val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    private val estimatedRowHeight = KeyboardRows.rowHeight(minOf(resources.displayMetrics.widthPixels, maxWidth), 2 * TABLE_PADDING.dp(context), spanCount)
    private var measuredRowHeight = 0
    private val remeasureWindow = Runnable { requestLayout() }
    private val panelRowHeight = KeyboardLetters.rowHeight(context)
    private var visibleRows = heightRows().rows(storedRows)
    private var maxRecentRows = KeyboardRows.maxRecentRows(visibleRows)
    private var recents = CodePointArray(0)
    private var topFavorites = IntArray(0)
    private var topRecents = IntArray(0)
    private var isSuggested = false
    private var startersLocale: Locale? = null
    private var starters = KeyboardStarters.of(KeyboardStarters.FALLBACK_QUOTES, null)
    private var showsHint = false
    private var isHintRequested = false
    private var topRowChars = emptyArray<CodePointArray>()
    private var favoriteRows = 0
    private var topRows = 0
    private var topRowsDirty = false
    private var recentsStale = false
    private var isTitlePending = false
    private var filterTable: IntArray? = null
    private var filterLabels: Map<CodePoint, String> = emptyMap()
    private val shownFilter = CodePointFilter { codePoint ->
        val table = filterTable
        table == null || table.binarySearch(codePoint) >= 0 || filterLabels.containsKey(CodePoint(codePoint))
    }
    private val recentsFilter = KeyboardTopRows.recentsFilter(shownFilter)
    private val sequences = SequenceCells()
    private val sequenceText = CellText { sequences.textOf(it) }
    private val favoritesFilter = CodePointFilter { SequenceCells.isSequence(it) || shownFilter.isShown(it) }
    private val favoritesListener = FavoriteRepository.Listener {
        if (isHoldPeek) syncStar(animate = true)
        if (isTouching) topRowsDirty = true else applyTopRowsChange()
    }
    private var characterScale = userConfig.tableCharacterScale
    private var enlargeSmallChars = userConfig.enlargeSmallChars
    private var loadJob: Job? = null
    private val labelCache = BlankLabelCache()
    private val labels: Map<CodePoint, String>
        get() = labelCache.of(tableController.abbreviations)
    private var keyboardTable = KeyboardTable.of(tableController.tableChars.storage)
    private val table: KeyboardTable
        get() {
            val storage = tableController.tableChars.storage
            if (!keyboardTable.isFor(storage)) keyboardTable = KeyboardTable.of(storage)
            return keyboardTable
        }

    private val keyPreview = KeyPreview(this)
    private val prewarmPreview = Runnable { keyPreview.prewarm() }
    private val roll = KeyRoll()
    private var holdOrigin: CharRow? = null
    private var isHoldGesture = false
    private var heldRow = -1
    private var heldColumn = -1
    private var heldCode = -1
    private var lookupCode = -1
    private var lookupChar: CharObj? = null
    private var lookupJob: Job? = null

    private val rowDelegate = object : CharRow.Delegate {
        override fun onClick(codePoint: CodePoint, source: View, centerX: Float, centerY: Float, glyphSize: Float) {
            roll.committed()
            if (peek != Peek.ECHO) endPeek()
            val sequence = sequences.textOf(codePoint.value)
            if (sequence != null) typeSequence(sequence) else typeChar(codePoint, echoes = true)
        }

        override fun onPress(source: View) {
            KeyFeedback.press(source)
        }

        override fun onPreview(source: View, owner: View, label: String, isAbbreviation: Boolean, centerX: Float, charSize: Float, inkScale: Float) =
            keyPreview.show(source, label, isAbbreviation, centerX, 0f, charSize, inkScale, owner, keepClear = headerRow, strict = peek == Peek.HOLDING)

        override fun onPressEnd(source: View, committed: Boolean) = keyPreview.hide(source, animate = committed)

        override fun canPress(source: View): Boolean = !isHoldGesture

        override fun onPrefetch(codePoint: CodePoint) = lookup(codePoint.value)

        override fun onHoldStart(source: CharRow, index: Int) = startHold(source, index)

        override fun onHoldMove(source: CharRow, x: Float, y: Float) = moveHold(source, x, y)

        override fun onHoldEnd(source: CharRow, canceled: Boolean) = if (canceled) endPeek() else liftHold()

        override fun favoriteState(codePoint: CodePoint, source: View): CharRow.FavoriteState = when {
            tableView.getChildAdapterPosition(source) in 0 until favoriteRows -> CharRow.FavoriteState.ON_QUIET
            favoriteRepository.contains(codePoint) -> CharRow.FavoriteState.ON
            else -> CharRow.FavoriteState.OFF
        }

        override fun onToggleFavorite(codePoint: CodePoint, source: View): FavoriteToggle {
            val isTopRow = tableView.getChildAdapterPosition(source) in 0 until topRows
            val sequence = sequences.textOf(codePoint.value)
            if (sequence == null && !favoriteRepository.contains(codePoint)) favoriteRepository.taught = true
            val result = favoriteRepository.toggle(sequence ?: codePoint.char)
            if (result == FavoriteToggle.ADDED && accessibility.isTouchExplorationEnabled) lessons.done(KeyboardLessons.STAR)
            val moved = result == FavoriteToggle.ADDED || result == FavoriteToggle.REMOVED
            if (isTopRow && moved && !topRowsDirty) followFocus(codePoint, source as CharRow)
            return result
        }

        override fun onLongClick(codePoint: CodePoint) = Unit
    }

    private val adapter = object : TableAdapter() {
        override fun getItemCount(): Int = topRows + rowCount(table.size)

        override fun getItemViewType(position: Int): Int = if (position == 0 && showsHint) VIEW_TYPE_HINT else VIEW_TYPE_ROW

        override fun getBlock(position: Int): Block? {
            val tablePosition = position - topRows * spanCount
            return if (tablePosition < 0) null else tableController.getBlock(table.tableIndex(tablePosition))
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CollectionView.Cell {
            if (viewType == VIEW_TYPE_HINT) return CollectionView.Cell(KeyboardHintRow(context, spanCount))
            return CollectionView.Cell(CharRow(context, spanCount, rowDelegate, typing = true, longClickDuration = KeyTiming.cellHold(), roll = roll))
        }

        override fun onBindViewHolder(holder: CollectionView.Cell, position: Int) {
            val hint = holder.itemView as? KeyboardHintRow
            if (hint != null) {
                hint.setText(if (accessibility.isTouchExplorationEnabled) R.string.keyboard_favorites_empty_talkback else R.string.keyboard_favorites_empty)
                return
            }
            val row = holder.itemView as CharRow
            row.characterScale = characterScale
            row.enlargeSmallChars = enlargeSmallChars
            if (position < topRows) {
                row.bind(topRowChars[position], labels, sequenceText)
            } else {
                row.bind(CodePointArray(table.row(position - topRows, spanCount)), labels)
            }
            if (position == heldRow && heldColumn < row.cellCount && row.codePointAt(heldColumn).value == heldCode) {
                row.setMark(heldColumn, ring = peek != Peek.HOLDING)
            }
        }

        override fun onViewRecycled(holder: CollectionView.Cell) {
            (holder.itemView as? CharRow)?.releaseSprites()
        }
    }

    private val tableDelegate = object : TableView.Delegate {
        override fun onBlockChanged(name: String?) = Unit
        override fun onScrollProgressChanged(progress: Float) {
            if (tableView.scrollState != RecyclerView.SCROLL_STATE_IDLE) {
                rolledIndex = -1
                header.endStepAnnouncement()
                updateTitle()
            }
            if (isUnderlapping) content.invalidate()
        }
    }

    private val header = KeyboardHeader(context).apply {
        id = generateViewId()
        trailingInset = STAR_WIDTH.dp(context).toFloat()
        leadingInset = MENU_INSET.dp(context).toFloat()
        setOnClickListener {
            endEcho()
            if (!isPeeking) setBlocksOpen(!isBlocksOpen)
        }
    }
    private val starButton = IconButton(
        context,
        icon = context.getDrawable(R.drawable.ic_star)!!,
        size = STAR_WIDTH.dp(context),
        floating = false,
        pressScale = false,
        altIcon = context.getDrawable(R.drawable.ic_star_filled)!!,
    ).apply {
        checkable = true
        showsTooltip = false
        contentDescription = context.getString(R.string.favorite)
        setOnClickListener { toggleHeldFavorite() }
    }
    private val starSlot = object : FrameLayout(context) {
        override fun dispatchTouchEvent(event: MotionEvent) =
            (event.actionMasked != MotionEvent.ACTION_DOWN || isHoldPeek) && super.dispatchTouchEvent(event)
    }.apply {
        clipChildren = false
        clipToPadding = false
        visibility = INVISIBLE
        alpha = 0f
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(starButton, frameParams(matchParent, matchParent))
    }
    private val menuButton = IconButton(
        context,
        icon = context.getDrawable(R.drawable.ic_more_horiz)!!,
        size = 44.dp(context),
        floating = false,
        pressScale = false,
    ).apply {
        setPadding(MENU_BUTTON_START.dp(context), 0, 0, 0)
        contentDescription = context.getString(R.string.keyboard_more_options)
        accessibilityTraversalBefore = header.id
        setOnClickListener { if (isMenuOpen) setMenuOpen(false) else openMenu() }
    }
    private val menuButtonFade = MenuButtonFade(menuButton) { progress ->
        glassBands.headerSolidity = 1f - progress
        if (isUnderlapping) content.invalidate()
    }
    private val menu = KeyboardMenu(context, spanCount).apply {
        visibility = INVISIBLE
        alpha = 0f
        setOnScrollChangeListener { _, _, _, _, _ -> if (isUnderlapping) content.invalidate() }
    }
    private val menuSpring = SpringAnimator(
        BLOCKS_STIFFNESS,
        minVisibleChange = 0.002f,
        onUpdate = { applyMenu(it) },
        onEnd = { canceled -> if (!canceled) settleGrid() },
    )
    private var isMenuOpen = false
    private var isConsumingDismiss = false
    private val favoritesLabel = context.getString(R.string.favorites_title)
    private val settingsLabel = context.getString(R.string.settings_title)
    private val resizeLabel = context.getString(R.string.keyboard_resize)
    private val headerFrame = FrameLayout(context).apply {
        clipChildren = false
        clipToPadding = false
        addView(header, frameParams(matchParent, matchParent))
        addView(starSlot, frameParams(STAR_WIDTH.dp(context), matchParent, gravity = Gravity.END, marginRight = HEADER_END.dp(context)))
        addView(menuButton, frameParams(MENU_SLOT_WIDTH.dp(context), matchParent, gravity = Gravity.START))
    }
    private val slotSpring = SpringAnimator(
        SLOT_IN_STIFFNESS,
        minVisibleChange = 0.002f,
        onUpdate = { applySlot(it) },
        onEnd = { canceled -> if (!canceled) settleSlot() },
    )
    private var peek = Peek.IDLE
    private var isConsumingHeader = false
    private var isHeaderDismissDecided = false
    private var downPointer = MotionEvent.INVALID_POINTER_ID
    private var sidePointer = MotionEvent.INVALID_POINTER_ID
    private var sideDownTime = 0L
    private val sideProperties = arrayOf(MotionEvent.PointerProperties())
    private val sideCoords = arrayOf(MotionEvent.PointerCoords())
    private val sideLastCoords = MotionEvent.PointerCoords()
    private var downX = 0f
    private var downY = 0f
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val hitRect = Rect()
    private var landingCodePoint = -1
    private val restoredPlace = RestoredPlace()
    private val favoritesFull = context.getString(R.string.favorites_full)
    private val typedEcho = TypedEcho(this) { if (peek == Peek.ECHO && !isTouching) endPeek() }
    private val typedStatus = LiveStatus(context)
    private var isPasswordField = false
    private var rollLeading = 1
    private var rollBlocks = emptyArray<Block>()
    private var rolledIndex = -1
    private var headerDownIsFirst = false
    private var jumpPending = false
    private val blocksView = KeyboardBlocksView(context) { section ->
        tableView.stopScroll()
        tableView.scrollToPositionTop(sectionRow(section))
        setBlocksOpen(false)
        landOn(section)
    }.apply {
        visibility = INVISIBLE
        alpha = 0f
        addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (isUnderlapping) content.invalidate()
            }
        })
    }
    private val blocksShift = BLOCKS_SHIFT.dp(context).toFloat()
    private val blocksSpring = SpringAnimator(
        BLOCKS_STIFFNESS,
        minVisibleChange = 0.002f,
        onUpdate = { applyBlocks(it) },
        onEnd = { canceled -> if (!canceled) settleGrid() },
    )
    private val headerHeight = HEADER_HEIGHT.dp(context)
    private val bottomRowHeight = BottomRow.height(context, BottomRow.GRID_TOP)
    private val glassBands = GlassBands(context, headerHeight)
    private var isUnderlapping = false
    private val edgeBlur = if (Build.VERSION.SDK_INT >= 33) EdgeBlur() else null
    private val frostRamp = FROST_RAMP.dp(context).toFloat()
    private val glassSigma = KeyboardSurfaces.BLUR_SIGMA.dp(context).toFloat()
    private val content: FrameLayout = object : FrameLayout(context) {
        private val drawChildren: (Canvas) -> Unit = { super.dispatchDraw(it) }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val rowHeight = KeyboardRows.rowHeight(MeasureSpec.getSize(widthMeasureSpec), tableView.paddingLeft + tableView.paddingRight, spanCount)
            measuredRowHeight = rowHeight
            val rowsHeight = if (resize.isActive) resize.model.stretchedHeight() else rowHeight * visibleRows
            val underKeys = if (isUnderlapping) bottomRowHeight else 0
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(headerHeight + rowsHeight + underKeys, MeasureSpec.EXACTLY))
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            if (loader.parent === this) placeLoader()
        }

        override fun dispatchDraw(canvas: Canvas) {
            if (!isUnderlapping) {
                super.dispatchDraw(canvas)
                return
            }
            val edge = glassEdge()
            val isBlurred = drawBlurred(canvas, edge)
            if (!isBlurred) super.dispatchDraw(canvas)
            glassBands.draw(canvas, width.toFloat(), edge, height.toFloat(), isBlurred)
            if (showsLayoutBounds) glassBands.drawDebug(canvas, width.toFloat(), edge)
        }

        private fun drawBlurred(canvas: Canvas, edge: Float): Boolean {
            if (Build.VERSION.SDK_INT < 33 || edgeBlur == null || !canvas.isHardwareAccelerated) return false
            placeEdgeBlur(edgeBlur, width, edge)
            edgeBlur.draw(canvas, width, height, drawChildren)
            return true
        }
    }
    private val column = object : LinearLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = minOf(MeasureSpec.getSize(widthMeasureSpec), maxWidth)
            super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightMeasureSpec)
        }
    }
    private val modeKeys = ModeKeys(context) { tapped ->
        panel?.let { contentOf(it).flush() } ?: roll.flush()
        if (tapped == Panel.STYLES && panel != Panel.STYLES) lessons.done(KeyboardLessons.STYLES)
        setPanel(KeyboardMode.toggle(panel, tapped))
    }
    private val headerRow = object : FrameLayout(context) {
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent) = true
    }.apply {
        addView(headerFrame, frameParams(matchParent, matchParent))
    }
    private val gridStack = object : FrameLayout(context) {
        override fun addChildrenForAccessibility(outChildren: ArrayList<View>) {
            resizeBar?.takeIf { it.visibility == VISIBLE }?.addChildrenForAccessibility(outChildren)
            headerRow.addChildrenForAccessibility(outChildren)
            content.addChildrenForAccessibility(outChildren)
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            if (BuildConfig.DEBUG) check(headerRow.left == 0 && headerRow.right == width) { "headerRow must span gridStack" }
        }
    }
    private val tableGroup = object : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val corner = BottomRow.cornerWidth(MeasureSpec.getSize(widthMeasureSpec), TABLE_PADDING.dp(context), spanCount)
            deleteKey.layoutParams.width = corner
            enterKey.layoutParams.width = corner
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }

        override fun dispatchTouchEvent(event: MotionEvent) =
            (panel == null || event.actionMasked == MotionEvent.ACTION_CANCEL) && super.dispatchTouchEvent(event)
    }
    private val stage = object : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            fitPanelsToGrid()
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            if (fitPanelsToGrid()) super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }

        private fun fitPanelsToGrid(): Boolean {
            val floor = headerHeight + rowHeight() * visibleRows + bottomRowHeight
            var changed = false
            for (view in arrayOf<View?>(searchView, stylesView)) {
                val params = view?.layoutParams ?: continue
                if (params.height == floor) continue
                params.height = floor
                changed = true
            }
            return changed
        }

        override fun dispatchDraw(canvas: Canvas) {
            val save = canvas.save()
            canvas.clipRect(0, height - revealHeight(), width, height)
            super.dispatchDraw(canvas)
            canvas.restoreToCount(save)
        }
    }
    private val backgroundPaint = Paint().apply { color = KeyboardSurfaces.surface }
    private val edgePaint = Paint().apply { color = KeyboardSurfaces.border }
    private val edgeWidth = borderWidth(context)
    private val panelSpring = SpringAnimator(
        PANEL_STIFFNESS,
        minVisibleChange = 0.001f,
        onUpdate = { applyPanel(it) },
        onEnd = { canceled -> if (!canceled) settlePanel() },
    )
    private val panelSwapSpring = SpringAnimator(
        PANEL_SWAP_STIFFNESS,
        minVisibleChange = 0.002f,
        value = 1f,
        onUpdate = { applyPanel(panelSpring.value) },
        onEnd = { canceled -> if (!canceled) finishPanelSwap() },
    )
    private var replacedPanel: Panel? = null
    private var replacedAlpha = 0f
    private val searchDelegate = object : KeyboardSearchView.Delegate {
        override fun onChar(codePoint: CodePoint) = typeChar(codePoint, echoes = false)
        override fun onCloseSearch() = setPanel(null)
        override val characterScale: Float get() = this@KeyboardView.characterScale
        override val enlargeSmallChars: Boolean get() = this@KeyboardView.enlargeSmallChars
    }
    private val stylesDelegate = object : KeyboardStylesView.Delegate {
        override fun onFindInTable(codePoint: Int) = findInTable(codePoint)
        override fun onMoveCursor(steps: Int): Int = delegate.onMoveCursor(steps)
        override fun onCursorMode() = lessons.done(KeyboardLessons.SPACE)

        override fun onPeek(codePoint: Int, key: KeyView) {
            stylesPeekJob?.cancel()
            stylesPeekJob = launch {
                val char = unicodeStorage.getCharObj(CodePoint(codePoint)) ?: return@launch
                stylesView?.showPeek(char, key)
            }
        }

        override fun onPeekEnd() {
            stylesPeekJob?.cancel()
            stylesPeekJob = null
        }

        override fun onOpenPopup(key: KeyView, sources: String, labels: Array<String>, textSize: Float, cellHeight: Int) {
            if (panel != Panel.STYLES || !key.isHolding) return
            keyPopup.open(key, sources, labels, textSize, cellHeight, column.left, column.right)
        }
    }
    private val keyPopup = KeyPopup(this) { char -> stylesController.key(char) }
    private var stylesPeekJob: Job? = null
    private val stylesListener = object : LetterStylesController.Listener {
        override fun onRunChanged() {
            stylesView?.onRunChanged()
        }

        override fun onShiftChanged() {
            stylesView?.refreshShift()
        }
    }
    private var searchView: KeyboardSearchView? = null
    private var stylesView: KeyboardStylesView? = null
    private var panel: Panel? = null
    private var shownPanel: Panel? = null
    private var enterDescription: CharSequence = context.getString(R.string.keyboard_enter)
    private var enterIcon = EnterIcon.ENTER
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    private val touchExplorationListener = AccessibilityManager.TouchExplorationStateChangeListener {
        if (showsHint) adapter.notifyItemChanged(0)
        applyUnderlap()
    }
    private var isSearchEnsured = false
    private val loader = FrameLayout(context).apply {
        setBackgroundColor(KeyboardSurfaces.surface)
        isClickable = true
        addView(DotsLoader(context), frameParams(wrapContent, wrapContent, gravity = Gravity.CENTER))
    }
    private var loaderShownAt = 0L
    private var isBlocksOpen = false
    private val favoritesTitle = context.getString(R.string.favorites_title)
    private val recentsTitle = context.getString(R.string.search_recents)
    private val suggestedTitle = context.getString(R.string.keyboard_suggested)
    private var isTouching = false

    private val tableView: TableView = object : TableView(context, adapter, spanCount, tableDelegate) {
        private var properties = emptyArray<MotionEvent.PointerProperties>()
        private var coords = emptyArray<MotionEvent.PointerCoords>()

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (!isInSidePadding(event)) return super.dispatchTouchEvent(event)
            val count = event.pointerCount
            if (coords.size < count) {
                properties = Array(count) { MotionEvent.PointerProperties() }
                coords = Array(count) { MotionEvent.PointerCoords() }
            }
            for (i in 0 until count) event.getPointerProperties(i, properties[i])
            clampCoords(event, 0)
            val copy = MotionEvent.obtain(
                event.downTime, sampleTime(event, 0), event.action, count, properties, coords, event.metaState, event.buttonState,
                event.xPrecision, event.yPrecision, event.deviceId, event.edgeFlags, event.source, event.flags,
            )
            for (sample in 1..event.historySize) {
                clampCoords(event, sample)
                copy.addBatch(sampleTime(event, sample), coords, event.metaState)
            }
            val handled = super.dispatchTouchEvent(copy)
            copy.recycle()
            return handled
        }

        private fun isInSidePadding(event: MotionEvent): Boolean {
            for (i in 0 until event.pointerCount) if (cellX(event.getX(i)) != event.getX(i)) return true
            return false
        }

        private fun sampleTime(event: MotionEvent, sample: Int): Long =
            if (sample == event.historySize) event.eventTime else event.getHistoricalEventTime(sample)

        private fun clampCoords(event: MotionEvent, sample: Int) {
            for (i in 0 until event.pointerCount) {
                if (sample == event.historySize) event.getPointerCoords(i, coords[i]) else event.getHistoricalPointerCoords(i, sample, coords[i])
                coords[i].x = cellX(coords[i].x)
            }
        }
    }

    private val spaceKey = KeyView(
        context,
        label = context.getString(R.string.keyboard_space),
        insets = Rect(BottomRow.HALF.dp(context), BottomRow.GRID_TOP.dp(context), BottomRow.HALF.dp(context), BottomRow.EDGE.dp(context)),
        roll = roll,
        onPress = {
            endEcho()
            delegate.onSpace()
        },
    ).apply {
        id = generateViewId()
        contentDescription = context.getString(R.string.keyboard_space_description)
        dragTracker = SpaceCursor(this, roll, onEnter = { lessons.done(KeyboardLessons.SPACE) }) { steps -> delegate.onMoveCursor(steps) }
    }

    private val enterKey = KeyView(
        context,
        insets = Rect(BottomRow.HALF.dp(context), BottomRow.GRID_TOP.dp(context), BottomRow.EDGE.dp(context), BottomRow.EDGE.dp(context)),
        roll = roll,
        onPress = {
            endEcho()
            delegate.onEnter()
        },
    ).apply {
        setIcon(enterIcon.drawable, animate = false)
        contentDescription = enterDescription
    }

    private val deleteKey = KeyView(
        context,
        icon = context.getDrawable(R.drawable.ic_backspace),
        repeats = true,
        insets = Rect(BottomRow.HALF.dp(context), BottomRow.GRID_TOP.dp(context), BottomRow.EDGE.dp(context), BottomRow.HALF.dp(context)),
        roll = roll,
        onPress = {
            endEcho()
            delegate.onDelete()
        },
    ).apply { contentDescription = context.getString(R.string.keyboard_delete) }

    private val keys = object : LinearLayout(context) {
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent) = true
    }.apply {
        orientation = LinearLayout.HORIZONTAL
        addView(modeKeys.spacer(), linearParams(wrapContent, bottomRowHeight))
        addView(spaceKey, linearParams(0, bottomRowHeight, weight = 1f))
        addView(enterKey, linearParams(0, bottomRowHeight))
    }

    private val topRowsDivider = object : RecyclerView.ItemDecoration() {
        private val paint = Paint().apply { color = context.getColor(R.color.windowDivider) }
        private val thickness = hairline(context).toFloat()
        private val inset = TOP_ROWS_DIVIDER_INSET.dp(context)

        override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
            if (topRows == 0) return
            val favoritesEnd = KeyboardTopRows.favoritesDividerRow(topFavorites.size, favoriteRows, topRows, spanCount, showsHint)
            for (index in 0 until parent.childCount) {
                val child = parent.getChildAt(index)
                val position = parent.getChildAdapterPosition(child)
                if (position != topRows - 1 && position != favoritesEnd) continue
                val y = child.bottom + child.translationY
                canvas.drawRect((parent.paddingLeft + inset).toFloat(), y - thickness / 2f, (parent.width - parent.paddingRight - inset).toFloat(), y + thickness / 2f, paint)
            }
        }
    }

    private val bandRouter = HeaderBandRouter(this, touchSlop, object : HeaderBandRouter.Host {
        override fun routesHeaderBand(x: Float, y: Float): Boolean =
            isUnderlapping && peek == Peek.IDLE && panel == null && !isMenuOpen && isInside(headerFrame, x, y) &&
                !isInside(starSlot, x, y) && !isInside(menuButton, x, y)

        override fun headerBandList(): RecyclerView = if (isBlocksOpen) blocksView else tableView

        override fun isTitleClaimed(): Boolean = header.isRolling

        override fun dispatchNormally(event: MotionEvent): Boolean = dispatchToChildren(event)
    })

    private val resize: ResizeController = ResizeController(this, touchSlop, object : ResizeController.Host {
        override fun onLiveRowsChanged() = applyResizeFrame()

        override fun onShownRowsChanged(rows: Int) {
            resizeBar?.showRows()
        }

        override fun onCommittedRowsChanged() = invalidate()

        override fun storeRows(rows: Int) {
            storedRows = resize.model.stored(rows)
        }

        override fun onDraggingChanged(dragging: Boolean) {
            resizeBar?.setDragging(dragging)
        }

        override fun onResizeSettled() {
            visibleRows = resize.committedRows
            val recentRows = KeyboardRows.maxRecentRows(visibleRows)
            if (recentRows < maxRecentRows) applyRecentRows(recentRows)
            content.requestLayout()
            invalidate()
        }
    })
    private var resizeBar: ResizeBar? = null
    private val resizeBarDelegate = object : ResizeBar.Delegate {
        override fun onResetRows() {
            resize.stepTo(resize.model.auto)
        }

        override fun onResizeDone() = finishResize(animate = true)

        override fun onStepRows(direction: Int): Boolean = resize.step(direction)
    }
    private val resizeModeSpring = SpringAnimator(
        PANEL_STIFFNESS,
        minVisibleChange = 0.002f,
        onUpdate = { applyResizeMode(it) },
        onEnd = { canceled -> if (!canceled) settleResizeMode() },
    )
    private var resizeGesture = RESIZE_NONE
    private var isResizeInert = false
    private var isResizeFrameApplied = false
    private val resizeClip = Rect()

    private val blockRoll = object : KeyboardHeader.RollDelegate {
        override fun canRoll(byTouch: Boolean): Boolean = canRollBlocks() && (!byTouch || headerDownIsFirst)

        override fun sectionCount(): Int = leadingSections() + tableController.blocks.size

        override fun startIndex(): Int = currentSection().coerceIn(0, sectionCount() - 1)

        override fun nameAt(index: Int): String = sectionName(index)

        override fun onRollStart(): Int {
            endEcho()
            tableView.stopScroll()
            snapshotSections()
            return rollLeading + rollBlocks.size
        }

        override fun onRollCommit(index: Int) {
            lessons.done(KeyboardLessons.ROLL)
            jumpTo(index)
        }

        override fun onRollLand(index: Int) = landOn(index)

        override fun allowsTap(): Boolean = !bandRouter.isCatchingMotion
    }

    init {
        setWillNotDraw(false)
        header.rollDelegate = blockRoll
        tableView.setPadding(TABLE_PADDING.dp(context), 0, TABLE_PADDING.dp(context), 0)
        tableView.addItemDecoration(topRowsDivider)
        tableView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) maybeRefreshRecents()
            }
        })
        column.orientation = LinearLayout.VERTICAL
        content.addView(tableView, frameParams(matchParent, matchParent))
        content.addView(blocksView, frameParams(matchParent, matchParent))
        content.addView(menu, frameParams(matchParent, matchParent))
        gridStack.addView(content, frameParams(matchParent, wrapContent))
        gridStack.addView(headerRow, frameParams(matchParent, headerHeight, gravity = Gravity.TOP))
        tableGroup.addView(gridStack, frameParams(matchParent, wrapContent))
        tableGroup.addView(deleteKey, frameParams(0, (BottomRow.CORNER + BottomRow.HALF).dp(context), gravity = Gravity.BOTTOM or Gravity.END, marginBottom = bottomRowHeight - BottomRow.HALF.dp(context)))
        tableGroup.addView(keys, frameParams(matchParent, bottomRowHeight, gravity = Gravity.BOTTOM))
        setGlassColors()
        header.onContentChanged = {
            val moved = glassBands.setContentBottom(header.contentBottom)
            if (isUnderlapping && moved) content.invalidate()
        }
        applyUnderlap()
        stage.addView(tableGroup, frameParams(matchParent, wrapContent, gravity = Gravity.BOTTOM))
        stage.addView(modeKeys, frameParams(wrapContent, wrapContent, gravity = Gravity.BOTTOM or Gravity.START))
        modeKeys.traverseBefore(spaceKey)
        column.addView(stage, linearParams(matchParent, wrapContent))
        addView(column, frameParams(matchParent, wrapContent, gravity = Gravity.CENTER_HORIZONTAL))
        addView(typedStatus, frameParams(1, 1))
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.systemBarsAndCutout
            val side = maxOf(bars.left, bars.right)
            if (paddingLeft != side || paddingRight != side || paddingBottom != bars.bottom) {
                updatePadding(left = side, right = side, bottom = bars.bottom)
                post(remeasureWindow)
            }
            insets
        }
        ensureTable()
    }

    fun show(recents: CodePointArray, typingLocale: Locale, lastResume: KeyboardResume?, packageName: String?, searchQuery: String?, animate: Boolean) {
        stylesController.finishRun()
        reset()
        KeyFeedback.load(context, userConfig)
        typedEcho.loadLinger(accessibility)
        if (typingLocale != startersLocale) {
            startersLocale = typingLocale
            starters = KeyboardStarters.forLocale(typingLocale)
        }
        loadSurfaces()
        loadRows()
        maxRecentRows = KeyboardRows.maxRecentRows(visibleRows)
        isHintRequested = false
        if (KeyboardTopRows.teachesFavorites(favoriteRepository.taught, favoriteRepository.hintDays)) {
            val now = System.currentTimeMillis()
            favoriteRepository.countHintDay(KeyboardTopRows.dayOf(now, TimeZone.getDefault().getOffset(now)))
        }
        val scale = userConfig.tableCharacterScale
        val enlarge = userConfig.enlargeSmallChars
        val isStyleChanged = scale != characterScale || enlarge != enlargeSmallChars
        characterScale = scale
        enlargeSmallChars = enlarge
        this.recents = recents
        recentsStale = false
        val isTableChanged = ensureTable()
        if (isStyleChanged || isTableChanged) {
            updateTopRows(notify = false)
            adapter.notifyDataSetChanged()
        } else {
            updateTopRows(notify = true)
        }
        val resume = lastResume?.takeIf { it.matches(packageName, SystemClock.elapsedRealtime()) }
        val anchored = resume?.takeIf { it.hasAnchor && tableController.isCurrent() }
        val row = if (anchored == null) 0 else anchorRow(anchored.anchor)
        val offset = anchored?.offsetFor(spanCount, rowHeight()) ?: 0
        tableView.scrollToPositionTop(row, offset)
        restoredPlace.restore(anchored?.anchor ?: KeyboardResume.NO_ANCHOR, offset)
        header.title = titleOf(row) ?: blockAt(row)?.name.orEmpty()
        setBlocksOpen(false, animate = false)
        val target = when {
            searchQuery != null -> Panel.SEARCH
            resume?.stylesOpen == true && modeKeys.isStylesAvailable -> Panel.STYLES
            else -> null
        }
        if (searchQuery != null) (panelView(Panel.SEARCH) as KeyboardSearchView).remember(searchQuery)
        setPanel(target, animate = animate && isLaidOut)
    }

    override fun announce(text: CharSequence) = typedStatus.say(text)

    fun resumeState(packageName: String?, at: Long): KeyboardResume = KeyboardResume(
        anchor = placeAnchor(),
        offset = placeOffset(),
        spanCount = spanCount,
        rowHeight = rowHeight(),
        packageName = packageName,
        at = at,
        stylesOpen = panel == Panel.STYLES,
    )

    private fun rowHeight() = KeyboardRows.rowHeightOrEstimate(measuredRowHeight, estimatedRowHeight)

    private fun placeAnchor(): Int = restoredPlace.anchorOr(table.codePointAt(tableView.firstVisibleRow - topRows, spanCount))

    private fun placeOffset(): Int = restoredPlace.offsetOr(tableView.firstVisibleRowOffset)

    private fun anchorRow(codePoint: Int): Int = topRows + table.rowOf(codePoint, spanCount)

    fun setEnterAction(description: CharSequence, icon: EnterIcon, animate: Boolean) {
        enterDescription = description
        enterIcon = icon
        enterKey.contentDescription = description
        enterKey.setIcon(icon.drawable, animate)
        stylesView?.setEnterAction(description, icon, animate)
    }

    fun setStylesAvailable(available: Boolean, animate: Boolean) {
        modeKeys.isStylesAvailable = available
        if (!available && panel == Panel.STYLES) setPanel(null, animate = animate && isLaidOut)
    }

    fun setPasswordField(isPassword: Boolean) {
        isPasswordField = isPassword
        if (!isPassword) return
        endEcho()
        typedStatus.clear()
    }

    fun onInputRestarted() {
        KeyFeedback.load(context, userConfig)
        loadSurfaces()
        if (!resize.isActive && loadRows()) applyRecentRows(KeyboardRows.maxRecentRows(visibleRows))
        if (panel == Panel.STYLES) stylesController.recheckCaps()
    }

    private var storedRows: Int
        get() = if (isLandscape) userConfig.keyboardRowsLandscape else userConfig.keyboardRowsPortrait
        set(value) {
            if (isLandscape) userConfig.keyboardRowsLandscape = value else userConfig.keyboardRowsPortrait = value
        }

    private fun heightRows(): KeyboardRows {
        val rowHeight = rowHeight()
        return KeyboardRows.of(
            screenHeight = screenHeight(),
            chrome = gridChrome(),
            rowHeight = rowHeight,
            panelHeight = maxOf(
                KeyboardLetters.minHeight(context, panelRowHeight, rows = 1),
                KeyboardLetters.minHeight(context, KeyboardSearchSizing.cellSize(rowHeight, spanCount), searchRows().first),
            ),
        )
    }

    private fun searchRows(): IntRange {
        val rowHeight = rowHeight()
        val max = KeyboardRows.of(screenHeight(), gridChrome(), rowHeight).max
        return KeyboardLetters.searchRows(context, gridChrome() + max * rowHeight, KeyboardSearchSizing.cellSize(rowHeight, spanCount))
    }

    private fun screenHeight(): Int = resources.configuration.screenHeightDp.dp(context)

    private fun gridChrome(): Int = HEADER_HEIGHT.dp(context) + BottomRow.height(context, BottomRow.GRID_TOP)

    private fun loadRows(): Boolean {
        val rows = heightRows().rows(storedRows)
        if (rows == visibleRows) return false
        visibleRows = rows
        content.requestLayout()
        return true
    }

    private fun applyRecentRows(rows: Int) {
        if (rows == maxRecentRows) return
        maxRecentRows = rows
        if (isTouching) topRowsDirty = true else applyTopRowsChange()
    }

    private fun loadSurfaces() {
        KeyboardSurfaces.load(context)
        if (surfaceVersion == KeyboardSurfaces.version) return
        surfaceVersion = KeyboardSurfaces.version
        backgroundPaint.color = KeyboardSurfaces.surface
        edgePaint.color = KeyboardSurfaces.border
        setGlassColors()
        loader.setBackgroundColor(KeyboardSurfaces.surface)
        applyUnderlap()
        stage.refreshKeySurfaces()
        searchView?.refreshSurfaces()
        stylesView?.refreshSurfaces()
        keyPreview.refreshSurface()
        header.refreshSurface()
        resizeBar?.refreshSurface()
        content.invalidate()
        invalidate()
    }

    private fun setGlassColors() {
        glassBands.setColors(KeyboardSurfaces.surface, KeyboardSurfaces.glass, KeyboardSurfaces.glassFlat)
        if (Build.VERSION.SDK_INT >= 33) edgeBlur?.setColor(KeyboardSurfaces.surface)
    }

    private fun applyUnderlap() {
        val underlap = !accessibility.isTouchExplorationEnabled
        isUnderlapping = underlap
        val corner = BottomRow.CORNER.dp(context)
        for (list in arrayOf<CollectionView>(tableView, blocksView)) {
            list.keepsRowsUnderPadding = underlap
            list.underlapBottom = if (underlap) bottomRowHeight else 0
            list.updatePadding(top = if (underlap) headerHeight else 0, bottom = if (underlap) bottomRowHeight + corner else 0)
            val params = list.layoutParams as MarginLayoutParams
            params.topMargin = if (underlap) 0 else headerHeight
            params.bottomMargin = if (underlap) 0 else corner
            list.requestLayout()
        }
        menu.updatePadding(top = if (underlap) headerHeight else 0, bottom = if (underlap) bottomRowHeight else 0)
        (menu.layoutParams as MarginLayoutParams).topMargin = if (underlap) 0 else headerHeight
        menu.requestLayout()
        (gridStack.layoutParams as MarginLayoutParams).bottomMargin = if (underlap) 0 else bottomRowHeight
        content.requestLayout()
        content.invalidate()
    }

    @RequiresApi(33)
    private fun placeEdgeBlur(blur: EdgeBlur, width: Int, edge: Float) {
        val top = headerHeight.toFloat()
        blur.start.set(0f, top, width, glassSigma)
        blur.start.strength = if (glassBands.headerSolidity < 1f) maxOf(listFrost(tableView), listFrost(blocksView), menuFrost()) else 0f
        blur.end.set(edge + bottomRowHeight, -bottomRowHeight.toFloat(), width, glassSigma)
        blur.end.strength = maxOf(listUnderKeys(tableView, edge), listUnderKeys(blocksView, edge), menuUnderKeys(edge))
    }

    private fun listFrost(list: RecyclerView): Float {
        if (list.visibility != VISIBLE || list.alpha <= 0f || list.childCount == 0) return 0f
        val first = list.layoutManager?.findViewByPosition(0) ?: return list.alpha
        return list.alpha * underlapAlpha(list.paddingTop.toFloat(), first.top + first.translationY, frostRamp)
    }

    private fun listUnderKeys(list: RecyclerView, edge: Float): Float {
        if (list.visibility != VISIBLE || list.alpha <= 0f || list.childCount == 0) return 0f
        val last = list.getChildAt(list.childCount - 1)
        val bottom = list.top + list.translationY + last.bottom + last.translationY
        return list.alpha * underlapAlpha(bottom, edge - glassBands.innerRamp, glassBands.innerRamp)
    }

    private fun menuFrost(): Float {
        if (menu.visibility != VISIBLE || menu.alpha <= 0f) return 0f
        return menu.alpha * underlapAlpha(0f, -menu.scrollY.toFloat(), frostRamp)
    }

    private fun menuUnderKeys(edge: Float): Float {
        if (menu.visibility != VISIBLE || menu.alpha <= 0f || menu.childCount == 0) return 0f
        val bottom = menu.top + menu.translationY + menu.paddingTop + menu.getChildAt(0).height - menu.scrollY
        return menu.alpha * underlapAlpha(bottom, edge - glassBands.innerRamp, glassBands.innerRamp)
    }

    private fun glassEdge(): Float {
        if (resize.isActive) return (headerHeight + resize.model.clipBottom(resize.liveRows)).toFloat()
        return (content.height - bottomRowHeight).toFloat()
    }

    val hasBackTarget: Boolean
        get() = isMenuOpen || resize.isResizing || panel != null || isBlocksOpen

    fun handleBack(): Boolean {
        when {
            resize.isResizing -> finishResize(animate = true)
            panel != null -> setPanel(null)
            isMenuOpen -> setMenuOpen(false)
            isBlocksOpen -> setBlocksOpen(false)
            else -> return false
        }
        return true
    }

    fun cancelPopup() {
        keyPreview.dismiss()
        keyPopup.close()
    }

    fun onSearchKey(event: KeyEvent): Boolean = panel == Panel.SEARCH && searchView?.onKey(event) == true

    val openSearchQuery: String? get() = if (panel == Panel.SEARCH) searchView?.queryText else null

    fun forgetSearch() {
        if (panel == Panel.SEARCH) setPanel(null, animate = false)
        searchView?.forget()
    }

    fun reset() {
        cancelLookup()
        isTouching = false
        isHoldGesture = false
        isConsumingHeader = false
        isConsumingDismiss = false
        typedStatus.clear()
        bandRouter.cancel()
        resizeGesture = RESIZE_NONE
        setMenuOpen(false, animate = false)
        finishResize(animate = false)
        endPeek(snap = true)
        stylesView?.endTouchPeek()
        header.cancelRoll()
        rolledIndex = -1
        jumpPending = false
    }

    private fun openMenu() {
        if (peek != Peek.IDLE || panel != null) return
        val isUnlocked = !delegate.isDeviceLocked
        val rows = heightRows()
        menu.setItems(
            listOfNotNull(
                if (rows.canResize) KeyboardMenu.Item(R.drawable.ic_resize, resizeLabel, isEnabled = true) { enterResize(rows) } else null,
                KeyboardMenu.Item(R.drawable.ic_star, favoritesLabel, isUnlocked) { openApp(AppDestination.FAVORITES) },
                KeyboardMenu.Item(R.drawable.ic_settings, settingsLabel, isUnlocked) { openApp(AppDestination.KEYBOARD_SETTINGS) },
            ),
        )
        menu.refreshSurface()
        setMenuOpen(true)
    }

    private fun setMenuOpen(open: Boolean, animate: Boolean = true) {
        if (open == isMenuOpen) {
            if (!animate) menuSpring.snapTo(if (open) 1f else 0f)
            return
        }
        if (open) {
            setBlocksOpen(false)
            tableView.stopScroll()
        }
        val returnsFocus = !open && animate && menu.hasAccessibilityFocus
        isMenuOpen = open
        delegate.onBackTargetChanged()
        menu.visibility = VISIBLE
        tableView.visibility = VISIBLE
        syncGridAccessibility()
        val target = if (open) 1f else 0f
        if (animate) {
            menuSpring.stiffness = if (open) BLOCKS_STIFFNESS else SLOT_OUT_STIFFNESS
            setFadeLayer(LAYER_TYPE_HARDWARE, menu, tableView)
            menuSpring.animateTo(target)
        } else {
            menuSpring.snapTo(target)
        }
        if (open) menu.firstItem?.let { focusLater(it) }
        if (returnsFocus) focusLater(menuButton)
    }

    private fun applyMenu(progress: Float) {
        menu.alpha = progress
        menu.translationY = (progress - 1f) * blocksShift
        menu.isInteractive = isMenuOpen && progress >= 0.5f
        applyGridAlpha()
    }

    private fun openApp(destination: AppDestination) {
        setMenuOpen(false, animate = false)
        delegate.onOpenApp(destination)
    }

    val isResizeActive: Boolean
        get() = resize.isActive

    fun resizeTouchLift(): Int = resize.touchLift().roundToInt()

    private fun enterResize(rows: KeyboardRows) {
        if (panel != null || resize.isResizing) return
        resize.enter(rows, visibleRows)
        setMenuOpen(false, animate = false)
        setBlocksOpen(false, animate = false)
        endPeek(snap = true)
        bandRouter.cancel()
        tableView.stopScroll()
        delegate.onBackTargetChanged()
        val bar = resizeBar ?: ResizeBar(context, resizeBarDelegate).also {
            resizeBar = it
            it.alpha = 0f
            it.visibility = INVISIBLE
            it.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            gridStack.addView(it, frameParams(matchParent, headerHeight, gravity = Gravity.TOP))
        }
        bar.showRows()
        bar.visibility = VISIBLE
        setResizeModal(true)
        content.requestLayout()
        setFadeLayer(LAYER_TYPE_HARDWARE, bar, headerRow, keys, deleteKey, modeKeys)
        resizeModeSpring.animateTo(1f)
        if (accessibility.isTouchExplorationEnabled) bar.focusHeight()
    }

    fun finishResize(animate: Boolean) {
        val wasResizing = resize.isResizing
        if (animate && !wasResizing) return
        resize.exit(animate)
        if (wasResizing) {
            resizeBar?.isInteractive = false
            setResizeModal(false)
            delegate.onBackTargetChanged()
        }
        if (animate) {
            setFadeLayer(LAYER_TYPE_HARDWARE, resizeBar, headerRow, keys, deleteKey, modeKeys)
            resizeModeSpring.animateTo(0f)
            focusLater(menuButton)
        } else if (resizeModeSpring.isRunning || resizeModeSpring.value != 0f) {
            resizeModeSpring.snapTo(0f)
        }
    }

    private fun ResizeBar.showRows() {
        val model = resize.model
        setRows(resize.shownRows, model.min, model.max, model.auto)
    }

    private fun setResizeModal(modal: Boolean) {
        val mode = if (modal) IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else IMPORTANT_FOR_ACCESSIBILITY_AUTO
        for (view in arrayOf(headerRow, content, keys, deleteKey, modeKeys)) view.importantForAccessibility = mode
        resizeBar?.importantForAccessibility = if (modal) IMPORTANT_FOR_ACCESSIBILITY_AUTO else IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    private fun applyResizeMode(progress: Float) {
        val fadeIn = ((progress - CROSSFADE_START) / (CROSSFADE_END - CROSSFADE_START)).coerceIn(0f, 1f)
        headerRow.alpha = 1f - fadeIn
        resizeBar?.alpha = fadeIn
        val keysAlpha = 1f - (1f - DISABLED_ALPHA) * progress
        keys.alpha = keysAlpha
        deleteKey.alpha = keysAlpha
        modeKeys.alpha = keysAlpha
        val inert = progress > 0.5f
        if (inert != isResizeInert) {
            isResizeInert = inert
            header.isClickable = !inert
            menuButton.isClickable = !inert
        }
        resizeBar?.isInteractive = inert && resize.isResizing
    }

    private fun settleResizeMode() {
        setFadeLayer(LAYER_TYPE_NONE, resizeBar, headerRow, keys, deleteKey, modeKeys)
        if (!resize.isResizing) resizeBar?.visibility = INVISIBLE
    }

    private fun applyResizeFrame() {
        if (resize.isActive) {
            val model = resize.model
            gridStack.translationY = model.inflate(resize.liveRows)
            resizeClip.set(0, 0, gridStack.width, headerHeight + model.clipBottom(resize.liveRows))
            gridStack.clipBounds = resizeClip
            isResizeFrameApplied = true
        } else if (isResizeFrameApplied) {
            gridStack.translationY = 0f
            gridStack.clipBounds = null
            isResizeFrameApplied = false
        } else {
            return
        }
        if (isUnderlapping) content.invalidate()
        stage.invalidate()
        invalidate()
    }

    private fun isOnResizeButton(x: Float, y: Float): Boolean {
        val bar = resizeBar ?: return false
        if (bar.visibility != VISIBLE) return false
        hitRect.set(0, 0, bar.width, bar.height)
        offsetDescendantRectToMyCoords(bar, hitRect)
        return bar.isOnButton(x - hitRect.left, y - hitRect.top - gridStack.translationY)
    }

    private fun startHold(row: CharRow, index: Int) {
        val position = tableView.getChildAdapterPosition(row)
        if (position == RecyclerView.NO_POSITION) return
        if (peek == Peek.ECHO) header.endPeek()
        typedEcho.clear()
        setMenuOpen(false, animate = false)
        menuButtonFade.hide()
        holdOrigin = row
        isHoldGesture = true
        peek = Peek.HOLDING
        lessons.done(KeyboardLessons.HOLD)
        KeyFeedback.hold(row)
        row.previewCell(index, owner = row)
        holdCell(row, position, index)
    }

    private fun cellX(tableX: Float): Float {
        val end = tableView.width - tableView.paddingRight - 1
        return if (end < tableView.paddingLeft) tableX else tableX.coerceIn(tableView.paddingLeft.toFloat(), end.toFloat())
    }

    private fun moveHold(origin: CharRow, x: Float, y: Float) {
        if (peek != Peek.HOLDING || origin !== holdOrigin) return
        val tableX = cellX(origin.left + origin.translationX + x)
        val tableY = (origin.top + origin.translationY + y).coerceIn(tableView.paddingTop + origin.height / 2f, (tableView.height - tableView.underlapBottom - 1).toFloat())
        val held = tableView.findViewHolderForAdapterPosition(heldRow)?.itemView as? CharRow
        if (held != null && held.isNearCell(heldColumn, tableX - held.left - held.translationX, tableY - held.top - held.translationY)) return
        if (isOverDeleteKey(tableX, tableY)) return
        val target = tableView.findChildViewUnder(tableX, tableY) as? CharRow ?: return
        val column = target.indexAt(tableX - target.left - target.translationX)
        if (column !in 0 until target.cellCount) return
        val position = tableView.getChildAdapterPosition(target)
        if (position == RecyclerView.NO_POSITION || (position == heldRow && column == heldColumn)) return
        target.previewCell(column, owner = origin)
        KeyFeedback.tick(origin)
        lessons.done(KeyboardLessons.SLIDE)
        holdCell(target, position, column)
    }

    private fun isOverDeleteKey(tableX: Float, tableY: Float): Boolean {
        hitRect.set(0, 0, 0, 0)
        offsetDescendantRectToMyCoords(tableView, hitRect)
        return isInside(deleteKey, hitRect.left + tableX, hitRect.top + tableY)
    }

    private fun holdCell(row: CharRow, position: Int, column: Int) {
        heldRow = position
        heldColumn = column
        heldCode = row.codePointAt(column).value
        syncMarks()
        val sequence = sequences.textOf(heldCode)
        if (sequence != null) {
            cancelLookup()
            showSequencePeek(sequence, heldCode)
            return
        }
        lookup(heldCode)
        val ready = lookupChar
        if (ready != null && lookupCode == heldCode) showPeek(ready)
    }

    private fun liftHold() {
        if (peek != Peek.HOLDING) return
        holdOrigin?.let { keyPreview.hide(it, animate = true) }
        holdOrigin = null
        if (!header.isPeeking && !isLookingUp(heldCode)) {
            endPeek()
            return
        }
        peek = Peek.LINGERING
        syncMarks()
    }

    private fun syncMarks() {
        val ring = peek != Peek.HOLDING
        for (index in 0 until tableView.childCount) {
            val row = tableView.getChildAt(index) as? CharRow ?: continue
            if (heldRow >= 0 && tableView.getChildAdapterPosition(row) == heldRow) row.setMark(heldColumn, ring) else row.clearMark()
        }
    }

    private fun lookup(codePoint: Int) {
        if (codePoint == lookupCode || SequenceCells.isSequence(codePoint)) return
        lookupJob?.cancel()
        lookupJob = null
        lookupCode = codePoint
        if (unicodeStorage.loadedData != null) {
            lookupChar = unicodeStorage.loadedCharObj(CodePoint(codePoint))
            return
        }
        lookupChar = null
        lookupJob = launch {
            val char = unicodeStorage.getCharObj(CodePoint(codePoint))
            if (lookupCode != codePoint) return@launch
            lookupChar = char
            if (typedEcho.isAwaiting(codePoint)) {
                val isInTime = typedEcho.take(codePoint, SystemClock.uptimeMillis())
                if (char != null && isInTime && !isHoldPeek) showEcho(char) else endEcho()
                return@launch
            }
            if (peek == Peek.IDLE || heldCode != codePoint) return@launch
            when {
                char != null -> showPeek(char)
                peek != Peek.HOLDING -> endPeek()
            }
        }
    }

    private fun isLookingUp(codePoint: Int): Boolean = lookupCode == codePoint && lookupJob?.isActive == true

    private fun cancelLookup() {
        lookupJob?.cancel()
        lookupJob = null
        lookupCode = -1
        lookupChar = null
    }

    private fun showPeek(char: CharObj) {
        header.peek(char, labels[CodePoint(char.codePointRaw)])
        revealStar()
    }

    private fun showSequencePeek(text: String, cell: Int) {
        val data = unicodeStorage.loadedData
        val name = data?.let { FavoriteText.name(text) { codePoint -> it.name(codePoint) } } ?: text
        header.peekSequence(text, name, FavoriteText.shortCode(text), FavoriteText.codes(text), cell)
        revealStar()
    }

    private fun revealStar() {
        menuButtonFade.hide()
        starSlot.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_AUTO
        syncStar(animate = false)
        starSlot.visibility = VISIBLE
        slotSpring.stiffness = SLOT_IN_STIFFNESS
        slotSpring.animateTo(1f)
    }

    private fun typeChar(codePoint: CodePoint, echoes: Boolean) {
        val isCommitted = delegate.onChar(codePoint)
        if (isCommitted && !isLineBreak(codePoint.value)) {
            recentsStale = true
            maybeRefreshRecents()
        }
        val isTyped = isCommitted && !isPasswordField
        val label = labels[codePoint]?.takeIf { isTyped && TypedEcho.echoes(codePoint.value, it) }
        if (label == null) {
            endEcho()
            return
        }
        speak(codePoint, label)
        if (echoes) echo(codePoint.value) else endEcho()
    }

    private fun echo(codePoint: Int) {
        lookup(codePoint)
        val ready = lookupChar
        when {
            ready != null && lookupCode == codePoint -> showEcho(ready)
            isLookingUp(codePoint) -> {
                typedEcho.await(codePoint, SystemClock.uptimeMillis())
                if (peek == Peek.ECHO) typedEcho.restart()
            }
            else -> endEcho()
        }
    }

    private fun showEcho(char: CharObj) {
        if (peek != Peek.ECHO) {
            setMenuOpen(false, animate = false)
            menuButtonFade.hide()
            peek = Peek.ECHO
        }
        header.peek(char, labels[CodePoint(char.codePointRaw)], announce = false)
        typedEcho.restart()
    }

    private fun endEcho() {
        if (peek == Peek.ECHO) endPeek() else typedEcho.clear()
    }

    private fun speak(codePoint: CodePoint, label: String) {
        if (!accessibility.isTouchExplorationEnabled) return
        if (unicodeStorage.loadedData != null) {
            typedStatus.say(typedAnnouncement(context, spokenName(unicodeStorage.loadedCharObj(codePoint)?.name, label)))
            return
        }
        launch { typedStatus.say(typedAnnouncement(context, spokenName(unicodeStorage.getCharObj(codePoint)?.name, label))) }
    }

    private val isHoldPeek: Boolean
        get() = peek != Peek.IDLE && peek != Peek.ECHO

    private fun endPeek(snap: Boolean = false, animateMenu: Boolean = !snap) {
        typedEcho.clear()
        holdOrigin?.let { keyPreview.hide(it) }
        holdOrigin = null
        if (heldRow >= 0 || heldCode >= 0) {
            heldRow = -1
            heldColumn = -1
            heldCode = -1
            syncMarks()
        }
        if (peek != Peek.IDLE) {
            peek = Peek.IDLE
            header.endPeek()
            starSlot.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            if (starButton.isPressed) starButton.cancelTouches()
        }
        if (snap) {
            slotSpring.snapTo(0f)
        } else if (slotSpring.target != 0f) {
            slotSpring.stiffness = SLOT_OUT_STIFFNESS
            slotSpring.animateTo(0f)
        }
        menuButtonFade.show(animate = animateMenu)
    }

    private fun applySlot(progress: Float) {
        val scale = SLOT_MIN_SCALE + (1f - SLOT_MIN_SCALE) * progress
        starSlot.alpha = progress
        starSlot.scaleX = scale
        starSlot.scaleY = scale
    }

    private fun settleSlot() {
        if (starSlot.alpha == 0f) starSlot.visibility = INVISIBLE
    }

    private fun syncStar(animate: Boolean) {
        val checked = isHoldPeek && isFavorite(header.peekedCodePoint)
        if (starButton.isChecked == checked && starSlot.visibility == VISIBLE) return
        starButton.isChecked = checked
        val progress = if (checked) 1f else 0f
        if (animate) starButton.animateIconProgress(progress) else starButton.snapIconProgress(progress)
    }

    private fun toggleHeldFavorite() {
        if (peek == Peek.IDLE || !header.isPeeking || header.peekedCodePoint != heldCode) return
        val cell = header.peekedCodePoint
        val text = sequences.textOf(cell) ?: CodePoint(cell).char
        val adding = !isFavorite(cell)
        landingCodePoint = if (adding) cell else -1
        if (adding) favoriteRepository.taught = true
        when (favoriteRepository.toggle(text)) {
            FavoriteToggle.ADDED -> {
                lessons.done(KeyboardLessons.STAR)
                starButton.pop()
            }
            FavoriteToggle.FULL -> {
                landingCodePoint = -1
                starButton.shake()
                header.nameOverride = favoritesFull
            }
            else -> Unit
        }
    }

    private fun isFavorite(cell: Int): Boolean {
        val sequence = sequences.textOf(cell) ?: return favoriteRepository.contains(cell)
        return favoriteRepository.indexOf(sequence) >= 0
    }

    private fun typeSequence(text: String) {
        endEcho()
        delegate.onText(text)
    }

    private fun ensureTable(): Boolean {
        if (tableController.isCurrent() || loadJob?.isActive == true) return false
        if (tableController.loadCache()) {
            loader.animate().cancel()
            content.removeView(loader)
            return true
        }
        val showAll = userConfig.showUnsupportedChars
        if (tableController.totalChars == 0) showLoader()
        loadJob = launch {
            tableController.loadPreview(0)
            adapter.notifyDataSetChanged()
            hideLoader()
            if (tableController.loadChars() == TableController.LoadResult.ABORTED) return@launch
            if (showAll != userConfig.showUnsupportedChars) return@launch
            adapter.notifyDataSetChanged()
            tableController.loadBlocks()
            updateTopRows(notify = true)
            updateTitle()
            bindStylesTable(isLoading = false)
        }
        return false
    }

    private fun showLoader() {
        loader.animate().cancel()
        loader.alpha = 1f
        if (loader.parent != null) return
        loaderShownAt = SystemClock.uptimeMillis()
        content.addView(loader, frameParams(matchParent, matchParent))
    }

    private fun hideLoader() {
        if (loader.parent != null) loader.fadeOutLoader(loaderShownAt) { content.removeView(loader) }
    }

    private fun placeLoader() {
        val row = rowHeight()
        val freeRows = visibleRows - topRows
        loader.visibility = if (freeRows > 0) VISIBLE else INVISIBLE
        if (freeRows <= 0) return
        val top = headerHeight + topRows * row
        loader.measure(
            MeasureSpec.makeMeasureSpec(content.width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(freeRows * row, MeasureSpec.EXACTLY),
        )
        loader.layout(0, top, content.width, top + freeRows * row)
    }

    private fun bindStylesTable(isLoading: Boolean = loadJob?.isActive == true) {
        val view = stylesView ?: return
        val isLoaded = !isLoading && tableController.isCurrent()
        view.setTable(shown = shownTable(isLoading), table = if (isLoaded) tableController.tableChars.storage else null)
    }

    private fun findInTable(codePoint: Int) {
        if (panel != Panel.STYLES || loadJob?.isActive == true || !tableController.isCurrent()) return
        val index = tableController.tableChars.storage.binarySearch(codePoint)
        if (index < 0) return
        setPanel(null, focus = header)
        tableView.stopScroll()
        tableView.scrollToPositionTop(topRows + table.keyboardIndex(index) / spanCount)
        val block = tableController.getBlock(index) ?: return
        header.title = block.name
        val position = tableController.blocks.indexOf(block)
        rolledIndex = if (position < 0) -1 else leadingSections() + position
    }

    private fun shownTable(isLoading: Boolean = loadJob?.isActive == true): IntArray? =
        if (isLoading || userConfig.showUnsupportedChars || !tableController.isCurrent()) null else tableController.tableChars.storage

    private fun updateTopRows(notify: Boolean) {
        topRowsDirty = false
        val oldLeading = leadingSections()
        val oldRows = topRows
        val oldChars = topRowChars
        val wasAtTop = notify && tableView.firstVisibleRow == 0 && tableView.firstVisibleRowOffset == 0
        filterTable = shownTable(isLoading = false)
        filterLabels = labels
        val result = KeyboardTopRows.compose(
            favorites = sequences.cells(favoriteRepository.entries()),
            recents = recents.storage,
            starters = starters,
            filter = favoritesFilter,
            recentsFilter = recentsFilter,
            recentLimit = spanCount * maxRecentRows,
            recentsEnabled = userConfig.recentsEnabled,
            favoritesHint = isHintRequested || KeyboardTopRows.teachesFavorites(favoriteRepository.taught, favoriteRepository.hintDays),
        )
        topFavorites = result.favorites
        topRecents = result.recents
        isSuggested = result.isSuggested
        showsHint = result.showsHint
        favoriteRows = if (showsHint) 1 else rowCount(topFavorites.size)
        topRows = favoriteRows + rowCount(topRecents.size)
        topRowChars = Array(topRows) { row ->
            if (showsHint && row == 0) return@Array HINT_ROW
            if (row < favoriteRows) topFavorites.gridRow(row, spanCount) else topRecents.gridRow(row - favoriteRows, spanCount)
        }
        if (heldRow >= 0) remapHeld(oldRows)
        if (leadingSections() != oldLeading) rolledIndex = -1
        if (!notify) return
        for (row in 0 until minOf(oldRows, topRows)) {
            if (!oldChars[row].storage.contentEquals(topRowChars[row].storage)) adapter.notifyItemChanged(row)
        }
        if (topRows > oldRows) adapter.notifyItemRangeInserted(oldRows, topRows - oldRows)
        if (topRows < oldRows) adapter.notifyItemRangeRemoved(topRows, oldRows - topRows)
        if (wasAtTop) tableView.scrollToPositionTop(0)
        if (heldRow >= 0 || heldCode >= 0) syncMarks()
    }

    private fun remapHeld(oldRows: Int) {
        if (heldRow >= oldRows) {
            heldRow += topRows - oldRows
            return
        }
        val cell = KeyboardTopRows.locate(heldCode, topFavorites, topRecents, favoriteRows, spanCount)
        heldRow = if (cell < 0) -1 else cell / spanCount
        heldColumn = if (cell < 0) -1 else cell % spanCount
    }

    private fun requestHint() {
        isHintRequested = true
        updateTopRows(notify = true)
    }

    private fun maybeRefreshRecents() {
        if (!recentsStale) return
        if (!KeyboardTopRows.shouldRefreshRecents(recentsStale, areTopRowsShown(), isTouching, tableView.scrollState == RecyclerView.SCROLL_STATE_IDLE)) return
        refreshRecents()
    }

    private fun refreshRecents() {
        recentsStale = false
        recents = recentRepository.getRecents()
        applyTopRowsChange()
    }

    private fun areTopRowsShown(): Boolean {
        if (tableGroup.visibility == GONE) return false
        if (isBlocksOpen || tableView.isLayoutRequested) return true
        if (topRows == 0) return !tableView.canScrollVertically(-1)
        if (tableView.firstVisibleRow in 0 until topRows) return true
        val lastTopRow = tableView.layoutManager?.findViewByPosition(topRows - 1) ?: return false
        return lastTopRow.bottom > 0
    }

    private fun applyTopRowsChange() {
        updateTopRows(notify = true)
        val landing = landingCodePoint
        landingCodePoint = -1
        if (landing >= 0) tableView.doOnPreDraw { highlightLanding(landing) }
        if (isTitlePending) return
        isTitlePending = true
        tableView.doOnPreDraw {
            isTitlePending = false
            updateTitle()
        }
    }

    private fun highlightLanding(codePoint: Int) {
        val index = topFavorites.indexOf(codePoint)
        if (index < 0) return
        val column = index % spanCount
        val row = tableView.findViewHolderForLayoutPosition(index / spanCount)?.itemView as? CharRow ?: return
        if (row.indexOf(CodePoint(codePoint)) == column) row.highlightChar(column)
    }

    private fun rowCount(chars: Int) = (chars + spanCount - 1) / spanCount

    private fun followFocus(codePoint: CodePoint, source: CharRow) {
        tableView.doOnPreDraw {
            val favorite = topFavorites.indexOf(codePoint.value)
            val index = if (favorite >= 0) favorite else topRecents.indexOf(codePoint.value)
            if (index < 0) return@doOnPreDraw
            val row = if (favorite >= 0) index / spanCount else favoriteRows + index / spanCount
            val column = index % spanCount
            val target = tableView.findViewHolderForLayoutPosition(row)?.itemView as? CharRow ?: return@doOnPreDraw
            if (target.indexOf(codePoint) != column) return@doOnPreDraw
            if (target !== source) source.clearCellFocus()
            target.focusCell(column)
        }
    }

    private fun recentsLabel() = if (isSuggested) suggestedTitle else recentsTitle

    private fun titleOf(row: Int): String? = when {
        row < favoriteRows -> favoritesTitle
        row < topRows -> recentsLabel()
        else -> null
    }

    private fun updateTitle() {
        val row = tableView.firstVisibleRow
        if (row < 0) return
        val title = titleOf(row) ?: currentBlock()?.name ?: return
        if (title != header.title) rolledIndex = -1
        header.title = title
    }

    private fun currentBlock(): Block? = blockAt(tableView.firstVisibleRow)

    private fun blockAt(row: Int): Block? {
        if (row < topRows) return null
        val table = table
        val first = (row - topRows) * spanCount
        return tableController.getBlock(table.tableIndex(first + spanCount - 1)) ?: tableController.getBlock(table.tableIndex(first))
    }

    private fun currentBlocksIndex(leading: Int, blocks: Array<Block>): Int {
        val row = tableView.firstVisibleRow
        return when {
            row < favoriteRows -> 0
            row < topRows -> leading - 1
            else -> {
                val block = currentBlock() ?: return leading
                val index = blocks.indexOf(block)
                if (index < 0) -1 else leading + index
            }
        }
    }

    private fun leadingSections(): Int = BlockRoll.leadingSections(topRows, favoriteRows)

    private fun snapshotSections() {
        rollLeading = leadingSections()
        rollBlocks = tableController.blocks
    }

    private fun refreshedSection(): Int {
        val section = currentSection()
        if (!recentsStale) return section
        val oldLeading = leadingSections()
        refreshRecents()
        return BlockRoll.shiftedSection(section, oldLeading, leadingSections())
    }

    private fun currentSection(): Int {
        val leading = leadingSections()
        val blocks = tableController.blocks
        return if (rolledIndex in 0 until leading + blocks.size) rolledIndex else currentBlocksIndex(leading, blocks)
    }

    private fun sectionName(section: Int): String = when {
        section == 0 -> favoritesTitle
        section < rollLeading -> recentsLabel()
        else -> rollBlocks.getOrNull(section - rollLeading)?.name.orEmpty()
    }

    private fun sectionRow(section: Int): Int {
        val block = rollBlocks.getOrNull(section - rollLeading)
        return BlockRoll.rowOf(section, rollLeading, favoriteRows, topRows, if (block == null) 0 else blockStart(block), spanCount)
    }

    private fun blockStart(block: Block): Int = table.keyboardIndex(tableController.getPosition(block))

    private fun canRollBlocks(ignoringPeek: Boolean = false): Boolean =
        (ignoringPeek || !isHoldPeek) && panel == null && !isBlocksOpen && !isMenuOpen &&
            !resize.isActive && loadJob?.isActive != true && tableController.blocks.isNotEmpty()

    private fun jumpTo(section: Int) {
        tableView.scrollToPositionTop(sectionRow(section))
        if (jumpPending) return
        jumpPending = true
        tableView.doOnPreDraw { jumpPending = false }
    }

    private fun landOn(section: Int) {
        header.title = sectionName(section)
        if (section == 0 && favoriteRows == 0) {
            if (isTouching) {
                isHintRequested = true
                topRowsDirty = true
            } else {
                requestHint()
            }
        }
        rolledIndex = section
        rollBlocks.getOrNull(section - rollLeading)?.let { markLanding(it) }
    }

    private fun markLanding(block: Block) {
        val table = table
        val start = blockStart(block)
        val column = BlockRoll.landingColumn(start, table.keyboardIndex(table.storage.lowerBound(block.end + 1)), spanCount)
        if (column < 0) return
        val row = topRows + start / spanCount
        val codePoint = table.storage[table.tableIndex(start)]
        tableView.doOnPreDraw {
            val target = tableView.findViewHolderForLayoutPosition(row)?.itemView as? CharRow ?: return@doOnPreDraw
            if (column < target.cellCount && target.codePointAt(column).value == codePoint) target.flashRing(column)
        }
    }

    private fun setBlocksOpen(open: Boolean, animate: Boolean = true) {
        if (open == isBlocksOpen) {
            if (!animate) blocksSpring.snapTo(if (open) 1f else 0f)
            return
        }
        if (open) {
            val blockList = tableController.blockList
            if (blockList.blocks.isEmpty()) return
            setMenuOpen(false)
            endPeek(snap = true)
            tableView.stopScroll()
            val section = refreshedSection()
            snapshotSections()
            val shownLabels = labels
            val leading = ArrayList<LeadingBlock>(rollLeading)
            leading += LeadingBlock.of(LeadingBlock.FAVORITES_ID, favoritesTitle, topFavorites, shownLabels) { !SequenceCells.isSequence(it) }
            if (rollLeading > 1) leading += LeadingBlock.of(LeadingBlock.RECENTS_ID, recentsLabel(), topRecents, shownLabels)
            blocksView.show(blockList, leading, section, content.height - headerHeight - blocksView.underlapBottom)
        }
        isBlocksOpen = open
        delegate.onBackTargetChanged()
        header.isExpanded = open
        blocksView.isInteractive = open
        blocksView.visibility = VISIBLE
        tableView.visibility = VISIBLE
        syncGridAccessibility()
        val target = if (open) 1f else 0f
        if (animate) {
            setFadeLayer(LAYER_TYPE_HARDWARE, blocksView, tableView)
            blocksSpring.animateTo(target)
        } else {
            blocksSpring.snapTo(target)
        }
    }

    private fun applyBlocks(progress: Float) {
        blocksView.alpha = progress
        blocksView.translationY = (progress - 1f) * blocksShift
        header.openProgress = progress
        applyGridAlpha()
    }

    private fun applyGridAlpha() {
        tableView.alpha = (1f - blocksSpring.value) * (1f - menuSpring.value)
        if (isUnderlapping) content.invalidate()
    }

    private fun syncGridAccessibility() {
        tableView.importantForAccessibility = if (isBlocksOpen || isMenuOpen) IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }

    private fun settleGrid() {
        if (blocksSpring.isRunning || menuSpring.isRunning) return
        blocksView.visibility = if (isBlocksOpen) VISIBLE else INVISIBLE
        menu.visibility = if (isMenuOpen) VISIBLE else INVISIBLE
        tableView.visibility = if (isBlocksOpen || isMenuOpen) INVISIBLE else VISIBLE
        setFadeLayer(LAYER_TYPE_NONE, blocksView, menu, tableView)
    }

    private fun panelView(target: Panel): View = when (target) {
        Panel.SEARCH -> searchView ?: KeyboardSearchView(
            context,
            SearchController(unicodeStorage, recentRepository, favoriteRepository),
            unicodeStorage,
            favoriteRepository,
            { labels },
            this,
            keyPreview,
            spanCount,
            ::searchRows,
            lessons,
            modeKeys.spacer(),
            searchDelegate,
        ).also {
            searchView = it
            addPanelView(it)
        }

        Panel.STYLES -> stylesView ?: KeyboardStylesView(
            context,
            stylesController,
            userConfig,
            keyPreview,
            panelRowHeight,
            spanCount,
            modeKeys.spacer(),
            stylesDelegate,
        ).also {
            stylesView = it
            it.setEnterAction(enterDescription, enterIcon, animate = false)
            addPanelView(it)
        }
    }

    private fun addPanelView(view: View) {
        view.visibility = GONE
        view.alpha = 0f
        stage.addView(view, stage.indexOfChild(modeKeys), frameParams(matchParent, wrapContent, gravity = Gravity.BOTTOM))
    }

    private fun existingView(target: Panel?): View? = when (target) {
        Panel.SEARCH -> searchView
        Panel.STYLES -> stylesView
        null -> null
    }

    private fun contentOf(target: Panel): KeyboardPanel = panelView(target) as KeyboardPanel

    private fun setPanel(target: Panel?, animate: Boolean = true, focus: View? = null) {
        if (target != Panel.STYLES) keyPopup.close()
        if (target == panel) {
            if (!animate) panelSpring.snapTo(if (target != null) 1f else 0f)
            return
        }
        val previous = panel
        val fading = shownPanel
        if (target != null && fading != null && fading != target) {
            finishPanelSwap()
            val content = contentOf(fading)
            content.isInteractive = false
            if (previous != null) content.close() else content.reset()
            replacedPanel = fading
            replacedAlpha = panelView(fading).alpha
            panelSpring.velocity = 0f
            panelSwapSpring.value = 0f
            panelSwapSpring.animateTo(1f)
        }
        if (target != null) shownPanel = target
        val active = shownPanel ?: return
        panel = target
        modeKeys.select(target, animate)
        delegate.onBackTargetChanged()
        val view = panelView(active)
        val content = view as KeyboardPanel
        modeKeys.traverseBefore(if (target != null) content.bottomStart else spaceKey)
        if (target != null) {
            bandRouter.cancel()
            header.cancelRoll()
            tableGroup.cancelTouches()
            finishResize(animate = false)
            endPeek(snap = true)
            tableView.stopScroll()
            if (target == Panel.SEARCH) ensureSearch()
            if (target == Panel.STYLES) bindStylesTable()
            content.isInteractive = true
            content.open()
        } else {
            content.isInteractive = false
            content.close()
            if (animate && focus != null) focusLater(focus)
        }
        view.visibility = VISIBLE
        tableGroup.visibility = VISIBLE
        val progress = if (target != null) 1f else 0f
        if (animate) {
            setFadeLayer(LAYER_TYPE_HARDWARE, view, tableGroup)
            panelSpring.animateTo(progress)
        } else {
            panelSpring.snapTo(progress)
        }
    }

    private fun ensureSearch() {
        if (isSearchEnsured) return
        isSearchEnsured = true
        unicodeStorage.search.ensure(resources.openRawResource(R.raw.annotations))
        unicodeStorage.search.start()
    }

    @SuppressLint("AccessibilityFocus")
    private fun focusLater(view: View) {
        if (!accessibility.isTouchExplorationEnabled) return
        view.post { if (view.isShown) view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
    }

    private fun applyPanel(progress: Float) {
        tableGroup.alpha = ((CROSSFADE_END - progress) / (CROSSFADE_END - CROSSFADE_START)).coerceIn(0f, 1f)
        val swap = panelSwapSpring.value
        existingView(shownPanel)?.alpha = ((progress - CROSSFADE_START) / (CROSSFADE_END - CROSSFADE_START)).coerceIn(0f, 1f) * swap
        existingView(replacedPanel)?.alpha = replacedAlpha * (1f - swap)
        stage.invalidate()
        invalidate()
    }

    private fun finishPanelSwap() {
        val replaced = replacedPanel ?: return
        replacedPanel = null
        panelSwapSpring.cancel()
        panelSwapSpring.value = 1f
        panelSwapSpring.target = 1f
        val view = existingView(replaced) ?: return
        view.visibility = GONE
        view.alpha = 0f
        setFadeLayer(LAYER_TYPE_NONE, view)
        applyPanel(panelSpring.value)
    }

    private fun settlePanel() {
        finishPanelSwap()
        val open = panel
        for (target in Panel.entries) {
            val view = existingView(target) ?: continue
            view.visibility = if (target == open) VISIBLE else GONE
            setFadeLayer(LAYER_TYPE_NONE, view)
        }
        tableGroup.visibility = if (open != null) GONE else VISIBLE
        setFadeLayer(LAYER_TYPE_NONE, tableGroup)
        if (open != null) {
            setBlocksOpen(false, animate = false)
            setMenuOpen(false, animate = false)
            return
        }
        val closed = shownPanel ?: return
        shownPanel = null
        contentOf(closed).reset()
    }

    private fun setFadeLayer(type: Int, vararg views: View?) {
        for (view in views) if (view != null && view.layerType != type) view.setLayerType(type, null)
    }

    private fun revealHeight(): Int {
        if (resize.isActive) return resize.model.revealHeight(tableGroup.height, resize.liveRows).coerceIn(0, stage.height)
        val view = existingView(shownPanel) ?: return stage.height
        if (view.visibility == GONE || tableGroup.visibility == GONE) return stage.height
        val progress = panelSpring.value
        return (tableGroup.height + (view.height - tableGroup.height) * progress).toInt().coerceIn(0, stage.height)
    }

    fun restingInsetOffset(): Int {
        if (resize.isActive) return resize.model.insetOffset(stage.height, tableGroup.height, resize.committedRows)
        val view = existingView(shownPanel) ?: return 0
        if (view.visibility == GONE || tableGroup.visibility == GONE) return 0
        return stage.height - (if (panel != null) view.height else tableGroup.height)
    }

    private fun surfaceTop(): Float = (column.top + stage.top + stage.height - revealHeight()).toFloat()

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, surfaceTop(), width.toFloat(), height.toFloat(), backgroundPaint)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val top = surfaceTop()
        canvas.drawRect(0f, top, width.toFloat(), top + edgeWidth, edgePaint)
        keyPopup.draw(canvas)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            resizeGesture = when {
                !resize.isResizing -> RESIZE_NONE
                isOnResizeButton(event.x, event.y) -> RESIZE_BUTTON
                else -> RESIZE_DRAG
            }
        }
        if (resizeGesture != RESIZE_NONE) {
            resize.onTouchEvent(event)
            if (resizeGesture == RESIZE_BUTTON) {
                if (resize.isDragging) {
                    resizeGesture = RESIZE_DRAG
                    val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                } else {
                    super.dispatchTouchEvent(event)
                }
            }
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) resizeGesture = RESIZE_NONE
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) isConsumingDismiss = endsEchoAtMenu(event)
        if (isConsumingDismiss) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) isConsumingDismiss = false
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            isTouching = true
            isHoldGesture = false
            sidePointer = MotionEvent.INVALID_POINTER_ID
            trackDown(event)
            headerDownIsFirst = isInside(header, event.x, event.y)
            if (!headerDownIsFirst) header.finishSettle()
            isConsumingHeader = startsHeaderDismiss(event)
            isHeaderDismissDecided = false
        }
        val handled = when {
            sidePointer != MotionEvent.INVALID_POINTER_ID || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN -> routeSidePointer(event)
            else -> dispatchHeld(event)
        }
        if (topRowsDirty && !isTouching) applyTopRowsChange()
        if (!isTouching) maybeRefreshRecents()
        return handled
    }

    private fun dispatchHeld(event: MotionEvent): Boolean = if (isConsumingHeader) {
        dismissFromHeader(event)
        true
    } else {
        beforeDispatch(event)
        bandRouter.dispatch(event)
    }

    private val holdsGesture: Boolean
        get() = isConsumingHeader || bandRouter.holdsGesture

    private fun routeSidePointer(event: MotionEvent): Boolean {
        val index = event.actionIndex
        if (sidePointer == MotionEvent.INVALID_POINTER_ID) {
            if (!holdsGesture || !isOnBottomKeys(event.getX(index), event.getY(index))) return dispatchHeld(event)
            sidePointer = event.getPointerId(index)
            sideDownTime = event.eventTime
            dispatchSide(event, index, MotionEvent.ACTION_DOWN)
            return true
        }
        val side = event.findPointerIndex(sidePointer)
        val main = event.findPointerIndex(downPointer)
        if (!holdsGesture || side < 0 || main < 0) {
            sidePointer = MotionEvent.INVALID_POINTER_ID
            return dispatchHeld(event)
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                dispatchSide(event, side, MotionEvent.ACTION_MOVE)
                dispatchMain(event, main, MotionEvent.ACTION_MOVE)
            }
            MotionEvent.ACTION_POINTER_UP -> when (index) {
                side -> {
                    dispatchSide(event, side, MotionEvent.ACTION_UP)
                    sidePointer = MotionEvent.INVALID_POINTER_ID
                }
                main -> {
                    sidePointer = MotionEvent.INVALID_POINTER_ID
                    dispatchMain(event, main, MotionEvent.ACTION_UP)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                dispatchSide(event, side, MotionEvent.ACTION_CANCEL)
                sidePointer = MotionEvent.INVALID_POINTER_ID
                dispatchHeld(event)
            }
        }
        return true
    }

    private fun dispatchSide(event: MotionEvent, index: Int, action: Int) {
        val single = obtainSinglePointer(event, index, action, sideDownTime)
        sideLastCoords.copyFrom(sideCoords[0])
        super.dispatchTouchEvent(single)
        single.recycle()
    }

    private fun releaseSide(source: Int) {
        if (sidePointer == MotionEvent.INVALID_POINTER_ID) return
        sideProperties[0].clear()
        sideProperties[0].id = sidePointer
        sideProperties[0].toolType = MotionEvent.TOOL_TYPE_FINGER
        sideCoords[0].copyFrom(sideLastCoords)
        val up = MotionEvent.obtain(sideDownTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, 1, sideProperties, sideCoords, 0, 0, 1f, 1f, 0, 0, source, 0)
        sidePointer = MotionEvent.INVALID_POINTER_ID
        super.dispatchTouchEvent(up)
        up.recycle()
    }

    private fun dispatchMain(event: MotionEvent, index: Int, action: Int) {
        val single = obtainSinglePointer(event, index, action, event.downTime)
        if (isConsumingHeader) dismissFromHeader(single) else bandRouter.dispatch(single)
        single.recycle()
    }

    private fun obtainSinglePointer(event: MotionEvent, index: Int, action: Int, downTime: Long): MotionEvent {
        event.getPointerProperties(index, sideProperties[0])
        event.getPointerCoords(index, sideCoords[0])
        return MotionEvent.obtain(
            downTime, event.eventTime, action, 1, sideProperties, sideCoords,
            event.metaState, event.buttonState, 1f, 1f, event.deviceId, 0, event.source, event.flags,
        )
    }

    private fun dispatchToChildren(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) releaseSide(event.source)
        return super.dispatchTouchEvent(event) || keepsUnclaimedDown(event)
    }

    private fun keepsUnclaimedDown(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_DOWN) return false
        if (peek == Peek.PENDING) return true
        isTouching = false
        return false
    }

    private fun endsEchoAtMenu(event: MotionEvent): Boolean {
        if (peek != Peek.ECHO || !isInside(menuButton, event.x, event.y, visibleOnly = false)) return false
        endPeek()
        return true
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        restoredPlace.onGridLayout(tableView.isShown && !tableView.isLayoutRequested, tableView.firstVisibleRow)
        applyResizeFrame()
    }

    private fun startsHeaderDismiss(event: MotionEvent): Boolean =
        peek == Peek.LINGERING && !isInside(starSlot, event.x, event.y) && isInside(headerFrame, event.x, event.y)

    private fun dismissFromHeader(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (!isHeaderDismissDecided && isPastSlop(event)) {
                isHeaderDismissDecided = true
                if (!handOffToRoll(event)) endPeek()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isConsumingHeader = false
                isTouching = false
                endPeek()
            }
        }
    }

    private fun handOffToRoll(event: MotionEvent): Boolean {
        if (event.pointerCount != 1 || event.getPointerId(0) != downPointer) return false
        if (abs(event.x - downX) <= abs(event.y - downY) || !isInRollZone(downX, downY) || !canRollBlocks(ignoringPeek = true)) return false
        endPeek(snap = true, animateMenu = true)
        isConsumingHeader = false
        headerDownIsFirst = true
        val down = obtainFingerDown(event.downTime, downPointer, downX, downY, event.source)
        beforeDispatch(down)
        bandRouter.dispatch(down)
        down.recycle()
        bandRouter.dispatch(event)
        return true
    }

    private fun isInRollZone(x: Float, y: Float): Boolean {
        if (!isInside(header, x, y)) return false
        val local = x - hitRect.left
        val start = maxOf(header.leadingInset, (menuButton.right - header.left).toFloat())
        return local >= start && local <= header.width - header.trailingInset
    }

    private fun beforeDispatch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (peek == Peek.IDLE) return
                if (peek == Peek.ECHO) {
                    val keepsEcho = !isInside(headerRow, event.x, event.y) && (isOnBottomKeys(event.x, event.y) || isInside(content, event.x, event.y))
                    if (!keepsEcho) endPeek()
                    return
                }
                when {
                    isInside(starSlot, event.x, event.y) -> peek = Peek.LINGERING
                    isOnBottomKeys(event.x, event.y) -> endPeek()
                    else -> peek = Peek.PENDING
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (header.isRolling) header.endRoll()
                headerDownIsFirst = false
                if (jumpPending) flushJump()
                val index = event.actionIndex
                when (peek) {
                    Peek.PENDING -> endPeek()
                    Peek.HOLDING -> if (!isInside(starSlot, event.getX(index), event.getY(index))) endPeek()
                    else -> Unit
                }
            }
            MotionEvent.ACTION_MOVE -> if ((peek == Peek.PENDING || peek == Peek.ECHO) && isPastSlop(event)) endPeek()
            MotionEvent.ACTION_UP -> {
                keyPreview.hide(animate = true)
                isTouching = false
                isHoldGesture = false
                stylesView?.endTouchPeek()
                when (peek) {
                    Peek.HOLDING -> liftHold()
                    Peek.ECHO -> typedEcho.restart()
                    Peek.PENDING -> endPeek(snap = isInside(modeKeys, event.x, event.y))
                    else -> Unit
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                keyPreview.hide()
                isTouching = false
                isHoldGesture = false
                stylesView?.endTouchPeek()
                endPeek()
            }
        }
    }

    private fun flushJump() {
        jumpPending = false
        if (!tableView.isLayoutRequested || !tableView.isLaidOut) return
        tableView.measure(MeasureSpec.makeMeasureSpec(tableView.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(tableView.height, MeasureSpec.EXACTLY))
        tableView.layout(tableView.left, tableView.top, tableView.right, tableView.bottom)
    }

    private fun trackDown(event: MotionEvent) {
        downPointer = event.getPointerId(0)
        downX = event.x
        downY = event.y
    }

    private fun isPastSlop(event: MotionEvent): Boolean {
        val index = event.findPointerIndex(downPointer)
        if (index < 0) return false
        val dx = event.getX(index) - downX
        val dy = event.getY(index) - downY
        return dx * dx + dy * dy > touchSlop * touchSlop
    }

    private fun isOnBottomKeys(x: Float, y: Float): Boolean = isInside(keys, x, y) || isInside(deleteKey, x, y) || isInside(modeKeys, x, y)

    private fun isInside(view: View, x: Float, y: Float, visibleOnly: Boolean = true): Boolean {
        if (visibleOnly && view.visibility != VISIBLE) return false
        hitRect.set(0, 0, view.width, view.height)
        offsetDescendantRectToMyCoords(view, hitRect)
        return hitRect.contains(x.toInt(), y.toInt())
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        favoriteRepository.addListener(favoritesListener)
        stylesController.listener = stylesListener
        accessibility.addTouchExplorationStateChangeListener(touchExplorationListener)
        applyUnderlap()
        requestApplyInsets()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        removeCallbacks(prewarmPreview)
        if (visibility == VISIBLE) {
            post(prewarmPreview)
        } else {
            cancelPopup()
            header.cancelRoll()
        }
    }

    override fun onDetachedFromWindow() {
        favoriteRepository.removeListener(favoritesListener)
        if (stylesController.listener === stylesListener) stylesController.listener = null
        accessibility.removeTouchExplorationStateChangeListener(touchExplorationListener)
        keyPreview.dismiss()
        removeCallbacks(remeasureWindow)
        reset()
        super.onDetachedFromWindow()
        setPanel(null, animate = false)
        coroutineContext.cancelChildren()
    }

    interface Delegate {
        fun onChar(codePoint: CodePoint): Boolean
        fun onText(text: String): Boolean
        fun onSpace()
        fun onMoveCursor(steps: Int): Int
        fun onDelete()
        fun onEnter()
        fun onBackTargetChanged()
        fun onOpenApp(destination: AppDestination)
        val isDeviceLocked: Boolean
    }

    enum class AppDestination { FAVORITES, KEYBOARD_SETTINGS }

    private enum class Peek { IDLE, HOLDING, LINGERING, PENDING, ECHO }

    internal companion object {
        private const val VIEW_TYPE_ROW = 0
        private const val VIEW_TYPE_HINT = 1
        private val HINT_ROW = CodePointArray(0)
        const val STAR_WIDTH = 44
        private const val HEADER_HEIGHT = 44
        private const val FROST_RAMP = 8
        const val SLOT_IN_STIFFNESS = 900f
        const val SLOT_OUT_STIFFNESS = 1500f
        const val SLOT_MIN_SCALE = 0.8f
        private const val MENU_SLOT_WIDTH = 52
        private const val MENU_BUTTON_START = 8
        const val HEADER_END = 8
        private const val MENU_INSET = 40
        private const val RESIZE_NONE = 0
        private const val RESIZE_BUTTON = 1
        private const val RESIZE_DRAG = 2
        const val TABLE_PADDING = 8
        private const val TOP_ROWS_DIVIDER_INSET = 8
        private const val PANEL_STIFFNESS = 700f
        private const val PANEL_SWAP_STIFFNESS = 900f
        private const val BLOCKS_STIFFNESS = 900f
        private const val BLOCKS_SHIFT = 12
        private const val CROSSFADE_START = 0.25f
        private const val CROSSFADE_END = 0.75f
        private const val MAX_WIDTH = 800
        const val MIN_CELL = 45
        private const val MIN_SPAN = 8
        private const val MAX_SPAN = 16
    }
}
