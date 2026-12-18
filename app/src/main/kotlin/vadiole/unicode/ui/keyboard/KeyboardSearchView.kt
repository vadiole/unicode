package vadiole.unicode.ui.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.InsetDrawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import vadiole.unicode.R
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.CharObj
import vadiole.unicode.data.CodePointArray
import vadiole.unicode.data.UnicodeStorage
import vadiole.unicode.data.config.FavoriteRepository
import vadiole.unicode.data.config.FavoriteToggle
import vadiole.unicode.ui.common.CollectionView
import vadiole.unicode.ui.common.DotsLoader
import vadiole.unicode.ui.common.FloatingSurfaceDrawable
import vadiole.unicode.ui.common.IconButton
import vadiole.unicode.ui.common.ScrollEdgeDecoration
import vadiole.unicode.ui.common.SearchShadowDrawable
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.announceStatus
import vadiole.unicode.ui.common.cancelTouches
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.wrapContent
import vadiole.unicode.ui.table.search.SearchController
import vadiole.unicode.ui.table.CharRow
import vadiole.unicode.ui.table.EmojiSharpener

class KeyboardSearchView(
    context: Context,
    private val searchController: SearchController,
    private val unicodeStorage: UnicodeStorage,
    private val favoriteRepository: FavoriteRepository,
    private val labels: () -> Map<CodePoint, String>,
    private val scope: CoroutineScope,
    private val preview: KeyPreview,
    private val spanCount: Int,
    private val resultRows: () -> IntRange,
    private val lessons: KeyboardLessons,
    private val modeSpacer: View,
    private val delegate: Delegate,
) : LinearLayout(context), KeyboardPanel {
    private val edit = KeyboardQueryEdit(MAX_QUERY)
    private var query = ""
    private var searchJob: Job? = null
    private var isShowingRecents = true
    override var isInteractive = false
        set(value) {
            if (field && !value) cancelTouches()
            field = value
        }
    private var animatesResults = false
    private var shownCount = -1
    private var shownFirst: CodePoint? = null
    private val resultsShift = RESULTS_SHIFT.dp(context).toFloat()
    private val onMoreResults: (Int) -> Unit = { from ->
        val added = searchController.resultCount - from
        if (from < 0 || isShowingRecents) adapter.notifyDataSetChanged() else if (added > 0) adapter.notifyItemRangeInserted(from, added)
    }
    private val emptyCount: Int
        get() = searchController.emptySearch.let { it.favorites.size + it.recents.size }
    private val showsFallback: Boolean
        get() = !isShowingRecents && searchController.resultCount == 0 && emptyCount > 0

    private val roll = KeyRoll()
    private var cellSize = 0
    private var peek = Peek.IDLE
    private var isHoldGesture = false
    private var isConsumingDown = false
    private var holdOrigin: CharRow? = null
    private var heldPosition = -1
    private var heldCode = -1
    private var lookupCode = -1
    private var lookupChar: CharObj? = null
    private var lookupJob: Job? = null
    private val hitRect = Rect()
    private var sharpener: EmojiSharpener? = null
    private var isSharpening = false
    private val sharpened = Runnable {
        isSharpening = false
        scheduleRefineEmoji(0L)
    }
    private val refineEmoji = Runnable { refineEmoji() }
    private val favoritesFull = context.getString(R.string.favorites_full)

    private val cellDelegate = object : CharRow.Delegate {
        override fun onClick(codePoint: CodePoint, source: View, centerX: Float, centerY: Float, glyphSize: Float) {
            roll.committed()
            endPeek()
            delegate.onChar(codePoint)
        }

        override fun onLongClick(codePoint: CodePoint) = Unit

        override fun onPress(source: View) = KeyFeedback.press(source)

        override fun onPreview(source: View, owner: View, label: String, isAbbreviation: Boolean, centerX: Float, charSize: Float, inkScale: Float) =
            preview.show(source, label, isAbbreviation, centerX, 0f, charSize, inkScale, owner, keepClear = topRow, strict = peek == Peek.HOLDING)

        override fun onPressEnd(source: View, committed: Boolean) = preview.hide(source, animate = committed)

        override fun canPress(source: View): Boolean = !isHoldGesture

        override fun onPrefetch(codePoint: CodePoint) = lookup(codePoint.value)

        override fun onHoldStart(source: CharRow, index: Int) = startHold(source)

        override fun onHoldMove(source: CharRow, x: Float, y: Float) = moveHold(source, x, y)

        override fun onHoldEnd(source: CharRow, canceled: Boolean) = if (canceled) endPeek() else liftHold()

        override fun favoriteState(codePoint: CodePoint, source: View): CharRow.FavoriteState =
            if (favoriteRepository.contains(codePoint)) CharRow.FavoriteState.ON else CharRow.FavoriteState.OFF

        override fun onToggleFavorite(codePoint: CodePoint, source: View): FavoriteToggle {
            if (!favoriteRepository.contains(codePoint)) favoriteRepository.taught = true
            val result = favoriteRepository.toggle(codePoint.char)
            if (result == FavoriteToggle.ADDED && accessibility.isTouchExplorationEnabled) lessons.done(KeyboardLessons.STAR)
            return result
        }
    }

    private val adapter = object : CollectionView.Adapter() {
        override fun getItemCount(): Int =
            if (isShowingRecents || showsFallback) emptyCount else searchController.resultCount

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CollectionView.Cell {
            val cell = CharRow(context, 1, cellDelegate, typing = true, longClickDuration = KeyTiming.cellHold(), roll = roll)
            cell.tag = IntArray(1)
            cell.layoutParams = RecyclerView.LayoutParams(cellSize, cellSize)
            return CollectionView.Cell(cell)
        }

        override fun onBindViewHolder(holder: CollectionView.Cell, position: Int) {
            val cell = holder.itemView as CharRow
            sizeCell(cell)
            val codePoint = codePointAt(position)
            val storage = cell.tag as IntArray
            storage[0] = codePoint.value
            cell.characterScale = delegate.characterScale
            cell.enlargeSmallChars = delegate.enlargeSmallChars
            cell.bind(CodePointArray(storage), labels())
            if (position == heldPosition && codePoint.value == heldCode) cell.setMark(0, ring = peek != Peek.HOLDING)
            if (!isShowingRecents && !showsFallback) searchController.loadMore(position, onMoreResults)
        }

        override fun onViewRecycled(holder: CollectionView.Cell) {
            (holder.itemView as CharRow).releaseSprites()
        }
    }
    private val queryView = KeyboardQueryView(
        context,
        onTextSet = ::setQuery,
        onPlaceCaret = ::placeCaret,
    )
    private val clearButton = IconButton(
        context,
        icon = context.getDrawable(R.drawable.ic_close)!!,
        iconSize = 20.dp(context),
        size = 40.dp(context),
        iconColor = context.getColor(R.color.windowTextSecondary),
        floating = false,
        pressScale = false,
    ).apply {
        setPadding(0, 0, FIELD_INSET.dp(context), 0)
        contentDescription = context.getString(R.string.keyboard_clear)
        visibility = INVISIBLE
        setOnClickListener { setQuery("") }
    }
    private val resultsEdge = ScrollEdgeDecoration(
        horizontal = true,
        startRamp = RESULTS_EDGE.dp(context).toFloat(),
        endRamp = RESULTS_EDGE.dp(context).toFloat(),
        blurRadius = RESULTS_BLUR.dp(context).toFloat(),
    )
    private val resultsLayout = GridLayoutManager(context, KeyboardSearchSizing.SEARCH_ROWS, RecyclerView.HORIZONTAL, false)
    private val resultsView = object : CollectionView(context) {
        private val drawChildren: (Canvas) -> Unit = { super.dispatchDraw(it) }

        private var touchShift = 0f

        override fun shouldDelayChildPressedState() = false

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) touchShift = edgeShift(event.x, event.y)
            if (touchShift == 0f) return super.dispatchTouchEvent(event)
            event.offsetLocation(touchShift, 0f)
            val handled = super.dispatchTouchEvent(event)
            event.offsetLocation(-touchShift, 0f)
            return handled
        }

        private fun edgeShift(x: Float, y: Float): Float {
            val end = width - paddingRight - 1
            if (end < paddingLeft || findChildViewUnder(x, y) != null) return 0f
            val cellX = x.coerceIn(paddingLeft.toFloat(), end.toFloat())
            return if (cellX != x && findChildViewUnder(cellX, y) != null) cellX - x else 0f
        }

        override fun dispatchDraw(canvas: Canvas) = resultsEdge.drawChildren(canvas, this, drawChildren)

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            resultsGestures.update()
            scheduleRefineEmoji(SHARPEN_DELAY)
        }

        override fun onScrollStateChanged(state: Int) {
            if (state == SCROLL_STATE_IDLE) scheduleRefineEmoji(SHARPEN_DELAY)
        }

        override fun addChildrenForAccessibility(outChildren: ArrayList<View>) {
            val start = outChildren.size
            super.addChildrenForAccessibility(outChildren)
            outChildren.subList(start, outChildren.size).sortBy { getChildAdapterPosition(it) }
        }
    }.apply {
        layoutManager = resultsLayout
        recycledViewPool.setMaxRecycledViews(0, KeyboardSearchSizing.SEARCH_MAX_ROWS * (spanCount + 2))
        setItemViewCacheSize(KeyboardSearchSizing.SEARCH_MAX_ROWS * 2)
        clipToPadding = false
        val padding = KeyboardView.TABLE_PADDING.dp(context)
        setPadding(padding, 0, padding, 0)
        adapter = this@KeyboardSearchView.adapter
        addItemDecoration(resultsEdge)
    }
    private val resultsGestures: EdgeGestureExclusion = EdgeGestureExclusion(resultsView)
    private val resultsSpring = SpringAnimator(RESULTS_STIFFNESS, minVisibleChange = 0.002f, value = 1f, onUpdate = { applyResults(it) })
    private val messageView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_BODY)
        typeface = fontRegular
        setTextColor(context.getColor(R.color.windowTextSecondary))
        gravity = Gravity.CENTER
        setPadding(16.dp(context), 0, 16.dp(context), 0)
        visibility = GONE
    }
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    private val loader = DotsLoader(context).apply { visibility = GONE }
    private var isLoaderPending = false
    private var loaderShownAt = 0L
    private var isRevealPending = false
    private var revealChanges = false
    private val reveal = Runnable { revealResults() }
    private val showLoader = Runnable {
        isLoaderPending = false
        loaderShownAt = SystemClock.uptimeMillis()
        resultsView.visibility = INVISIBLE
        messageView.visibility = GONE
        loader.visibility = VISIBLE
        settleResults()
    }
    private val emptyHint = context.getString(R.string.keyboard_search_empty)
    private val noResults = context.getString(R.string.search_no_results)

    private val fieldHeight = KeyboardLetters.FIELD_HEIGHT.dp(context)
    private val results = FrameLayout(context)
    private val letters = KeyboardLetters(
        context,
        roll = roll,
        preview = preview,
        leading = { View(context) },
        onKeyDown = null,
        onKey = { type(it) },
        onKeyAccessibility = null,
        onDelete = ::delete,
    )
    private val pill = FloatingSurfaceDrawable(context, FloatingSurfaceDrawable.pill(), shadow = SearchShadowDrawable(context))
    private val field = LinearLayout(context)
    private val peekHeader = KeyboardHeader(context, chevron = false).apply {
        trailingInset = KeyboardView.STAR_WIDTH.dp(context).toFloat()
        visibility = INVISIBLE
    }
    private val starButton = IconButton(
        context,
        icon = context.getDrawable(R.drawable.ic_star)!!,
        size = KeyboardView.STAR_WIDTH.dp(context),
        floating = false,
        pressScale = false,
        altIcon = context.getDrawable(R.drawable.ic_star_filled)!!,
    ).apply {
        checkable = true
        showsTooltip = false
        contentDescription = context.getString(R.string.favorite)
        visibility = INVISIBLE
        alpha = 0f
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setOnClickListener { toggleHeldFavorite() }
    }
    private val starSpring = SpringAnimator(KeyboardView.SLOT_IN_STIFFNESS, minVisibleChange = 0.002f, onUpdate = { applyStar(it) })
    private val topRow = FrameLayout(context)
    private var isTouching = false
    private var isEmptyStale = false
    private val favoritesListener = FavoriteRepository.Listener {
        if (peek != Peek.IDLE) syncStar(animate = true)
        isEmptyStale = true
        refreshEmpty()
    }

    private val spaceKey = KeyView(
        context,
        label = context.getString(R.string.keyboard_space),
        insets = Rect(BottomRow.HALF.dp(context), BottomRow.PANEL_TOP.dp(context), BottomRow.EDGE.dp(context), BottomRow.EDGE.dp(context)),
        roll = roll,
        onPress = { type(' ') },
    ).apply {
        id = generateViewId()
        contentDescription = context.getString(R.string.keyboard_space_description)
    }

    init {
        orientation = VERTICAL
        ViewCompat.setAccessibilityPaneTitle(this, context.getString(R.string.search_title))
        val fieldInset = FIELD_INSET.dp(context)
        clipChildren = false
        isChildrenDrawingOrderEnabled = true
        topRow.clipChildren = false
        field.apply {
            orientation = HORIZONTAL
            clipChildren = false
            background = InsetDrawable(pill, fieldInset, PILL_INSET.dp(context), fieldInset, PILL_INSET.dp(context))
            setPadding(0, 0, 0, 0)
            addView(queryView, linearParams(0, matchParent, weight = 1f, marginLeft = fieldInset))
            addView(clearButton, linearParams(wrapContent, matchParent))
        }
        topRow.addView(field, frameParams(matchParent, matchParent))
        topRow.addView(peekHeader, frameParams(matchParent, matchParent))
        topRow.addView(starButton, frameParams(KeyboardView.STAR_WIDTH.dp(context), matchParent, gravity = Gravity.END, marginRight = KeyboardView.HEADER_END.dp(context)))
        addView(topRow, linearParams(matchParent, fieldHeight))
        results.addView(resultsView, frameParams(matchParent, matchParent))
        results.addView(messageView, frameParams(matchParent, matchParent))
        results.addView(loader, frameParams(wrapContent, wrapContent, gravity = Gravity.CENTER))
        addView(results, linearParams(matchParent, 0))
        addView(letters, linearParams(matchParent, wrapContent))
        addBottomRow()
        refreshSurfaces()
    }

    override fun getChildDrawingOrder(childCount: Int, drawingPosition: Int): Int = when (drawingPosition) {
        0 -> 1
        1 -> 0
        else -> drawingPosition
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val padding = resultsView.paddingLeft + resultsView.paddingRight
        val cell = KeyboardSearchSizing.cellSize(KeyboardRows.rowHeight(MeasureSpec.getSize(widthMeasureSpec), padding, spanCount), spanCount)
        val sizing = KeyboardLetters.sizing(context, heightMeasureSpec, cell, resultRows())
        if (cell != cellSize) {
            cellSize = cell
            for (index in 0 until resultsView.childCount) sizeCell(resultsView.getChildAt(index))
        }
        results.layoutParams.height = cell * sizing.resultRows
        if (resultsLayout.spanCount != sizing.resultRows) resultsLayout.spanCount = sizing.resultRows
        letters.applySizing(sizing)
        letters.setWideWidth(BottomRow.cornerWidth(MeasureSpec.getSize(widthMeasureSpec), KeyboardView.TABLE_PADDING.dp(context), spanCount))
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(sizing.height, MeasureSpec.EXACTLY))
    }

    private fun scheduleRefineEmoji(delay: Long) {
        removeCallbacks(refineEmoji)
        if (delay > 0L) postDelayed(refineEmoji, delay) else postOnAnimation(refineEmoji)
    }

    private fun refineEmoji() {
        if (isSharpening || resultsView.scrollState != RecyclerView.SCROLL_STATE_IDLE || !isAttachedToWindow) return
        for (index in 0 until resultsView.childCount) {
            val cell = resultsView.getChildAt(index) as? CharRow ?: continue
            if (!cell.hasEmojiSprites || cell.spriteTextSize == cell.charSize || cell.right <= 0 || cell.left >= resultsView.width) continue
            isSharpening = true
            cell.sharpenEmoji(cell.charSize, sharpener ?: EmojiSharpener().also { sharpener = it }, sharpened)
            return
        }
    }

    private fun sizeCell(cell: View) {
        val params = cell.layoutParams
        if (params.width == cellSize && params.height == cellSize) return
        params.width = cellSize
        params.height = cellSize
        cell.layoutParams = params
    }

    fun refreshSurfaces() {
        pill.setFill(KeyboardSurfaces.floating)
        pill.setBorder(KeyboardSurfaces.border)
        resultsEdge.setColor(KeyboardSurfaces.surface)
        resultsView.invalidate()
    }

    override val bottomStart: View
        get() = spaceKey

    private fun addBottomRow() {
        val keyHeight = BottomRow.height(context, BottomRow.PANEL_TOP)
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            addView(modeSpacer, linearParams(wrapContent, keyHeight))
            addView(spaceKey, linearParams(0, keyHeight, weight = 1f))
        }
        addView(row, linearParams(matchParent, wrapContent))
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (!isInteractive && action != MotionEvent.ACTION_CANCEL) return false
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                isTouching = true
                isConsumingDown = false
                if (peek == Peek.LINGERING && !isInside(starButton, event.x, event.y)) {
                    isConsumingDown = isInside(topRow, event.x, event.y)
                    endPeek()
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val index = event.actionIndex
                if (peek == Peek.HOLDING && !isInside(starButton, event.getX(index), event.getY(index))) endPeek()
            }
        }
        val handled = isConsumingDown || super.dispatchTouchEvent(event)
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            isHoldGesture = false
            isConsumingDown = false
            isTouching = false
            refreshEmpty()
        }
        return handled
    }

    private fun isInside(view: View, x: Float, y: Float): Boolean {
        if (view.visibility != VISIBLE) return false
        hitRect.set(0, 0, view.width, view.height)
        offsetDescendantRectToMyCoords(view, hitRect)
        return hitRect.contains(x.toInt(), y.toInt())
    }

    private fun startHold(row: CharRow) {
        if (row.cellCount == 0) return
        holdOrigin = row
        isHoldGesture = true
        peek = Peek.HOLDING
        lessons.done(KeyboardLessons.HOLD)
        KeyFeedback.hold(row)
        row.previewCell(0, owner = row)
        holdCell(row)
    }

    private fun moveHold(origin: CharRow, x: Float, y: Float) {
        if (peek != Peek.HOLDING || origin !== holdOrigin) return
        val end = (resultsView.width - resultsView.paddingRight - 1).toFloat()
        val stripX = (origin.left + origin.translationX + x).coerceIn(resultsView.paddingLeft.toFloat(), maxOf(end, resultsView.paddingLeft.toFloat()))
        val stripY = (origin.top + origin.translationY + y).coerceIn(0f, (resultsView.height - 1).toFloat())
        val held = resultsView.findViewHolderForAdapterPosition(heldPosition)?.itemView as? CharRow
        if (held != null && held.isNearCell(0, stripX - held.left - held.translationX, stripY - held.top - held.translationY)) return
        val target = resultsView.findChildViewUnder(stripX, stripY) as? CharRow ?: return
        if (target.cellCount == 0) return
        val position = resultsView.getChildAdapterPosition(target)
        if (position == RecyclerView.NO_POSITION || position == heldPosition) return
        target.previewCell(0, owner = origin)
        KeyFeedback.tick(origin)
        lessons.done(KeyboardLessons.SLIDE)
        holdCell(target)
    }

    private fun holdCell(row: CharRow) {
        heldPosition = resultsView.getChildAdapterPosition(row)
        heldCode = row.codePointAt(0).value
        syncMarks()
        lookup(heldCode)
        val ready = lookupChar
        if (ready != null && lookupCode == heldCode) showPeek(ready)
    }

    private fun liftHold() {
        if (peek != Peek.HOLDING) return
        holdOrigin?.let { preview.hide(it, animate = true) }
        holdOrigin = null
        if (!peekHeader.isPeeking && !isLookingUp(heldCode)) {
            endPeek()
            return
        }
        peek = Peek.LINGERING
        syncMarks()
    }

    private fun syncMarks() {
        val ring = peek != Peek.HOLDING
        for (index in 0 until resultsView.childCount) {
            val cell = resultsView.getChildAt(index) as? CharRow ?: continue
            if (heldPosition >= 0 && resultsView.getChildAdapterPosition(cell) == heldPosition) cell.setMark(0, ring) else cell.clearMark()
        }
    }

    private fun lookup(codePoint: Int) {
        if (codePoint == lookupCode) return
        lookupJob?.cancel()
        lookupJob = null
        lookupCode = codePoint
        if (unicodeStorage.loadedData != null) {
            lookupChar = unicodeStorage.loadedCharObj(CodePoint(codePoint))
            return
        }
        lookupChar = null
        lookupJob = scope.launch {
            val char = unicodeStorage.getCharObj(CodePoint(codePoint))
            if (lookupCode != codePoint) return@launch
            lookupChar = char
            if (peek == Peek.IDLE || heldCode != codePoint) return@launch
            when {
                char != null -> showPeek(char)
                peek != Peek.HOLDING -> endPeek()
            }
        }
    }

    private fun isLookingUp(codePoint: Int): Boolean = lookupCode == codePoint && lookupJob?.isActive == true

    private fun showPeek(char: CharObj) {
        peekHeader.peek(char, labels()[CodePoint(char.codePointRaw)])
        syncStar(animate = false)
        if (peekHeader.visibility == VISIBLE) return
        peekHeader.visibility = VISIBLE
        field.visibility = INVISIBLE
        starButton.visibility = VISIBLE
        starButton.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_AUTO
        starSpring.animateTo(1f)
    }

    private fun endPeek() {
        holdOrigin?.let { preview.hide(it) }
        holdOrigin = null
        if (heldPosition >= 0 || heldCode >= 0) {
            heldPosition = -1
            heldCode = -1
            syncMarks()
        }
        if (peek == Peek.IDLE && peekHeader.visibility != VISIBLE) return
        peek = Peek.IDLE
        peekHeader.endPeek()
        peekHeader.visibility = INVISIBLE
        field.visibility = VISIBLE
        if (starButton.isPressed) starButton.cancelTouches()
        starButton.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        starSpring.snapTo(0f)
        starButton.visibility = INVISIBLE
    }

    private fun applyStar(progress: Float) {
        val scale = KeyboardView.SLOT_MIN_SCALE + (1f - KeyboardView.SLOT_MIN_SCALE) * progress
        starButton.alpha = progress
        starButton.scaleX = scale
        starButton.scaleY = scale
    }

    private fun syncStar(animate: Boolean) {
        val checked = peek != Peek.IDLE && favoriteRepository.contains(peekHeader.peekedCodePoint)
        if (starButton.isChecked == checked) return
        starButton.isChecked = checked
        val progress = if (checked) 1f else 0f
        if (animate) starButton.animateIconProgress(progress) else starButton.snapIconProgress(progress)
    }

    private fun toggleHeldFavorite() {
        if (peek == Peek.IDLE || !peekHeader.isPeeking || peekHeader.peekedCodePoint != heldCode) return
        val codePoint = CodePoint(heldCode)
        if (!favoriteRepository.contains(codePoint)) favoriteRepository.taught = true
        when (favoriteRepository.toggle(codePoint.char)) {
            FavoriteToggle.ADDED -> {
                lessons.done(KeyboardLessons.STAR)
                starButton.pop()
            }
            FavoriteToggle.FULL -> {
                starButton.shake()
                peekHeader.nameOverride = favoritesFull
            }
            else -> Unit
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        favoriteRepository.addListener(favoritesListener)
    }

    @SuppressLint("AccessibilityFocus")
    override fun open() {
        snapResults()
        animatesResults = false
        shownCount = -1
        shownFirst = null
        queryView.isActive = true
        edit.open()
        applyQuery(force = true)
        if (accessibility.isTouchExplorationEnabled) {
            queryView.post { queryView.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
        }
    }

    override fun close() {
        endPeek()
        edit.close()
        queryView.isActive = false
        searchJob?.cancel()
        searchController.cancel()
        isLoaderPending = false
        removeCallbacks(showLoader)
        finishReveal()
    }

    override fun flush() = roll.flush()

    override fun reset() {
        endPeek()
        searchController.reset()
        edit.reset()
        query = ""
        queryView.query = ""
        queryView.isQueryReplacing = false
        clearButton.visibility = INVISIBLE
        isShowingRecents = true
        adapter.notifyDataSetChanged()
        messageView.visibility = GONE
        queryView.status = ""
        hideLoader()
    }

    private fun hideLoader() {
        isLoaderPending = false
        isRevealPending = false
        removeCallbacks(showLoader)
        removeCallbacks(reveal)
        loader.visibility = GONE
        resultsView.visibility = VISIBLE
    }

    override fun onDetachedFromWindow() {
        favoriteRepository.removeListener(favoritesListener)
        endPeek()
        lookupJob?.cancel()
        starSpring.cancel()
        removeCallbacks(refineEmoji)
        sharpener?.release()
        sharpener = null
        isSharpening = false
        finishReveal()
        removeCallbacks(showLoader)
        super.onDetachedFromWindow()
    }

    fun onKey(event: KeyEvent): Boolean {
        when (event.keyCode) {
            KeyEvent.KEYCODE_DEL -> delete(isRepeat = event.repeatCount > 0)
            KeyEvent.KEYCODE_ESCAPE -> delegate.onCloseSearch()
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> if (event.repeatCount == 0) pickTopResult()
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MOVE_END -> placeCaret()
            in SWALLOWED_KEYS -> Unit
            else -> {
                if (event.isCtrlPressed || event.isMetaPressed) return false
                val char = event.unicodeChar
                if (char == 0 || char and KeyCharacterMap.COMBINING_ACCENT != 0 || Character.isISOControl(char)) return false
                type(Character.toChars(char).concatToString().lowercase())
            }
        }
        return true
    }

    private fun pickTopResult() {
        if (isShowingRecents || showsFallback || loader.visibility == VISIBLE || searchController.resultCount == 0) return
        delegate.onChar(searchController.result(0).codePoint)
    }

    private fun type(char: Char) = type(char.toString())

    private fun type(text: String) {
        if (edit.type(text)) applyQuery()
    }

    private fun delete(isRepeat: Boolean) {
        if (edit.delete(isRepeat)) applyQuery()
    }

    private fun placeCaret() {
        if (edit.placeCaret()) applyQuery()
    }

    private fun setQuery(value: String) {
        edit.set(value)
        applyQuery()
    }

    fun forget() = edit.forget()

    fun remember(value: String) = edit.remember(value)

    val queryText: String get() = edit.text

    private fun applyQuery(force: Boolean = false) {
        val value = edit.text
        if (value != query || force) search(value)
        queryView.isQueryReplacing = edit.isReplacing
    }

    private fun refreshEmpty() {
        if (!isEmptyStale || isTouching || peek != Peek.IDLE || !queryView.isActive || !isShowingRecents && !showsFallback) return
        isEmptyStale = false
        searchJob?.cancel()
        searchJob = scope.launch {
            searchController.loadRecents()
            if (isShowingRecents || showsFallback) showResults(scroll = false)
        }
    }

    private fun search(value: String) {
        endPeek()
        query = value
        queryView.query = value
        clearButton.visibility = if (value.isEmpty()) INVISIBLE else VISIBLE
        searchJob?.cancel()
        if (value.isEmpty()) {
            hideLoader()
            searchController.cancel()
            isEmptyStale = false
            searchJob = scope.launch {
                searchController.loadRecents()
                isShowingRecents = true
                showResults()
            }
        } else {
            if (loader.visibility != VISIBLE && !isLoaderPending) {
                isLoaderPending = true
                postDelayed(showLoader, LOADER_DELAY)
            }
            searchController.search(value) {
                if (query == value) {
                    isShowingRecents = false
                    showResults()
                }
            }
        }
    }

    private fun showResults(scroll: Boolean = true) {
        if (scroll) {
            resultsView.stopScroll()
            resultsView.scrollToPosition(0)
        }
        adapter.notifyDataSetChanged()
        val count = adapter.itemCount
        val first = when {
            isShowingRecents -> if (count > 0) codePointAt(0) else null
            searchController.resultCount > 0 -> searchController.result(0).codePoint
            else -> null
        }
        revealChanges = revealChanges || count != shownCount || first != shownFirst || loader.visibility == VISIBLE
        shownCount = count
        shownFirst = first
        removeCallbacks(reveal)
        val wait = DotsLoader.MIN_SHOWN - (SystemClock.uptimeMillis() - loaderShownAt)
        if (loader.visibility == VISIBLE && wait > 0) {
            isRevealPending = true
            postDelayed(reveal, wait)
            return
        }
        revealResults()
    }

    private fun finishReveal() {
        if (isRevealPending) revealResults()
    }

    private fun revealResults() {
        val changed = revealChanges
        val handsOff = loader.visibility == VISIBLE
        revealChanges = false
        hideLoader()
        val isEmpty = shownCount == 0
        messageView.accessibilityLiveRegion = if (isEmpty && !isShowingRecents) ACCESSIBILITY_LIVE_REGION_POLITE else ACCESSIBILITY_LIVE_REGION_NONE
        messageView.text = if (isShowingRecents) emptyHint else noResults
        messageView.visibility = if (isEmpty) VISIBLE else GONE
        queryView.status = if (showsFallback) noResults else ""
        if (changed && showsFallback) announceStatus(noResults)
        if (changed && handsOff) settleResults() else if (changed) snapResults()
    }

    private fun codePointAt(position: Int): CodePoint {
        if (!isShowingRecents && !showsFallback) return searchController.result(position).codePoint
        val empty = searchController.emptySearch
        val favorites = empty.favorites
        return if (position < favorites.size) CodePoint(favorites[position]) else empty.recents[position - favorites.size].codePoint
    }

    private fun settleResults() {
        if (animatesResults) {
            resultsSpring.value = minOf(resultsSpring.value, RESULTS_DIP)
            resultsSpring.animateTo(1f)
        }
        animatesResults = true
    }

    private fun snapResults() {
        animatesResults = true
        if (!resultsSpring.isRunning && resultsSpring.value == 1f) return
        resultsSpring.snapTo(1f)
    }

    private fun applyResults(progress: Float) {
        val shift = (1f - progress) / (1f - RESULTS_DIP) * resultsShift
        for (view in arrayOf<View>(resultsView, messageView, loader)) {
            view.alpha = progress
            view.translationY = shift
        }
    }

    interface Delegate {
        fun onChar(codePoint: CodePoint)
        fun onCloseSearch()
        val characterScale: Float
        val enlargeSmallChars: Boolean
    }

    private enum class Peek { IDLE, HOLDING, LINGERING }

    private companion object {
        const val FIELD_INSET = 8
        const val PILL_INSET = 2
        const val LOADER_DELAY = 300L
        const val MAX_QUERY = 48
        const val RESULTS_STIFFNESS = 900f
        const val RESULTS_DIP = 0.8f
        const val RESULTS_SHIFT = 4
        const val RESULTS_EDGE = 16
        const val RESULTS_BLUR = 3
        const val SHARPEN_DELAY = 67L
        val SWALLOWED_KEYS = intArrayOf(
            KeyEvent.KEYCODE_TAB,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_MOVE_HOME,
            KeyEvent.KEYCODE_PAGE_UP,
            KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_FORWARD_DEL,
            KeyEvent.KEYCODE_INSERT,
        )
    }
}
