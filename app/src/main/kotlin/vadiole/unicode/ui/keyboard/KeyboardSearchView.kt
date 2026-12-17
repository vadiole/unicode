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
import androidx.recyclerview.widget.LinearLayoutManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import vadiole.unicode.R
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.SearchResult
import vadiole.unicode.ui.common.CollectionView
import vadiole.unicode.ui.common.DotsLoader
import vadiole.unicode.ui.common.FloatingSurfaceDrawable
import vadiole.unicode.ui.common.IconButton
import vadiole.unicode.ui.common.ScrollEdgeDecoration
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
import vadiole.unicode.ui.table.search.SearchHighlighter
import vadiole.unicode.ui.table.search.SearchResultCell

class KeyboardSearchView(
    context: Context,
    private val searchController: SearchController,
    private val labels: () -> Map<CodePoint, String>,
    private val scope: CoroutineScope,
    private val preview: KeyPreview,
    private val rowHeight: Int,
    private val delegate: Delegate,
) : LinearLayout(context), KeyboardPanel {
    private val matchHighlighter = SearchHighlighter(context.getColor(R.color.searchMatchHighlight))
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

    private val cellDelegate = object : SearchResultCell.Delegate {
        override fun onClick(codePoint: CodePoint, source: View, centerX: Float, centerY: Float, glyphSize: Float) {
            delegate.onChar(codePoint)
        }

        override fun onPress(source: View) {
            KeyFeedback.press(source)
        }

        override fun onLongClick(codePoint: CodePoint) = Unit
    }

    private val adapter = object : CollectionView.Adapter() {
        override fun getItemCount(): Int =
            if (isShowingRecents || showsFallback) emptyCount else searchController.resultCount

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CollectionView.Cell {
            val cell = SearchResultCell(context, cellDelegate, singleLine = true)
            cell.isLongClickable = false
            return CollectionView.Cell(cell)
        }

        override fun onBindViewHolder(holder: CollectionView.Cell, position: Int) {
            val view = holder.itemView as SearchResultCell
            if (isShowingRecents || showsFallback) {
                view.bind(emptyResult(position), labels(), null)
            } else {
                val result = searchController.result(position)
                view.bind(result, labels(), searchController.queryTokens)
                bindMatch(view, result, position)
                searchController.loadMore(position, onMoreResults)
            }
        }
    }

    private val roll = KeyRoll()
    private val queryView = KeyboardQueryView(
        context,
        onTextSet = ::setQuery,
        onPlaceCaret = ::placeCaret,
    )
    private val clearButton = IconButton(
        context,
        icon = context.getDrawable(R.drawable.ic_close)!!,
        iconSize = 20.dp(context),
        size = 44.dp(context),
        iconColor = context.getColor(R.color.windowTextSecondary),
        floating = false,
        pressScale = false,
    ).apply {
        contentDescription = context.getString(R.string.keyboard_clear)
        visibility = INVISIBLE
        setOnClickListener { setQuery("") }
    }
    private val resultsEdge = ScrollEdgeDecoration(
        horizontal = false,
        startRamp = RESULTS_TOP_EDGE.dp(context).toFloat(),
        endRamp = RESULTS_BOTTOM_EDGE.dp(context).toFloat(),
        blurRadius = RESULTS_BLUR.dp(context).toFloat(),
    )
    private val resultsView = object : CollectionView(context) {
        private val drawChildren: (Canvas) -> Unit = { super.dispatchDraw(it) }

        override fun shouldDelayChildPressedState() = false

        override fun dispatchDraw(canvas: Canvas) = resultsEdge.drawChildren(canvas, this, drawChildren)
    }.apply {
        layoutManager = LinearLayoutManager(context)
        clipChildren = true
        adapter = this@KeyboardSearchView.adapter
        addItemDecoration(resultsEdge)
    }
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
    private val pill = FloatingSurfaceDrawable(context, FloatingSurfaceDrawable.pill())

    init {
        orientation = VERTICAL
        ViewCompat.setAccessibilityPaneTitle(this, context.getString(R.string.search_title))
        val fieldInset = FIELD_INSET.dp(context)
        val field = LinearLayout(context).apply {
            orientation = HORIZONTAL
            background = InsetDrawable(pill, fieldInset, PILL_INSET.dp(context), fieldInset, PILL_INSET.dp(context))
            addView(queryView, linearParams(0, matchParent, weight = 1f, marginLeft = fieldInset))
            addView(clearButton, linearParams(wrapContent, matchParent, marginRight = fieldInset))
        }
        addView(field, linearParams(matchParent, fieldHeight))
        results.addView(resultsView, frameParams(matchParent, matchParent))
        results.addView(messageView, frameParams(matchParent, matchParent))
        results.addView(loader, frameParams(wrapContent, wrapContent, gravity = Gravity.CENTER))
        addView(results, linearParams(matchParent, rowHeight))
        addView(letters, linearParams(matchParent, wrapContent))
        addBottomRow()
        refreshSurfaces()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val sizing = KeyboardLetters.sizing(context, heightMeasureSpec, rowHeight)
        results.layoutParams.height = rowHeight * sizing.resultRows
        letters.applySizing(sizing)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(sizing.height, MeasureSpec.EXACTLY))
    }

    fun refreshSurfaces() {
        pill.paintAsKey(context)
        resultsEdge.setColor(KeyboardSurfaces.surface)
        resultsView.invalidate()
    }

    private fun addBottomRow() {
        val half = BottomRow.HALF.dp(context)
        val edge = BottomRow.EDGE.dp(context)
        val top = BottomRow.PANEL_TOP.dp(context)
        val keyHeight = BottomRow.height(context, BottomRow.PANEL_TOP)
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            addView(
                KeyView(
                    context,
                    icon = context.getDrawable(R.drawable.ic_table),
                    insets = Rect(edge, top, half, edge),
                    onPress = { delegate.onCloseSearch() },
                ).apply { contentDescription = context.getString(R.string.search_close) },
                linearParams(BottomRow.SQUARE.dp(context) + edge + half, keyHeight),
            )
            addView(
                KeyView(
                    context,
                    label = context.getString(R.string.keyboard_space),
                    insets = Rect(half, top, edge, edge),
                    roll = roll,
                    onPress = { type(' ') },
                ).apply { contentDescription = context.getString(R.string.keyboard_space_description) },
                linearParams(0, keyHeight, weight = 1f),
            )
        }
        addView(row, linearParams(matchParent, wrapContent))
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        (isInteractive || event.actionMasked == MotionEvent.ACTION_CANCEL) && super.dispatchTouchEvent(event)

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
        edit.close()
        queryView.isActive = false
        searchJob?.cancel()
        searchController.cancel()
        isLoaderPending = false
        removeCallbacks(showLoader)
        finishReveal()
    }

    override fun reset() {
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

    private fun search(value: String) {
        query = value
        queryView.query = value
        clearButton.visibility = if (value.isEmpty()) INVISIBLE else VISIBLE
        searchJob?.cancel()
        if (value.isEmpty()) {
            hideLoader()
            searchController.cancel()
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

    private fun showResults() {
        resultsView.stopScroll()
        resultsView.scrollToPosition(0)
        adapter.notifyDataSetChanged()
        val count = adapter.itemCount
        val first = when {
            isShowingRecents -> if (count > 0) emptyResult(0).codePoint else null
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

    private fun emptyResult(position: Int): SearchResult {
        val empty = searchController.emptySearch
        val favorites = empty.favorites
        return if (position < favorites.size) searchController.favoriteResult(favorites[position]) else empty.recents[position - favorites.size]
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

    private fun bindMatch(view: SearchResultCell, result: SearchResult, index: Int) {
        if (!searchController.hasMatch(index)) return
        val match = searchController.match(index, matchHighlighter)
        if (match != null) {
            view.bindMatch(match.ifEmpty { null })
            return
        }
        scope.launch {
            val loaded = searchController.loadMatch(index, matchHighlighter)
            if (view.result === result && loaded.isNotEmpty()) view.bindMatch(loaded)
        }
    }

    interface Delegate {
        fun onChar(codePoint: CodePoint)
        fun onCloseSearch()
    }

    private companion object {
        const val FIELD_INSET = 8
        const val PILL_INSET = 2
        const val LOADER_DELAY = 300L
        const val MAX_QUERY = 48
        const val RESULTS_STIFFNESS = 900f
        const val RESULTS_DIP = 0.8f
        const val RESULTS_SHIFT = 4
        const val RESULTS_TOP_EDGE = 12
        const val RESULTS_BOTTOM_EDGE = 10
        const val RESULTS_BLUR = 5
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
