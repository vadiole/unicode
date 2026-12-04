package vadiole.unicode.ui.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.InsetDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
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
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.TEXT_BODY
import vadiole.unicode.ui.common.TEXT_CAPTION
import vadiole.unicode.ui.common.TEXT_SECONDARY
import vadiole.unicode.ui.common.TEXT_TITLE
import vadiole.unicode.ui.common.cancelTouches
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.fontRegular
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.sp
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
    private val delegate: Delegate,
) : LinearLayout(context) {
    private val matchHighlighter = SearchHighlighter(context.getColor(R.color.searchMatchHighlight))
    private var query = ""
    private var searchJob: Job? = null
    private var isShowingRecents = true
    var isInteractive = false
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
    private val showsFallback: Boolean
        get() = !isShowingRecents && searchController.resultCount == 0 && searchController.emptySearch.recents.isNotEmpty()

    private val cellDelegate = object : SearchResultCell.Delegate {
        override fun onClick(codePoint: CodePoint, source: View, centerX: Float, centerY: Float, glyphSize: Float) {
            source.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            delegate.onChar(codePoint)
        }

        override fun onLongClick(codePoint: CodePoint) = Unit
    }

    private val adapter = object : CollectionView.Adapter() {
        override fun getItemCount(): Int =
            if (isShowingRecents || showsFallback) searchController.emptySearch.recents.size else searchController.resultCount

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CollectionView.Cell {
            val cell = SearchResultCell(context, cellDelegate, singleLine = true)
            cell.isLongClickable = false
            return CollectionView.Cell(cell)
        }

        override fun onBindViewHolder(holder: CollectionView.Cell, position: Int) {
            val view = holder.itemView as SearchResultCell
            if (isShowingRecents || showsFallback) {
                view.bind(searchController.emptySearch.recents[position], labels(), null)
            } else {
                val result = searchController.result(position)
                view.bind(result, labels(), searchController.queryTokens)
                bindMatch(view, result, position)
                searchController.loadMore(position, onMoreResults)
            }
        }
    }

    private val roll = KeyRoll()
    private val queryView = KeyboardQueryView(context) { text -> setQuery(text.take(MAX_QUERY)) }
    private val clearButton = IconButton(
        context,
        icon = context.getDrawable(R.drawable.ic_close)!!,
        iconSize = 20.dp(context),
        size = 44.dp(context),
        iconColor = context.getColor(R.color.windowTextSecondary),
        floating = false,
    ).apply {
        contentDescription = context.getString(R.string.keyboard_clear)
        visibility = INVISIBLE
        setOnClickListener { setQuery("") }
    }
    private val resultsView = CollectionView(context).apply {
        layoutManager = LinearLayoutManager(context)
        clipChildren = true
        adapter = this@KeyboardSearchView.adapter
    }
    private val resultsSpring = SpringAnimator(RESULTS_STIFFNESS, minVisibleChange = 0.002f, value = 1f, onUpdate = { applyResults(it) })
    private val messageView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_BODY)
        typeface = fontRegular
        setTextColor(context.getColor(R.color.windowTextSecondary))
        gravity = Gravity.CENTER
        setPadding(16.dp(context), 0, 16.dp(context), 0)
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        visibility = GONE
    }
    private val statusView = View(context).apply { accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE }
    private val clearStatus = Runnable { statusView.contentDescription = null }
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    private val loader = DotsLoader(context).apply { visibility = GONE }
    private var isLoaderPending = false
    private val showLoader = Runnable {
        isLoaderPending = false
        resultsView.visibility = INVISIBLE
        messageView.visibility = GONE
        loader.visibility = VISIBLE
        settleResults()
    }
    private val emptyHint = context.getString(R.string.keyboard_search_empty)
    private val noResults = context.getString(R.string.search_no_results)

    private val fieldHeight = FIELD_HEIGHT.dp(context)
    private val rowHeight = maxOf(RESULT_HEIGHT.dp(context), RESULT_PADDING.dp(context) + ((TEXT_SECONDARY + TEXT_CAPTION).sp(context) * LINE_HEIGHT).toInt())
    private val sizing = KeyboardSearchSizing.fit(
        budget = (resources.configuration.screenHeightDp * HEIGHT_SHARE).toInt().dp(context),
        fixed = fieldHeight + LETTERS_PADDING.dp(context) + BOTTOM_ROW_HEIGHT.dp(context),
        rowHeight = rowHeight,
        keyRows = ROWS.size,
        keyHeight = KEY_HEIGHT.dp(context),
        minKeyHeight = MIN_KEY_HEIGHT.dp(context),
    )

    init {
        orientation = VERTICAL
        ViewCompat.setAccessibilityPaneTitle(this, context.getString(R.string.search_title))
        val fieldInset = FIELD_INSET.dp(context)
        val field = LinearLayout(context).apply {
            orientation = HORIZONTAL
            background = InsetDrawable(FloatingSurfaceDrawable(context, FloatingSurfaceDrawable.pill()), fieldInset, PILL_INSET.dp(context), fieldInset, PILL_INSET.dp(context))
            addView(queryView, linearParams(0, matchParent, weight = 1f, marginLeft = fieldInset))
            addView(clearButton, linearParams(wrapContent, matchParent, marginRight = fieldInset))
        }
        addView(field, linearParams(matchParent, fieldHeight))
        val results = FrameLayout(context).apply {
            addView(resultsView, frameParams(matchParent, matchParent))
            addView(messageView, frameParams(matchParent, matchParent))
            addView(statusView, frameParams(1, 1))
            addView(loader, frameParams(wrapContent, wrapContent, gravity = Gravity.CENTER))
        }
        addView(results, linearParams(matchParent, rowHeight * sizing.resultRows, weight = 1f))
        addLetters()
        addBottomRow()
    }

    private fun fitLabel(size: Float, keyHeight: Int): Float {
        val px = size.sp(context)
        val max = keyHeight * MAX_LABEL_SHARE
        return if (px <= max) size else size * max / px
    }

    private fun addLetters() {
        val keyHeight = sizing.keyHeight
        val inset = 3.dp(context)
        val edge = 5.dp(context)
        val letters = LinearLayout(context).apply { orientation = VERTICAL }
        for ((index, keys) in ROWS.withIndex()) {
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                weightSum = ROW_WEIGHT
            }
            val isFirst = index == 0
            val isLast = index == ROWS.lastIndex
            val isShort = keys.length < ROWS[0].length && !isLast
            val top = if (isFirst) inset + edge else inset
            val height = keyHeight + top - inset
            if (isLast) row.addView(View(context), linearParams(edge, height, weight = WIDE_WEIGHT))
            for ((position, char) in keys.withIndex()) {
                val isDigit = isFirst
                val isStart = position == 0 && !isLast
                val isEnd = position == keys.lastIndex && !isLast
                val extend = if (isShort) (ROW_WEIGHT - keys.length) / 2f else 0f
                val key = KeyView(
                    context,
                    label = char.toString(),
                    cornerRadius = 9f,
                    labelSize = fitLabel(if (isDigit) TEXT_BODY else TEXT_TITLE, keyHeight),
                    labelColor = if (isDigit) R.color.windowTextSecondary else R.color.windowTextPrimary,
                    flat = isDigit,
                    insets = Rect(if (isStart) inset + edge else inset, top, if (isEnd) inset + edge else inset, inset),
                    extendLeft = if (isStart) extend else 0f,
                    extendRight = if (isEnd) extend else 0f,
                    roll = roll,
                    preview = preview,
                    onPress = { type(char) },
                )
                val weight = 1f + (if (isStart || isEnd) extend else 0f)
                row.addView(key, linearParams(if (isStart || isEnd) edge else 0, height, weight = weight))
            }
            if (isLast) {
                val delete = KeyView(
                    context,
                    icon = context.getDrawable(R.drawable.ic_backspace),
                    repeats = true,
                    cornerRadius = 9f,
                    flat = true,
                    insets = Rect(inset, inset, inset + edge, inset),
                    roll = roll,
                    onPress = { delete() },
                ).apply { contentDescription = context.getString(R.string.keyboard_delete) }
                row.addView(delete, linearParams(edge, height, weight = WIDE_WEIGHT))
            }
            letters.addView(row, linearParams(matchParent, wrapContent))
        }
        addView(letters, linearParams(matchParent, wrapContent))
    }

    private fun addBottomRow() {
        val half = 3.dp(context)
        val edge = 8.dp(context)
        val top = 6.dp(context)
        val keyHeight = 46.dp(context) + top + edge
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            addView(
                KeyView(
                    context,
                    icon = context.getDrawable(R.drawable.ic_table),
                    insets = Rect(edge, top, half, edge),
                    onPress = { delegate.onCloseSearch() },
                ).apply { contentDescription = context.getString(R.string.search_close) },
                linearParams(52.dp(context) + edge + half, keyHeight),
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
    fun open() {
        animatesResults = false
        shownCount = -1
        shownFirst = null
        resultsSpring.cancel()
        resultsSpring.value = 1f
        applyResults(1f)
        queryView.isActive = true
        setQuery("", force = true)
        if (accessibility.isTouchExplorationEnabled) {
            queryView.post { queryView.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
        }
    }

    fun close() {
        queryView.isActive = false
        searchJob?.cancel()
        searchController.cancel()
        isLoaderPending = false
        removeCallbacks(showLoader)
    }

    fun reset() {
        searchController.reset()
        query = ""
        queryView.query = ""
        clearButton.visibility = INVISIBLE
        isShowingRecents = true
        adapter.notifyDataSetChanged()
        messageView.visibility = GONE
        queryView.status = ""
        removeCallbacks(clearStatus)
        statusView.contentDescription = null
        hideLoader()
    }

    private fun hideLoader() {
        isLoaderPending = false
        removeCallbacks(showLoader)
        loader.visibility = GONE
        resultsView.visibility = VISIBLE
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(showLoader)
        removeCallbacks(clearStatus)
        super.onDetachedFromWindow()
    }

    fun onKey(event: KeyEvent): Boolean {
        when (event.keyCode) {
            KeyEvent.KEYCODE_DEL -> delete()
            KeyEvent.KEYCODE_ESCAPE -> delegate.onCloseSearch()
            else -> {
                if (event.isCtrlPressed || event.isMetaPressed) return false
                val char = event.unicodeChar
                if (char == 0 || char and KeyCharacterMap.COMBINING_ACCENT != 0 || Character.isISOControl(char)) return false
                type(Character.toChars(char).concatToString().lowercase())
            }
        }
        return true
    }

    private fun type(char: Char) = type(char.toString())

    private fun type(text: String) {
        if (query.length + text.length > MAX_QUERY) return
        if (text == " " && (query.isEmpty() || query.endsWith(' '))) return
        setQuery(query + text)
    }

    private fun delete() {
        if (query.isNotEmpty()) setQuery(query.dropLast(1))
    }

    private fun setQuery(value: String, force: Boolean = false) {
        if (value == query && !force) return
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
            isShowingRecents -> searchController.emptySearch.recents.firstOrNull()?.codePoint
            searchController.resultCount > 0 -> searchController.result(0).codePoint
            else -> null
        }
        val changed = count != shownCount || first != shownFirst || loader.visibility == VISIBLE
        shownCount = count
        shownFirst = first
        hideLoader()
        messageView.text = if (isShowingRecents) emptyHint else noResults
        messageView.visibility = if (count == 0) VISIBLE else GONE
        queryView.status = if (showsFallback) noResults else ""
        if (changed && showsFallback) announce(noResults)
        if (changed) settleResults()
    }

    private fun announce(text: String) {
        removeCallbacks(clearStatus)
        statusView.contentDescription = text
        postDelayed(clearStatus, STATUS_HOLD)
    }

    private fun settleResults() {
        if (animatesResults) {
            resultsSpring.value = minOf(resultsSpring.value, RESULTS_DIP)
            resultsSpring.animateTo(1f)
        }
        animatesResults = true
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
        const val HEIGHT_SHARE = 0.5f
        const val FIELD_HEIGHT = 44
        const val FIELD_INSET = 8
        const val PILL_INSET = 2
        const val LETTERS_PADDING = 4
        const val KEY_HEIGHT = 42
        const val MIN_KEY_HEIGHT = 34
        const val MAX_LABEL_SHARE = 0.45f
        const val BOTTOM_ROW_HEIGHT = 60
        const val STATUS_HOLD = 5000L
        const val RESULT_HEIGHT = 48
        const val RESULT_PADDING = 14
        const val LINE_HEIGHT = 1.25f
        const val LOADER_DELAY = 300L
        const val MAX_QUERY = 48
        const val RESULTS_STIFFNESS = 900f
        const val RESULTS_DIP = 0.8f
        const val RESULTS_SHIFT = 4
        const val ROW_WEIGHT = 10f
        const val WIDE_WEIGHT = 1.5f
        val ROWS = arrayOf("1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm")
    }
}
